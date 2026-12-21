package com.coloros.shield

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings Tile giúp bật/tắt ColorOS Shield trực tiếp trên Trung tâm điều khiển.
 */
class ShieldTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = PrefsManager.getInstance(applicationContext)
        val currentlyEnabled = prefs.isBlockingEnabled() && !prefs.isPaused()
        prefs.setBlockingEnabled(!currentlyEnabled)
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val prefs = PrefsManager.getInstance(applicationContext)
        val active = prefs.isBlockingActiveNow()
        val enabled = prefs.isBlockingEnabled()
        val paused = prefs.isPaused()

        tile.label = getString(R.string.tile_label)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !enabled -> getString(R.string.tile_subtitle_off)
                paused -> getString(R.string.tile_subtitle_paused)
                active -> getString(R.string.tile_subtitle_on)
                else -> getString(R.string.tile_subtitle_schedule_wait)
            }
        }
        tile.updateTile()
    }
}
