<p align="center">
  <img src="docs/icon.png" alt="DeXisBack Icon" width="128" />
</p>

<h1 align="center">DeXisBack — Classic DeX on Internal Display</h1>

<p align="center">
  <strong>Brings Samsung's authentic PC-style Classic DeX interface (<code>DexSpace</code> + <code>DexTaskbarWindow</code> + <code>dexpanel</code>) directly back to the tablet's built-in screen on One UI 9 / Android 17.</strong>
</p>

<p align="center">
  <a href="README.md"><strong>English</strong></a> · <a href="README.pt-BR.md">Português (Brasil)</a> · <a href="docs/ARCHITECTURE.md">Technical Architecture &amp; Porting Guide</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/version-0.1.0--experimental-orange?style=flat-square" alt="Version 0.1.0-experimental" />
  <img src="https://img.shields.io/badge/license-MIT-blue?style=flat-square" alt="MIT License" />
  <img src="https://img.shields.io/badge/target-Galaxy%20Tab%20S10%20FE%20(SM--X520)-387AFF?style=flat-square" alt="Galaxy Tab S10 FE" />
  <img src="https://img.shields.io/badge/One%20UI-9.0%20%2F%20Android%2017-1428A0?style=flat-square" alt="One UI 9.0 / Android 17" />
</p>

---

