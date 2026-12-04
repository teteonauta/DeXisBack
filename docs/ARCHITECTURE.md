# DeXisBack — Technical Architecture & Reverse-Engineering Guide

This document explains in detail how **DeXisBack** resurrects Samsung's external-display **Classic DeX** (`DexSpace` + `DexTaskbarWindow` + `dexpanel` + PC windowing) on the internal display (`Display#0`) of a **Samsung Galaxy Tab S10 FE Wi-Fi (`SM-X520`)** running **One UI 9.0 / Android 17** (`2304×1440 @ 280 dpi`).

It is intended both as a complete architectural reference and as a **porting guide** for anyone who wants to understand, improve, or adapt this module to other Samsung tablets or One UI versions.

---

## High-Level Architecture

Classic DeX on One UI 9 spans **four separate Android processes**. Modifying only the launcher is not enough: without synchronized SystemUI and `system_server` hooks, apps will still behave like tablet windows (leaving a `53px` empty gap where the status bar used to be, clipping into the bottom taskbar, showing duplicate volume popups, and losing window controls in fullscreen).

```mermaid
flowchart TB
    App["DeX Clássico App / QS Tile\n(com.teteonauta.tabs10fe.classicdex)"]
    SysUI["SystemUI + WMShell\n(com.android.systemui)"]
    Server["system_server\n(android)"]
    Launcher["One UI Home / HoneySpace\n(com.sec.android.app.launcher)"]
    Settings["SecSettings\n(com.android.settings)"]

    App -- "ACTION_SYNC_DEX_STATE\n(Broadcast)" --> SysUI
    Launcher -- "Disconnect Display tile (qa.h)\nACTION_SYNC_DEX_STATE (enabled=false)" --> SysUI

    SysUI -- "Writes Settings.Global\n(classic_dex_*)" --> Server
    SysUI -- "IWindowManager\nsetForcedDisplayDensityForUser(0, 242)" --> Server
    SysUI -- "forceStopPackage\n(reloads HoneySpace)" --> Launcher
    SysUI -- "DesktopTasksController\nswitchLastUsedDesktopMode()" --> SysUI

    Server -- "Lock-free @Volatile\ngetOverrideStableInsetsLocked()\noutInsets.top = 0" --> Launcher
    Settings -- "Unlocks internal DeX\nDevOption flags" --> Settings
```

### Cross-Process Configuration (`Config.kt`)

All hooks share state via `Settings.Global` keys (readable from every process, written strictly by `SystemUiDesktopHook` so **no `su` binary is ever needed**):

| `Settings.Global` Key | Type | Meaning |
|---|---|---|
| `classic_dex_internal_enabled` | `Int` (`0`/`1`) | Master state of Classic DeX on `Display#0` |
| `classic_dex_hide_top_statusbar` | `Int` (`0`/`1`) | Hide top StatusBar and reclaim its `53px` top inset |
| `classic_dex_force_desktop_first` | `Int` (`0`/`1`) | Force DesktopFirst windowing on `Display#0` |
| `classic_dex_taskbar_scale` | `Int` (`125`/`150`/`175`) | DeX taskbar scale percentage (`150` = `1.50x` = `84px`) |
| `classic_dex_saved_density` | `String` | Original `display_density_forced` (or `"__DEFAULT__"`) saved before switching to `952dp`, restored on exit |

---

## 1. One UI Home / HoneySpace (`LauncherDexSpaceHook.kt`)

Samsung's One UI launcher (`TouchWizHome_2017.apk`) uses a modular architecture called **HoneySpace**, powered by Dagger/Hilt. Each display gets a "Space" (`"OneUI"`, `"Easy"`, `"HomeOnly"`, or `"Dex"`).

### 1.1 Breaking the Dagger Initialization Cycle (`u5.f` + `u5.h`)

