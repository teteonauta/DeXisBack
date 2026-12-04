package com.teteonauta.tabs10fe.classicdex

import com.teteonauta.tabs10fe.classicdex.hooks.LauncherDexSpaceHook
import com.teteonauta.tabs10fe.classicdex.hooks.SettingsDexHook
import com.teteonauta.tabs10fe.classicdex.hooks.SystemServerDexHook
import com.teteonauta.tabs10fe.classicdex.hooks.SystemUiDesktopHook
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class MainHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        when (lpparam.packageName) {
            Config.MODULE_PACKAGE -> hookSelfStatus(lpparam)
            Config.LAUNCHER_PACKAGE -> {
                Config.log("Loaded in ${lpparam.packageName} (process=${lpparam.processName})")
                LauncherDexSpaceHook.hook(lpparam)
            }
            Config.SYSTEMUI_PACKAGE -> {
                Config.log("Loaded in ${lpparam.packageName} (process=${lpparam.processName})")
                SystemUiDesktopHook.hook(lpparam)
            }
            Config.SETTINGS_PACKAGE -> {
                Config.log("Loaded in ${lpparam.packageName}")
                SettingsDexHook.hook(lpparam)
            }
            "android" -> {
                Config.log("Loaded in system_server (android)")
                SystemServerDexHook.hook(lpparam)
            }
        }
    }

    private fun hookSelfStatus(lpparam: XC_LoadPackage.LoadPackageParam) {
        try {
            val statusClass = XposedHelpers.findClassIfExists(
                "com.teteonauta.tabs10fe.classicdex.ModuleStatus",
                lpparam.classLoader
            ) ?: return
            XposedHelpers.findAndHookMethod(
                statusClass,
                "isModuleActive",
                XC_MethodReplacement.returnConstant(true)
            )
        } catch (t: Throwable) {
            Config.logError("Failed to hook self ModuleStatus", t)
        }
    }
}
