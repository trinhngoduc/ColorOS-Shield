package com.coloros.shield

import java.util.Calendar

enum class WidgetShieldTone {
    ACTIVE,
    STRICT,
    DETOX,
    PAUSED,
    OFF
}

data class WidgetGroupRow(
    val id: String,
    val name: String,
    val colorKey: String,
    val timeText: String,
    val statusText: String,
    val tone: WidgetShieldTone,
    val isMuted: Boolean,
    val isDetoxActive: Boolean = false
)

data class WidgetSnapshot(
    val tone: WidgetShieldTone,
    val compactBadgeText: String,
    val statusBadgeText: String,
    val turnBacksToday: Int,
    val streakDays: Int,
    val minutesUsedToday: Int,
    val enabledGroupsCount: Int,
    val protectedAppsCount: Int,
    val compactActionText: String,
    val footerText: String,
    val canQuickResume: Boolean,
    val activeSession: ActiveSessionInfo?,
    val topGroups: List<WidgetGroupRow>,
    val largeGroups: List<WidgetGroupRow>,
    val hiddenGroupsCount: Int,
    val hiddenLargeGroupsCount: Int,
    val quickLockPresetsMinutes: List<Int>,
    val allGroups: List<WidgetGroupRow> = largeGroups
)

/**
 * Pure Kotlin state builder for all ColorOS Shield home screen widgets.
 * Uses the exact same schedule, Detox, pause, and countdown rules as the app.
 */
object WidgetStateBuilder {

    const val MAX_WIDGET_GROUPS = 3
    const val MAX_LARGE_WIDGET_GROUPS = 5
    const val QUICK_LOCK_PRESET_COUNT = 2
    const val MIN_QUICK_LOCK_MINUTES = 1
    const val MAX_QUICK_LOCK_MINUTES = GroupTimerHelper.MAX_CUSTOM_DAYS * 1440
    val DEFAULT_QUICK_LOCK_MINUTES: List<Int> = listOf(60, 240)

    fun sanitizeQuickLockPresets(raw: List<Int>): List<Int> {
        return List(QUICK_LOCK_PRESET_COUNT) { idx ->
            val candidate = raw.getOrNull(idx)
            if (candidate != null && candidate >= MIN_QUICK_LOCK_MINUTES) {
                candidate.coerceAtMost(MAX_QUICK_LOCK_MINUTES)
            } else {
                DEFAULT_QUICK_LOCK_MINUTES[idx]
            }
        }
    }

    fun formatQuickLockChipLabel(minutes: Int, isExtend: Boolean): String {
        val safe = minutes.coerceIn(MIN_QUICK_LOCK_MINUTES, MAX_QUICK_LOCK_MINUTES)
        val core = when {
            safe % 1440 == 0 -> "${safe / 1440}n"
            safe % 60 == 0 -> "${safe / 60}g"
            safe > 60 -> {
                val h = safe / 60
                val m = safe % 60
                "${h}g${m}"
            }
            else -> "${safe}p"
        }
        return if (isExtend) "+$core" else core
    }

    fun formatQuickLockButtonTitle(minutes: Int): String {
        val safe = minutes.coerceIn(MIN_QUICK_LOCK_MINUTES, MAX_QUICK_LOCK_MINUTES)
        return when {
            safe % 1440 == 0 -> "${safe / 1440} ngày"
            safe % 60 == 0 -> "${safe / 60} giờ"
            safe > 60 -> "${safe / 60}g ${safe % 60}p"
            else -> "$safe phút"
        }
    }

