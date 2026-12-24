package com.coloros.shield

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Renders and updates the 3 Quick Lock home screen widgets using RemoteViews.
 * Zero polling drain: updates only on state change, user action, boot, or OS 30-min cadence.
 */
object ShieldWidgetUpdater {

    const val ACTION_QUICK_LOCK_GROUP = "com.coloros.shield.widget.ACTION_QUICK_LOCK_GROUP"
    const val ACTION_REFRESH = "com.coloros.shield.widget.ACTION_REFRESH"
    const val EXTRA_GROUP_ID = "extra_widget_group_id"
    const val EXTRA_DURATION_MINUTES = "extra_widget_duration_minutes"

    private const val REQ_OPEN_GROUPS = 2102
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
            val hasQuickLock = manager.getAppWidgetIds(ComponentName(appCtx, ShieldQuickLockWidgetProvider::class.java)).isNotEmpty()
            val hasQuickLockBar = manager.getAppWidgetIds(ComponentName(appCtx, ShieldQuickLockBarWidgetProvider::class.java)).isNotEmpty()
            val hasQuickLockLarge = manager.getAppWidgetIds(ComponentName(appCtx, ShieldQuickLockLargeWidgetProvider::class.java)).isNotEmpty()
            if (!hasQuickLock && !hasQuickLockBar && !hasQuickLockLarge) return

