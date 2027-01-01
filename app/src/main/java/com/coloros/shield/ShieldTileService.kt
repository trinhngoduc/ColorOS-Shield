package com.coloros.shield

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class ShieldTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = PrefsManager.getInstance(applicationContext)
        prefs.clearExpiredEmergencyBreak()
        val hasDetox = prefs.hasActiveDetoxGroup()
        val emergencyActive = prefs.isEmergencyBreakActiveNow()
        val emergencyCoversDetox = emergencyActive && prefs.getEmergencyBreakConfig().allowDuringDetox
        val currentlyActive = (hasDetox && !emergencyCoversDetox) ||
            (prefs.isBlockingEnabled() && !prefs.isPaused() && !emergencyActive)
        if (!currentlyActive) {
            // Bật bảo vệ (hoặc kết thúc nghỉ khẩn cấp sớm): cho phép 1 chạm ngay lập tức!
            if (emergencyActive) {
                prefs.endEmergencyBreakEarly()
            }
            prefs.setBlockingEnabled(true)
            prefs.resumeNow()
            UsageStatsBlockerService.syncState(applicationContext)
            updateTileState()
        } else {
            // Tắt / tạm nghỉ: bắt buộc mở app đi qua Khóa ma sát (hoặc báo đang Detox)!
            val openApp = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_FRICTION_PAUSE, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this,
                        101,
                        openApp,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(openApp)
            }
        }
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val prefs = PrefsManager.getInstance(applicationContext)
        prefs.clearExpiredEmergencyBreak()
        val hasDetox = prefs.hasActiveDetoxGroup()
        val enabled = prefs.isBlockingEnabled()
        val paused = prefs.isPaused()
        val emergencyActive = prefs.isEmergencyBreakActiveNow()
        val emergencyCoversDetox = emergencyActive && prefs.getEmergencyBreakConfig().allowDuringDetox
        val active = (hasDetox && !emergencyCoversDetox) || (enabled && !paused && !emergencyActive)

        tile.label = getString(R.string.tile_label)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                emergencyActive -> getString(R.string.tile_subtitle_emergency)
                hasDetox -> getString(R.string.tile_subtitle_detox)
                !enabled -> getString(R.string.tile_subtitle_off)
                paused -> getString(R.string.tile_subtitle_paused)
                else -> getString(R.string.tile_subtitle_on)
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestTileRefresh(context: Context) {
            try {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, ShieldTileService::class.java)
                )
            } catch (_: Exception) {
                // Thiết bị/hệ thống có thể từ chối khi Tile chưa được ghim.
            }
        }
    }
}