    fun buildSnapshot(
        blockingEnabled: Boolean,
        pausedUntilMs: Long,
        groups: List<AppGroup>,
        legacyBlockedCount: Int,
        turnBacksToday: Int,
        streakDays: Int,
        minutesUsedToday: Int,
        activeSessions: List<ActiveSessionInfo>,
        nowMs: Long,
        quickLockPresetsMinutes: List<Int> = DEFAULT_QUICK_LOCK_MINUTES
    ): WidgetSnapshot {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val isGlobalPaused = blockingEnabled && pausedUntilMs > nowMs
        val pausedRemText = if (isGlobalPaused) {
            ScheduleStatusCalculator.formatLiveCountdown(pausedUntilMs - nowMs)
        } else {
            null
        }

        val enabledGroups = groups.filter { it.enabled }
        val detoxGroup = enabledGroups
            .filter { GroupTimerHelper.isDetoxActiveNow(it, nowMs) }
            .maxByOrNull { it.detoxUntilMs }
        val strictGroup = if (blockingEnabled && !isGlobalPaused) {
            enabledGroups.firstOrNull {
                !GroupTimerHelper.isPausedNow(it, nowMs) &&
                    ScheduleHelper.resolveActionAt(it, cal) == WindowAction.STRICT
            }
        } else {
            null
        }

        val protectedAppsCount = if (groups.isNotEmpty()) {
            enabledGroups.flatMap { it.packages }.toSet().size
        } else {
            legacyBlockedCount
        }

        val tone = when {
            detoxGroup != null -> WidgetShieldTone.DETOX
            !blockingEnabled -> WidgetShieldTone.OFF
            isGlobalPaused -> WidgetShieldTone.PAUSED
            strictGroup != null -> WidgetShieldTone.STRICT
            else -> WidgetShieldTone.ACTIVE
        }

        val compactBadgeText = when (tone) {
            WidgetShieldTone.OFF -> "ĐANG TẮT"
            WidgetShieldTone.PAUSED -> "TẠM NGHỈ"
            WidgetShieldTone.DETOX -> "DETOX"
            WidgetShieldTone.STRICT -> "KHÓA CỨNG"
            WidgetShieldTone.ACTIVE -> "BẢO VỆ"
        }

        val statusBadgeText = when (tone) {
            WidgetShieldTone.OFF -> "ĐANG TẮT"
            WidgetShieldTone.PAUSED -> "TẠM NGHỈ"
            WidgetShieldTone.DETOX -> "ĐANG DETOX"
            WidgetShieldTone.STRICT -> "KHÓA CỨNG"
            WidgetShieldTone.ACTIVE -> "ĐANG BẢO VỆ"
        }

        val detoxPackages = enabledGroups
            .filter { GroupTimerHelper.isDetoxActiveNow(it, nowMs) }
            .flatMap { it.packages }
            .toSet()
        val primarySession = activeSessions
            .filter { it.expiresAtMs > nowMs && it.packageName !in detoxPackages }
            .minByOrNull { it.expiresAtMs }

        val canQuickResume = tone == WidgetShieldTone.OFF || tone == WidgetShieldTone.PAUSED

        val compactActionText = when {
            tone == WidgetShieldTone.OFF -> "Bật bảo vệ ngay"
            tone == WidgetShieldTone.PAUSED -> "Bật lại · ${pausedRemText ?: "0p"}"
            detoxGroup != null -> {
                val rem = ScheduleStatusCalculator.formatLiveCountdown(detoxGroup.detoxUntilMs - nowMs)
                "Detox · $rem"
            }
            enabledGroups.isNotEmpty() -> "${enabledGroups.size} nhóm · ${minutesUsedToday}p đã mở"
            else -> "$protectedAppsCount app · ${minutesUsedToday}p đã mở"
        }

        val footerText = when {
            primarySession != null && blockingEnabled && !isGlobalPaused -> {
                val rem = ScheduleStatusCalculator.formatLiveCountdown(primarySession.expiresAtMs - nowMs)
                "${primarySession.label} · $rem"
            }
            tone == WidgetShieldTone.OFF -> "Bảo vệ đang tắt — chạm để bật lại"
            tone == WidgetShieldTone.PAUSED -> "Đang tạm nghỉ · ${pausedRemText ?: ""}".trim()
            detoxGroup != null -> {
                val info = ScheduleStatusCalculator.compute(
                    group = detoxGroup,
                    rules = detoxGroup.rules,
                    schedule = detoxGroup.schedule,
                    opensToday = 0,
                    minutesUsedToday = 0,
                    cooldownRemainingMs = 0L,
                    detoxRemainingMs = detoxGroup.detoxUntilMs - nowMs,
                    nowMs = nowMs
                )
                "Detox ${detoxGroup.name} · hết lúc ${info.nextUnlockClockText}"
            }
            strictGroup != null -> {
                val info = ScheduleStatusCalculator.compute(
                    group = strictGroup,
                    rules = strictGroup.rules,
                    schedule = strictGroup.schedule,
                    opensToday = 0,
                    minutesUsedToday = 0,
                    cooldownRemainingMs = 0L,
                    detoxRemainingMs = 0L,
                    nowMs = nowMs
                )
                if (info.nextUnlockAtMs != null) {
                    "${strictGroup.name} (${info.currentWindowRange}) · mở ${info.nextUnlockClockText}"
                } else {
                    "${strictGroup.name} đang khóa cứng cả ngày"
                }
            }
            enabledGroups.isNotEmpty() -> "${enabledGroups.size} nhóm · $protectedAppsCount app đang bảo vệ"
            else -> "$protectedAppsCount app đang được bảo vệ"
        }

        val rankedGroups = groups.map { g ->
            val row = buildGroupRow(g, blockingEnabled, isGlobalPaused, cal, nowMs)
            val priority = groupSortPriority(g, blockingEnabled, isGlobalPaused, cal, nowMs)
            priority to row
        }.sortedWith(compareBy<Pair<Int, WidgetGroupRow>> { it.first }.thenBy { it.second.name.lowercase() })

        val topGroups = rankedGroups.take(MAX_WIDGET_GROUPS).map { it.second }
        val largeGroups = rankedGroups.take(MAX_LARGE_WIDGET_GROUPS).map { it.second }
        val hiddenGroupsCount = (rankedGroups.size - topGroups.size).coerceAtLeast(0)
        val hiddenLargeGroupsCount = (rankedGroups.size - largeGroups.size).coerceAtLeast(0)
        val sanitizedPresets = sanitizeQuickLockPresets(quickLockPresetsMinutes)

        return WidgetSnapshot(
            tone = tone,
            compactBadgeText = compactBadgeText,
            statusBadgeText = statusBadgeText,
            turnBacksToday = turnBacksToday.coerceAtLeast(0),
            streakDays = streakDays.coerceAtLeast(0),
            minutesUsedToday = minutesUsedToday.coerceAtLeast(0),
            enabledGroupsCount = enabledGroups.size,
            protectedAppsCount = protectedAppsCount,
            compactActionText = compactActionText,
            footerText = footerText,
            canQuickResume = canQuickResume,
            activeSession = if (tone == WidgetShieldTone.DETOX || (blockingEnabled && !isGlobalPaused)) primarySession else null,
            topGroups = topGroups,
            largeGroups = largeGroups,
            hiddenGroupsCount = hiddenGroupsCount,
            hiddenLargeGroupsCount = hiddenLargeGroupsCount,
            quickLockPresetsMinutes = sanitizedPresets,
            allGroups = rankedGroups.map { it.second }
        )
    }

