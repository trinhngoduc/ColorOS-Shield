package com.coloros.shield

import android.content.Context
import android.content.pm.PackageManager
import java.util.Calendar

/**
 * Dùng chung giữa AppBlockerService (Trợ năng) và UsageStatsBlockerService (Dữ liệu sử dụng)
 * để đảm bảo mọi quy tắc lịch trình, cooldown, Detox, đếm lượt và câu nhắc luôn nhất quán.
 */
object OverlayDataFactory {

    fun buildLaunchData(
        prefs: PrefsManager,
        pkg: String,
        label: String,
        nowMs: Long,
        group: AppGroup?
    ): OverlayLaunchData {
        val allActiveGroups = prefs.findAllActiveGroupsForPackage(pkg, nowMs)
        val effectiveGroup = group ?: allActiveGroups.firstOrNull()
        val rules = ScheduleHelper.combineActiveRules(allActiveGroups, nowMs)
            ?: effectiveGroup?.rules
            ?: prefs.getScreenZenRules()
        val schedule = effectiveGroup?.schedule ?: prefs.getScheduleConfig()
        val opensToday = prefs.getDailyOpens(pkg, nowMs)
        val minutesUsedToday = prefs.getDailyMinutesUsed(pkg, nowMs)
        val evalCalendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val resolvedAction = if (effectiveGroup != null) {
            ScheduleHelper.resolveActionAt(effectiveGroup, evalCalendar)
        } else {
            ScheduleHelper.resolveActionAt(schedule, rules.mode, evalCalendar)
        }
        val inStrictSchedule = resolvedAction == WindowAction.STRICT
        val cooldownRemainingMs = prefs.getCooldownRemainingMs(pkg, rules.cooldownMinutes, nowMs)

        val detoxRemainingMs = if (effectiveGroup != null && GroupTimerHelper.isDetoxActiveNow(effectiveGroup, nowMs)) {
            (effectiveGroup.detoxUntilMs - nowMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val eligibility = ScreenZenLogic.evaluateUnlockEligibility(
            rules = rules,
            inStrictScheduleWindow = inStrictSchedule,
            dailyOpensUsed = opensToday,
            dailyMinutesUsed = minutesUsedToday,
            detoxRemainingMs = detoxRemainingMs,
            cooldownRemainingMs = cooldownRemainingMs,
            windowAction = resolvedAction
        )
        val pauseSeconds = if (eligibility.allowed) {
            ScreenZenLogic.computePauseSeconds(
                basePauseSeconds = rules.basePauseSeconds,
                extraPerOpenSeconds = rules.extraPausePerOpenSeconds,
                opensToday = opensToday
            )
        } else {
            0
        }
        val prompts = prefs.getCustomMindfulPrompts()
        val promptText = prompts[(opensToday + prefs.getTodayTurnBacks(nowMs)) % prompts.size]
        val scheduleInfo = ScheduleStatusCalculator.compute(
            group = group,
            rules = rules,
            schedule = schedule,
            opensToday = opensToday,
            minutesUsedToday = minutesUsedToday,
            cooldownRemainingMs = cooldownRemainingMs,
            detoxRemainingMs = detoxRemainingMs,
            nowMs = nowMs
        )

        val showDailyQuota = ScreenZenLogic.shouldShowDailyQuota(
            rules = rules,
            detoxRemainingMs = detoxRemainingMs,
            windowAction = resolvedAction
        )

        return OverlayLaunchData(
            packageName = pkg,
            appLabel = label,
            pauseSeconds = pauseSeconds,
            opensToday = opensToday,
            maxDailyOpens = rules.maxDailyOpensPerApp,
            minutesUsedToday = minutesUsedToday,
            maxDailyMinutes = rules.maxDailyMinutesPerApp,
            maxGrantableMinutes = eligibility.maxGrantableMinutes,
            unlockAllowed = eligibility.allowed,
            statusMessage = eligibility.reason,
            promptText = promptText,
            turnBacksToday = prefs.getTodayTurnBacks(nowMs),
            isPreviewMode = false,
            groupName = group?.name.orEmpty(),
            scheduleInfo = scheduleInfo,
            showDailyQuota = showDailyQuota
        )
    }

    fun evaluateUnlock(
        prefs: PrefsManager,
        pkg: String,
        nowMs: Long
    ): UnlockEligibility {
        val allActiveGroups = prefs.findAllActiveGroupsForPackage(pkg, nowMs)
        val activeGroup = allActiveGroups.firstOrNull()
        val rules = ScheduleHelper.combineActiveRules(allActiveGroups, nowMs)
            ?: activeGroup?.rules
            ?: prefs.getScreenZenRules()
        val schedule = activeGroup?.schedule ?: prefs.getScheduleConfig()
        val evalCalendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val resolvedAction = if (activeGroup != null) {
            ScheduleHelper.resolveActionAt(activeGroup, evalCalendar)
        } else {
            ScheduleHelper.resolveActionAt(schedule, rules.mode, evalCalendar)
        }
        val inStrictSchedule = resolvedAction == WindowAction.STRICT
        val cooldownRemainingMs = prefs.getCooldownRemainingMs(pkg, rules.cooldownMinutes, nowMs)
        val detoxRemainingMs = if (activeGroup != null && GroupTimerHelper.isDetoxActiveNow(activeGroup, nowMs)) {
            (activeGroup.detoxUntilMs - nowMs).coerceAtLeast(0L)
        } else {
            0L
        }
        return ScreenZenLogic.evaluateUnlockEligibility(
            rules = rules,
            inStrictScheduleWindow = inStrictSchedule,
            dailyOpensUsed = prefs.getDailyOpens(pkg, nowMs),
            dailyMinutesUsed = prefs.getDailyMinutesUsed(pkg, nowMs),
            detoxRemainingMs = detoxRemainingMs,
            cooldownRemainingMs = cooldownRemainingMs,
            windowAction = resolvedAction
        )
    }

    fun resolveAppLabel(context: Context, pkg: String): String {
        return try {
            val appInfo = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }
}
