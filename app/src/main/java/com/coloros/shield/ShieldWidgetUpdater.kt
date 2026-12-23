package com.coloros.shield

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Renders and updates all 3 ColorOS Shield home screen widgets using RemoteViews.
 * Zero polling drain: updates only on state change, user action, boot, or OS 30-min cadence.
 */
object ShieldWidgetUpdater {

    const val ACTION_RESUME_NOW = "com.coloros.shield.widget.ACTION_RESUME_NOW"
    const val ACTION_LOCK_SESSION = "com.coloros.shield.widget.ACTION_LOCK_SESSION"
    const val ACTION_QUICK_LOCK_GROUP = "com.coloros.shield.widget.ACTION_QUICK_LOCK_GROUP"
    const val ACTION_REFRESH = "com.coloros.shield.widget.ACTION_REFRESH"
    const val EXTRA_PACKAGE_NAME = "extra_widget_package_name"
    const val EXTRA_GROUP_ID = "extra_widget_group_id"
    const val EXTRA_DURATION_MINUTES = "extra_widget_duration_minutes"

    private const val REQ_OPEN_OVERVIEW = 2101
    private const val REQ_OPEN_GROUPS = 2102
    private const val REQ_RESUME_NOW = 2103
    private const val REQ_LOCK_SESSION = 2104
    private const val REQ_QUICK_LOCK_BASE = 3000
    private const val REQ_QUICK_LOCK_DIALOG_BASE = 3500
    private const val REQ_QUICK_LOCK_PICKER = 3600
    private const val REQ_QUICK_LOCK_EDIT_PRESETS = 3610
    private const val REQ_QL_BAR_BASE = 3700
    private const val REQ_QL_BAR_DIALOG = 3750
    private const val REQ_QL_LARGE_BASE = 4000
    private const val REQ_QL_LARGE_DIALOG_BASE = 4500

