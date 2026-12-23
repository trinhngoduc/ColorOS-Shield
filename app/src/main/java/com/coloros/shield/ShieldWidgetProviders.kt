package com.coloros.shield

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

/**
 * 2x2 dark atmospheric focus card: status badge, turn-backs, streak, and safe quick-resume.
 */
class ShieldCompactWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ShieldWidgetUpdater.updateCompactWidgets(context, appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ShieldWidgetUpdater.handleAction(context, intent)) {
            super.onReceive(context, intent)
        }
    }
}

/**
 * 4x2 wide status & KPI dashboard with instant session lock / quick-resume button.
 */
class ShieldStatusWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ShieldWidgetUpdater.updateStatusWidgets(context, appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ShieldWidgetUpdater.handleAction(context, intent)) {
            super.onReceive(context, intent)
        }
    }
}

/**
 * 4x2 top protected groups snapshot showing live status and current time windows.
 */
class ShieldGroupsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ShieldWidgetUpdater.updateGroupsWidgets(context, appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ShieldWidgetUpdater.handleAction(context, intent)) {
            super.onReceive(context, intent)
        }
    }
}

/**
 * 4x3 quick-lock widget: lists groups with 1-tap Detox duration buttons (30p / 1g / 2g / 4g / Khác).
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
 * 2x1 ultra-compact shield status bar.
 */
class ShieldMiniWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ShieldWidgetUpdater.updateMiniWidgets(context, appWidgetManager)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!ShieldWidgetUpdater.handleAction(context, intent)) {
            super.onReceive(context, intent)
        }
    }
}

/**
 * 4x1 compact single-row quick-lock bar using the user's 4 custom duration buttons.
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
}

/**
 * 4x4 large quick-lock dashboard showing up to 5 groups with the user's 4 custom duration buttons.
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
