package com.teteonauta.tabs10fe.classicdex.ui

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings Tile named "DeX Clássico".
 * Tapping switches Display#0 cleanly between Tablet Mode and PC-style DeX with transition animation.
 */
class ClassicDexTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val currentlyEnabled = DexToggleManager.isEnabled(this)
        val targetEnabled = !currentlyEnabled

        qsTile?.apply {
            state = if (targetEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (targetEnabled) "Ativado" else "Desativado"
            updateTile()
        }

        // SystemUI renders the always-fullscreen SamsungSharpSans transition overlay
        // and collapses the Quick Settings panel cleanly behind the black scrim.
        DexToggleManager.applyModeSwitch(this, targetEnabled, playAnimation = true)
    }

    private fun refreshTileState() {
        val enabled = DexToggleManager.isEnabled(this)
        qsTile?.apply {
            label = "DeX Clássico"
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (enabled) "Ativado" else "Desativado"
            updateTile()
        }
    }
}
