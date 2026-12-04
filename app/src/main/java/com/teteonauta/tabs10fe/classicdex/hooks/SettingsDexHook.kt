package com.teteonauta.tabs10fe.classicdex.hooks

import android.content.Context
import com.teteonauta.tabs10fe.classicdex.Config
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Hooks com.android.settings (SecSettings.apk) on One UI 9:
 * - Unlocks Desktop Experience Developer Options (isDesktopModeDevOptionSupported / canShowDesktopExperienceDevOption).
 * - Ensures ExternalDisplayUtils.isInternalDexSupportedInDevice() returns true.
 */
object SettingsDexHook {

    fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        // 1. DesktopStateImpl in SecSettings
        try {
            val desktopStateClass = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.shared.desktopmode.DesktopStateImpl",
                cl
            )
            if (desktopStateClass != null) {
                XposedBridge.hookAllConstructors(desktopStateClass, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            XposedHelpers.setBooleanField(param.thisObject, "isDesktopModeDevOptionSupported", true)
                            XposedHelpers.setBooleanField(param.thisObject, "canShowDesktopExperienceDevOption", true)
                            XposedHelpers.setBooleanField(param.thisObject, "canInternalDisplayHostDesktops", true)
                        } catch (t: Throwable) {
                            Config.logError("Failed setting DesktopStateImpl fields in Settings", t)
                        }
                    }
                })
                Config.log("Hooked DesktopStateImpl in Settings")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook DesktopStateImpl in Settings", t)
        }

        // 2. ExternalDisplayUtils.isInternalDexSupportedInDevice(Context)
        try {
            val utilsClass = XposedHelpers.findClassIfExists(
                "com.samsung.android.settings.desktop.ExternalDisplayUtils",
                cl
            )
            if (utilsClass != null) {
                XposedHelpers.findAndHookMethod(
                    utilsClass,
                    "isInternalDexSupportedInDevice",
                    Context::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            param.result = true
                        }
                    }
                )
                Config.log("Hooked ExternalDisplayUtils.isInternalDexSupportedInDevice()")
            }
        } catch (t: Throwable) {
            Config.logError("Failed to hook ExternalDisplayUtils", t)
        }
    }
}
