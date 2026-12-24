package com.coloros.shield

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

/**
 * 4x1 compact single-row quick-lock bar for the priority group with 2 big custom buttons + Khác.
 */
class ShieldQuickLockBarWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ShieldWidgetUpdater.updateQuickLockBarWidgets(context, appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ShieldWidgetUpdater.handleAction(context, intent)) {
            super.onReceive(context, intent)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        PrefsManager.getInstance(context).removeQuickLockBarGroupIds(appWidgetIds)
    }
}

/**
 * 4x3 quick-lock widget: lists up to 3 groups with 2 big custom Detox buttons + Khác.
 */
class ShieldQuickLockWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ShieldWidgetUpdater.updateQuickLockWidgets(context, appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ShieldWidgetUpdater.handleAction(context, intent)) {
            super.onReceive(context, intent)
        }
    }
}

/**
 * 4x4 large quick-lock dashboard showing up to 5 groups with 2 big custom Detox buttons + Khác.
 */
class ShieldQuickLockLargeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ShieldWidgetUpdater.updateQuickLockLargeWidgets(context, appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ShieldWidgetUpdater.handleAction(context, intent)) {
            super.onReceive(context, intent)
        }
    }
}