    fun requestRefresh(context: Context) {
        try {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx) ?: return
            val hasMini = manager.getAppWidgetIds(ComponentName(appCtx, ShieldMiniWidgetProvider::class.java)).isNotEmpty()
            val hasCompact = manager.getAppWidgetIds(ComponentName(appCtx, ShieldCompactWidgetProvider::class.java)).isNotEmpty()
            val hasStatus = manager.getAppWidgetIds(ComponentName(appCtx, ShieldStatusWidgetProvider::class.java)).isNotEmpty()
            val hasGroups = manager.getAppWidgetIds(ComponentName(appCtx, ShieldGroupsWidgetProvider::class.java)).isNotEmpty()
            val hasQuickLock = manager.getAppWidgetIds(ComponentName(appCtx, ShieldQuickLockWidgetProvider::class.java)).isNotEmpty()
            val hasQuickLockBar = manager.getAppWidgetIds(ComponentName(appCtx, ShieldQuickLockBarWidgetProvider::class.java)).isNotEmpty()
            val hasQuickLockLarge = manager.getAppWidgetIds(ComponentName(appCtx, ShieldQuickLockLargeWidgetProvider::class.java)).isNotEmpty()
            if (!hasMini && !hasCompact && !hasStatus && !hasGroups && !hasQuickLock && !hasQuickLockBar && !hasQuickLockLarge) return

            val snapshot = readSnapshot(appCtx)
            if (hasMini) updateMiniWidgets(appCtx, manager, snapshot)
            if (hasCompact) updateCompactWidgets(appCtx, manager, snapshot)
            if (hasStatus) updateStatusWidgets(appCtx, manager, snapshot)
            if (hasGroups) updateGroupsWidgets(appCtx, manager, snapshot)
            if (hasQuickLock) updateQuickLockWidgets(appCtx, manager, snapshot)
            if (hasQuickLockBar) updateQuickLockBarWidgets(appCtx, manager, snapshot)
            if (hasQuickLockLarge) updateQuickLockLargeWidgets(appCtx, manager, snapshot)
        } catch (_: Exception) {
            // Safe no-op in non-launcher or test environments.
        }
    }

    fun handleAction(context: Context, intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        val appCtx = context.applicationContext
        val prefs = PrefsManager.getInstance(appCtx)
        return when (action) {
            ACTION_RESUME_NOW -> {
                // Only resume/enable is allowed in 1 tap. Disabling always requires opening the app + friction.
                prefs.setBlockingEnabled(true)
                prefs.resumeNow()
                UsageStatsBlockerService.syncState(appCtx)
                requestRefresh(appCtx)
                Toast.makeText(appCtx, R.string.toast_resumed, Toast.LENGTH_SHORT).show()
                true
            }
            ACTION_LOCK_SESSION -> {
                val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME)
                if (!pkg.isNullOrBlank()) {
                    val refund = prefs.revokeTimedSession(pkg)
                    UsageStatsBlockerService.syncState(appCtx)
                    val msg = if (refund > 0) {
                        appCtx.getString(R.string.toast_locked_now_refund, refund)
                    } else {
                        appCtx.getString(R.string.toast_locked_now)
                    }
                    Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                }
                requestRefresh(appCtx)
                true
            }
            ACTION_QUICK_LOCK_GROUP -> {
                val groupId = intent.getStringExtra(EXTRA_GROUP_ID)
                val minutes = intent.getIntExtra(EXTRA_DURATION_MINUTES, 0)
                if (!groupId.isNullOrBlank() && minutes > 0) {
                    val msg = commitQuickLock(appCtx, groupId, minutes * 60_000L)
                    if (msg != null) {
                        Toast.makeText(appCtx, msg, Toast.LENGTH_LONG).show()
                    }
                }
                true
            }
            ACTION_REFRESH -> {
                requestRefresh(appCtx)
                true
            }
            else -> false
        }
    }

    fun commitQuickLock(context: Context, groupId: String, durationMs: Long): String? {
        val appCtx = context.applicationContext
        val prefs = PrefsManager.getInstance(appCtx)
        val nowMs = System.currentTimeMillis()
        val currentGroups = prefs.getAppGroups()
        val target = currentGroups.firstOrNull { it.id == groupId } ?: return null
        val result = WidgetStateBuilder.applyQuickLock(target, durationMs, nowMs)
        val updatedList = currentGroups.map { if (it.id == groupId) result.updatedGroup else it }
        prefs.setBlockingEnabled(true)
        prefs.saveAppGroups(updatedList)
        prefs.revokeTimedSessionsForPackages(target.packages, nowMs)
        val addedLabel = GroupTimerHelper.formatRemainingDuration(durationMs)
        val totalLabel = GroupTimerHelper.formatRemainingDuration(result.newRemainingMs)
        prefs.recordLogEvent(
            type = "FRICTION",
            packageName = appCtx.packageName,
            label = if (result.wasAlreadyDetox) "Gia hạn Detox: ${target.name}" else "Khóa nhanh: ${target.name}",
            minutes = ((durationMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1),
            nowMs = nowMs,
            reason = "Tiện ích màn hình chính"
        )
        UsageStatsBlockerService.syncState(appCtx)
        requestRefresh(appCtx)
        return if (result.wasAlreadyDetox) {
            appCtx.getString(R.string.toast_quick_lock_extended, target.name, addedLabel, totalLabel)
        } else {
            appCtx.getString(R.string.toast_quick_lock_started, target.name, totalLabel)
        }
    }

    fun updateCompactWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldCompactWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val bgRes = when (snapshot.tone) {
            WidgetShieldTone.OFF -> R.drawable.bg_hero_off
            WidgetShieldTone.PAUSED -> R.drawable.bg_hero_paused
            WidgetShieldTone.DETOX, WidgetShieldTone.STRICT -> R.drawable.bg_hero_strict
            WidgetShieldTone.ACTIVE -> R.drawable.bg_widget_hero_active
        }

        val openAppPi = openTabPendingIntent(context, REQ_OPEN_OVERVIEW, MainActivity.TAB_OVERVIEW)
        val actionPi = if (snapshot.canQuickResume) {
            broadcastPendingIntent(context, REQ_RESUME_NOW, ACTION_RESUME_NOW)
        } else {
            openAppPi
        }

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_shield_compact)
            rv.setInt(R.id.widgetCompactRoot, "setBackgroundResource", bgRes)
            rv.setTextViewText(R.id.tvCompactBadge, snapshot.compactBadgeText)
            rv.setTextViewText(R.id.tvCompactHeroValue, snapshot.turnBacksToday.toString())
            rv.setTextViewText(R.id.tvCompactHeroLabel, context.getString(R.string.widget_compact_turnbacks_label))
            rv.setTextViewText(
                R.id.tvCompactStreak,
                context.getString(R.string.widget_compact_streak, snapshot.streakDays)
            )
            rv.setTextViewText(R.id.tvCompactAction, snapshot.compactActionText)
            rv.setOnClickPendingIntent(R.id.widgetCompactRoot, openAppPi)
            rv.setOnClickPendingIntent(R.id.tvCompactAction, actionPi)
            manager.updateAppWidget(id, rv)
        }
    }

    fun updateStatusWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldStatusWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val (badgeBg, badgeColor) = badgeStyleForTone(context, snapshot.tone)
        val openAppPi = openTabPendingIntent(context, REQ_OPEN_OVERVIEW, MainActivity.TAB_OVERVIEW)

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_shield_status)
            rv.setTextViewText(R.id.tvStatusWidgetBadge, snapshot.statusBadgeText)
            rv.setInt(R.id.tvStatusWidgetBadge, "setBackgroundResource", badgeBg)
            rv.setTextColor(R.id.tvStatusWidgetBadge, badgeColor)

            rv.setTextViewText(R.id.tvStatusTurnBacks, snapshot.turnBacksToday.toString())
            rv.setTextViewText(
                R.id.tvStatusStreak,
                context.getString(R.string.stat_days_value, snapshot.streakDays)
            )
            rv.setTextViewText(
                R.id.tvStatusMinutes,
                context.getString(R.string.stat_minutes_value, snapshot.minutesUsedToday)
            )
            rv.setTextViewText(R.id.tvStatusFooterText, snapshot.footerText)

            val activeSession = snapshot.activeSession
            when {
                activeSession != null -> {
                    rv.setViewVisibility(R.id.btnStatusWidgetAction, View.VISIBLE)
                    rv.setTextViewText(R.id.btnStatusWidgetAction, context.getString(R.string.btn_lock_now))
                    rv.setInt(R.id.btnStatusWidgetAction, "setBackgroundResource", R.drawable.bg_widget_pill_lock)
                    rv.setOnClickPendingIntent(
                        R.id.btnStatusWidgetAction,
                        broadcastPendingIntent(
                            context,
                            REQ_LOCK_SESSION,
                            ACTION_LOCK_SESSION,
                            activeSession.packageName
                        )
                    )
                }
                snapshot.canQuickResume -> {
                    rv.setViewVisibility(R.id.btnStatusWidgetAction, View.VISIBLE)
                    rv.setTextViewText(R.id.btnStatusWidgetAction, context.getString(R.string.widget_btn_resume_short))
                    rv.setInt(R.id.btnStatusWidgetAction, "setBackgroundResource", R.drawable.bg_widget_pill_indigo)
                    rv.setOnClickPendingIntent(
                        R.id.btnStatusWidgetAction,
                        broadcastPendingIntent(context, REQ_RESUME_NOW, ACTION_RESUME_NOW)
                    )
                }
                else -> {
                    rv.setViewVisibility(R.id.btnStatusWidgetAction, View.GONE)
                }
            }

            rv.setOnClickPendingIntent(R.id.widgetStatusRoot, openAppPi)
            manager.updateAppWidget(id, rv)
        }
    }

    fun updateGroupsWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldGroupsWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val openGroupsPi = openTabPendingIntent(context, REQ_OPEN_GROUPS, MainActivity.TAB_GROUPS)

        val rowIds = intArrayOf(R.id.rowWidgetGroup1, R.id.rowWidgetGroup2, R.id.rowWidgetGroup3)
        val dotIds = intArrayOf(R.id.dotWidgetGroup1, R.id.dotWidgetGroup2, R.id.dotWidgetGroup3)
        val nameIds = intArrayOf(R.id.tvWidgetGroupName1, R.id.tvWidgetGroupName2, R.id.tvWidgetGroupName3)
        val timeIds = intArrayOf(R.id.tvWidgetGroupTime1, R.id.tvWidgetGroupTime2, R.id.tvWidgetGroupTime3)
        val statusIds = intArrayOf(R.id.tvWidgetGroupStatus1, R.id.tvWidgetGroupStatus2, R.id.tvWidgetGroupStatus3)

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_shield_groups)
            if (snapshot.hiddenGroupsCount > 0) {
                rv.setViewVisibility(R.id.tvGroupsWidgetMore, View.VISIBLE)
                rv.setTextViewText(
                    R.id.tvGroupsWidgetMore,
                    context.getString(R.string.widget_groups_more, snapshot.hiddenGroupsCount)
                )
            } else {
                rv.setViewVisibility(R.id.tvGroupsWidgetMore, View.GONE)
            }

            if (snapshot.topGroups.isEmpty()) {
                rv.setViewVisibility(R.id.tvWidgetGroupsEmpty, View.VISIBLE)
                for (rowId in rowIds) rv.setViewVisibility(rowId, View.GONE)
            } else {
                rv.setViewVisibility(R.id.tvWidgetGroupsEmpty, View.GONE)
                for (i in 0 until WidgetStateBuilder.MAX_WIDGET_GROUPS) {
                    val item = snapshot.topGroups.getOrNull(i)
                    if (item == null) {
                        rv.setViewVisibility(rowIds[i], View.GONE)
                    } else {
                        rv.setViewVisibility(rowIds[i], View.VISIBLE)
                        rv.setImageViewResource(dotIds[i], dotDrawableForKey(item.colorKey))
                        rv.setTextViewText(nameIds[i], item.name)
                        rv.setTextColor(
                            nameIds[i],
                            ContextCompat.getColor(
                                context,
                                if (item.isMuted) R.color.text_secondary else R.color.text_primary
                            )
                        )
                        rv.setTextViewText(timeIds[i], item.timeText)
                        rv.setTextViewText(statusIds[i], item.statusText)
                        val (pillBg, pillTextColor) = badgeStyleForTone(context, item.tone)
                        rv.setInt(statusIds[i], "setBackgroundResource", pillBg)
                        rv.setTextColor(statusIds[i], pillTextColor)
                    }
                }
            }

            rv.setOnClickPendingIntent(R.id.widgetGroupsRoot, openGroupsPi)
            manager.updateAppWidget(id, rv)
        }
    }

    fun updateMiniWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldMiniWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val bgRes = when (snapshot.tone) {
            WidgetShieldTone.OFF -> R.drawable.bg_hero_off
            WidgetShieldTone.PAUSED -> R.drawable.bg_hero_paused
            WidgetShieldTone.DETOX, WidgetShieldTone.STRICT -> R.drawable.bg_hero_strict
            WidgetShieldTone.ACTIVE -> R.drawable.bg_widget_hero_active
        }
        val openAppPi = openTabPendingIntent(context, REQ_OPEN_OVERVIEW, MainActivity.TAB_OVERVIEW)
        val resumePi = broadcastPendingIntent(context, REQ_RESUME_NOW, ACTION_RESUME_NOW)

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_shield_mini)
            rv.setInt(R.id.widgetMiniRoot, "setBackgroundResource", bgRes)
            rv.setTextViewText(R.id.tvMiniBadge, snapshot.compactBadgeText)
            val subtitle = if (snapshot.canQuickResume) {
                context.getString(R.string.widget_btn_resume_short)
            } else {
                context.getString(R.string.widget_mini_subtitle, snapshot.turnBacksToday, snapshot.streakDays)
            }
            rv.setTextViewText(R.id.tvMiniSubtitle, subtitle)
            rv.setOnClickPendingIntent(
                R.id.widgetMiniRoot,
                if (snapshot.canQuickResume) resumePi else openAppPi
            )
            manager.updateAppWidget(id, rv)
        }
    }

    fun updateQuickLockBarWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldQuickLockBarWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val presets = snapshot.quickLockPresetsMinutes
        val chipIds = intArrayOf(R.id.btnQLBar_1, R.id.btnQLBar_2, R.id.btnQLBar_3, R.id.btnQLBar_4)
        val openGroupsPi = openTabPendingIntent(context, REQ_OPEN_GROUPS, MainActivity.TAB_GROUPS)

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_shield_quick_lock_bar)
            val item = snapshot.topGroups.firstOrNull()
            if (item == null) {
                rv.setTextViewText(R.id.tvQuickLockBarName, context.getString(R.string.widget_groups_empty))
                rv.setViewVisibility(R.id.tvQuickLockBarStatus, View.GONE)
                for (chipId in chipIds) rv.setViewVisibility(chipId, View.GONE)
                rv.setViewVisibility(R.id.btnQLBar_more, View.GONE)
                rv.setOnClickPendingIntent(R.id.widgetQuickLockBarRoot, openGroupsPi)
            } else {
                rv.setImageViewResource(R.id.dotQuickLockBar, dotDrawableForKey(item.colorKey))
                rv.setTextViewText(R.id.tvQuickLockBarName, item.name)
                rv.setTextColor(
                    R.id.tvQuickLockBarName,
                    ContextCompat.getColor(
                        context,
                        if (item.isMuted) R.color.text_secondary else R.color.text_primary
                    )
                )
                rv.setViewVisibility(R.id.tvQuickLockBarStatus, View.VISIBLE)
                rv.setTextViewText(R.id.tvQuickLockBarStatus, item.statusText)
                val (pillBg, pillTextColor) = badgeStyleForTone(context, item.tone)
                rv.setInt(R.id.tvQuickLockBarStatus, "setBackgroundResource", pillBg)
                rv.setTextColor(R.id.tvQuickLockBarStatus, pillTextColor)

                val dialogPi = PendingIntent.getActivity(
                    context,
                    REQ_QL_BAR_DIALOG,
                    QuickLockGroupActivity.createIntent(context, item.id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                rv.setOnClickPendingIntent(R.id.headerQuickLockBar, dialogPi)
                rv.setViewVisibility(R.id.btnQLBar_more, View.VISIBLE)
                rv.setOnClickPendingIntent(R.id.btnQLBar_more, dialogPi)

                val chipBg = if (item.isDetoxActive) {
                    R.drawable.bg_widget_chip_extend_detox
                } else {
                    R.drawable.bg_widget_chip_quick_lock
                }
                val chipColor = ContextCompat.getColor(
                    context,
                    if (item.isDetoxActive) R.color.status_missing else R.color.accent_dark
                )
                for (slotIdx in chipIds.indices) {
                    val mins = presets.getOrElse(slotIdx) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[slotIdx] }
                    val chipId = chipIds[slotIdx]
                    rv.setViewVisibility(chipId, View.VISIBLE)
                    rv.setTextViewText(chipId, WidgetStateBuilder.formatQuickLockChipLabel(mins, item.isDetoxActive))
                    rv.setInt(chipId, "setBackgroundResource", chipBg)
                    rv.setTextColor(chipId, chipColor)
                    rv.setOnClickPendingIntent(
                        chipId,
                        quickLockBroadcastPendingIntent(
                            context,
                            REQ_QL_BAR_BASE + slotIdx,
                            item.id,
                            mins,
                            ShieldQuickLockBarWidgetProvider::class.java
                        )
                    )
                }
            }
            manager.updateAppWidget(id, rv)
        }
    }

    fun updateQuickLockWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldQuickLockWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val rowIds = intArrayOf(R.id.rowQuickLock1, R.id.rowQuickLock2, R.id.rowQuickLock3)
        val headerIds = intArrayOf(R.id.headerQuickLock1, R.id.headerQuickLock2, R.id.headerQuickLock3)
        val dotIds = intArrayOf(R.id.dotQuickLock1, R.id.dotQuickLock2, R.id.dotQuickLock3)
        val nameIds = intArrayOf(R.id.tvQuickLockName1, R.id.tvQuickLockName2, R.id.tvQuickLockName3)
        val statusIds = intArrayOf(R.id.tvQuickLockStatus1, R.id.tvQuickLockStatus2, R.id.tvQuickLockStatus3)
        val chipIds = arrayOf(
            intArrayOf(R.id.btnQL1_30m, R.id.btnQL1_1h, R.id.btnQL1_2h, R.id.btnQL1_4h),
            intArrayOf(R.id.btnQL2_30m, R.id.btnQL2_1h, R.id.btnQL2_2h, R.id.btnQL2_4h),
            intArrayOf(R.id.btnQL3_30m, R.id.btnQL3_1h, R.id.btnQL3_2h, R.id.btnQL3_4h)
        )
        val moreIds = intArrayOf(R.id.btnQL1_more, R.id.btnQL2_more, R.id.btnQL3_more)

        bindQuickLockMatrix(
            context = context,
            manager = manager,
            ids = ids,
            layoutRes = R.layout.widget_shield_quick_lock,
            rootId = R.id.widgetQuickLockRoot,
            emptyId = R.id.tvQuickLockEmpty,
            editPresetsBtnId = R.id.btnQuickLockEditPresets,
            pickGroupBtnId = R.id.btnQuickLockPickGroup,
            rowIds = rowIds,
            headerIds = headerIds,
            dotIds = dotIds,
            nameIds = nameIds,
            statusIds = statusIds,
            chipIds = chipIds,
            moreIds = moreIds,
            groups = snapshot.topGroups,
            hiddenCount = snapshot.hiddenGroupsCount,
            presets = snapshot.quickLockPresetsMinutes,
            broadcastBaseReq = REQ_QUICK_LOCK_BASE,
            dialogBaseReq = REQ_QUICK_LOCK_DIALOG_BASE,
            providerClass = ShieldQuickLockWidgetProvider::class.java
        )
    }

    fun updateQuickLockLargeWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldQuickLockLargeWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val rowIds = intArrayOf(R.id.rowQLL1, R.id.rowQLL2, R.id.rowQLL3, R.id.rowQLL4, R.id.rowQLL5)
        val headerIds = intArrayOf(R.id.headerQLL1, R.id.headerQLL2, R.id.headerQLL3, R.id.headerQLL4, R.id.headerQLL5)
        val dotIds = intArrayOf(R.id.dotQLL1, R.id.dotQLL2, R.id.dotQLL3, R.id.dotQLL4, R.id.dotQLL5)
        val nameIds = intArrayOf(R.id.tvQLLName1, R.id.tvQLLName2, R.id.tvQLLName3, R.id.tvQLLName4, R.id.tvQLLName5)
        val statusIds = intArrayOf(R.id.tvQLLStatus1, R.id.tvQLLStatus2, R.id.tvQLLStatus3, R.id.tvQLLStatus4, R.id.tvQLLStatus5)
        val chipIds = arrayOf(
            intArrayOf(R.id.btnQLL1_1, R.id.btnQLL1_2, R.id.btnQLL1_3, R.id.btnQLL1_4),
            intArrayOf(R.id.btnQLL2_1, R.id.btnQLL2_2, R.id.btnQLL2_3, R.id.btnQLL2_4),
            intArrayOf(R.id.btnQLL3_1, R.id.btnQLL3_2, R.id.btnQLL3_3, R.id.btnQLL3_4),
            intArrayOf(R.id.btnQLL4_1, R.id.btnQLL4_2, R.id.btnQLL4_3, R.id.btnQLL4_4),
            intArrayOf(R.id.btnQLL5_1, R.id.btnQLL5_2, R.id.btnQLL5_3, R.id.btnQLL5_4)
        )
        val moreIds = intArrayOf(R.id.btnQLL1_more, R.id.btnQLL2_more, R.id.btnQLL3_more, R.id.btnQLL4_more, R.id.btnQLL5_more)

        bindQuickLockMatrix(
            context = context,
            manager = manager,
            ids = ids,
            layoutRes = R.layout.widget_shield_quick_lock_large,
            rootId = R.id.widgetQuickLockLargeRoot,
            emptyId = R.id.tvQLLargeEmpty,
            editPresetsBtnId = R.id.btnQLLargeEditPresets,
            pickGroupBtnId = R.id.btnQLLargePickGroup,
            rowIds = rowIds,
            headerIds = headerIds,
            dotIds = dotIds,
            nameIds = nameIds,
            statusIds = statusIds,
            chipIds = chipIds,
            moreIds = moreIds,
            groups = snapshot.largeGroups,
            hiddenCount = snapshot.hiddenLargeGroupsCount,
            presets = snapshot.quickLockPresetsMinutes,
            broadcastBaseReq = REQ_QL_LARGE_BASE,
            dialogBaseReq = REQ_QL_LARGE_DIALOG_BASE,
            providerClass = ShieldQuickLockLargeWidgetProvider::class.java
        )
    }

    private fun bindQuickLockMatrix(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        layoutRes: Int,
        rootId: Int,
        emptyId: Int,
        editPresetsBtnId: Int,
        pickGroupBtnId: Int,
        rowIds: IntArray,
        headerIds: IntArray,
        dotIds: IntArray,
        nameIds: IntArray,
        statusIds: IntArray,
        chipIds: Array<IntArray>,
        moreIds: IntArray,
        groups: List<WidgetGroupRow>,
        hiddenCount: Int,
        presets: List<Int>,
        broadcastBaseReq: Int,
        dialogBaseReq: Int,
        providerClass: Class<*>
    ) {
        val openGroupsPi = openTabPendingIntent(context, REQ_OPEN_GROUPS, MainActivity.TAB_GROUPS)
        val pickerPi = PendingIntent.getActivity(
            context,
            REQ_QUICK_LOCK_PICKER,
            QuickLockGroupActivity.createIntent(context, null),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val editPresetsPi = PendingIntent.getActivity(
            context,
            REQ_QUICK_LOCK_EDIT_PRESETS,
            QuickLockGroupActivity.createIntent(context, null, openPresetsEditor = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        for (id in ids) {
            val rv = RemoteViews(context.packageName, layoutRes)
            rv.setOnClickPendingIntent(editPresetsBtnId, editPresetsPi)
            rv.setTextViewText(editPresetsBtnId, context.getString(R.string.widget_btn_edit_presets_short))

            if (hiddenCount > 0) {
                rv.setViewVisibility(pickGroupBtnId, View.VISIBLE)
                rv.setTextViewText(pickGroupBtnId, context.getString(R.string.widget_groups_more, hiddenCount))
                rv.setOnClickPendingIntent(pickGroupBtnId, pickerPi)
            } else if (groups.isNotEmpty()) {
                rv.setViewVisibility(pickGroupBtnId, View.VISIBLE)
                rv.setTextViewText(pickGroupBtnId, context.getString(R.string.widget_quick_lock_pick_any))
                rv.setOnClickPendingIntent(pickGroupBtnId, pickerPi)
            } else {
                rv.setViewVisibility(pickGroupBtnId, View.GONE)
            }

            if (groups.isEmpty()) {
                rv.setViewVisibility(emptyId, View.VISIBLE)
                for (rowId in rowIds) rv.setViewVisibility(rowId, View.GONE)
                rv.setOnClickPendingIntent(rootId, openGroupsPi)
            } else {
                rv.setViewVisibility(emptyId, View.GONE)
                rv.setOnClickPendingIntent(rootId, pickerPi)

                for (rowIdx in rowIds.indices) {
                    val item = groups.getOrNull(rowIdx)
                    if (item == null) {
                        rv.setViewVisibility(rowIds[rowIdx], View.GONE)
                        continue
                    }
                    rv.setViewVisibility(rowIds[rowIdx], View.VISIBLE)
                    rv.setImageViewResource(dotIds[rowIdx], dotDrawableForKey(item.colorKey))
                    rv.setTextViewText(nameIds[rowIdx], item.name)
                    rv.setTextColor(
                        nameIds[rowIdx],
                        ContextCompat.getColor(
                            context,
                            if (item.isMuted) R.color.text_secondary else R.color.text_primary
                        )
                    )
                    rv.setTextViewText(statusIds[rowIdx], item.statusText)
                    val (pillBg, pillTextColor) = badgeStyleForTone(context, item.tone)
                    rv.setInt(statusIds[rowIdx], "setBackgroundResource", pillBg)
                    rv.setTextColor(statusIds[rowIdx], pillTextColor)

                    val openGroupDialogPi = PendingIntent.getActivity(
                        context,
                        dialogBaseReq + rowIdx,
                        QuickLockGroupActivity.createIntent(context, item.id),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    rv.setOnClickPendingIntent(headerIds[rowIdx], openGroupDialogPi)
                    rv.setOnClickPendingIntent(moreIds[rowIdx], openGroupDialogPi)

                    val chipBg = if (item.isDetoxActive) {
                        R.drawable.bg_widget_chip_extend_detox
                    } else {
                        R.drawable.bg_widget_chip_quick_lock
                    }
                    val chipTextColor = ContextCompat.getColor(
                        context,
                        if (item.isDetoxActive) R.color.status_missing else R.color.accent_dark
                    )
                    for (slotIdx in chipIds[rowIdx].indices) {
                        val mins = presets.getOrElse(slotIdx) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[slotIdx] }
                        val chipId = chipIds[rowIdx][slotIdx]
                        rv.setTextViewText(chipId, WidgetStateBuilder.formatQuickLockChipLabel(mins, item.isDetoxActive))
                        rv.setInt(chipId, "setBackgroundResource", chipBg)
                        rv.setTextColor(chipId, chipTextColor)
                        rv.setOnClickPendingIntent(
                            chipId,
                            quickLockBroadcastPendingIntent(
                                context,
                                broadcastBaseReq + rowIdx * 10 + slotIdx,
                                item.id,
                                mins,
                                providerClass
                            )
                        )
                    }
                }
            }
            manager.updateAppWidget(id, rv)
        }
    }

    private fun quickLockBroadcastPendingIntent(
        context: Context,
        requestCode: Int,
        groupId: String,
        durationMinutes: Int,
        providerClass: Class<*> = ShieldQuickLockWidgetProvider::class.java
    ): PendingIntent {
        val intent = Intent(context, providerClass).apply {
            action = ACTION_QUICK_LOCK_GROUP
            putExtra(EXTRA_GROUP_ID, groupId)
            putExtra(EXTRA_DURATION_MINUTES, durationMinutes)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun requestPinWidget(context: Context, providerClass: Class<*>): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.isRequestPinAppWidgetSupported) {
            return try {
                val component = ComponentName(context, providerClass)
                manager.requestPinAppWidget(component, null, null)
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    private fun readSnapshot(context: Context): WidgetSnapshot {
        val prefs = PrefsManager.getInstance(context)
        val nowMs = System.currentTimeMillis()
        val groups = prefs.getAppGroups()
        return WidgetStateBuilder.buildSnapshot(
            blockingEnabled = prefs.isBlockingEnabled(),
            pausedUntilMs = prefs.getPausedUntilMs(),
            groups = groups,
            legacyBlockedCount = prefs.getBlockedPackages().size,
            turnBacksToday = prefs.getTodayTurnBacks(nowMs),
            streakDays = prefs.getCurrentStreakDays(),
            minutesUsedToday = prefs.getTotalMinutesUsedToday(nowMs),
            activeSessions = prefs.getActiveSessions(nowMs),
            nowMs = nowMs,
            quickLockPresetsMinutes = prefs.getQuickLockPresetsMinutes()
        )
    }

    private fun badgeStyleForTone(context: Context, tone: WidgetShieldTone): Pair<Int, Int> {
        return when (tone) {
            WidgetShieldTone.ACTIVE -> R.drawable.bg_widget_pill_soft to ContextCompat.getColor(context, R.color.accent_dark)
            WidgetShieldTone.STRICT, WidgetShieldTone.DETOX -> R.drawable.bg_widget_pill_rose to ContextCompat.getColor(context, R.color.status_missing)
            WidgetShieldTone.PAUSED -> R.drawable.bg_widget_pill_amber to ContextCompat.getColor(context, R.color.warning_dark)
            WidgetShieldTone.OFF -> R.drawable.bg_widget_pill_slate to ContextCompat.getColor(context, R.color.text_secondary)
        }
    }

    private fun dotDrawableForKey(colorKey: String): Int {
        return when (colorKey) {
            "coral" -> R.drawable.bg_widget_dot_coral
            "violet" -> R.drawable.bg_widget_dot_violet
            "amber" -> R.drawable.bg_widget_dot_amber
            "blue" -> R.drawable.bg_widget_dot_blue
            else -> R.drawable.bg_widget_dot_teal
        }
    }

    private fun openTabPendingIntent(context: Context, requestCode: Int, tabKey: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, tabKey)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastPendingIntent(
        context: Context,
        requestCode: Int,
        action: String,
        packageNameExtra: String? = null
    ): PendingIntent {
        val intent = Intent(context, ShieldStatusWidgetProvider::class.java).apply {
            this.action = action
            if (packageNameExtra != null) {
                putExtra(EXTRA_PACKAGE_NAME, packageNameExtra)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