    private fun groupSortPriority(
        group: AppGroup,
        globalEnabled: Boolean,
        globalPaused: Boolean,
        cal: Calendar,
        nowMs: Long
    ): Int {
        if (!group.enabled) return 5
        if (!globalEnabled || globalPaused) return 4
        if (GroupTimerHelper.isDetoxActiveNow(group, nowMs)) return 0
        if (GroupTimerHelper.isPausedNow(group, nowMs)) return 4
        return when (ScheduleHelper.resolveActionAt(group, cal)) {
            WindowAction.STRICT -> 1
            WindowAction.MINDFUL -> 2
            WindowAction.ALLOW -> 3
        }
    }

    private fun buildGroupRow(
        group: AppGroup,
        globalEnabled: Boolean,
        globalPaused: Boolean,
        cal: Calendar,
        nowMs: Long
    ): WidgetGroupRow {
        val detoxActive = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
        val groupPaused = GroupTimerHelper.isPausedNow(group, nowMs)
        if (!group.enabled) {
            return WidgetGroupRow(
                id = group.id,
                name = group.name,
                colorKey = group.colorKey,
                timeText = "${group.packages.size} app",
                statusText = "Đang tắt",
                tone = WidgetShieldTone.OFF,
                isMuted = true
            )
        }
        if (detoxActive) {
            val rem = GroupTimerHelper.formatRemainingDuration(group.detoxUntilMs - nowMs)
            val info = ScheduleStatusCalculator.compute(
                group = group,
                rules = group.rules,
                schedule = group.schedule,
                opensToday = 0,
                minutesUsedToday = 0,
                cooldownRemainingMs = 0L,
                detoxRemainingMs = group.detoxUntilMs - nowMs,
                nowMs = nowMs
            )
            return WidgetGroupRow(
                id = group.id,
                name = group.name,
                colorKey = group.colorKey,
                timeText = "Hết ${info.nextUnlockClockText}",
                statusText = "Detox $rem",
                tone = WidgetShieldTone.DETOX,
                isMuted = false,
                isDetoxActive = true
            )
        }
        if (groupPaused) {
            val rem = GroupTimerHelper.formatRemainingDuration(group.pausedUntilMs - nowMs)
            return WidgetGroupRow(
                id = group.id,
                name = group.name,
                colorKey = group.colorKey,
                timeText = "Tự bật sau $rem",
                statusText = "Tạm dừng",
                tone = WidgetShieldTone.PAUSED,
                isMuted = true
            )
        }
        if (!globalEnabled || globalPaused) {
            val range = if (!group.schedule.enabled) "Cả ngày" else ScheduleHelper.formatScheduleSummary(group.schedule)
            return WidgetGroupRow(
                id = group.id,
                name = group.name,
                colorKey = group.colorKey,
                timeText = range,
                statusText = if (!globalEnabled) "Tắt chung" else "Tạm nghỉ",
                tone = if (!globalEnabled) WidgetShieldTone.OFF else WidgetShieldTone.PAUSED,
                isMuted = true
            )
        }

        val info = ScheduleStatusCalculator.compute(
            group = group,
            rules = group.rules,
            schedule = group.schedule,
            opensToday = 0,
            minutesUsedToday = 0,
            cooldownRemainingMs = 0L,
            detoxRemainingMs = 0L,
            nowMs = nowMs
        )
        return when (ScheduleHelper.resolveActionAt(group, cal)) {
            WindowAction.STRICT -> WidgetGroupRow(
                id = group.id,
                name = group.name,
                colorKey = group.colorKey,
                timeText = info.currentWindowRange,
                statusText = "Khóa cứng",
                tone = WidgetShieldTone.STRICT,
                isMuted = false
            )
            WindowAction.MINDFUL -> WidgetGroupRow(
                id = group.id,
                name = group.name,
                colorKey = group.colorKey,
                timeText = info.currentWindowRange,
                statusText = "Nhắc nhở",
                tone = WidgetShieldTone.ACTIVE,
                isMuted = false
            )
            WindowAction.ALLOW -> WidgetGroupRow(
                id = group.id,
                name = group.name,
                colorKey = group.colorKey,
                timeText = info.currentWindowRange,
                statusText = "Tự do",
                tone = WidgetShieldTone.OFF,
                isMuted = true
            )
        }
    }

