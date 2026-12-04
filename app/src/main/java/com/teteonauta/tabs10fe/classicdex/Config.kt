package com.teteonauta.tabs10fe.classicdex

import android.app.AndroidAppHelper
import android.content.Context
import android.provider.Settings
import de.robv.android.xposed.XposedBridge

object Config {
    const val TAG = "[TabS10FE-ClassicDeX]"
    const val MODULE_PACKAGE = "com.teteonauta.tabs10fe.classicdex"
    const val LAUNCHER_PACKAGE = "com.sec.android.app.launcher"
    const val SYSTEMUI_PACKAGE = "com.android.systemui"
    const val SETTINGS_PACKAGE = "com.android.settings"

    // Settings.Global keys readable across android, SystemUI, Launcher, Settings, and module UI
    const val KEY_ENABLED = "classic_dex_internal_enabled"
    const val KEY_HIDE_STATUS_BAR = "classic_dex_hide_top_statusbar"
    const val KEY_DESKTOP_FIRST = "classic_dex_force_desktop_first"
    const val KEY_TASKBAR_SCALE = "classic_dex_taskbar_scale" // percent: 125, 150 (default), 175
    const val KEY_SAVED_DENSITY = "classic_dex_saved_density"

    const val DEFAULT_TASKBAR_SCALE_PERCENT = 150
    const val DEX_MIN_WIDTH_DP = 952

    const val ACTION_SYNC_DEX_STATE = "com.teteonauta.tabs10fe.classicdex.ACTION_SYNC_DEX_STATE"
    const val EXTRA_ENABLED = "enabled"

    @Volatile
    var cachedEnabled: Boolean? = null

    @Volatile
    var cachedHideStatusBar: Boolean? = null

    @Volatile
    var cachedDesktopFirst: Boolean? = null

    @Volatile
    var cachedTaskbarScalePercent: Int? = null

    @Volatile
    private var lastReadMs: Long = 0L

    private const val CACHE_TTL_MS = 250L

    fun log(msg: String) {
        try {
            XposedBridge.log("$TAG $msg")
        } catch (_: Throwable) {
            android.util.Log.i("TabS10FE-ClassicDeX", msg)
        }
    }

    fun logError(msg: String, t: Throwable) {
        try {
            XposedBridge.log("$TAG ERROR: $msg -> ${t.javaClass.simpleName}: ${t.message}")
            XposedBridge.log(t)
        } catch (_: Throwable) {
            android.util.Log.e("TabS10FE-ClassicDeX", msg, t)
        }
    }

    fun invalidateCache() {
        lastReadMs = 0L
        cachedEnabled = null
        cachedHideStatusBar = null
        cachedDesktopFirst = null
        cachedTaskbarScalePercent = null
    }

    private fun resolveContext(context: Context?): Context? {
        if (context != null) return context
        return try {
            AndroidAppHelper.currentApplication()
        } catch (_: Throwable) {
            null
        }
    }

    private fun refreshIfNeeded(context: Context?) {
        val now = System.currentTimeMillis()
        if (cachedEnabled != null && (now - lastReadMs) < CACHE_TTL_MS) return
        val ctx = resolveContext(context) ?: return
        try {
            val cr = ctx.contentResolver ?: return
            cachedEnabled = Settings.Global.getInt(cr, KEY_ENABLED, 0) == 1
            cachedHideStatusBar = Settings.Global.getInt(cr, KEY_HIDE_STATUS_BAR, 1) == 1
            cachedDesktopFirst = Settings.Global.getInt(cr, KEY_DESKTOP_FIRST, 1) == 1
            cachedTaskbarScalePercent = Settings.Global.getInt(
                cr,
                KEY_TASKBAR_SCALE,
                DEFAULT_TASKBAR_SCALE_PERCENT
            ).coerceIn(100, 220)
            lastReadMs = now
        } catch (_: Throwable) {
            // Keep safe defaults
        }
    }

    fun isEnabled(context: Context? = null): Boolean {
        refreshIfNeeded(context)
        return cachedEnabled ?: false
    }

    fun isHideStatusBarEnabled(context: Context? = null): Boolean {
        refreshIfNeeded(context)
        return (cachedEnabled ?: false) && (cachedHideStatusBar ?: true)
    }

    fun isDesktopFirstEnabled(context: Context? = null): Boolean {
        refreshIfNeeded(context)
        return (cachedEnabled ?: false) && (cachedDesktopFirst ?: true)
    }

    fun getTaskbarScalePercent(context: Context? = null): Int {
        refreshIfNeeded(context)
        return cachedTaskbarScalePercent ?: DEFAULT_TASKBAR_SCALE_PERCENT
    }

    fun getTaskbarScaleMultiplier(context: Context? = null): Float {
        return getTaskbarScalePercent(context) / 100f
    }
}

object ModuleStatus {
    fun isModuleActive(): Boolean = false
}
