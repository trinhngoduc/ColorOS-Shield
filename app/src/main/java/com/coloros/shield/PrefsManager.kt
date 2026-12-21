package com.coloros.shield

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class BlockLogEntry(
    val packageName: String,
    val label: String,
    val timestampMs: Long
)

/**
 * Quản lý SharedPreferences an toàn cho MainActivity, AppBlockerService và ShieldTileService.
 * Lưu bản sao Set<String> mới mỗi lần ghi để tránh lỗi biến đổi trực tiếp
 * tập dữ liệu trả về từ SharedPreferences.getStringSet().
 */
class PrefsManager private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isBlockingEnabled(): Boolean = prefs.getBoolean(KEY_BLOCKING_ENABLED, true)

    fun setBlockingEnabled(enabled: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_BLOCKING_ENABLED, enabled)
        if (enabled) {
            // Bật lại công tắc chính thì xóa trạng thái tạm nghỉ nếu còn.
            editor.putLong(KEY_PAUSED_UNTIL_MS, 0L)
        }
        editor.apply()
    }

    fun getPausedUntilMs(): Long = prefs.getLong(KEY_PAUSED_UNTIL_MS, 0L)

    fun isPaused(nowMs: Long = System.currentTimeMillis()): Boolean {
        return getPausedUntilMs() > nowMs
    }

    fun pauseForMinutes(minutes: Int) {
        val untilMs = System.currentTimeMillis() + minutes * 60_000L
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, untilMs).apply()
    }

    fun resumeNow() {
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, 0L).apply()
    }

    fun getScheduleConfig(): ScheduleConfig {
        val storedDays = prefs.getStringSet(KEY_SCHEDULE_DAYS, null)
        val activeDays = if (storedDays.isNullOrEmpty()) {
            DEFAULT_ACTIVE_DAYS
        } else {
            storedDays.mapNotNull { it.toIntOrNull() }.toSet().ifEmpty { DEFAULT_ACTIVE_DAYS }
        }
        return ScheduleConfig(
            enabled = prefs.getBoolean(KEY_SCHEDULE_ENABLED, false),
            startHour = prefs.getInt(KEY_SCHEDULE_START_HOUR, 8),
            startMinute = prefs.getInt(KEY_SCHEDULE_START_MINUTE, 0),
            endHour = prefs.getInt(KEY_SCHEDULE_END_HOUR, 22),
            endMinute = prefs.getInt(KEY_SCHEDULE_END_MINUTE, 0),
            activeDays = activeDays
        )
    }

    fun saveScheduleConfig(config: ScheduleConfig) {
        val dayStrings = config.activeDays.map { it.toString() }.toSet()
        prefs.edit()
            .putBoolean(KEY_SCHEDULE_ENABLED, config.enabled)
            .putInt(KEY_SCHEDULE_START_HOUR, config.startHour)
            .putInt(KEY_SCHEDULE_START_MINUTE, config.startMinute)
            .putInt(KEY_SCHEDULE_END_HOUR, config.endHour)
            .putInt(KEY_SCHEDULE_END_MINUTE, config.endMinute)
            .putStringSet(KEY_SCHEDULE_DAYS, HashSet(dayStrings))
            .apply()
    }

    /**
     * Trả về true khi chế độ chặn đang bật, KHÔNG trong thời gian tạm nghỉ
     * và nằm trong khung giờ lịch chặn (nếu lịch đang bật).
     */
    fun isBlockingActiveNow(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isBlockingEnabled()) return false
        if (isPaused(nowMs)) return false
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        return ScheduleHelper.isWithinSchedule(getScheduleConfig(), calendar)
    }

    fun getBlockedPackages(): Set<String> {
        val stored = prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet())
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun isPackageBlocked(packageName: String): Boolean {
        return getBlockedPackages().contains(packageName)
    }

    fun setPackageBlocked(packageName: String, blocked: Boolean) {
        val updated = HashSet(getBlockedPackages())
        if (blocked) {
            updated.add(packageName)
        } else {
            updated.remove(packageName)
        }
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, updated).apply()
    }

    fun clearAllBlockedPackages() {
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, emptySet()).apply()
    }

    fun recordBlockEvent(packageName: String, label: String, nowMs: Long = System.currentTimeMillis()) {
        val todayKey = formatDateKey(nowMs)
        val savedDate = prefs.getString(KEY_TODAY_DATE, "")
        val currentCount = if (savedDate == todayKey) prefs.getInt(KEY_TODAY_COUNT, 0) else 0

        val array = JSONArray()
        array.put(
            JSONObject().apply {
                put("pkg", packageName)
                put("label", label)
                put("ts", nowMs)
            }
        )

        val existing = getBlockHistory()
        for (item in existing.take(MAX_HISTORY_ITEMS - 1)) {
            array.put(
                JSONObject().apply {
                    put("pkg", item.packageName)
                    put("label", item.label)
                    put("ts", item.timestampMs)
                }
            )
        }

        prefs.edit()
            .putString(KEY_TODAY_DATE, todayKey)
            .putInt(KEY_TODAY_COUNT, currentCount + 1)
            .putString(KEY_BLOCK_HISTORY_JSON, array.toString())
            .apply()
    }

    fun getTodayBlockCount(nowMs: Long = System.currentTimeMillis()): Int {
        val savedDate = prefs.getString(KEY_TODAY_DATE, "")
        return if (savedDate == formatDateKey(nowMs)) prefs.getInt(KEY_TODAY_COUNT, 0) else 0
    }

    fun getBlockHistory(): List<BlockLogEntry> {
        val raw = prefs.getString(KEY_BLOCK_HISTORY_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkg = obj.optString("pkg")
                    if (pkg.isBlank()) continue
                    add(
                        BlockLogEntry(
                            packageName = pkg,
                            label = obj.optString("label", pkg),
                            timestampMs = obj.optLong("ts", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearBlockHistory() {
        prefs.edit()
            .remove(KEY_BLOCK_HISTORY_JSON)
            .putInt(KEY_TODAY_COUNT, 0)
            .apply()
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun formatDateKey(timeMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date(timeMs))
    }

    companion object {
        const val PREFS_NAME = "coloros_shield_prefs"
        const val KEY_BLOCKING_ENABLED = "blocking_enabled"
        const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        const val KEY_PAUSED_UNTIL_MS = "paused_until_ms"
        const val KEY_SCHEDULE_ENABLED = "schedule_enabled"
        const val KEY_SCHEDULE_START_HOUR = "schedule_start_hour"
        const val KEY_SCHEDULE_START_MINUTE = "schedule_start_minute"
        const val KEY_SCHEDULE_END_HOUR = "schedule_end_hour"
        const val KEY_SCHEDULE_END_MINUTE = "schedule_end_minute"
        const val KEY_SCHEDULE_DAYS = "schedule_days"
        const val KEY_TODAY_DATE = "today_block_date"
        const val KEY_TODAY_COUNT = "today_block_count"
        const val KEY_BLOCK_HISTORY_JSON = "block_history_json"

        private const val MAX_HISTORY_ITEMS = 50

        val DEFAULT_ACTIVE_DAYS: Set<Int> = setOf(
            Calendar.MONDAY,
            Calendar.TUESDAY,
            Calendar.WEDNESDAY,
            Calendar.THURSDAY,
            Calendar.FRIDAY,
            Calendar.SATURDAY,
            Calendar.SUNDAY
        )

        @Volatile
        private var instance: PrefsManager? = null

        fun getInstance(context: Context): PrefsManager {
            return instance ?: synchronized(this) {
                instance ?: PrefsManager(context).also { instance = it }
            }
        }
    }
}