    data class QuickLockResult(
        val updatedGroup: AppGroup,
        val wasAlreadyDetox: Boolean,
        val newRemainingMs: Long
    )

    /**
     * Pure helper for quick-locking or extending Detox on a group from the home screen widget.
     * Tightening protection is always friction-free: enables the group, clears pause, and clamps to 90 days.
     */
    fun applyQuickLock(group: AppGroup, durationMs: Long, nowMs: Long): QuickLockResult {
        val safeDuration = durationMs.coerceAtLeast(60_000L)
        val maxUntilMs = nowMs + GroupTimerHelper.MAX_CUSTOM_DAYS * 86_400_000L
        val wasAlreadyDetox = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
        val baseMs = if (wasAlreadyDetox) group.detoxUntilMs else nowMs
        val targetUntilMs = (baseMs + safeDuration).coerceAtMost(maxUntilMs)
        val updated = group.copy(
            enabled = true,
            pausedUntilMs = 0L,
            detoxUntilMs = targetUntilMs
        )
        return QuickLockResult(
            updatedGroup = updated,
            wasAlreadyDetox = wasAlreadyDetox,
            newRemainingMs = (targetUntilMs - nowMs).coerceAtLeast(0L)
        )
    }

    /**
     * Milliseconds remaining until 23:59:59 today (at least 1 minute so preset stays valid right before midnight).
     */
    fun remainingUntilEndOfDayMs(nowMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 0)
        }
        return (cal.timeInMillis - nowMs).coerceAtLeast(60_000L)
    }
}