            val snapshot = readSnapshot(appCtx)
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
        return when (action) {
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

    fun updateQuickLockBarWidgets(
        context: Context,
        manager: AppWidgetManager = AppWidgetManager.getInstance(context),
        snapshot: WidgetSnapshot = readSnapshot(context)
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, ShieldQuickLockBarWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val presets = snapshot.quickLockPresetsMinutes
        val chipIds = intArrayOf(R.id.btnQLBar_1, R.id.btnQLBar_2)
        val openGroupsPi = openTabPendingIntent(context, REQ_OPEN_GROUPS, MainActivity.TAB_GROUPS)
        val prefs = PrefsManager.getInstance(context)

        for (id in ids) {
            val rv = RemoteViews(context.packageName, R.layout.widget_shield_quick_lock_bar)
            val pinnedId = prefs.getQuickLockBarGroupId(id)
            val item = (if (!pinnedId.isNullOrBlank()) {
                snapshot.allGroups.firstOrNull { it.id == pinnedId }
            } else {
                null
            }) ?: snapshot.allGroups.firstOrNull() ?: snapshot.topGroups.firstOrNull()

            if (item == null) {
                rv.setViewVisibility(R.id.dotQuickLockBar, View.GONE)
                rv.setTextViewText(R.id.tvQuickLockBarName, context.getString(R.string.widget_groups_empty))
                rv.setViewVisibility(R.id.tvQuickLockBarDetox, View.GONE)
                rv.setViewVisibility(R.id.tvQuickLockBarChevron, View.GONE)
                for (chipId in chipIds) rv.setViewVisibility(chipId, View.GONE)
                rv.setOnClickPendingIntent(R.id.widgetQuickLockBarRoot, openGroupsPi)
            } else {
                rv.setViewVisibility(R.id.dotQuickLockBar, View.VISIBLE)
                rv.setImageViewResource(R.id.dotQuickLockBar, dotDrawableForKey(item.colorKey))
                rv.setTextViewText(R.id.tvQuickLockBarName, item.name)
                rv.setTextColor(
                    R.id.tvQuickLockBarName,
                    ContextCompat.getColor(
                        context,
                        if (item.isMuted) R.color.text_secondary else R.color.text_primary
                    )
                )
                if (item.isDetoxActive) {
                    val shortRem = item.statusText.removePrefix("Detox ").replace(" ", "").trim()
                    rv.setViewVisibility(R.id.tvQuickLockBarDetox, View.VISIBLE)
                    rv.setTextViewText(R.id.tvQuickLockBarDetox, shortRem)
                    rv.setViewVisibility(R.id.tvQuickLockBarChevron, View.GONE)
                } else {
                    rv.setViewVisibility(R.id.tvQuickLockBarDetox, View.GONE)
                    rv.setViewVisibility(R.id.tvQuickLockBarChevron, View.VISIBLE)
                }

                val dialogIntent = QuickLockGroupActivity.createIntent(
                    context = context,
                    groupId = item.id,
                    appWidgetId = id
                ).apply {
                    data = Uri.parse("colorosshield://qlbar/$id/dialog")
                }
                val dialogPi = PendingIntent.getActivity(
                    context,
                    REQ_QL_BAR_DIALOG,
                    dialogIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                rv.setOnClickPendingIntent(R.id.widgetQuickLockBarRoot, dialogPi)
                rv.setOnClickPendingIntent(R.id.headerQuickLockBar, dialogPi)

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
                            context = context,
                            requestCode = REQ_QL_BAR_BASE + slotIdx,
                            groupId = item.id,
                            durationMinutes = mins,
                            providerClass = ShieldQuickLockBarWidgetProvider::class.java,
                            dataUri = Uri.parse("colorosshield://qlbar/$id/slot/$slotIdx")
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
            intArrayOf(R.id.btnQL1_1, R.id.btnQL1_2),
            intArrayOf(R.id.btnQL2_1, R.id.btnQL2_2),
            intArrayOf(R.id.btnQL3_1, R.id.btnQL3_2)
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
            intArrayOf(R.id.btnQLL1_1, R.id.btnQLL1_2),
            intArrayOf(R.id.btnQLL2_1, R.id.btnQLL2_2),
            intArrayOf(R.id.btnQLL3_1, R.id.btnQLL3_2),
            intArrayOf(R.id.btnQLL4_1, R.id.btnQLL4_2),
            intArrayOf(R.id.btnQLL5_1, R.id.btnQLL5_2)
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

    /**
     * Populates an inflated widget View inside Tab 3 so users can see an exact live preview
     * (using their real groups and current 2 custom duration buttons) before pinning.
     */
    fun bindInAppPreview(context: Context, view: View, maxRows: Int) {
        val snapshot = readSnapshot(context)
        val presets = snapshot.quickLockPresetsMinutes
        val sampleGroups = listOf(
            WidgetGroupRow("s1", "Mạng xã hội", "coral", "", "Khóa cứng", WidgetShieldTone.STRICT, isMuted = false),
            WidgetGroupRow("s2", "Giải trí & Video", "violet", "", "Detox 2g", WidgetShieldTone.DETOX, isMuted = false, isDetoxActive = true),
            WidgetGroupRow("s3", "Game đêm", "blue", "", "Nhắc nhở", WidgetShieldTone.ACTIVE, isMuted = false),
            WidgetGroupRow("s4", "Mua sắm", "amber", "", "Tự do", WidgetShieldTone.OFF, isMuted = true),
            WidgetGroupRow("s5", "Tin tức", "teal", "", "Tự do", WidgetShieldTone.OFF, isMuted = true)
        )
        val source = when {
            snapshot.largeGroups.isNotEmpty() -> snapshot.largeGroups.take(maxRows)
            else -> sampleGroups.take(maxRows)
        }
        val useSample = snapshot.largeGroups.isEmpty()

        when (maxRows) {
            1 -> {
                val item = source.first()
                val tvDetox = view.findViewById<TextView?>(R.id.tvQuickLockBarDetox)
                val tvChevron = view.findViewById<View?>(R.id.tvQuickLockBarChevron)
                if (item.isDetoxActive) {
                    tvDetox?.visibility = View.VISIBLE
                    tvDetox?.text = item.statusText.removePrefix("Detox ").replace(" ", "").trim()
                    tvChevron?.visibility = View.GONE
                } else {
                    tvDetox?.visibility = View.GONE
                    tvChevron?.visibility = View.VISIBLE
                }
                bindPreviewRow(
                    context = context,
                    dot = view.findViewById(R.id.dotQuickLockBar),
                    name = view.findViewById(R.id.tvQuickLockBarName),
                    status = null,
                    chip1 = view.findViewById(R.id.btnQLBar_1),
                    chip2 = view.findViewById(R.id.btnQLBar_2),
                    item = item,
                    presets = presets
                )
            }
            3 -> {
                val rowIds = intArrayOf(R.id.rowQuickLock1, R.id.rowQuickLock2, R.id.rowQuickLock3)
                val dotIds = intArrayOf(R.id.dotQuickLock1, R.id.dotQuickLock2, R.id.dotQuickLock3)
                val nameIds = intArrayOf(R.id.tvQuickLockName1, R.id.tvQuickLockName2, R.id.tvQuickLockName3)
                val statusIds = intArrayOf(R.id.tvQuickLockStatus1, R.id.tvQuickLockStatus2, R.id.tvQuickLockStatus3)
                val chip1Ids = intArrayOf(R.id.btnQL1_1, R.id.btnQL2_1, R.id.btnQL3_1)
                val chip2Ids = intArrayOf(R.id.btnQL1_2, R.id.btnQL2_2, R.id.btnQL3_2)
                view.findViewById<TextView?>(R.id.btnQuickLockPickGroup)?.text =
                    if (!useSample && snapshot.hiddenGroupsCount > 0) {
                        context.getString(R.string.widget_groups_more, snapshot.hiddenGroupsCount)
                    } else {
                        context.getString(R.string.widget_quick_lock_pick_any)
                    }
                for (i in 0 until 3) {
                    val rowView = view.findViewById<View>(rowIds[i])
                    val item = source.getOrNull(i)
                    if (item == null) {
                        rowView.visibility = View.GONE
                    } else {
                        rowView.visibility = View.VISIBLE
                        bindPreviewRow(
                            context = context,
                            dot = view.findViewById(dotIds[i]),
                            name = view.findViewById(nameIds[i]),
                            status = view.findViewById(statusIds[i]),
                            chip1 = view.findViewById(chip1Ids[i]),
                            chip2 = view.findViewById(chip2Ids[i]),
                            item = item,
                            presets = presets
                        )
                    }
                }
            }
            else -> {
                val rowIds = intArrayOf(R.id.rowQLL1, R.id.rowQLL2, R.id.rowQLL3, R.id.rowQLL4, R.id.rowQLL5)
                val dotIds = intArrayOf(R.id.dotQLL1, R.id.dotQLL2, R.id.dotQLL3, R.id.dotQLL4, R.id.dotQLL5)
                val nameIds = intArrayOf(R.id.tvQLLName1, R.id.tvQLLName2, R.id.tvQLLName3, R.id.tvQLLName4, R.id.tvQLLName5)
                val statusIds = intArrayOf(R.id.tvQLLStatus1, R.id.tvQLLStatus2, R.id.tvQLLStatus3, R.id.tvQLLStatus4, R.id.tvQLLStatus5)
                val chip1Ids = intArrayOf(R.id.btnQLL1_1, R.id.btnQLL2_1, R.id.btnQLL3_1, R.id.btnQLL4_1, R.id.btnQLL5_1)
                val chip2Ids = intArrayOf(R.id.btnQLL1_2, R.id.btnQLL2_2, R.id.btnQLL3_2, R.id.btnQLL4_2, R.id.btnQLL5_2)
                view.findViewById<TextView?>(R.id.btnQLLargePickGroup)?.text =
                    if (!useSample && snapshot.hiddenLargeGroupsCount > 0) {
                        context.getString(R.string.widget_groups_more, snapshot.hiddenLargeGroupsCount)
                    } else {
                        context.getString(R.string.widget_quick_lock_pick_any)
                    }
                for (i in 0 until 5) {
                    val rowView = view.findViewById<View>(rowIds[i])
                    val item = source.getOrNull(i)
                    if (item == null) {
                        rowView.visibility = View.GONE
                    } else {
                        rowView.visibility = View.VISIBLE
                        bindPreviewRow(
                            context = context,
                            dot = view.findViewById(dotIds[i]),
                            name = view.findViewById(nameIds[i]),
                            status = view.findViewById(statusIds[i]),
                            chip1 = view.findViewById(chip1Ids[i]),
                            chip2 = view.findViewById(chip2Ids[i]),
                            item = item,
                            presets = presets
                        )
                    }
                }
            }
        }
    }

    private fun bindPreviewRow(
        context: Context,
        dot: ImageView,
        name: TextView,
        status: TextView?,
        chip1: TextView,
        chip2: TextView,
        item: WidgetGroupRow,
        presets: List<Int>
    ) {
        dot.setImageResource(dotDrawableForKey(item.colorKey))
        name.text = item.name
        name.setTextColor(
            ContextCompat.getColor(context, if (item.isMuted) R.color.text_secondary else R.color.text_primary)
        )
        if (status != null) {
            status.text = item.statusText
            val (pillBg, pillTextColor) = badgeStyleForTone(context, item.tone)
            status.setBackgroundResource(pillBg)
            status.setTextColor(pillTextColor)
        }

        val chipBg = if (item.isDetoxActive) {
            R.drawable.bg_widget_chip_extend_detox
        } else {
            R.drawable.bg_widget_chip_quick_lock
        }
        val chipColor = ContextCompat.getColor(
            context,
            if (item.isDetoxActive) R.color.status_missing else R.color.accent_dark
        )
        val m1 = presets.getOrElse(0) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[0] }
        val m2 = presets.getOrElse(1) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[1] }
        chip1.text = WidgetStateBuilder.formatQuickLockChipLabel(m1, item.isDetoxActive)
        chip1.setBackgroundResource(chipBg)
        chip1.setTextColor(chipColor)
        chip2.text = WidgetStateBuilder.formatQuickLockChipLabel(m2, item.isDetoxActive)
        chip2.setBackgroundResource(chipBg)
        chip2.setTextColor(chipColor)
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
                    rv.setOnClickPendingIntent(rowIds[rowIdx], openGroupDialogPi)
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
        providerClass: Class<*> = ShieldQuickLockWidgetProvider::class.java,
        dataUri: Uri? = null
    ): PendingIntent {
        val intent = Intent(context, providerClass).apply {
            action = ACTION_QUICK_LOCK_GROUP
            putExtra(EXTRA_GROUP_ID, groupId)
            putExtra(EXTRA_DURATION_MINUTES, durationMinutes)
            if (dataUri != null) {
                data = dataUri
            }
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
}
