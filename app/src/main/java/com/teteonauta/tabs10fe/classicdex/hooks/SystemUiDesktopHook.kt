package com.teteonauta.tabs10fe.classicdex.hooks

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Insets
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.teteonauta.tabs10fe.classicdex.Config
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hooks com.android.systemui (including WMShell) on One UI 9:
 * 1. Persists Settings.Global flags and reloads TouchWizHome directly (zero su binary needed).
 * 2. Hides top StatusBar AND zeroes its lp.providedInsets (InsetsFrameProvider) on Display#0,
 *    eliminating the 53px ghost top gap when maximizing windows.
 * 3. Sets CaptionGlobalState.FORCE_HIDE_STATUS_BAR_ON_DEFAULT_DISPLAY = true while keeping
 *    FORCE_HIDE_NAVIGATION_BAR_ON_DEFAULT_DISPLAY = false, and clamps DesktopModeUtils.calculateMaximizeBounds
 *    so maximized windows go flush to y=0 and stop cleanly right above DexTaskbarWindow (zero clipping).
 * 4. Enables DesktopFirst mode on Display#0 in WMShell and syncs the internal Desk.
 * 5. Installs Samsung's external-display CaptionInputEventReceiver on Display#0 inside
 *    AppHeaderController.handleExternalImmersiveTouchListener() so fullscreen apps ALWAYS reveal
 *    Minimize/Restore/Close buttons when swiping down or hovering at the top edge!
 */
object SystemUiDesktopHook {

    const val EXTRA_HIDE_STATUS_BAR = "hide_status_bar"
    const val EXTRA_DESKTOP_FIRST = "desktop_first"
    const val EXTRA_RELOAD_LAUNCHER = "reload_launcher"
    const val EXTRA_PLAY_ANIMATION = "play_animation"
    const val EXTRA_PREF_KEY = "pref_key"
    const val EXTRA_PREF_VALUE = "pref_value"

    private var statusBarControllerRef: WeakReference<Any>? = null
    private var desktopTasksControllerRef: WeakReference<Any>? = null
    private var captionGlobalStateClass: Class<*>? = null
    private var savedBarHeight: Int = -1
    private val savedProviderInsets: MutableMap<Any, Insets> =
        Collections.synchronizedMap(WeakHashMap())
    private val savedMinimalInsets: MutableMap<Any, Insets> =
        Collections.synchronizedMap(WeakHashMap())
    private val savedRotationHeights: MutableMap<Any, Int> =
        Collections.synchronizedMap(WeakHashMap())
    private val observerRegistered = AtomicBoolean(false)
    private val receiverRegistered = AtomicBoolean(false)
    private val transitionOverlayActive = AtomicBoolean(false)

    fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        captionGlobalStateClass = XposedHelpers.findClassIfExists(
            "com.android.wm.shell.windowdecor.CaptionGlobalState",
            cl
        )
        hookStatusBarHidingAndInsets(cl)
        hookVolumeDialogSuppression(cl)
        hookDesktopFirst(cl)
        hookMaximizeBoundsAndForceHideState(cl)
        hookExternalStyleWindowHeadersAndImmersive(cl)
        hookDesktopTasksController(cl)
    }

    private fun hookStatusBarHidingAndInsets(cl: ClassLoader) {
        try {
            val ctrlClass = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.window.StatusBarWindowControllerImpl",
                cl
            )
            if (ctrlClass != null) {
                XposedBridge.hookAllConstructors(ctrlClass, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val displayId = XposedHelpers.getIntField(param.thisObject, "mDisplayId")
                            if (displayId == 0) {
                                statusBarControllerRef = WeakReference(param.thisObject)
                                val ctx = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context
                                if (ctx != null) {
                                    ensureSettingsObserver(ctx.applicationContext ?: ctx)
                                    ensureSyncReceiver(ctx.applicationContext ?: ctx)
                                    syncCaptionGlobalState(ctx.applicationContext ?: ctx)
                                }
                                Config.log("Captured StatusBarWindowControllerImpl for Display#0")
                            }
                        } catch (t: Throwable) {
                            Config.logError("Error capturing StatusBarWindowControllerImpl", t)
                        }
                    }
                })

                val stateClass = XposedHelpers.findClassIfExists(
                    "com.android.systemui.statusbar.window.StatusBarWindowControllerImpl\$State",
                    cl
                )
                if (stateClass != null) {
                    XposedHelpers.findAndHookMethod(
                        ctrlClass,
                        "apply",
                        stateClass,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam) {
                                applyStatusBarVisibility(param.thisObject)
                            }
                        }
                    )
                }

                XposedHelpers.findAndHookMethod(
                    ctrlClass,
                    "getBarLayoutParamsForRotation",
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val displayId = XposedHelpers.getIntField(param.thisObject, "mDisplayId")
                                if (displayId != 0) return
                                val lp = param.result as? WindowManager.LayoutParams ?: return
                                if (lp.height > 0 && savedBarHeight <= 0) {
                                    savedBarHeight = lp.height
                                }
                                if (Config.isHideStatusBarEnabled()) {
                                    lp.height = 0
                                    lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                    updateProvidedInsets(lp, zeroOut = true)
                                } else {
                                    updateProvidedInsets(lp, zeroOut = false)
                                }
                            } catch (t: Throwable) {
                                Config.logError("getBarLayoutParamsForRotation hook error", t)
                            }
                        }
                    }
                )
                Config.log("Hooked StatusBarWindowControllerImpl (visibility + providedInsets)")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook StatusBarWindowControllerImpl", t)
        }

        try {
            val viewClass = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.window.StatusBarWindowView",
                cl
            )
            if (viewClass != null) {
                XposedHelpers.findAndHookMethod(
                    viewClass,
                    "dispatchTouchEvent",
                    MotionEvent::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val v = param.thisObject as? View ?: return
                            val displayId = v.display?.displayId ?: 0
                            if (displayId == 0 && Config.isHideStatusBarEnabled(v.context)) {
                                param.result = false
                            }
                        }
                    }
                )
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook StatusBarWindowView", t)
        }

        try {
            val psbvClass = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.phone.PhoneStatusBarView",
                cl
            )
            if (psbvClass != null) {
                XposedHelpers.findAndHookMethod(
                    psbvClass,
                    "setVisibility",
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val v = param.thisObject as? View ?: return
                            val displayId = v.display?.displayId ?: 0
                            if (displayId == 0 && Config.isHideStatusBarEnabled(v.context)) {
                                param.args[0] = View.GONE
                            }
                        }
                    }
                )
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook PhoneStatusBarView", t)
        }
    }

    /**
     * Suppresses SystemUI's regular volume dialog when DeX Clássico is active so ONLY
     * Samsung DeX's volume panel (dexpanel/volume in TouchWizHome) appears.
     */
    private fun hookVolumeDialogSuppression(cl: ClassLoader) {
        try {
            val cbClass = XposedHelpers.findClassIfExists(
                "com.android.systemui.volume.SamsungVolumeDialogImpl\$callbacks\$1",
                cl
            )
            if (cbClass != null) {
                XposedHelpers.findAndHookMethod(
                    cbClass,
                    "onShowRequested",
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (Config.isEnabled()) {
                                param.result = null
                            }
                        }
                    }
                )
                Config.log("Hooked SamsungVolumeDialogImpl\$callbacks\$1.onShowRequested() to hide duplicate volume bar in DeX")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook SamsungVolumeDialogImpl callbacks", t)
        }

        // Backup guard on VolumePanelWindow.onChanged(VolumePanelState)
        try {
            val winClass = XposedHelpers.findClassIfExists(
                "com.android.systemui.volume.view.standard.VolumePanelWindow",
                cl
            )
            val stateClass = XposedHelpers.findClassIfExists(
                "com.samsung.systemui.splugins.volume.VolumePanelState",
                cl
            )
            if (winClass != null && stateClass != null) {
                XposedHelpers.findAndHookMethod(
                    winClass,
                    "onChanged",
                    stateClass,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!Config.isEnabled()) return
                            try {
                                val state = param.args[0] ?: return
                                val stateType = XposedHelpers.callMethod(state, "getStateType")?.toString() ?: ""
                                if (stateType == "STATE_SHOW" || stateType == "STATE_SHOW_VOLUME_SAFETY_WARNING_DIALOG") {
                                    param.result = null
                                }
                            } catch (_: Throwable) {
                            }
                        }
                    }
                )
                Config.log("Hooked VolumePanelWindow.onChanged() backup suppression")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook VolumePanelWindow.onChanged", t)
        }
    }

    /**
     * Zeroes or restores the InsetsFrameProvider arrays inside BOTH StatusBar's top-level
     * WindowManager.LayoutParams AND its paramsForRotation[0..3] array (which WindowManager
     * reads for landscape rotations on tablets). Also clears minimalInsetsSizeInDisplayCutoutSafe.
     */
    private fun updateProvidedInsets(lp: WindowManager.LayoutParams, zeroOut: Boolean) {
        updateSingleLayoutParamsInsets(lp, zeroOut, touchHeightAndFlags = false)
        try {
            val rotParams = XposedHelpers.getObjectField(lp, "paramsForRotation") as? Array<*>
            if (rotParams != null) {
                for (rot in rotParams) {
                    val rotLp = rot as? WindowManager.LayoutParams ?: continue
                    updateSingleLayoutParamsInsets(rotLp, zeroOut, touchHeightAndFlags = true)
                }
            }
        } catch (t: Throwable) {
            Config.logError("updateProvidedInsets paramsForRotation error", t)
        }
    }

    private fun updateSingleLayoutParamsInsets(
        lp: WindowManager.LayoutParams,
        zeroOut: Boolean,
        touchHeightAndFlags: Boolean
    ) {
        try {
            if (touchHeightAndFlags) {
                if (zeroOut) {
                    if (lp.height > 0 && !savedRotationHeights.containsKey(lp)) {
                        savedRotationHeights[lp] = lp.height
                    }
                    lp.height = 0
                    lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    val origH = savedRotationHeights[lp]
                        ?: if (savedBarHeight > 0) savedBarHeight else WindowManager.LayoutParams.WRAP_CONTENT
                    lp.height = origH
                    lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }
            }

            val providers = XposedHelpers.getObjectField(lp, "providedInsets") as? Array<*> ?: return
            for (provider in providers) {
                if (provider == null) continue
                val current = XposedHelpers.callMethod(provider, "getInsetsSize") as? Insets
                if (current != null && current != Insets.NONE && !savedProviderInsets.containsKey(provider)) {
                    savedProviderInsets[provider] = current
                }
                val currentMin = try {
                    XposedHelpers.callMethod(provider, "getMinimalInsetsSizeInDisplayCutoutSafe") as? Insets
                } catch (_: Throwable) {
                    null
                }
                if (currentMin != null && currentMin != Insets.NONE && !savedMinimalInsets.containsKey(provider)) {
                    savedMinimalInsets[provider] = currentMin
                }

                if (zeroOut) {
                    XposedHelpers.callMethod(provider, "setInsetsSize", Insets.NONE)
                    try {
                        XposedHelpers.callMethod(
                            provider,
                            "setMinimalInsetsSizeInDisplayCutoutSafe",
                            Insets.NONE
                        )
                    } catch (_: Throwable) {
                    }
                } else {
                    val original = savedProviderInsets[provider]
                    if (original != null) {
                        XposedHelpers.callMethod(provider, "setInsetsSize", original)
                    } else if (savedBarHeight > 0) {
                        val type = XposedHelpers.callMethod(provider, "getType") as? Int ?: 0
                        if (type == WindowInsets.Type.statusBars() ||
                            type == WindowInsets.Type.tappableElement() ||
                            type == WindowInsets.Type.mandatorySystemGestures()
                        ) {
                            XposedHelpers.callMethod(
                                provider,
                                "setInsetsSize",
                                Insets.of(0, savedBarHeight, 0, 0)
                            )
                        }
                    }
                    val origMin = savedMinimalInsets[provider]
                    if (origMin != null) {
                        try {
                            XposedHelpers.callMethod(
                                provider,
                                "setMinimalInsetsSizeInDisplayCutoutSafe",
                                origMin
                            )
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Config.logError("updateSingleLayoutParamsInsets error", t)
        }
    }

    private fun applyStatusBarVisibility(ctrl: Any) {
        try {
            val displayId = XposedHelpers.getIntField(ctrl, "mDisplayId")
            if (displayId != 0) return

            val barView = XposedHelpers.getObjectField(ctrl, "mStatusBarWindowView") as? View ?: return
            val lp = XposedHelpers.getObjectField(ctrl, "mLp") as? WindowManager.LayoutParams
            val lpChanged = try {
                XposedHelpers.getObjectField(ctrl, "mLpChanged") as? WindowManager.LayoutParams
            } catch (_: Throwable) {
                null
            }
            val wm = XposedHelpers.getObjectField(ctrl, "mWindowManager") as? WindowManager
            val barHeight = try {
                XposedHelpers.getIntField(ctrl, "mBarHeight")
            } catch (_: Throwable) {
                -1
            }
            if (barHeight > 0 && savedBarHeight <= 0) {
                savedBarHeight = barHeight
            }

            val hide = Config.isHideStatusBarEnabled(barView.context)
            barView.post {
                try {
                    if (hide) {
                        barView.visibility = View.GONE
                        barView.alpha = 0f
                        if (lp != null) {
                            if (lp.height > 0 && savedBarHeight <= 0) {
                                savedBarHeight = lp.height
                            }
                            lp.height = 0
                            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            updateProvidedInsets(lp, zeroOut = true)
                            lpChanged?.let {
                                it.height = 0
                                it.flags = it.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                updateProvidedInsets(it, zeroOut = true)
                            }
                            if (wm != null && barView.isAttachedToWindow) {
                                wm.updateViewLayout(barView, lp)
                            }
                        }
                    } else {
                        barView.visibility = View.VISIBLE
                        barView.alpha = 1f
                        if (lp != null) {
                            val restoreH = if (savedBarHeight > 0) savedBarHeight else WindowManager.LayoutParams.WRAP_CONTENT
                            lp.height = restoreH
                            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                            updateProvidedInsets(lp, zeroOut = false)
                            lpChanged?.let {
                                it.height = restoreH
                                it.flags = it.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                                updateProvidedInsets(it, zeroOut = false)
                            }
                            if (wm != null && barView.isAttachedToWindow) {
                                wm.updateViewLayout(barView, lp)
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Config.logError("applyStatusBarVisibility UI update error", t)
                }
            }
        } catch (t: Throwable) {
            Config.logError("applyStatusBarVisibility error", t)
        }
    }

    /**
     * Keeps CaptionGlobalState.FORCE_HIDE_STATUS_BAR_ON_DEFAULT_DISPLAY synchronized and guarantees
     * DesktopModeUtils.calculateMaximizeBounds produces top=0 and exact bottom above DexTaskbarWindow.
     */
    private fun hookMaximizeBoundsAndForceHideState(cl: ClassLoader) {
        try {
            val vmClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel",
                cl
            )
            if (vmClass != null) {
                XposedHelpers.findAndHookMethod(
                    vmClass,
                    "updateForceHideSystemBarsState",
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val ctx = try {
                                XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context
                            } catch (_: Throwable) {
                                null
                            }
                            syncCaptionGlobalState(ctx)
                        }
                    }
                )
                Config.log("Hooked DesktopModeWindowDecorViewModel.updateForceHideSystemBarsState()")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook updateForceHideSystemBarsState", t)
        }

        // Unify DisplayLayout stable bounds on Display#0 across all 121 WMShell callers
        // (isTaskMaximized, getSnapBounds, calculateValidDragArea, tiling, drag resize, etc.)
        val displayLayoutClass = XposedHelpers.findClassIfExists(
            "com.android.wm.shell.common.DisplayLayout",
            cl
        )
        if (displayLayoutClass != null) {
            try {
                XposedHelpers.findAndHookMethod(
                    displayLayoutClass,
                    "recalcInsets",
                    Resources::class.java,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val layout = param.thisObject ?: return
                                val displayId = XposedHelpers.getIntField(layout, "mDisplayId")
                                if (displayId != 0 || !Config.isHideStatusBarEnabled()) return
                                (XposedHelpers.getObjectField(layout, "mStableInsets") as? Rect)?.top = 0
                                try {
                                    (XposedHelpers.getObjectField(layout, "mStableInsetsWithoutNav") as? Rect)?.top = 0
                                } catch (_: Throwable) {
                                }
                                try {
                                    (XposedHelpers.getObjectField(layout, "mStableInsetsIgnoringCutout") as? Rect)?.top = 0
                                } catch (_: Throwable) {
                                }
                            } catch (t: Throwable) {
                                Config.logError("DisplayLayout.recalcInsets hook error", t)
                            }
                        }
                    }
                )

                val adjustStableBoundsHook = object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val layout = param.thisObject ?: return
                            val displayId = XposedHelpers.getIntField(layout, "mDisplayId")
                            if (displayId != 0 || !Config.isEnabled()) return
                            val outRect = param.args[0] as? Rect ?: return
                            if (Config.isHideStatusBarEnabled()) {
                                outRect.top = 0
                            }
                            val displayHeight = XposedHelpers.getIntField(layout, "mHeight")
                            val navBottom = computeNavBottomInset(layout)
                            if (displayHeight > navBottom && navBottom > 0) {
                                outRect.bottom = displayHeight - navBottom
                            }
                        } catch (t: Throwable) {
                            Config.logError("DisplayLayout.getStableBounds* hook error", t)
                        }
                    }
                }

                XposedHelpers.findAndHookMethod(
                    displayLayoutClass,
                    "getStableBounds",
                    Rect::class.java,
                    adjustStableBoundsHook
                )
                XposedHelpers.findAndHookMethod(
                    displayLayoutClass,
                    "getStableBoundsByInsetsVisibility",
                    Rect::class.java,
                    adjustStableBoundsHook
                )
                Config.log("Hooked DisplayLayout (recalcInsets + getStableBounds + getStableBoundsByInsetsVisibility)")
            } catch (t: Throwable) {
                Config.logError("Failed to hook DisplayLayout stable bounds", t)
            }
        }

        // Exact maximize bounds guard: top = 0 (no ghost StatusBar), bottom = displayHeight - taskbarBottomInset
        try {
            val utilsClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.desktopmode.DesktopModeUtils",
                cl
            )
            if (utilsClass != null && displayLayoutClass != null) {
                XposedHelpers.findAndHookMethod(
                    utilsClass,
                    "calculateMaximizeBounds",
                    displayLayoutClass,
                    ActivityManager.RunningTaskInfo::class.java,
                    Boolean::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val taskInfo = param.args[1] as? ActivityManager.RunningTaskInfo ?: return
                                val displayId = XposedHelpers.getIntField(taskInfo, "displayId")
                                if (displayId != 0 || !Config.isEnabled()) return
                                val rect = param.result as? Rect ?: return

                                val layout = param.args[0] ?: return
                                val displayHeight = XposedHelpers.getIntField(layout, "mHeight")
                                val navBottom = computeNavBottomInset(layout)

                                val isResizeable = try {
                                    XposedHelpers.getBooleanField(taskInfo, "isResizeable")
                                } catch (_: Throwable) {
                                    true
                                }

                                if (Config.isHideStatusBarEnabled() && isResizeable) {
                                    rect.top = 0
                                }
                                val targetBottom = (displayHeight - navBottom).coerceAtLeast(200)
                                if (isResizeable) {
                                    rect.bottom = targetBottom
                                } else if (rect.bottom > targetBottom) {
                                    val shift = rect.bottom - targetBottom
                                    rect.offset(0, -shift)
                                    if (rect.top < 0) rect.top = 0
                                    if (rect.bottom > targetBottom) rect.bottom = targetBottom
                                }
                            } catch (t: Throwable) {
                                Config.logError("calculateMaximizeBounds hook error", t)
                            }
                        }
                    }
                )
                Config.log("Hooked DesktopModeUtils.calculateMaximizeBounds() for flush top & exact taskbar bottom")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook DesktopModeUtils.calculateMaximizeBounds", t)
        }
    }

    private fun computeNavBottomInset(layout: Any): Int {
        var navBottom = 0
        try {
            val insetsState = XposedHelpers.getObjectField(layout, "mInsetsState")
            if (insetsState != null) {
                val displayFrame = XposedHelpers.callMethod(insetsState, "getDisplayFrame") as? Rect
                if (displayFrame != null) {
                    val navInsets = XposedHelpers.callMethod(
                        insetsState,
                        "calculateInsets",
                        displayFrame,
                        displayFrame,
                        WindowInsets.Type.navigationBars(),
                        true
                    ) as? Insets
                    if (navInsets != null) {
                        navBottom = navInsets.bottom
                    }
                }
            }
        } catch (_: Throwable) {
        }
        if (navBottom <= 0) {
            navBottom = (56f * Config.getTaskbarScaleMultiplier()).toInt()
        }
        return navBottom
    }

    private fun syncCaptionGlobalState(context: Context?) {
        val cgs = captionGlobalStateClass ?: return
        try {
            val hideTop = Config.isHideStatusBarEnabled(context)
            XposedHelpers.setStaticBooleanField(cgs, "FORCE_HIDE_STATUS_BAR_ON_DEFAULT_DISPLAY", hideTop)
            if (Config.isEnabled(context)) {
                XposedHelpers.setStaticBooleanField(cgs, "FORCE_HIDE_NAVIGATION_BAR_ON_DEFAULT_DISPLAY", false)
            }
        } catch (t: Throwable) {
            Config.logError("syncCaptionGlobalState error", t)
        }
    }

    /**
     * Fixes Bug #3 (fullscreen apps stuck with no way to reveal window buttons) & Bug #4 (external PC header):
     * 1. AppHeaderController.handleExternalImmersiveTouchListener() normally skips Display#0 (`if (displayId != 0)`).
     *    When DeX Clássico is active on Display#0, we run the exact external-display branch and attach
     *    CaptionController$CaptionInputEventReceiver so swiping down / hovering at the top edge immediately
     *    reveals Minimize / Restore / Close!
     * 2. AppHeaderController.getCaptionTopPadding() returns 0 on Display#0 when top StatusBar is hidden,
     *    so the revealed header sits flush at y = 0 just like Display#7.
     * 3. DefaultWindowDecoration.getRelayoutParams() treats freeform windows on Display#0 as desktop windows
     *    so they use APP_HEADER (PC title bar) instead of APP_HANDLE (New DeX pill).
     */
    private fun hookExternalStyleWindowHeadersAndImmersive(cl: ClassLoader) {
        try {
            val headerCtrlClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.windowdecor.caption.AppHeaderController",
                cl
            )
            val receiverClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.windowdecor.caption.CaptionController\$CaptionInputEventReceiver",
                cl
            )
            val wmGlobalClass = XposedHelpers.findClassIfExists("android.view.WindowManagerGlobal", cl)

            if (headerCtrlClass != null && receiverClass != null && wmGlobalClass != null) {
                XposedHelpers.findAndHookMethod(
                    headerCtrlClass,
                    "handleExternalImmersiveTouchListener",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                if (!Config.isEnabled()) return
                                val ctrl = param.thisObject
                                val taskInfo = XposedHelpers.getObjectField(ctrl, "taskInfo")
                                    as? ActivityManager.RunningTaskInfo ?: return
                                val displayId = XposedHelpers.getIntField(taskInfo, "displayId")
                                if (displayId != 0) return

                                val inDesktop = XposedHelpers.getBooleanField(ctrl, "inDesktopWindowing")
                                val inFullImmersive = XposedHelpers.callMethod(ctrl, "getInFullImmersive") as? Boolean ?: false
                                val existingReceiver = XposedHelpers.getObjectField(ctrl, "inputEventReceiver")

                                if (inDesktop && inFullImmersive) {
                                    if (existingReceiver == null) {
                                        val surface = XposedHelpers.getObjectField(ctrl, "decorationSurface")
                                        val mainHandler = XposedHelpers.getObjectField(ctrl, "mainHandler") as Handler
                                        val viewHolder = XposedHelpers.getObjectField(ctrl, "multiTaskingHeaderViewHolder")
                                        val windowSession = XposedHelpers.callStaticMethod(wmGlobalClass, "getWindowSession")

                                        val newReceiver = XposedHelpers.newInstance(
                                            receiverClass,
                                            surface,
                                            taskInfo,
                                            windowSession,
                                            Binder(),
                                            mainHandler.looper,
                                            viewHolder
                                        )
                                        XposedHelpers.setObjectField(ctrl, "inputEventReceiver", newReceiver)
                                        XposedHelpers.callMethod(newReceiver, "setInputEventReceiver")
                                        Config.log("Installed CaptionInputEventReceiver on Display#0 for fullscreen taskId=${taskInfo.taskId}")
                                    }
                                } else {
                                    if (existingReceiver != null) {
                                        XposedHelpers.callMethod(existingReceiver, "dispose")
                                        XposedHelpers.setObjectField(ctrl, "inputEventReceiver", null)
                                    }
                                }
                                param.result = null
                            } catch (t: Throwable) {
                                Config.logError("handleExternalImmersiveTouchListener hook error", t)
                            }
                        }
                    }
                )
                Config.log("Hooked AppHeaderController.handleExternalImmersiveTouchListener() for Display#0 fullscreen reveal")
            }

            if (headerCtrlClass != null) {
                XposedHelpers.findAndHookMethod(
                    headerCtrlClass,
                    "getCaptionTopPadding",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                if (!Config.isHideStatusBarEnabled()) return
                                val taskInfo = XposedHelpers.getObjectField(param.thisObject, "taskInfo")
                                    as? ActivityManager.RunningTaskInfo ?: return
                                val displayId = XposedHelpers.getIntField(taskInfo, "displayId")
                                if (displayId == 0) {
                                    param.result = 0
                                }
                            } catch (_: Throwable) {
                            }
                        }
                    }
                )
                Config.log("Hooked AppHeaderController.getCaptionTopPadding()")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook AppHeaderController", t)
        }

        // Ensure freeform windows on Display#0 always get PC-style APP_HEADER when DeX Clássico is enabled
        try {
            val defaultDecorClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.windowdecor.DefaultWindowDecoration",
                cl
            )
            if (defaultDecorClass != null) {
                XposedBridge.hookAllMethods(defaultDecorClass, "getRelayoutParams", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            if (!Config.isEnabled()) return
                            val taskInfo = param.args.firstOrNull() as? ActivityManager.RunningTaskInfo ?: return
                            val displayId = XposedHelpers.getIntField(taskInfo, "displayId")
                            val isFreeform = XposedHelpers.callMethod(taskInfo, "isFreeform") as? Boolean ?: false
                            if (displayId == 0 && isFreeform) {
                                XposedHelpers.setBooleanField(param.thisObject, "inDesktopWindowing", true)
                            }
                        } catch (_: Throwable) {
                        }
                    }
                })
                Config.log("Hooked DefaultWindowDecoration.getRelayoutParams() for PC APP_HEADER")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook DefaultWindowDecoration", t)
        }
    }

    private fun hookDesktopFirst(cl: ClassLoader) {
        try {
            val ddmcClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.desktopmode.desktopfirst.DesktopDisplayModeController",
                cl
            )
            if (ddmcClass != null) {
                XposedHelpers.findAndHookMethod(
                    ddmcClass,
                    "canDesktopFirstModeBeEnabledOnDefaultDisplay",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (Config.isDesktopFirstEnabled()) {
                                param.result = true
                            }
                        }
                    }
                )
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook DesktopDisplayModeController", t)
        }

        try {
            val utilsClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.desktopmode.desktopfirst.DesktopFirstUtilsKt",
                cl
            )
            val organizerClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.RootTaskDisplayAreaOrganizer",
                cl
            )
            if (utilsClass != null && organizerClass != null) {
                XposedHelpers.findAndHookMethod(
                    utilsClass,
                    "isDisplayDesktopFirst",
                    organizerClass,
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val displayId = param.args[1] as? Int ?: return
                            if (displayId == 0 && Config.isDesktopFirstEnabled()) {
                                param.result = true
                            }
                        }
                    }
                )
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook DesktopFirstUtilsKt.isDisplayDesktopFirst", t)
        }

        try {
            val repoClass = XposedHelpers.findClassIfExists(
                "com.android.systemui.desktop.DesktopFirstRepository",
                cl
            )
            if (repoClass != null) {
                XposedHelpers.findAndHookMethod(
                    repoClass,
                    "isDisplayDesktopFirst",
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val displayId = param.args[0] as? Int ?: return
                            if (displayId == 0 && Config.isDesktopFirstEnabled()) {
                                param.result = true
                            }
                        }
                    }
                )
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook DesktopFirstRepository", t)
        }
    }

    private fun hookDesktopTasksController(cl: ClassLoader) {
        try {
            val dtcClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.desktopmode.DesktopTasksController",
                cl
            )
            if (dtcClass != null) {
                XposedBridge.hookAllConstructors(dtcClass, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        desktopTasksControllerRef = WeakReference(param.thisObject)
                    }
                })
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook DesktopTasksController", t)
        }
    }

    private fun ensureSettingsObserver(context: Context) {
        if (!observerRegistered.compareAndSet(false, true)) return
        try {
            val handler = Handler(Looper.getMainLooper())
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    Config.invalidateCache()
                    syncCaptionGlobalState(context)
                    statusBarControllerRef?.get()?.let { applyStatusBarVisibility(it) }
                }
            }
            val cr = context.contentResolver
            cr.registerContentObserver(Settings.Global.getUriFor(Config.KEY_ENABLED), false, observer)
            cr.registerContentObserver(Settings.Global.getUriFor(Config.KEY_HIDE_STATUS_BAR), false, observer)
            cr.registerContentObserver(Settings.Global.getUriFor(Config.KEY_DESKTOP_FIRST), false, observer)
            cr.registerContentObserver(Settings.Global.getUriFor(Config.KEY_TASKBAR_SCALE), false, observer)
            Config.log("Registered Settings.Global observer in SystemUI")
        } catch (t: Throwable) {
            observerRegistered.set(false)
            Config.logError("Failed to register observer in SystemUI", t)
        }
    }

    private fun ensureSyncReceiver(context: Context) {
        if (!receiverRegistered.compareAndSet(false, true)) return
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != Config.ACTION_SYNC_DEX_STATE) return
                    val appCtx = ctx ?: context
                    val cr = appCtx.contentResolver

                    val prefKey = intent.getStringExtra(EXTRA_PREF_KEY)
                    if (!prefKey.isNullOrEmpty()) {
                        val prefVal = intent.getIntExtra(EXTRA_PREF_VALUE, 1)
                        val reloadForPref = intent.getBooleanExtra(EXTRA_RELOAD_LAUNCHER, false)
                        try {
                            Settings.Global.putInt(cr, prefKey, prefVal)
                            Config.invalidateCache()
                            syncCaptionGlobalState(appCtx)
                            statusBarControllerRef?.get()?.let { applyStatusBarVisibility(it) }
                            if (reloadForPref) {
                                forceStopLauncher(appCtx)
                            }
                            Config.log("Updated global pref $prefKey=$prefVal (reload=$reloadForPref)")
                        } catch (t: Throwable) {
                            Config.logError("Failed writing global pref $prefKey", t)
                        }
                        return
                    }

                    val wantEnabled = intent.getBooleanExtra(Config.EXTRA_ENABLED, Config.isEnabled(appCtx))
                    val hideBar = intent.getBooleanExtra(EXTRA_HIDE_STATUS_BAR, true)
                    val desktopFirst = intent.getBooleanExtra(EXTRA_DESKTOP_FIRST, true)
                    val reloadLauncher = intent.getBooleanExtra(EXTRA_RELOAD_LAUNCHER, false)
                    val playAnimation = intent.getBooleanExtra(EXTRA_PLAY_ANIMATION, false)

                    Config.log("ACTION_SYNC_DEX_STATE enabled=$wantEnabled hideBar=$hideBar desktopFirst=$desktopFirst reload=$reloadLauncher anim=$playAnimation")

                    val performSwitch = {
                        try {
                            Settings.Global.putInt(cr, Config.KEY_ENABLED, if (wantEnabled) 1 else 0)
                            Settings.Global.putInt(cr, Config.KEY_HIDE_STATUS_BAR, if (hideBar) 1 else 0)
                            Settings.Global.putInt(cr, Config.KEY_DESKTOP_FIRST, if (desktopFirst) 1 else 0)
                        } catch (t: Throwable) {
                            Config.logError("Failed writing Settings.Global inside SystemUI", t)
                        }

                        Config.invalidateCache()
                        syncCaptionGlobalState(appCtx)
                        statusBarControllerRef?.get()?.let { applyStatusBarVisibility(it) }
                        syncDesktopWindowingState(wantEnabled)

                        if (reloadLauncher) {
                            forceStopLauncher(appCtx)
                        }
                    }

                    if (playAnimation) {
                        showFullscreenTransitionOverlay(appCtx, wantEnabled, performSwitch)
                    } else {
                        applyDexDisplayDensity(appCtx, wantEnabled)
                        performSwitch()
                    }
                }
            }
            context.registerReceiver(
                receiver,
                IntentFilter(Config.ACTION_SYNC_DEX_STATE),
                Context.RECEIVER_EXPORTED
            )
            Config.log("Registered ACTION_SYNC_DEX_STATE receiver in SystemUI")
        } catch (t: Throwable) {
            receiverRegistered.set(false)
            Config.logError("Failed to register ACTION_SYNC_DEX_STATE receiver", t)
        }
    }

    /**
     * Renders an always-fullscreen system overlay directly from SystemUI using SamsungSharpSans-Bold.ttf:
     * - Guaranteed fullscreen on BOTH enter & exit (never becomes a floating window inside a Desk).
     * - Guaranteed to appear every single time (cannot be cut off by goHome() or TouchWizHome restart).
     * - Smooth ~2.65s choreography while TouchWizHome & Desk switch cleanly behind the black scrim.
     */
    private fun showFullscreenTransitionOverlay(
        context: Context,
        enteringDex: Boolean,
        performSwitch: () -> Unit
    ) {
        if (!transitionOverlayActive.compareAndSet(false, true)) {
            performSwitch()
            return
        }

        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (wm == null) {
                transitionOverlayActive.set(false)
                performSwitch()
                return@post
            }

            // Collapse Quick Settings shade cleanly behind the overlay if opened from QS Tile
            try {
                val sbm = context.getSystemService("statusbar")
                if (sbm != null) {
                    XposedHelpers.callMethod(sbm, "collapsePanels")
                }
            } catch (_: Throwable) {
            }

            val initialDensity = context.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * initialDensity).toInt()
            // Lock text size in exact px so changing display densityDpi (280 <-> 242) mid-animation
            // never causes the Samsung / DeX logo to jump or rescale by even 1 pixel.
            val logoTextPx = 64f * initialDensity
            val blurPadV = dp(24)
            val blurPadEnd = dp(24)
            val maxBlurPx = 22f * (initialDensity / 1.75f).coerceIn(0.85f, 1.5f)

            val brandTypeface = loadSamsungSharpSans(context)

            val root = FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
                alpha = 0f
            }

            val logoRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                alpha = 0f
            }

            val samsungText = TextView(context).apply {
                text = "Samsung"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, logoTextPx)
                setTextColor(Color.WHITE)
                typeface = brandTypeface
                includeFontPadding = false
                setPadding(0, blurPadV, 0, blurPadV)
                setBackgroundColor(Color.BLACK)
            }

            val dexText = TextView(context).apply {
                text = "DeX"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, logoTextPx)
                setTextColor(Color.WHITE)
                typeface = brandTypeface
                includeFontPadding = false
                setPadding(dp(18), blurPadV, blurPadEnd, blurPadV)
            }

            val dexClipContainer = FrameLayout(context).apply {
                clipChildren = true
                clipToPadding = false
                addView(
                    dexText,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    )
                )
            }

            logoRow.addView(samsungText)
            logoRow.addView(dexClipContainer)

            root.addView(
                logoRow,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )

            // Try highest fullscreen SystemUI overlay window types in order
            val candidateTypes = intArrayOf(
                2015, // TYPE_SECURE_SYSTEM_OVERLAY
                2024, // TYPE_NAVIGATION_BAR_PANEL
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            )
            var added = false
            for (winType in candidateTypes) {
                try {
                    val lp = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        winType,
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.CENTER
                        title = "ClassicDexTransitionOverlay"
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        fitInsetsTypes = 0
                    }
                    wm.addView(root, lp)
                    added = true
                    Config.log("Added fullscreen transition overlay (type=$winType, enteringDex=$enteringDex)")
                    break
                } catch (t: Throwable) {
                    Config.log("Overlay type=$winType unavailable: ${t.message}")
                }
            }

            if (!added) {
                transitionOverlayActive.set(false)
                performSwitch()
                return@post
            }

            // Fade black scrim in quickly (0 -> 220ms) — zero heavy work during slide for locked 90fps!
            root.animate()
                .alpha(1f)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .start()

            // Start Samsung <-> Samsung DeX slide + optical materialize/dematerialize animation
            // (runs 100% uninterrupted 420ms -> 1320ms at locked 90fps)
            logoRow.post {
                val dexVisibleWidth = (dexClipContainer.width - blurPadEnd).toFloat().coerceAtLeast(dp(135).toFloat())
                val slideDist = dexVisibleWidth * 0.92f
                val centerShift = (dexVisibleWidth + blurPadEnd) / 2f

                dexText.pivotX = dp(18).toFloat()
                dexText.pivotY = dexText.height / 2f

                fun applyBlur(radius: Float) {
                    try {
                        if (radius < 0.6f) {
                            dexText.setRenderEffect(null)
                        } else {
                            dexText.setRenderEffect(
                                RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                            )
                        }
                    } catch (_: Throwable) {
                    }
                }

                if (enteringDex) {
                    logoRow.translationX = centerShift
                    dexText.translationX = -slideDist
                    dexText.alpha = 0f
                    dexText.scaleX = 0.84f
                    dexText.scaleY = 0.84f
                    applyBlur(maxBlurPx)

                    val fadeIn = ObjectAnimator.ofFloat(logoRow, View.ALPHA, 0f, 1f).apply {
                        duration = 280L
                        startDelay = 120L
                        interpolator = DecelerateInterpolator()
                    }
                    val slideCurve = PathInterpolator(0.20f, 1f, 0.34f, 1f)
                    val shiftRow = ObjectAnimator.ofFloat(logoRow, View.TRANSLATION_X, centerShift, blurPadEnd / 2f).apply {
                        duration = 900L
                        startDelay = 420L
                        interpolator = slideCurve
                    }
                    val emergeDex = ObjectAnimator.ofFloat(dexText, View.TRANSLATION_X, -slideDist, 0f).apply {
                        duration = 900L
                        startDelay = 420L
                        interpolator = slideCurve
                    }
                    val scaleXDex = ObjectAnimator.ofFloat(dexText, View.SCALE_X, 0.84f, 1f).apply {
                        duration = 820L
                        startDelay = 450L
                        interpolator = slideCurve
                    }
                    val scaleYDex = ObjectAnimator.ofFloat(dexText, View.SCALE_Y, 0.84f, 1f).apply {
                        duration = 820L
                        startDelay = 450L
                        interpolator = slideCurve
                    }
                    val fadeInDex = ObjectAnimator.ofFloat(dexText, View.ALPHA, 0f, 1f).apply {
                        duration = 620L
                        startDelay = 460L
                        interpolator = DecelerateInterpolator()
                    }
                    val materializeBlur = ValueAnimator.ofFloat(maxBlurPx, 0f).apply {
                        duration = 820L
                        startDelay = 460L
                        interpolator = DecelerateInterpolator(1.6f)
                        addUpdateListener { applyBlur(it.animatedValue as Float) }
                    }
                    AnimatorSet().apply {
                        playTogether(fadeIn, shiftRow, emergeDex, scaleXDex, scaleYDex, fadeInDex, materializeBlur)
                        start()
                    }
                } else {
                    logoRow.translationX = blurPadEnd / 2f
                    dexText.translationX = 0f
                    dexText.alpha = 1f
                    dexText.scaleX = 1f
                    dexText.scaleY = 1f
                    applyBlur(0f)

                    val fadeIn = ObjectAnimator.ofFloat(logoRow, View.ALPHA, 0f, 1f).apply {
                        duration = 280L
                        startDelay = 120L
                        interpolator = DecelerateInterpolator()
                    }
                    val retractCurve = PathInterpolator(0.38f, 0f, 0.20f, 1f)
                    val retractDex = ObjectAnimator.ofFloat(dexText, View.TRANSLATION_X, 0f, -slideDist).apply {
                        duration = 880L
                        startDelay = 420L
                        interpolator = retractCurve
                    }
                    val scaleXDex = ObjectAnimator.ofFloat(dexText, View.SCALE_X, 1f, 0.84f).apply {
                        duration = 760L
                        startDelay = 440L
                        interpolator = retractCurve
                    }
                    val scaleYDex = ObjectAnimator.ofFloat(dexText, View.SCALE_Y, 1f, 0.84f).apply {
                        duration = 760L
                        startDelay = 440L
                        interpolator = retractCurve
                    }
                    val fadeOutDex = ObjectAnimator.ofFloat(dexText, View.ALPHA, 1f, 0f).apply {
                        duration = 620L
                        startDelay = 480L
                        interpolator = DecelerateInterpolator()
                    }
                    val dematerializeBlur = ValueAnimator.ofFloat(0f, maxBlurPx).apply {
                        duration = 720L
                        startDelay = 430L
                        interpolator = retractCurve
                        addUpdateListener { applyBlur(it.animatedValue as Float) }
                    }
                    val recenterSamsung = ObjectAnimator.ofFloat(logoRow, View.TRANSLATION_X, blurPadEnd / 2f, centerShift).apply {
                        duration = 880L
                        startDelay = 420L
                        interpolator = retractCurve
                    }
                    AnimatorSet().apply {
                        playTogether(
                            fadeIn,
                            retractDex,
                            scaleXDex,
                            scaleYDex,
                            fadeOutDex,
                            dematerializeBlur,
                            recenterSamsung
                        )
                        start()
                    }
                }
            }

            // ONLY AFTER the slide + materialize animation finishes (1320ms) — while the logo rests static
            // on solid black — switch display DPI (952dp / 242dpi or restore) off the UI thread so
            // SystemUI's config relayout can NEVER stutter the animation!
            mainHandler.postDelayed({
                Thread {
                    applyDexDisplayDensity(context, enteringDex)
                }.start()
            }, 1380L)

            // Perform mode switch & launcher reload cleanly AFTER density has settled
            mainHandler.postDelayed({
                performSwitch()
            }, 1540L)

            // Bring Home to front behind the overlay once TouchWizHome has restarted
            mainHandler.postDelayed({
                try {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    }
                    context.startActivity(homeIntent)
                } catch (t: Throwable) {
                    Config.logError("Failed launching HOME behind overlay", t)
                }
            }, 2200L)

            // Once SystemUI's DPI relayout & Launcher restart have fully settled, fade out smoothly at 90fps
            mainHandler.postDelayed({
                root.animate()
                    .alpha(0f)
                    .setDuration(450L)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction {
                        try {
                            wm.removeViewImmediate(root)
                        } catch (_: Throwable) {
                        }
                        transitionOverlayActive.set(false)
                    }
                    .start()
            }, 2750L)
        }
    }

    /**
     * Enforces 952dp minimum width (densityDpi = round(shortSide * 160 / 952) = 242 on 1440x2304)
     * while in DeX Clássico mode, saving whatever density (stock or custom) the tablet had before
     * and restoring it identically when exiting DeX.
     */
    private fun applyDexDisplayDensity(context: Context, enteringDex: Boolean) {
        try {
            val cr = context.contentResolver
            val wmGlobalClass = XposedHelpers.findClassIfExists(
                "android.view.WindowManagerGlobal",
                context.classLoader
            ) ?: Class.forName("android.view.WindowManagerGlobal")
            val iWm = XposedHelpers.callStaticMethod(wmGlobalClass, "getWindowManagerService") ?: return

            if (enteringDex) {
                val existingSaved = Settings.Global.getString(cr, Config.KEY_SAVED_DENSITY)
                if (existingSaved.isNullOrEmpty()) {
                    val prevForced = try {
                        Settings.Secure.getString(cr, "display_density_forced")
                    } catch (_: Throwable) {
                        null
                    }
                    val token = if (prevForced.isNullOrBlank()) "__DEFAULT__" else prevForced.trim()
                    Settings.Global.putString(cr, Config.KEY_SAVED_DENSITY, token)
                    Config.log("Saved previous display_density_forced='$token' before entering DeX")
                }

                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                val bounds = wm?.maximumWindowMetrics?.bounds
                val shortSide = if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    min(bounds.width(), bounds.height())
                } else {
                    1440
                }
                val targetDpi = (shortSide * 160f / Config.DEX_MIN_WIDTH_DP.toFloat())
                    .roundToInt()
                    .coerceIn(120, 640)

                XposedHelpers.callMethod(iWm, "setForcedDisplayDensityForUser", 0, targetDpi, 0)
                Config.log("Applied DeX smallestWidth=${Config.DEX_MIN_WIDTH_DP}dp -> densityDpi=$targetDpi (shortSide=${shortSide}px)")
            } else {
                val saved = Settings.Global.getString(cr, Config.KEY_SAVED_DENSITY)
                Settings.Global.putString(cr, Config.KEY_SAVED_DENSITY, "")

                val prevDpi = saved?.toIntOrNull()
                if (prevDpi != null && prevDpi in 120..640) {
                    XposedHelpers.callMethod(iWm, "setForcedDisplayDensityForUser", 0, prevDpi, 0)
                    Config.log("Restored previous custom tablet densityDpi=$prevDpi")
                } else {
                    XposedHelpers.callMethod(iWm, "clearForcedDisplayDensityForUser", 0, 0)
                    Config.log("Cleared forced density (restored native tablet density)")
                }
            }
        } catch (t: Throwable) {
            Config.logError("applyDexDisplayDensity(enteringDex=$enteringDex) error", t)
        }
    }

    private fun loadSamsungSharpSans(context: Context): Typeface {
        return try {
            val modCtx = context.createPackageContext(
                Config.MODULE_PACKAGE,
                Context.CONTEXT_IGNORE_SECURITY
            )
            Typeface.createFromAsset(modCtx.assets, "fonts/SamsungSharpSans-Bold.ttf")
        } catch (t: Throwable) {
            Config.logError("Could not load SamsungSharpSans-Bold.ttf from module assets", t)
            Typeface.DEFAULT_BOLD
        }
    }

    private fun forceStopLauncher(context: Context) {
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                XposedHelpers.callMethod(am, "forceStopPackage", Config.LAUNCHER_PACKAGE)
                Config.log("Force-stopped ${Config.LAUNCHER_PACKAGE} via SystemUI")
            }
        } catch (t: Throwable) {
            Config.logError("Failed force-stopping launcher via SystemUI", t)
        }
    }

    private fun syncDesktopWindowingState(wantEnabled: Boolean) {
        try {
            val dtc = desktopTasksControllerRef?.get() ?: return
            val mainExec = XposedHelpers.getObjectField(dtc, "mainExecutor") ?: return
            val task = Runnable {
                try {
                    var isCurrentlyInDesk: Boolean? = null
                    try {
                        val userRepos = XposedHelpers.getObjectField(dtc, "userRepositories")
                        val currentRepo = XposedHelpers.callMethod(userRepos, "getCurrent")
                        val activeDeskId = XposedHelpers.callMethod(currentRepo, "getActiveDeskId", 0)
                        isCurrentlyInDesk = activeDeskId != null
                    } catch (_: Throwable) {
                    }

                    if (isCurrentlyInDesk == null || isCurrentlyInDesk != wantEnabled) {
                        XposedHelpers.callMethod(dtc, "switchLastUsedDesktopMode")
                        Config.log("Invoked DesktopTasksController.switchLastUsedDesktopMode() directly (wantEnabled=$wantEnabled)")
                    }
                } catch (t: Throwable) {
                    Config.logError("switchLastUsedDesktopMode execution error", t)
                }
            }
            XposedHelpers.callMethod(mainExec, "execute", task)
        } catch (t: Throwable) {
            Config.logError("syncDesktopWindowingState error", t)
        }
    }
}
