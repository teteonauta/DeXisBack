package com.teteonauta.tabs10fe.classicdex.hooks

import android.content.Context
import android.database.ContentObserver
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.teteonauta.tabs10fe.classicdex.Config
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ultra-safe, lock-free hooks for system_server (android):
 * 1. Keeps SemFloatingFeature desktop windowing flag enabled.
 * 2. Tracks classic_dex_internal_enabled + classic_dex_hide_top_statusbar via a background
 *    ContentObserver into a volatile boolean (ZERO Binder IPC inside WindowManagerGlobalLock).
 * 3. Zeroes outInsets.top in WindowManagerService.getOverrideStableInsetsLocked(0, outInsets)
 *    when top StatusBar is hidden, preventing TaskFragment.resolveOverrideConfiguration() from
 *    shifting maximized/freeform windows down by +53px (which caused BOTH the 53px top gap AND
 *    the 53px bottom clipping into DexTaskbarWindow).
 */
object SystemServerDexHook {

    @Volatile
    private var hideStatusBarInServer: Boolean = false

    private val observerRegistered = AtomicBoolean(false)

    fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        hookFloatingFeature(cl)
        hookWindowManagerStableInsets(cl)
    }

    private fun hookFloatingFeature(cl: ClassLoader) {
        try {
            val ffClass = XposedHelpers.findClassIfExists(
                "com.samsung.android.feature.SemFloatingFeature",
                cl
            )
            if (ffClass != null) {
                XposedHelpers.findAndHookMethod(
                    ffClass,
                    "getBoolean",
                    String::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val tag = param.args[0] as? String ?: return
                            if (tag == "SEC_FLOATING_FEATURE_COMMON_SUPPORT_DESKTOP_WINDOWING") {
                                param.result = true
                            }
                        }
                    }
                )
                Config.log("Hooked SemFloatingFeature.getBoolean(String) in system_server")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook SemFloatingFeature in system_server", t)
        }
    }

    private fun hookWindowManagerStableInsets(cl: ClassLoader) {
        try {
            val wmsClass = XposedHelpers.findClassIfExists(
                "com.android.server.wm.WindowManagerService",
                cl
            ) ?: return

            XposedHelpers.findAndHookMethod(
                wmsClass,
                "systemReady",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val ctx = XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context
                                ?: return
                            registerServerSettingsObserver(ctx)
                        } catch (t: Throwable) {
                            Config.logError("WindowManagerService.systemReady hook error", t)
                        }
                    }
                }
            )

            // Called under WindowManagerGlobalLock by TaskFragment.resolveOverrideConfiguration()
            // and ActivityRecord.resolveOverrideConfiguration(). Strictly lock-free volatile check!
            XposedHelpers.findAndHookMethod(
                wmsClass,
                "getOverrideStableInsetsLocked",
                Int::class.javaPrimitiveType,
                Rect::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!hideStatusBarInServer) return
                        val displayId = param.args[0] as? Int ?: return
                        if (displayId != 0) return
                        val outInsets = param.args[1] as? Rect ?: return
                        if (outInsets.top != 0) {
                            outInsets.top = 0
                        }
                    }
                }
            )
            Config.log("Hooked WindowManagerService.getOverrideStableInsetsLocked() in system_server")
        } catch (t: Throwable) {
            Config.logError("Failed to hook WindowManagerService in system_server", t)
        }
    }

    private fun registerServerSettingsObserver(ctx: Context) {
        if (!observerRegistered.compareAndSet(false, true)) return
        val handler = Handler(Looper.getMainLooper())
        handler.post {
            try {
                refreshHideStatusBarFlag(ctx)
                val observer = object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        refreshHideStatusBarFlag(ctx)
                    }
                }
                val cr = ctx.contentResolver
                cr.registerContentObserver(
                    Settings.Global.getUriFor(Config.KEY_ENABLED),
                    false,
                    observer
                )
                cr.registerContentObserver(
                    Settings.Global.getUriFor(Config.KEY_HIDE_STATUS_BAR),
                    false,
                    observer
                )
                Config.log("Registered lock-free Settings.Global observer in system_server")
            } catch (t: Throwable) {
                observerRegistered.set(false)
                Config.logError("Failed registering Settings.Global observer in system_server", t)
            }
        }
    }

    private fun refreshHideStatusBarFlag(ctx: Context) {
        try {
            val cr = ctx.contentResolver ?: return
            val enabled = Settings.Global.getInt(cr, Config.KEY_ENABLED, 0) == 1
            val hideBar = Settings.Global.getInt(cr, Config.KEY_HIDE_STATUS_BAR, 1) == 1
            val next = enabled && hideBar
            if (hideStatusBarInServer != next) {
                hideStatusBarInServer = next
                Config.log("system_server hideStatusBarInServer=$next")
            }
        } catch (t: Throwable) {
            Config.logError("system_server refreshHideStatusBarFlag error", t)
        }
    }
}
