package com.coloros.shield

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class OverlayScheduleInfo(
    val currentWindowLabel: String,
    val currentWindowRange: String,
    val nextUnlockLabel: String,
    val nextUnlockAtMs: Long?,
    val nextUnlockClockText: String,
    val hasAutoUnlock: Boolean
)

/**
 * Tính chính xác khung giờ đang áp dụng (bắt đầu–kết thúc) và mốc thời gian mở lại gần nhất
 * dựa trên bản đồ 10.080 phút/tuần (`ScheduleHelper.computeWeeklyActionMap`), Detox, cooldown
 * và hạn mức ngày. Dùng chung cho cả lớp phủ và màn hình chặn Activity.
 */
object ScheduleStatusCalculator {

    private const val MINUTES_PER_DAY = 1440
    private const val MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY

    fun compute(
        group: AppGroup?,
        rules: ScreenZenRules,
        schedule: ScheduleConfig,
        opensToday: Int,
        minutesUsedToday: Int,
        cooldownRemainingMs: Long,
        detoxRemainingMs: Long,
        nowMs: Long
    ): OverlayScheduleInfo {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val currentAction = ScheduleHelper.resolveActionAt(schedule, rules.mode, cal)
        val currentRange = resolveCurrentWindowRange(schedule, rules.mode, currentAction, cal)

        // 1) Trường hợp đang trong Detox cứng nhiều ngày
        if (detoxRemainingMs > 0L) {
            val endMs = nowMs + detoxRemainingMs
            val clockText = formatClockAndDay(endMs, nowMs)
            return OverlayScheduleInfo(
                currentWindowLabel = "Đang Detox",
                currentWindowRange = "Đến $clockText",
                nextUnlockLabel = "Hết Detox lúc",
                nextUnlockAtMs = endMs,
                nextUnlockClockText = clockText,
                hasAutoUnlock = true
            )
        }

        // 2) Tính mốc mở lại từ lịch tuần (đảm bảo chuẩn cả lịch qua đêm & khung nghỉ lồng nhau)
        val weekly = ScheduleHelper.computeWeeklyActionMap(schedule, rules.mode)
        val dayIdx = ScheduleHelper.DAY_ORDER.indexOf(cal.get(Calendar.DAY_OF_WEEK)).takeIf { it >= 0 } ?: 0
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val nowWeekMinute = dayIdx * MINUTES_PER_DAY + minuteOfDay
        val baseOfCurrentMinuteMs = nowMs - (cal.get(Calendar.SECOND) * 1000L + cal.get(Calendar.MILLISECOND))

        val nextTransition = findNextLooserScheduleTransition(
            weekly = weekly,
            nowWeekMinute = nowWeekMinute,
            baseOfCurrentMinuteMs = baseOfCurrentMinuteMs,
            currentSeverity = currentAction.severity
        )

        // 3) Kiểm tra hạn mức ngày / cooldown khi đang ở chế độ Nhắc nhở
        val dailyOpensExhausted = rules.maxDailyOpensPerApp > 0 && opensToday >= rules.maxDailyOpensPerApp
        val dailyMinutesExhausted = rules.maxDailyMinutesPerApp > 0 && minutesUsedToday >= rules.maxDailyMinutesPerApp

        if (currentAction == WindowAction.STRICT) {
            return if (nextTransition != null) {
                val (targetMs, targetAction) = nextTransition
                val label = when (targetAction) {
                    WindowAction.ALLOW -> "Mở tự do lúc"
                    WindowAction.MINDFUL -> "Mở lại lúc"
                    WindowAction.STRICT -> "Mở lại lúc"
                }
                OverlayScheduleInfo(
                    currentWindowLabel = "Khung hiện tại",
                    currentWindowRange = currentRange,
                    nextUnlockLabel = label,
                    nextUnlockAtMs = targetMs,
                    nextUnlockClockText = formatClockAndDay(targetMs, nowMs),
                    hasAutoUnlock = true
                )
            } else {
                OverlayScheduleInfo(
                    currentWindowLabel = "Khung hiện tại",
                    currentWindowRange = currentRange,
                    nextUnlockLabel = "Mở lại tự động",
                    nextUnlockAtMs = null,
                    nextUnlockClockText = "Không có khung mở",
                    hasAutoUnlock = false
                )
            }
        }

        // Đang trong khung MINDFUL: ưu tiên mốc thực tế gần nhất mà người dùng mở được
        if (dailyOpensExhausted || dailyMinutesExhausted) {
            val midnightMs = nextMidnightMs(nowMs)
            val freeAtMs = nextTransition?.takeIf { it.second == WindowAction.ALLOW }?.first
            val earliestMs = if (freeAtMs != null && freeAtMs < midnightMs) freeAtMs else midnightMs
            val label = if (freeAtMs != null && freeAtMs < midnightMs) "Mở tự do lúc" else "Đặt lại lượt lúc"
            return OverlayScheduleInfo(
                currentWindowLabel = "Khung hiện tại",
                currentWindowRange = currentRange,
                nextUnlockLabel = label,
                nextUnlockAtMs = earliestMs,
                nextUnlockClockText = formatClockAndDay(earliestMs, nowMs),
                hasAutoUnlock = true
            )
        }

        if (cooldownRemainingMs > 0L) {
            val cooldownEndMs = nowMs + cooldownRemainingMs
            val freeAtMs = nextTransition?.takeIf { it.second == WindowAction.ALLOW }?.first
            val earliestMs = if (freeAtMs != null && freeAtMs < cooldownEndMs) freeAtMs else cooldownEndMs
            val label = if (freeAtMs != null && freeAtMs < cooldownEndMs) "Mở tự do lúc" else "Hết nghỉ giữa lượt"
            return OverlayScheduleInfo(
                currentWindowLabel = "Khung hiện tại",
                currentWindowRange = currentRange,
                nextUnlockLabel = label,
                nextUnlockAtMs = earliestMs,
                nextUnlockClockText = formatClockAndDay(earliestMs, nowMs),
                hasAutoUnlock = true
            )
        }

        // Đang được phép mở tạm ngay (Nhắc nhở): hiện rõ khi nào chuyển sang Mở tự do (nếu có)
        val freeAtMs = nextTransition?.takeIf { it.second == WindowAction.ALLOW }?.first
        return if (freeAtMs != null) {
            OverlayScheduleInfo(
                currentWindowLabel = "Khung hiện tại",
                currentWindowRange = currentRange,
                nextUnlockLabel = "Mở tự do lúc",
                nextUnlockAtMs = freeAtMs,
                nextUnlockClockText = formatClockAndDay(freeAtMs, nowMs),
                hasAutoUnlock = true
            )
        } else {
            OverlayScheduleInfo(
                currentWindowLabel = "Khung hiện tại",
                currentWindowRange = currentRange,
                nextUnlockLabel = "Mở tự do lúc",
                nextUnlockAtMs = null,
                nextUnlockClockText = "Nhắc nhở cả tuần",
                hasAutoUnlock = true
            )
        }
    }

