package com.teteonauta.tabs10fe.classicdex.hooks

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.AdapterView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import com.teteonauta.tabs10fe.classicdex.Config
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Hooks One UI 9 TouchWizHome (com.sec.android.app.launcher):
 * 1. Breaks the Dagger cycle in HoneySpaceComponentManager (u5.f) so Display#0 boots cleanly as "Dex".
 * 2. Forces SpaceSession.getSpaceName(0) -> "Dex" (DexSpace + dexpanel).
 * 3. Bypasses the DisplayHelper.isDeviceDisplay(0) guard inside TaskbarControllerImpl.createView().
 * 4. Fixes DexTaskbarWindow density scaling on 280dpi internal display (ContextExtensionKt.getDensityDimension)
 *    so bar height, icons, clock, and system tray scale proportionally AND match TaskbarInsetController insets.
 */
object LauncherDexSpaceHook {

    private val inComponentManagerInit = ThreadLocal<Boolean>()
    private val inUpgradeToDex = ThreadLocal<Boolean>()
    private val inTaskbarCreateView = ThreadLocal<Boolean>()

    private val upgradedDisplay0ToDex = AtomicBoolean(false)
    private val hookedDisplayHelperClasses = Collections.synchronizedSet(HashSet<Class<*>>())
    private val hookedSpaceSessionClasses = Collections.synchronizedSet(HashSet<Class<*>>())
    private val observerRegistered = AtomicBoolean(false)
    private val activeLauncherActivities = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    )
    private val resNameCache = ConcurrentHashMap<Int, String>()
    private val scaledCalendarViews = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val homeLongPressStates = Collections.synchronizedMap(WeakHashMap<View, DesktopLongPressState>())

    private class DesktopLongPressState {
        var downX: Float = 0f
        var downY: Float = 0f
        var downEvent: MotionEvent? = null
        var pendingRunnable: Runnable? = null

        fun cancel(host: View) {
            pendingRunnable?.let { host.removeCallbacks(it) }
            pendingRunnable = null
            downEvent?.recycle()
            downEvent = null
        }
    }

    fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        hookComponentManagerCycleBreaker(cl)
        hookSpaceSessionKnownAndDynamic(cl)
        hookTaskbarControllerImpl(cl)
        hookDexTaskbarScalingAndInsets(cl)
        hookStatusPanelButtons(cl)
        hookCalendarPanelTypography(cl)
        hookDisconnectDisplayTile(cl)
        hookDexDesktopContextMenu(cl)
        hookLauncherActivity(cl)
    }

    private fun hookComponentManagerCycleBreaker(cl: ClassLoader) {
        try {
            val compMgrClass = XposedHelpers.findClassIfExists("u5.f", cl)
            if (compMgrClass == null) {
                Config.log("HoneySpaceComponentManager (u5.f) not found")
                return
            }

            XposedBridge.hookAllConstructors(compMgrClass, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    inComponentManagerInit.set(true)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    inComponentManagerInit.set(false)
                    Config.log("HoneySpaceComponentManager (u5.f) init finished cleanly")
                }
            })

            XposedHelpers.findAndHookMethod(
                compMgrClass,
                "generatedComponent",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val displayId = param.args[0] as? Int ?: return
                        if (displayId != 0) return
                        if (inComponentManagerInit.get() == true) return
                        if (inUpgradeToDex.get() == true) return
                        if (!Config.isEnabled()) return

                        if (upgradedDisplay0ToDex.compareAndSet(false, true)) {
                            inUpgradeToDex.set(true)
                            try {
                                Config.log("Upgrading Display#0 HoneySpaceComponent to 'Dex'...")
                                val dexComponent = XposedHelpers.callMethod(param.thisObject, "a", 0)
                                @Suppress("UNCHECKED_CAST")
                                val map = XposedHelpers.getObjectField(param.thisObject, "g") as? MutableMap<Int, Any?>
                                if (map != null && dexComponent != null) {
                                    map[0] = dexComponent
                                    Config.log("Display#0 HoneySpaceComponent upgraded to 'Dex' successfully!")
                                    param.result = dexComponent
                                } else {
                                    upgradedDisplay0ToDex.set(false)
                                }
                            } catch (t: Throwable) {
                                upgradedDisplay0ToDex.set(false)
                                Config.logError("Error upgrading Display#0 component to Dex", t)
                            } finally {
                                inUpgradeToDex.set(false)
                            }
                        }
                    }
                }
            )
            Config.log("Hooked HoneySpaceComponentManager (u5.f) cycle-breaker")
        } catch (t: Throwable) {
            Config.logError("Failed to hook HoneySpaceComponentManager (u5.f)", t)
        }
    }

    private fun hookSpaceSessionKnownAndDynamic(cl: ClassLoader) {
        val spaceSessionIface = XposedHelpers.findClassIfExists(
            "com.honeyspace.common.interfaces.space.SpaceSession",
            cl
        )

        try {
            val candidate = XposedHelpers.findClassIfExists("u5.h", cl)
            if (candidate != null && (spaceSessionIface == null || spaceSessionIface.isAssignableFrom(candidate))) {
                installSpaceSessionHooks(candidate)
            }
        } catch (t: Throwable) {
            Config.logError("Error inspecting known SpaceSession class u5.h", t)
        }

        try {
            val utilityCandidate = XposedHelpers.findClassIfExists("h4.o5", cl)
            if (utilityCandidate != null) {
                XposedBridge.hookAllConstructors(utilityCandidate, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val args = param.args ?: return
                            for (arg in args) {
                                if (arg != null && spaceSessionIface != null && spaceSessionIface.isInstance(arg)) {
                                    installSpaceSessionHooks(arg.javaClass)
                                }
                            }
                        } catch (t: Throwable) {
                            Config.logError("Dynamic SpaceSession discovery failed", t)
                        }
                    }
                })
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook HoneySpaceUtility ctor", t)
        }
    }

    private fun installSpaceSessionHooks(cls: Class<*>) {
        if (!hookedSpaceSessionClasses.add(cls)) return
        try {
            XposedHelpers.findAndHookMethod(
                cls,
                "getSpaceName",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val displayId = param.args[0] as? Int ?: return
                        if (displayId == 0 && inComponentManagerInit.get() != true && Config.isEnabled()) {
                            param.result = "Dex"
                        }
                    }
                }
            )
            Config.log("Hooked ${cls.name}.getSpaceName(int) -> returns 'Dex' on Display#0 when active")
        } catch (t: Throwable) {
            Config.logError("Failed to hook ${cls.name}.getSpaceName(int)", t)
        }
    }

    private fun hookTaskbarControllerImpl(cl: ClassLoader) {
        try {
            val taskbarCtrlClass = XposedHelpers.findClassIfExists(
                "com.honeyspace.ui.common.taskbar.TaskbarControllerImpl",
                cl
            ) ?: return

            XposedHelpers.findAndHookMethod(
                taskbarCtrlClass,
                "createView",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val displayHelper = XposedHelpers.getObjectField(param.thisObject, "displayHelper")
                            if (displayHelper != null) {
                                installDisplayHelperHook(displayHelper.javaClass)
                            }
                        } catch (t: Throwable) {
                            Config.logError("Could not read displayHelper in TaskbarControllerImpl", t)
                        }
                        if (Config.isEnabled()) {
                            inTaskbarCreateView.set(true)
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        inTaskbarCreateView.set(false)
                    }
                }
            )
            Config.log("Hooked TaskbarControllerImpl.createView() with ThreadLocal DisplayHelper bypass")
        } catch (t: Throwable) {
            Config.logError("Failed to hook TaskbarControllerImpl.createView()", t)
        }

        try {
            val displayHelperIface = XposedHelpers.findClassIfExists(
                "com.honeyspace.common.interfaces.DisplayHelper",
                cl
            )
            val candidate = XposedHelpers.findClassIfExists("c6.t", cl)
            if (candidate != null && (displayHelperIface == null || displayHelperIface.isAssignableFrom(candidate))) {
                installDisplayHelperHook(candidate)
            }
        } catch (t: Throwable) {
            Config.logError("Error probing c6.t DisplayHelper", t)
        }
    }

    private fun installDisplayHelperHook(cls: Class<*>) {
        if (!hookedDisplayHelperClasses.add(cls)) return
        try {
            XposedHelpers.findAndHookMethod(
                cls,
                "isDeviceDisplay",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val displayId = param.args[0] as? Int ?: return
                        if (displayId == 0 && inTaskbarCreateView.get() == true && Config.isEnabled()) {
                            param.result = false
                        }
                    }
                }
            )
            Config.log("Hooked ${cls.name}.isDeviceDisplay(int)")
        } catch (t: Throwable) {
            Config.logError("Failed to hook ${cls.name}.isDeviceDisplay(int)", t)
        }
    }

    /**
     * Per-component DeX scaling on 280dpi internal display:
     * - DexTaskbarWindow height & app icons: uses user's taskbarScale (default 1.50x = 84px).
     * - Tray battery chip/drawable: compact 1.00x (scaled proportionally with taskbarScale/1.5).
     * - Tray notifications & clock: compact 1.05x.
     * - Tray Wi-Fi/Mobile/BT vertical padding: increased to shrink inner icons from ~48px down to ~28px.
     * - Apps menu (overlay_apps_*): compact 1.00x (~870x800px instead of giant 1305x1200px).
     * - Calendar popup (calendar_panel_width/height): enlarged 2.35x x 2.55x (~771x548px) so the
     *   280dpi Samsung Calendar widget displays the full month comfortably.
     */
    private fun hookDexTaskbarScalingAndInsets(cl: ClassLoader) {
        try {
            val ctxExtClass = XposedHelpers.findClassIfExists(
                "com.honeyspace.common.context.ContextExtensionKt",
                cl
            )
            if (ctxExtClass != null) {
                XposedHelpers.findAndHookMethod(
                    ctxExtClass,
                    "getDensityDimension",
                    Context::class.java,
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val ctx = param.args[0] as? Context ?: return
                            val displayId = try {
                                ctx.display?.displayId ?: 0
                            } catch (_: Throwable) {
                                0
                            }
                            if (displayId != 0 || !Config.isEnabled(ctx)) return
                            val baseVal = param.result as? Int ?: return
                            if (baseVal <= 0) return

                            val resId = param.args[1] as? Int ?: 0
                            val resName = resolveResourceName(ctx, resId)
                            val taskbarScale = Config.getTaskbarScaleMultiplier(ctx)
                            val scale = computeComponentScale(resName, taskbarScale)
                            param.result = (baseVal * scale).roundToInt().coerceAtLeast(1)
                        }
                    }
                )
                Config.log("Hooked ContextExtensionKt.getDensityDimension(Context, int) with per-component DeX scaling")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook ContextExtensionKt.getDensityDimension", t)
        }

        // Ensure TaskbarInsetController always publishes the exact scaled height of DexTaskbarWindow on Display#0
        try {
            val insetCtrlClass = XposedHelpers.findClassIfExists(
                "com.honeyspace.ui.common.taskbar.TaskbarInsetController",
                cl
            )
            if (insetCtrlClass != null) {
                XposedHelpers.findAndHookMethod(
                    insetCtrlClass,
                    "getTaskbarInsetHeight",
                    Integer::class.java,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!Config.isEnabled()) return
                            try {
                                val spaceInfo = XposedHelpers.getObjectField(param.thisObject, "spaceInfo") ?: return
                                val displayId = XposedHelpers.callMethod(spaceInfo, "getDisplayId") as? Int ?: return
                                val isDex = XposedHelpers.callMethod(spaceInfo, "isDexSpace") as? Boolean ?: false
                                if (displayId != 0 || !isDex) return

                                val ctx = XposedHelpers.getObjectField(param.thisObject, "context") as? Context ?: return
                                val taskbarUtil = XposedHelpers.getObjectField(param.thisObject, "taskbarUtil") ?: return
                                val realHeight = XposedHelpers.callMethod(
                                    taskbarUtil,
                                    "getTaskbarHeight",
                                    ctx,
                                    param.args[0]
                                ) as? Int ?: return

                                val current = param.result as? Int ?: 0
                                if (realHeight > 0 && current != realHeight) {
                                    param.result = realHeight
                                }
                            } catch (t: Throwable) {
                                Config.logError("TaskbarInsetController.getTaskbarInsetHeight sync error", t)
                            }
                        }
                    }
                )
                Config.log("Hooked TaskbarInsetController.getTaskbarInsetHeight(Integer)")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook TaskbarInsetController", t)
        }
    }

    private fun resolveResourceName(ctx: Context, resId: Int): String {
        if (resId == 0) return ""
        resNameCache[resId]?.let { return it }
        val name = try {
            ctx.resources.getResourceEntryName(resId)
        } catch (_: Throwable) {
            ""
        }
        resNameCache[resId] = name
        return name
    }

    private fun computeComponentScale(resName: String, taskbarScale: Float): Float {
        if (resName.isEmpty()) return taskbarScale
        val ratio = taskbarScale / 1.50f

        // 1. Calendar popup: keep enlarged so the Samsung Calendar widget shows the full month clearly
        if (resName == "calendar_panel_width") return 2.35f
        if (resName == "calendar_panel_height") return 2.55f

        // 2. Apps menu (OverlayApps): slightly smaller than full 1.50x (~1114x1024px)
        if (resName.startsWith("overlay_apps_")) return 1.28f

        // 3. Tray Wi-Fi / Mobile / BT icons: use Samsung's native vertical padding binding so icons are
        //    centered, crisp, and match Battery (22px) & Notifications (21px) height (~22px).
        if (resName == "status_icon_padding_vertical") return 2.58f * ratio
        if (resName == "status_mobile_icon_padding_vertical") return 1.95f * ratio

        // 4. Tray battery chip & battery drawable: compact ~1.00x (clean rectangular pill, exact v4 look)
        if (resName.startsWith("status_bar_battery_") ||
            resName.startsWith("samsung_status_bar_battery_") ||
            resName.startsWith("battery_") ||
            resName.startsWith("drawable_icon_")
        ) {
            return 1.00f * ratio
        }

        // 5. Tray notification icons & badge dot: compact ~1.05x
        //    (Clock/Date status_panel_clock_and_date_* intentionally stays at full taskbarScale!)
        if (resName.startsWith("status_panel_notification_")) {
            return 1.05f * ratio
        }

        // Default: taskbar height, Date & Clock (status_panel_clock_and_date_*), QS, Volume, previews, etc.
        return taskbarScale
    }

    /**
     * Restores full normal vertical padding (12dp * taskbarScale = 18px) ONLY on the 3 action buttons
     * in layout_taskbar_status_panel (ue.f / ue.e):
     *   a = btn_accessibility, f = btn_screen_capture (Screenshot), g = btn_volume_panel (Sound)
     * so they stay full-size while Wi-Fi / Mobile / Battery keep their clean v4 compact proportions.
     */
    private fun hookStatusPanelButtons(cl: ClassLoader) {
        try {
            val bindingClass = XposedHelpers.findClassIfExists("ue.f", cl) ?: return
            XposedHelpers.findAndHookMethod(
                bindingClass,
                "executeBindings",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val b = param.thisObject ?: return
                            val volBtn = XposedHelpers.getObjectField(b, "g") as? ImageButton
                            val ctx = volBtn?.context ?: return
                            if (!Config.isEnabled(ctx)) return

                            val normalPad = (12f * Config.getTaskbarScaleMultiplier(ctx))
                                .roundToInt()
                                .coerceAtLeast(8)

                            val fields = arrayOf("a", "f", "g")
                            for (fieldName in fields) {
                                val btn = XposedHelpers.getObjectField(b, fieldName) as? ImageButton ?: continue
                                if (btn.paddingTop != normalPad || btn.paddingBottom != normalPad) {
                                    btn.setPadding(btn.paddingLeft, normalPad, btn.paddingRight, normalPad)
                                }
                            }
                        } catch (t: Throwable) {
                            Config.logError("StatusPanel buttons (ue.f) padding restore error", t)
                        }
                    }
                }
            )
            Config.log("Hooked ue.f.executeBindings() to keep Sound & Screenshot buttons full size")
        } catch (t: Throwable) {
            Config.logError("Failed to hook ue.f (layout_taskbar_status_panel)", t)
        }
    }

    /**
     * Scales the Samsung Calendar RemoteViews typography & arrow icons inside CalendarWidgetHolder
     * (r9.c / Dex.CalendarPanelPot) to match the enlarged 2.35x x 2.55x calendar popup panel.
     */
    private fun hookCalendarPanelTypography(cl: ClassLoader) {
        try {
            val calendarPotClass = XposedHelpers.findClassIfExists("r9.c", cl) ?: return
            XposedHelpers.findAndHookMethod(
                calendarPotClass,
                "createView",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val root = param.result as? View ?: return
                            val ctx = root.context ?: return
                            if (!Config.isEnabled(ctx)) return

                            var holder: ViewGroup? = null
                            try {
                                val binding = XposedHelpers.getObjectField(param.thisObject, "g")
                                if (binding != null) {
                                    holder = XposedHelpers.getObjectField(binding, "a") as? ViewGroup
                                }
                            } catch (_: Throwable) {
                            }
                            if (holder == null) {
                                holder = findCalendarHolderView(root)
                            }
                            val targetHolder = holder ?: return

                            val scaleFactor = 1.48f
                            for (i in 0 until targetHolder.childCount) {
                                scaleCalendarViewTree(targetHolder.getChildAt(i), scaleFactor)
                            }
                            targetHolder.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                                override fun onChildViewAdded(parent: View?, child: View?) {
                                    if (child != null) {
                                        scaleCalendarViewTree(child, scaleFactor)
                                    }
                                }

                                override fun onChildViewRemoved(parent: View?, child: View?) {}
                            })
                        } catch (t: Throwable) {
                            Config.logError("Calendar panel typography hook error", t)
                        }
                    }
                }
            )
            Config.log("Hooked r9.c.createView() to scale Calendar RemoteViews typography")
        } catch (t: Throwable) {
            Config.logError("Failed to hook r9.c (Dex.CalendarPanelPot)", t)
        }
    }

    private fun findCalendarHolderView(view: View): ViewGroup? {
        if (view.javaClass.simpleName == "CalendarWidgetHolder" && view is ViewGroup) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findCalendarHolderView(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun scaleCalendarViewTree(view: View, textScale: Float) {
        try {
            if (view is TextView) {
                if (scaledCalendarViews.put(view, true) == null) {
                    val origPx = view.textSize
                    if (origPx > 0f) {
                        val newPx = origPx * textScale
                        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, newPx)
                        if (view.minHeight > 0) {
                            view.minHeight = (view.minHeight * 1.35f).roundToInt()
                        }
                        val lp = view.layoutParams
                        if (lp != null && lp.height > 0) {
                            val minNeeded = (newPx * 1.40f).roundToInt()
                            lp.height = max((lp.height * 1.30f).roundToInt(), minNeeded)
                            view.layoutParams = lp
                        }
                    }
                }
            } else if (view is ImageView) {
                if (scaledCalendarViews.put(view, true) == null) {
                    val lp = view.layoutParams
                    if (lp != null && lp.width in 1..96 && lp.height in 1..96) {
                        lp.width = (lp.width * 1.35f).roundToInt()
                        lp.height = (lp.height * 1.35f).roundToInt()
                        view.layoutParams = lp
                    }
                }
            }

            if (view is ViewGroup) {
                if (view is AdapterView<*> && scaledCalendarViews.put(view, true) == null) {
                    view.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                        override fun onChildViewAdded(parent: View?, child: View?) {
                            if (child != null) {
                                scaleCalendarViewTree(child, textScale)
                            }
                        }

                        override fun onChildViewRemoved(parent: View?, child: View?) {}
                    })
                }
                for (i in 0 until view.childCount) {
                    scaleCalendarViewTree(view.getChildAt(i), textScale)
                }
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Hooks the DeX Quick Settings "Disconnect display" / "Desconectar visor" tile (qa.h /
     * Dex.SwitchOrDisconnectTile) so tapping it cleanly exits Classic DeX with our fullscreen
     * animation and restores the previous tablet DPI.
     */
    private fun hookDisconnectDisplayTile(cl: ClassLoader) {
        try {
            val tileClass = XposedHelpers.findClassIfExists("qa.h", cl) ?: return
            XposedHelpers.findAndHookMethod(
                tileClass,
                "a",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val ctx = XposedHelpers.getObjectField(param.thisObject, "b") as? Context ?: return
                            if (!Config.isEnabled(ctx)) return

                            Config.log("Disconnect display tile tapped -> exiting Classic DeX with animation")
                            try {
                                XposedHelpers.callMethod(param.thisObject, "p", "icon tap")
                            } catch (_: Throwable) {
                            }

                            val intent = Intent(Config.ACTION_SYNC_DEX_STATE).apply {
                                setPackage(Config.SYSTEMUI_PACKAGE)
                                putExtra(Config.EXTRA_ENABLED, false)
                                putExtra(SystemUiDesktopHook.EXTRA_HIDE_STATUS_BAR, Config.isHideStatusBarEnabled(ctx))
                                putExtra(SystemUiDesktopHook.EXTRA_DESKTOP_FIRST, Config.isDesktopFirstEnabled(ctx))
                                putExtra(SystemUiDesktopHook.EXTRA_RELOAD_LAUNCHER, true)
                                putExtra(SystemUiDesktopHook.EXTRA_PLAY_ANIMATION, true)
                            }
                            ctx.sendBroadcast(intent)
                            param.result = null
                        } catch (t: Throwable) {
                            Config.logError("Disconnect display tile (qa.h) hook error", t)
                        }
                    }
                }
            )
            Config.log("Hooked qa.h.a() (Desconectar visor) to exit Classic DeX cleanly")
        } catch (t: Throwable) {
            Config.logError("Failed to hook qa.h (Dex.SwitchOrDisconnectTile)", t)
        }
    }

    /**
     * Enables the full 3-option Classic DeX desktop context menu (Wallpapers, Widgets, Settings)
     * on BOTH mouse right-click AND touchscreen long-press on empty desktop space:
     * 1. Enables Rune.Companion.getSUPPORT_WIDGET_IN_DEX() = true while Classic DeX is active.
     * 2. Hooks mc.b.a(Menu) so only "Edit" (0x7f0a01b0) is removed in DexSpace, preserving
     *    Wallpapers, Widgets, and Settings.
     * 3. Hooks HomeView.dispatchTouchEvent(MotionEvent) to detect touch long-press on vacant
     *    desktop cells and trigger HomeView.performContextClick() (Samsung's native mc.g / mc.b.d).
     */
    private fun hookDexDesktopContextMenu(cl: ClassLoader) {
        // 1. Unlock native Widgets support in DeX mode
        try {
            val runeCompanion = XposedHelpers.findClassIfExists("com.honeyspace.common.Rune\$Companion", cl)
            if (runeCompanion != null) {
                XposedHelpers.findAndHookMethod(
                    runeCompanion,
                    "getSUPPORT_WIDGET_IN_DEX",
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (Config.isEnabled()) {
                                param.result = true
                            }
                        }
                    }
                )
                Config.log("Hooked Rune.Companion.getSUPPORT_WIDGET_IN_DEX() -> true in Classic DeX")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook Rune.Companion.getSUPPORT_WIDGET_IN_DEX", t)
        }

        // 2. Keep all 3 desktop context menu options (Wallpapers, Widgets, Settings) in DexSpace
        try {
            val contextMenuClass = XposedHelpers.findClassIfExists("mc.b", cl)
            if (contextMenuClass != null) {
                XposedHelpers.findAndHookMethod(
                    contextMenuClass,
                    "a",
                    Menu::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val menu = param.args[0] as? Menu ?: return
                                val ctx = XposedHelpers.getObjectField(param.thisObject, "a") as? Context ?: return
                                if (!Config.isEnabled(ctx)) return

                                val spaceInfo = XposedHelpers.getObjectField(param.thisObject, "honeySpaceInfo")
                                val isDex = spaceInfo != null &&
                                    (XposedHelpers.callMethod(spaceInfo, "isDexSpace") as? Boolean == true)
                                if (!isDex) return

                                // Remove only Edit (0x7f0a01b0), leaving Wallpapers, Widgets, and Settings
                                menu.removeItem(0x7f0a01b0)
                                param.result = null
                            } catch (t: Throwable) {
                                Config.logError("ContextPopupMenu (mc.b.a) hook error", t)
                            }
                        }
                    }
                )
                Config.log("Hooked mc.b.a(Menu) to preserve Wallpapers, Widgets, and Settings in DeX")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook mc.b.a(Menu)", t)
        }

        // 3. Enable touchscreen long-press on empty DeX desktop space to open the same context menu
        try {
            val homeViewClass = XposedHelpers.findClassIfExists(
                "com.honeyspace.ui.honeypots.homescreen.presentation.HomeView",
                cl
            ) ?: return

            XposedHelpers.findAndHookMethod(
                homeViewClass,
                "dispatchTouchEvent",
                MotionEvent::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val homeView = param.thisObject as? View ?: return
                            val event = param.args[0] as? MotionEvent ?: return
                            val ctx = homeView.context ?: return
                            if (!Config.isEnabled(ctx)) return

                            val spaceInfo = XposedHelpers.callMethod(homeView, "getHoneySpaceInfo") ?: return
                            val isDex = XposedHelpers.callMethod(spaceInfo, "isDexSpace") as? Boolean ?: false
                            if (!isDex) return

                            // Mouse right-click is already handled natively by mc.g.onContextClick
                            if (event.pointerCount > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
                                homeLongPressStates[homeView]?.cancel(homeView)
                                return
                            }

                            val state = homeLongPressStates.getOrPut(homeView) { DesktopLongPressState() }
                            val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    state.cancel(homeView)
                                    if (event.pointerCount != 1) return

                                    state.downX = event.rawX
                                    state.downY = event.rawY
                                    val savedEvent = MotionEvent.obtain(event)
                                    state.downEvent = savedEvent

                                    val runnable = Runnable {
                                        try {
                                            if (!homeView.isAttachedToWindow || !Config.isEnabled(ctx)) return@Runnable

                                            // Do not open desktop menu if an icon QuickOption popup is active
                                            try {
                                                val qoc = XposedHelpers.callMethod(homeView, "getQuickOptionController")
                                                val showing = qoc != null &&
                                                    (XposedHelpers.callMethod(qoc, "isShowQuickOption") as? Boolean == true)
                                                if (showing) return@Runnable
                                            } catch (_: Throwable) {
                                            }

                                            // Verify finger is on an empty desktop cell before vibrating/opening
                                            val isVacant = try {
                                                val tapVacantFn = XposedHelpers.getObjectField(homeView, "f")
                                                if (tapVacantFn != null) {
                                                    XposedHelpers.callMethod(
                                                        tapVacantFn,
                                                        "invoke",
                                                        PointF(state.downX, state.downY)
                                                    ) as? Boolean ?: true
                                                } else {
                                                    true
                                                }
                                            } catch (_: Throwable) {
                                                true
                                            }
                                            if (!isVacant) return@Runnable

                                            // Sync exact finger coordinates into HomeView & ContextPopupMenu (mc.b)
                                            try {
                                                val downPos = XposedHelpers.callMethod(homeView, "getDownTouchRawPos") as? PointF
                                                downPos?.set(state.downX, state.downY)
                                            } catch (_: Throwable) {
                                            }
                                            try {
                                                val popupMenu = XposedHelpers.callMethod(homeView, "getContextPopupMenu")
                                                if (popupMenu != null && state.downEvent != null) {
                                                    XposedHelpers.setObjectField(popupMenu, "f", MotionEvent.obtain(state.downEvent))
                                                }
                                            } catch (_: Throwable) {
                                            }

                                            homeView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            homeView.performContextClick()
                                        } catch (t: Throwable) {
                                            Config.logError("DeX desktop touch long-press runnable error", t)
                                        }
                                    }
                                    state.pendingRunnable = runnable
                                    homeView.postDelayed(runnable, ViewConfiguration.getLongPressTimeout().toLong())
                                }

                                MotionEvent.ACTION_MOVE -> {
                                    if (state.pendingRunnable != null) {
                                        val dist = hypot(
                                            (event.rawX - state.downX).toDouble(),
                                            (event.rawY - state.downY).toDouble()
                                        )
                                        if (dist > touchSlop) {
                                            state.cancel(homeView)
                                        }
                                    }
                                }

                                MotionEvent.ACTION_UP,
                                MotionEvent.ACTION_CANCEL,
                                MotionEvent.ACTION_POINTER_DOWN -> {
                                    state.cancel(homeView)
                                }
                            }
                        } catch (t: Throwable) {
                            Config.logError("HomeView.dispatchTouchEvent long-press hook error", t)
                        }
                    }
                }
            )
            Config.log("Hooked HomeView.dispatchTouchEvent() for DeX desktop touch long-press menu")
        } catch (t: Throwable) {
            Config.logError("Failed to hook HomeView.dispatchTouchEvent", t)
        }
    }

    private fun hookLauncherActivity(cl: ClassLoader) {
        val launcherClass = XposedHelpers.findClassIfExists(
            "com.sec.android.app.launcher.Launcher",
            cl
        ) ?: return

        try {
            XposedHelpers.findAndHookMethod(
                launcherClass,
                "onCreate",
                android.os.Bundle::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        activeLauncherActivities.add(activity)
                        ensureSettingsObserver(activity.applicationContext)
                        applyLauncherInsets(activity)
                    }
                }
            )

            XposedHelpers.findAndHookMethod(
                launcherClass,
                "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        applyLauncherInsets(activity)
                    }
                }
            )

            XposedHelpers.findAndHookMethod(
                launcherClass,
                "onWindowFocusChanged",
                Boolean::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val hasFocus = param.args[0] as? Boolean ?: return
                        val activity = param.thisObject as? Activity ?: return
                        if (hasFocus) {
                            applyLauncherInsets(activity)
                        }
                    }
                }
            )
            Config.log("Hooked Launcher lifecycle for status bar inset suppression")
        } catch (t: Throwable) {
            Config.logError("Failed to hook Launcher lifecycle", t)
        }
    }

    private fun applyLauncherInsets(activity: Activity) {
        try {
            val window = activity.window ?: return
            val controller = window.decorView?.windowInsetsController ?: return
            if (Config.isHideStatusBarEnabled(activity)) {
                controller.hide(WindowInsets.Type.statusBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsets.Type.statusBars())
            }
        } catch (t: Throwable) {
            Config.logError("applyLauncherInsets error", t)
        }
    }

    private fun ensureSettingsObserver(context: Context?) {
        if (context == null || !observerRegistered.compareAndSet(false, true)) return
        try {
            val handler = Handler(Looper.getMainLooper())
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    Config.invalidateCache()
                    val list = synchronized(activeLauncherActivities) { activeLauncherActivities.toList() }
                    for (act in list) {
                        act.runOnUiThread { applyLauncherInsets(act) }
                    }
                }
            }
            val cr = context.contentResolver
            cr.registerContentObserver(Settings.Global.getUriFor(Config.KEY_ENABLED), false, observer)
            cr.registerContentObserver(Settings.Global.getUriFor(Config.KEY_HIDE_STATUS_BAR), false, observer)
            cr.registerContentObserver(Settings.Global.getUriFor(Config.KEY_TASKBAR_SCALE), false, observer)
            Config.log("Registered Settings.Global observer in TouchWizHome")
        } catch (t: Throwable) {
            observerRegistered.set(false)
            Config.logError("Failed to register observer in TouchWizHome", t)
        }
    }
}