> [!WARNING]
> **Experimental Release (`0.1.0-experimental`)**
> This module was reverse-engineered and tested specifically on the **Samsung Galaxy Tab S10 FE Wi-Fi (`SM-X520`)** running **One UI 9.0 (Android 17)**.
> Several hooks inside `TouchWizHome` (`com.sec.android.app.launcher`) target R8-obfuscated classes specific to this One UI build. On other devices or One UI versions, some hooks may silently no-op or require remapping (see [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#porting-to-other-devices-or-one-ui-builds)). All hooks are defensively wrapped in `try/catch` to avoid bootloops, but **use at your own risk**.

---

## Why DeXisBack Exists

In newer One UI releases, Samsung replaced the traditional PC-style **"Classic DeX"** on the tablet's built-in screen with the newer Android Desktop / tablet-style workspace — keeping the true PC-style DeX UI (`DexSpace`, full bottom taskbar with system tray, Quick Settings & Calendar popups, desktop context menu, etc.) restricted exclusively to **external / wireless displays**.

However, **Classic DeX is still completely present inside One UI 9's system APKs** (`TouchWizHome_2017.apk` and `SystemUI.apk`). You can even see it running natively if you enable *"Simulate secondary displays"* in Developer Options.

**DeXisBack** is an open-source Xposed / LSPosed module that unlocks and adapts that exact built-in external DeX experience to run natively, smoothly, and at full desktop fidelity on the tablet's internal screen (`Display#0`).

---

## Features

- **Classic DeX on the Internal Display** — Runs Samsung's authentic PC-style DeX desktop (`DexSpace`, bottom taskbar, App Drawer, Finder, System Tray, Quick Settings, and Calendar) directly on the tablet's built-in screen.
- **Full PC Windowing Experience** — Freeform floating windows, edge-snap split screen, clean maximize/minimize/close window controls, hidden top status bar, and top-edge swipe/hover controls while in fullscreen apps.
- **Desktop Widgets & 3-Option Context Menu** — Unlocks widgets on the DeX desktop and provides the full context menu (**Wallpapers**, **Widgets**, **Settings**) via both **mouse right-click** and **touchscreen long-press**.
- **Seamless Entry & Exit** — Toggle Classic DeX from the companion app or the Quick Settings tile, and exit directly from DeX's **"Disconnect display"** (*"Desconectar visor"*) button without reopening the app.
- **Fullscreen Transition Animation** — Smooth `"Samsung"` ↔ `"Samsung DeX"` fullscreen transition featuring `SamsungSharpSans-Bold` with an optical materialize/dematerialize effect.
- **Native One UI 9 Companion App** — Follows One UI 9 design language (automatic Light/Dark mode, `26dp` focus blocks, expandable header, adaptive 3D icon + monochrome themed icon) with options for taskbar scale (`1.25x`, `1.5x`, `1.75x`), status bar hiding, and desktop windowing.

---

## Adjustments & Fixes for Internal Display

Because Samsung designed `DexSpace` exclusively for external `160 dpi` monitors, several system-level adjustments and fixes were required to make it look and behave natively on the tablet's high-DPI internal screen:

- **Window Bounds & Insets**: Zeroed top stable insets in `system_server` and SystemUI so maximized and snapped windows sit flush at `y = 0` (fixing the `+53px` ghost status bar gap) and stop cleanly above the taskbar without bottom clipping.
- **Automatic `952dp` Desktop Density**: Switches display smallest-width to `952dp` (`242 dpi` on `1440×2304`) while Classic DeX is active so desktop layouts fit properly, and restores your exact previous density (stock or custom) upon exiting.
- **Taskbar, Tray & Popup Scaling**: Corrected per-component density scaling across `DexTaskbarWindow`, tray icons (keeping Wi-Fi, Battery, and Notifications compact while preserving full-size Sound, Screenshot, and Clock/Date), Apps Drawer, and the Calendar popup (including scaling its `RemoteViews` typography).
- **Single Volume Panel**: Suppressed the duplicate SystemUI tablet volume overlay while in Classic DeX so only the DeX volume bar appears.
- **Stutter-Free Transition**: Moved the display density switch off the UI thread until after the logo slide finishes so SystemUI's configuration relayout never drops frames during the animation.
- **Touchscreen Support**: Added touch long-press detection on empty desktop cells (since external DeX only listens for mouse right-click) and enabled external-display fullscreen caption touch detection on `Display#0`.

---

## Screenshots

| One UI 9 Companion App | Quick Settings Tile |
| :---: | :---: |
| ![Companion App](docs/screenshots/01_companion_app.jpg) | ![Quick Settings Tile](docs/screenshots/02_quick_settings_tile.jpg) |

| Classic DeX Desktop | Desktop with Widgets & Shortcuts |
| :---: | :---: |
| ![Classic DeX Desktop](docs/screenshots/03_classic_dex_desktop.jpg) | ![Desktop Widgets](docs/screenshots/04_desktop_widgets.jpg) |

| Freeform PC Window | Edge-Snap Window Preview |
| :---: | :---: |
| ![Freeform Window](docs/screenshots/05_freeform_window.jpg) | ![Window Snapping](docs/screenshots/06_window_snapping.jpg) |

| 50/50 Split-Screen Windows | Maximized Window (Flush Top & Bottom) |
| :---: | :---: |
| ![Split Screen](docs/screenshots/07_split_screen_windows.jpg) | ![Maximized Window](docs/screenshots/08_maximized_window.jpg) |

---

## Requirements

To run **DeXisBack** on the Galaxy Tab S10 FE (`SM-X520`), you need the following root & Xposed stack:

1. **Temp Root via `dirtyfrag` by `diabl0w`**
2. **`diabl0w`'s custom Samsung KernelSU**
3. **Zygisk Next**
4. **LSPosed** (or a compatible LSPosed fork such as Vector)

> [!NOTE]
> DeXisBack does **not** invoke a `su` binary at runtime — all privileged operations (persisting `Settings.Global` flags, switching display density via `IWindowManager`, toggling WMShell Desktop mode, and reloading `TouchWizHome`) run cleanly through its SystemUI Xposed hook.

---

## Installation & Usage

1. Download the `DeXisBack-v0.1.0-experimental.apk` from the [Releases](https://github.com/teteonauta/DeXisBack/releases) page (or build from source below) and install it on your tablet.
2. Open **LSPosed** (or Vector) and enable the **DeX Clássico** module.
3. Make sure all four recommended scopes are checked:
   - `System Framework` (`android`)
   - `System UI` (`com.android.systemui`)
   - `One UI Home` (`com.sec.android.app.launcher`)
   - `Settings` (`com.android.settings`)
4. **Reboot the tablet once** so all hooks load cleanly.
5. Enter Classic DeX either by:
   - Opening the **DeX Clássico** app and toggling the top Master Switch Bar, **or**
   - Adding the **DeX Clássico** tile to your Quick Settings panel for 1-tap switching.
6. To exit Classic DeX at any time, tap **"Disconnect display"** (*"Desconectar visor"*) directly in the DeX Quick Settings panel — or toggle the tile/app off.

---

## How It Works (Summary)

DeXisBack coordinates four lightweight hook modules across Android's system architecture:

| Target Process | Hook File | Responsibility |
|---|---|---|
| `com.sec.android.app.launcher` | [`LauncherDexSpaceHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/LauncherDexSpaceHook.kt) | Breaks the Dagger init cycle in `HoneySpaceComponentManager` (`u5.f`), forces `SpaceSession.getSpaceName(0) -> "Dex"`, bypasses `DisplayHelper.isDeviceDisplay(0)` inside `TaskbarControllerImpl.createView()`, scales taskbar/tray/apps/calendar, hooks `qa.h` (*Disconnect display*), unlocks `SUPPORT_WIDGET_IN_DEX`, preserves the 3-option `mc.b` context menu, and adds touch long-press to `HomeView`. |
| `com.android.systemui` | [`SystemUiDesktopHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/SystemUiDesktopHook.kt) | Hides the top StatusBar & zeroes its `providedInsets` (`paramsForRotation[0..3]`), updates `CaptionGlobalState` & WMShell `DisplayLayout`/`DesktopModeUtils`, installs external-display `CaptionInputEventReceiver` for fullscreen top-swipe caption reveal, suppresses duplicate SystemUI volume dialog, manages `952dp` density switching via `IWindowManager`, and renders the 90 FPS fullscreen materialize/dematerialize transition overlay. |
| `android` (`system_server`) | [`SystemServerDexHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/SystemServerDexHook.kt) | Keeps desktop windowing floating feature enabled and uses a strictly lock-free `@Volatile` flag (updated via `ContentObserver`, zero Binder IPC under lock) to zero `outInsets.top` in `WindowManagerService.getOverrideStableInsetsLocked(0, rect)` so `TaskFragment.resolveOverrideConfiguration()` never offsets maximized windows down by `+53px`. |
| `com.android.settings` | [`SettingsDexHook.kt`](app/src/main/java/com/teteonauta/tabs10fe/classicdex/hooks/SettingsDexHook.kt) | Unlocks internal desktop mode flags in `DesktopStateImpl` and `ExternalDisplayUtils.isInternalDexSupportedInDevice()`. |

For a complete, method-by-method reverse-engineering breakdown, Mermaid architecture diagram, and instructions on porting to other One UI builds, read **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

---

## Building from Source

### Prerequisites
- **JDK 17 or 21**
- **Android SDK** with `compileSdk = 35` (`platforms/android-35` and `build-tools/35.0.0`)

### Build Steps

```bash
git clone https://github.com/teteonauta/DeXisBack.git
cd DeXisBack
./gradlew assembleDebug
```

The compiled APK will be generated at:
`app/build/outputs/apk/debug/app-debug.apk`

---

## Credits & Acknowledgments

This project would not be possible without the amazing Android root, kernel, and Xposed communities:

- **[`diabl0w`](https://github.com/diabl0w)** — For **`dirtyfrag`** temp root and the custom **Samsung KernelSU** build that made rooting and running Xposed on the Galaxy Tab S10 FE possible.
- **Zygisk Next** team (Dr-TSNG / 5ec1cff) — For the standalone Zygisk implementation used alongside KernelSU.
- **LSPosed** & **Vector** developers — For the modern ART Xposed framework powering all system hooks.
- **rovo89** — For the original [Xposed Framework API](https://github.com/rovo89/XposedBridge) (`de.robv.android.xposed:api:82`, Apache License 2.0).
- **Samsung Electronics** — Samsung, One UI, Samsung DeX, and Samsung Sharp Sans are trademarks/properties of Samsung Electronics Co., Ltd. This project is an independent, non-commercial, community-built open-source module and is not affiliated with or endorsed by Samsung.

---

## License

This project is open source and licensed under the **[MIT License](LICENSE)**.
You are free to use, study, modify, port to other Samsung devices, and redistribute this work — just keep the license notice and give credit!
