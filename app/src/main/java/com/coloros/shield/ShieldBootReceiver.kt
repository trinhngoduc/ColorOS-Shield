package com.coloros.shield

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Khởi động lại UsageStatsBlockerService sau khi khởi động lại máy hoặc cập nhật app
 * (chỉ khi người dùng đang chọn chế độ Không cần Trợ năng).
 */
class ShieldBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            UsageStatsBlockerService.syncState(context)
            ShieldWidgetUpdater.requestRefresh(context)
        }
    }
}