- **Problem**: Simply hooking `SpaceSession.getSpaceName(0)` (`u5.h`) to return `"Dex"` causes an immediate **`StackOverflowError`** on launcher startup!
  During `HoneySpaceComponentManager` (`u5.f`) construction, Dagger resolves dependencies for `DexSpace` that recursively query `generatedComponent(0)` before the component map `g` has finished initializing.
- **Solution**:
  1. Track `u5.f` constructor execution with a `ThreadLocal<Boolean>` (`inComponentManagerInit`). While initializing, `u5.h.getSpaceName(0)` returns the normal space name so the component manager constructs cleanly.
  2. Hook `u5.f.generatedComponent(int displayId)`. On the first post-init request for `Display#0` when Classic DeX is enabled, invoke `u5.f.a(0)` (the component builder) while `getSpaceName(0)` now returns `"Dex"`, store the resulting `DexSpace` component into map field `g[0]`, and return it.

### 1.2 Bypassing the External-Display Taskbar Guard (`TaskbarControllerImpl` + `c6.t`)

- **Problem**: Even inside `DexSpace`, `TaskbarControllerImpl.createView()` checks `DisplayHelper.isDeviceDisplay(0)`. Because Display `#0` is the built-in display, it falls back to the standard tablet taskbar instead of inflating `DexTaskbarWindow`.
- **Solution**: Hook `TaskbarControllerImpl.createView()` with a scoped `ThreadLocal<Boolean>` (`inTaskbarCreateView`). Only while `createView()` is executing, `DisplayHelper.isDeviceDisplay(0)` (`c6.t`, also discovered dynamically from the `displayHelper` field) returns `false`. Outside `createView()`, `isDeviceDisplay(0)` remains untouched so internal display behaviors don't break.

### 1.3 Per-Component Density Scaling & Inset Sync (`ContextExtensionKt.getDensityDimension`)

- **Problem**: `DexTaskbarWindow` and `dexpanel` components compute pixel sizes via `ContextExtensionKt.getDensityDimension(context, resId)`, which divides by display density assuming a `160 dpi` external monitor. On a high-DPI tablet screen (`280 dpi` / `242 dpi`), raw 1.0x dimensions produce a tiny `56px` taskbar and a microscopic Calendar widget — while naively scaling everything by `1.50x` makes tray icons and the Apps Drawer way too large.
- **Solution**: Hook `ContextExtensionKt.getDensityDimension(Context, int)` on `Display#0`, resolve `resName` (cached in `ConcurrentHashMap<Int, String>`), and apply per-component multipliers relative to `taskbarScale` (default `1.50x` → `84px` bar):
  - `calendar_panel_width` → `2.35f` (`~771px`), `calendar_panel_height` → `2.55f` (`~548px`)
  - `overlay_apps_*` (Apps Drawer) → `1.28f` (`~1114×1024px`)
  - `status_icon_padding_vertical` → `2.58f * ratio` (`31px` top/bottom → `22px` Wi-Fi icon matching Battery & Notifications)
  - `status_mobile_icon_padding_vertical` → `1.95f * ratio`
  - `status_bar_battery_*`, `samsung_status_bar_battery_*`, `battery_*`, `drawable_icon_*` → `1.00f * ratio` (`22px` rectangular battery pill)
  - `status_panel_notification_*` → `1.05f * ratio` (`21px` notification icons)
  - Default (taskbar height, app icons, `status_panel_clock_and_date_*`, QS panel, Volume panel) → full `taskbarScale` (`1.50x`).
- **Protecting Action Buttons (`ue.f.executeBindings()`)**:
  - `layout_taskbar_status_panel` (`ue.f`, extending `ue.e`) shares `status_icon_padding_vertical` with the status icons. Hooking `ue.f.executeBindings()` restores standard vertical padding (`(12 * taskbarScale).roundToInt() = 18px`) strictly on its three `ImageButton` fields (`a = btn_accessibility`, `f = btn_screen_capture`, `g = btn_volume_panel`), keeping Sound and Screenshot full-size without touching `BatteryMeterView` or Wi-Fi!
