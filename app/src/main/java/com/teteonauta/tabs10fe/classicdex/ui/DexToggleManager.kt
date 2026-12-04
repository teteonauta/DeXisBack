package com.teteonauta.tabs10fe.classicdex.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.teteonauta.tabs10fe.classicdex.Config
import com.teteonauta.tabs10fe.classicdex.hooks.SystemUiDesktopHook

/**
 * Coordinates DeX Clássico mode switches via SystemUI's privileged broadcast receiver
 * (WRITE_SECURE_SETTINGS + FORCE_STOP_PACKAGES), requiring ZERO su binary access.
 */
object DexToggleManager {

    fun isEnabled(context: Context): Boolean {
        return try {
            Settings.Global.getInt(context.contentResolver, Config.KEY_ENABLED, 0) == 1
        } catch (_: Throwable) {
            false
        }
    }

    fun isHideStatusBar(context: Context): Boolean {
        return try {
            Settings.Global.getInt(context.contentResolver, Config.KEY_HIDE_STATUS_BAR, 1) == 1
        } catch (_: Throwable) {
            true
        }
    }

    fun isDesktopFirst(context: Context): Boolean {
        return try {
            Settings.Global.getInt(context.contentResolver, Config.KEY_DESKTOP_FIRST, 1) == 1
        } catch (_: Throwable) {
            true
        }
    }

    fun getTaskbarScalePercent(context: Context): Int {
        return try {
            Settings.Global.getInt(
                context.contentResolver,
                Config.KEY_TASKBAR_SCALE,
                Config.DEFAULT_TASKBAR_SCALE_PERCENT
            )
        } catch (_: Throwable) {
            Config.DEFAULT_TASKBAR_SCALE_PERCENT
        }
    }

    fun setGlobalInt(context: Context, key: String, value: Int, reloadLauncher: Boolean = false) {
        try {
            val intent = Intent(Config.ACTION_SYNC_DEX_STATE).apply {
                setPackage(Config.SYSTEMUI_PACKAGE)
                putExtra(SystemUiDesktopHook.EXTRA_PREF_KEY, key)
                putExtra(SystemUiDesktopHook.EXTRA_PREF_VALUE, value)
                putExtra(SystemUiDesktopHook.EXTRA_RELOAD_LAUNCHER, reloadLauncher)
            }
            context.sendBroadcast(intent)
        } catch (t: Throwable) {
            Config.logError("Failed broadcasting pref update $key=$value", t)
        }
    }

    fun applyModeSwitch(context: Context, enable: Boolean, playAnimation: Boolean = false) {
        val hideBar = isHideStatusBar(context)
        val desktopFirst = isDesktopFirst(context)

        try {
            val intent = Intent(Config.ACTION_SYNC_DEX_STATE).apply {
                setPackage(Config.SYSTEMUI_PACKAGE)
                putExtra(Config.EXTRA_ENABLED, enable)
                putExtra(SystemUiDesktopHook.EXTRA_HIDE_STATUS_BAR, hideBar)
                putExtra(SystemUiDesktopHook.EXTRA_DESKTOP_FIRST, desktopFirst)
                putExtra(SystemUiDesktopHook.EXTRA_RELOAD_LAUNCHER, true)
                putExtra(SystemUiDesktopHook.EXTRA_PLAY_ANIMATION, playAnimation)
            }
            context.sendBroadcast(intent)
        } catch (t: Throwable) {
            Config.logError("Failed sending ACTION_SYNC_DEX_STATE", t)
        }
    }

    fun goHome(context: Context) {
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            context.startActivity(homeIntent)
        } catch (t: Throwable) {
            Config.logError("Failed starting HOME intent", t)
        }
    }
}