    private fun resolveCurrentWindowRange(
        schedule: ScheduleConfig,
        baseMode: BlockMode,
        currentAction: WindowAction,
        cal: Calendar
    ): String {
        if (!schedule.enabled) return "Cả ngày"

        val matching = ScheduleHelper.effectiveWindows(schedule)
            .filter { ScheduleHelper.isWithinWindow(it, cal) }
        val winner = matching.minWithOrNull(
            compareBy<ScheduleWindow> { ScheduleHelper.windowDurationMinutes(it) }
                .thenByDescending { it.action.severity }
        )
        if (winner != null) {
            val startMin = winner.startHour * 60 + winner.startMinute
            val endMin = winner.endHour * 60 + winner.endMinute
            return if (startMin == endMin) "Cả ngày" else ScheduleHelper.formatWindowRange(winner)
        }

        // Đang nằm ở khoảng ngoài các khung (outsideAction): tính dải giờ liên tiếp từ bản đồ tuần
        val weekly = ScheduleHelper.computeWeeklyActionMap(schedule, baseMode)
        val dayIdx = ScheduleHelper.DAY_ORDER.indexOf(cal.get(Calendar.DAY_OF_WEEK)).takeIf { it >= 0 } ?: 0
        val nowWeekMin = dayIdx * MINUTES_PER_DAY + cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val targetSev = currentAction.severity

        var back = 0
        while (back < MINUTES_PER_WEEK) {
            val prevIdx = (nowWeekMin - back - 1 + MINUTES_PER_WEEK) % MINUTES_PER_WEEK
            if (weekly[prevIdx] != targetSev) break
            back++
        }
        var fwd = 0
        while (fwd < MINUTES_PER_WEEK) {
            val nextIdx = (nowWeekMin + fwd) % MINUTES_PER_WEEK
            if (weekly[nextIdx] != targetSev) break
            fwd++
        }
        if (back + fwd >= MINUTES_PER_WEEK) {
            return "Cả tuần"
        }
        val startWeekMin = (nowWeekMin - back + MINUTES_PER_WEEK) % MINUTES_PER_WEEK
        val endWeekMin = (nowWeekMin + fwd) % MINUTES_PER_WEEK
        val startMod = startWeekMin % MINUTES_PER_DAY
        val endMod = endWeekMin % MINUTES_PER_DAY
        return "${ScheduleHelper.formatTime(startMod / 60, startMod % 60)}–${ScheduleHelper.formatTime(endMod / 60, endMod % 60)}"
    }

    private fun findNextLooserScheduleTransition(
        weekly: IntArray,
        nowWeekMinute: Int,
        baseOfCurrentMinuteMs: Long,
        currentSeverity: Int
    ): Pair<Long, WindowAction>? {
        for (offset in 1 until MINUTES_PER_WEEK) {
            val idx = (nowWeekMinute + offset) % MINUTES_PER_WEEK
            val sev = weekly[idx]
            if (sev < currentSeverity) {
                val action = when (sev) {
                    WindowAction.ALLOW.severity -> WindowAction.ALLOW
                    WindowAction.MINDFUL.severity -> WindowAction.MINDFUL
                    else -> WindowAction.STRICT
                }
                return (baseOfCurrentMinuteMs + offset * 60_000L) to action
            }
        }
        return null
    }

    private fun nextMidnightMs(nowMs: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
    }

    fun formatClockAndDay(targetMs: Long, nowMs: Long): String {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val targetCal = Calendar.getInstance().apply { timeInMillis = targetMs }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(targetMs))
        val sameDay = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
        if (sameDay) return timeFmt

        val tomorrowCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val isTomorrow = tomorrowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
            tomorrowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
        if (isTomorrow) return "ngày mai $timeFmt"

        val dateFmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(targetMs))
        return dateFmt
    }

    fun formatLiveCountdown(remainingMs: Long): String {
        if (remainingMs <= 0L) return "đã đến giờ"
        val totalSeconds = (remainingMs + 999L) / 1000L
        val days = totalSeconds / 86_400L
        val hours = (totalSeconds % 86_400L) / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            days > 0L && hours > 0L -> "còn ${days}n ${hours}g"
            days > 0L -> "còn ${days}n"
            hours > 0L -> String.format(Locale.US, "còn %dg %02dp %02ds", hours, minutes, seconds)
            minutes > 0L -> String.format(Locale.US, "còn %dp %02ds", minutes, seconds)
            else -> "còn ${seconds}s"
        }
    }
}