- **Inset Sync**: Hook `TaskbarInsetController.getTaskbarInsetHeight(Integer)` to query `taskbarUtil.getTaskbarHeight(...)` and publish the exact scaled height (`84px` at `1.50x`) to WMShell so apps never clip into the taskbar.

### 1.4 Calendar `RemoteViews` Typography Scaling (`r9.c`)

- **Problem**: `Dex.CalendarPanelPot` (`r9.c`) displays the Samsung Calendar widget by inflating a `RemoteViews` (`com.sec.android.app.launcher.dex.widgets.receive.UPDATE`) inside `CalendarWidgetHolder` (`binding.a`). Enlarging the container (`calendar_panel_width/height`) didn't enlarge the `TextView` font sizes inside the `RemoteViews`.
- **Solution**: Hook `r9.c.createView()` and attach a `ViewGroup.OnHierarchyChangeListener` to `CalendarWidgetHolder` (`binding.a`). Whenever Samsung Calendar adds or updates its `RemoteViews` (including dynamic `AdapterView` children), recursively scale each `TextView` by `1.48x` in `COMPLEX_UNIT_PX` (adjusting fixed heights/`minHeight` as needed) and small arrow `ImageView`s by `1.35x`, tracking processed views in a `WeakHashMap<View, Boolean>` to prevent double scaling.

### 1.5 Exiting Classic DeX via "Disconnect display" (`qa.h`)

- **Discovery**: The DeX Quick Settings tile labeled **"Disconnect display"** (*"Desconectar visor"*) is `qa.h` (`Dex.SwitchOrDisconnectTile`, extending `oa.n`). Normally `qa.h.a()` sends `com.sec.android.app.launcher.action.DISCONNECT_WIRELESS_DISPLAY` (or sets `MIRROR_BUILT_IN_DISPLAY = 1`).
- **Solution**: Hook `qa.h.a()`. When Classic DeX is enabled, broadcast `Config.ACTION_SYNC_DEX_STATE` (`enabled = false`, `reload_launcher = true`, `play_animation = true`) directly to `com.android.systemui` and short-circuit the original wireless disconnect broadcast.

### 1.6 DeX Desktop 3-Option Context Menu & Touch Long-Press (`Rune`, `mc.b`, `HomeView`)

- **Problem**:
  1. `menu/home_context_menu` (`mc.b`) contains 4 items: `Edit` (`0x7f0a01b0`), `Wallpapers` (`0x7f0a01b6`), `Widgets` (`0x7f0a01b7`), and `Settings` (`0x7f0a01b3`). In `DexSpace`, `mc.b.a(Menu)` removes `Edit` and also removes `Widgets` because `Rune.SUPPORT_WIDGET_IN_DEX` is `false` on this firmware.
  2. `HomeView.g(...)` skips installing `TouchController`s (including `LongPressTouchController`) when `honeySpaceInfo.isDexSpace()` is `true`, leaving only `setOnContextClickListener(mc.g)` (mouse right-click) active — so long-pressing with a finger did nothing.
- **Solution**:
  1. Hook `com.honeyspace.common.Rune$Companion.getSUPPORT_WIDGET_IN_DEX()` to return `true` while Classic DeX is active.
  2. Hook `mc.b.a(Menu)` in `DexSpace` to remove only `Edit` (`0x7f0a01b0`), preserving **Wallpapers**, **Widgets**, and **Settings**.
  3. Hook `HomeView.dispatchTouchEvent(MotionEvent)` for single-finger touch events (ignoring `TOOL_TYPE_MOUSE`). After `ViewConfiguration.getLongPressTimeout()` without movement exceeding `touchSlop`, verify `QuickOptionController.isShowQuickOption() == false` and `homeView.f` (`isTapVacantCell`) is `true`, sync exact coordinates to `downTouchRawPos` and `contextPopupMenu.f`, vibrate (`LONG_PRESS`), and invoke `homeView.performContextClick()` — cleanly reusing Samsung's own `mc.g` and `mc.b.d()`!

