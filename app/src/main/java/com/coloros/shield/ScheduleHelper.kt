package com.coloros.shield

import java.util.Calendar
import java.util.Locale

data class ScheduleConfig(
    val enabled: Boolean,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val activeDays: Set<Int>
)

object ScheduleHelper {

    fun isWithinSchedule(config: ScheduleConfig, calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!config.enabled) return true
        if (config.activeDays.isEmpty()) return false

        val nowMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val startMinutes = config.startHour * 60 + config.startMinute
        val endMinutes = config.endHour * 60 + config.endMinute
        val today = calendar.get(Calendar.DAY_OF_WEEK)

        if (startMinutes == endMinutes) {
            return config.activeDays.contains(today)
        }

        return if (startMinutes < endMinutes) {
            config.activeDays.contains(today) && nowMinutes in startMinutes until endMinutes
        } else {
            // Khung giờ qua đêm (ví dụ 22:00 -> 06:00 sáng hôm sau).
            val yesterday = if (today == Calendar.SUNDAY) Calendar.SATURDAY else today - 1
            (nowMinutes >= startMinutes && config.activeDays.contains(today)) ||
                (nowMinutes < endMinutes && config.activeDays.contains(yesterday))
        }
    }

    fun formatTime(hour: Int, minute: Int): String {
        return String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    }
}