---

## 2. SystemUI & WMShell (`SystemUiDesktopHook.kt`)

### 2.1 Eliminating Top StatusBar & Ghost `53px` Gap

- **StatusBar Window**: Hooks `StatusBarWindowControllerImpl` on `Display#0`:
  - Hides the status bar view (`View.GONE`).
  - Zeroes `lp.height` and `lp.providedInsets` (`InsetsFrameProvider.mInsetsSize` & `mMinimalInsetsSizeInDisplayCutoutSafe`) across both `mLp` and all 4 entries of `mLpChanged` / `paramsForRotation[0..3]` (saving original values in `WeakHashMap`s so exiting DeX restores stock heights & insets cleanly).
- **WMShell Insets & Maximize Bounds**:
  - Sets `CaptionGlobalState.FORCE_HIDE_STATUS_BAR_ON_DEFAULT_DISPLAY = true` while keeping `FORCE_HIDE_NAVIGATION_BAR_ON_DEFAULT_DISPLAY = false` (so bottom taskbar insets remain respected!).
  - Clamps `DesktopModeUtils.calculateMaximizeBounds` and hooks `DisplayLayout` so maximized and edge-snapped windows extend flush to `top = 0` and terminate right above `DexTaskbarWindow`.

### 2.2 Fullscreen Top-Swipe Window Controls (`AppHeaderController`)

- **Problem**: When a window went fullscreen on `Display#0`, `AppHeaderController.handleExternalImmersiveTouchListener()` gated installing `CaptionInputEventReceiver` on external displays only — making it impossible to reveal Minimize / Restore / Close buttons without force-closing the app.
- **Solution**: Hook `AppHeaderController.handleExternalImmersiveTouchListener()` to treat `Display#0` as eligible when Classic DeX is active, installing Samsung's native top-edge swipe/hover caption receiver.

### 2.3 Suppressing Duplicate SystemUI Volume Dialog

- **Problem**: Pressing hardware volume keys in Classic DeX opened **both** the DeX taskbar volume panel (`TouchWizHome`) and the tablet's SystemUI volume slider (`SamsungVolumeDialogImpl`).
- **Solution**: Hook `SamsungVolumeDialogImpl$callbacks$1.onShowRequested` (and `VolumePanelWindow.onChanged` as backup) to suppress the SystemUI volume dialog while Classic DeX is active, leaving only the DeX volume panel.

### 2.4 Automatic `952dp` Smallest-Width Density Switching

- On `1440×2304`, `952dp` corresponds to `round(1440 * 160 / 952) = 242 dpi`.
- Because `com.android.systemui` holds `WRITE_SECURE_SETTINGS`, `SystemUiDesktopHook` saves the current `Settings.Secure.display_density_forced` (or `"__DEFAULT__"`) into `Settings.Global[classic_dex_saved_density]` and calls `IWindowManager.setForcedDisplayDensityForUser(0, 242, 0)` on enter, and restores the exact prior density (or calls `clearForcedDisplayDensityForUser(0, 0)`) on exit.

### 2.5 90 FPS Fullscreen Materialize / Dematerialize Transition Overlay

- Rendered directly inside SystemUI (`TYPE_SECURE_SYSTEM_OVERLAY` / `TYPE_NAVIGATION_BAR_PANEL`) so it is **always fullscreen** (never trapped as a freeform window inside a Desk) and survives `TouchWizHome` restarts uninterrupted.
- Loads `assets/fonts/SamsungSharpSans-Bold.ttf` directly from the module APK context (`createPackageContext`) with font size locked in exact pixels (`64f * initialDensity`, `TypedValue.COMPLEX_UNIT_PX`) so DPI switches never cause text jumps.
- Uses GPU `RenderEffect.createBlurEffect(22px ↔ 0px)` + scale (`0.84 ↔ 1.0`) + alpha + slide choreography (`420ms → 1320ms`).
- **Critical anti-stutter choreography**: `applyDexDisplayDensity()` is deliberately scheduled at **`t = 1380ms` on a background thread** — strictly *after* the slide/materialize animation finishes, while the logo rests static on solid black — followed by `performSwitch()` at `1540ms`, `HOME` at `2200ms`, and fade-out at `2750ms → 3200ms`.

---

## 3. `system_server` (`SystemServerDexHook.kt`)

### Why a `system_server` Hook Was Necessary

Even after hiding the StatusBar and zeroing its `providedInsets` in SystemUI, `TaskFragment.resolveOverrideConfiguration()` and `ActivityRecord.resolveOverrideConfiguration()` inside `system_server` still called `WindowManagerService.getOverrideStableInsetsLocked(0, outInsets)` which returned `top = 53` and shifted maximized windows down by `+53px` — simultaneously causing a `53px` black bar at the top **and** `53px` of clipping into the DeX taskbar at the bottom!

### Lock-Free Bootloop-Safe Design

`getOverrideStableInsetsLocked` runs while holding **`WindowManagerGlobalLock`**. Performing Binder IPC (such as reading `Settings.Global`) under `WindowManagerGlobalLock` can deadlock `system_server`.

Therefore, `SystemServerDexHook.kt`:
1. Registers a `ContentObserver` on `WindowManagerService.systemReady()` on the main looper to maintain a single `@Volatile var hideStatusBarInServer: Boolean`.
2. Inside `getOverrideStableInsetsLocked(int displayId, Rect outInsets)`, performs **only** a lock-free volatile read (`if (!hideStatusBarInServer || displayId != 0) return`) and sets `outInsets.top = 0`.

---

## Porting to Other Devices or One UI Builds

The hooks in `SystemServerDexHook.kt`, `SettingsDexHook.kt`, and almost all of `SystemUiDesktopHook.kt` use **unobfuscated AOSP / Samsung API names** and should work across One UI 8/9 devices with minimal or no changes.

In `LauncherDexSpaceHook.kt`, `TouchWizHome_2017.apk` is R8-obfuscated, so the short class names below may differ on other firmware builds. Here is how to find their equivalents using `aapt2` and `dexdump`:

| One UI 9 (`SM-X520`) Class | Role | How to Locate on Another Build |
|---|---|---|
| `u5.f` | `HoneySpaceComponentManager` | Search dex for method `generatedComponent(I)` and field `Map<Integer, ...>` |
| `u5.h` | `SpaceSession` impl | Search for class implementing `com.honeyspace.common.interfaces.space.SpaceSession` |
| `c6.t` | `DisplayHelper` impl | Search for class implementing `com.honeyspace.common.interfaces.DisplayHelper` (also auto-discovered dynamically at runtime from `TaskbarControllerImpl.displayHelper`) |
| `ue.f` (`ue.e`) | DataBinding for `layout_taskbar_status_panel` | Search dex for `layout/layout_taskbar_status_panel_0` or `btn_volume_panel` / `btn_screen_capture` |
| `r9.c` | `Dex.CalendarPanelPot` | Search dex for string `"Dex.CalendarPanelPot"` or resource `calendar_main` |
| `qa.h` | `Dex.SwitchOrDisconnectTile` | Search dex for string `"Dex.SwitchOrDisconnectTile"` or `"com.sec.android.app.launcher.action.DISCONNECT_WIRELESS_DISPLAY"` |
| `mc.b` | `ContextPopupMenu` | Search dex for string `"ContextPopupMenu"` or resource `menu/home_context_menu` |

Pull requests adapting DeXisBack to additional One UI builds or adding dynamic DexKit / signature-based class discovery are very welcome!
