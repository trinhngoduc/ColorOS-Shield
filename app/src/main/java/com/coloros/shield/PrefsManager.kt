package com.coloros.shield

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class PrefsManager private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isBlockingEnabled(): Boolean = prefs.getBoolean(KEY_BLOCKING_ENABLED, true)

    fun setBlockingEnabled(enabled: Boolean) {
        val editor = prefs.edit().putBoolean(KEY_BLOCKING_ENABLED, enabled)
        if (enabled) editor.putLong(KEY_PAUSED_UNTIL_MS, 0L)
        editor.apply()
    }

    fun getPausedUntilMs(): Long = prefs.getLong(KEY_PAUSED_UNTIL_MS, 0L)

    fun isPaused(nowMs: Long = System.currentTimeMillis()): Boolean = getPausedUntilMs() > nowMs

    fun pauseForMinutes(minutes: Int) {
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, System.currentTimeMillis() + minutes * 60_000L).apply()
    }

    fun resumeNow() {
        prefs.edit().putLong(KEY_PAUSED_UNTIL_MS, 0L).apply()
    }

    fun getScreenZenRules(): ScreenZenRules {
        return ScreenZenRules(
            mode = BlockMode.fromKey(prefs.getString(KEY_BLOCK_MODE, BlockMode.MINDFUL.key)),
            basePauseSeconds = prefs.getInt(KEY_BASE_PAUSE_SEC, 5),
            extraPausePerOpenSeconds = prefs.getInt(KEY_EXTRA_PAUSE_SEC, 3),
            maxSessionMinutes = prefs.getInt(KEY_MAX_SESSION_MIN, 30),
            maxDailyOpensPerApp = prefs.getInt(KEY_MAX_DAILY_OPENS, 5),
            maxDailyMinutesPerApp = prefs.getInt(KEY_MAX_DAILY_MINUTES, 30)
        )
    }

    fun saveScreenZenRules(rules: ScreenZenRules) {
        prefs.edit()
            .putString(KEY_BLOCK_MODE, rules.mode.key)
            .putInt(KEY_BASE_PAUSE_SEC, rules.basePauseSeconds.coerceIn(0, 60))
            .putInt(KEY_EXTRA_PAUSE_SEC, rules.extraPausePerOpenSeconds.coerceIn(0, 15))
            .putInt(KEY_MAX_SESSION_MIN, rules.maxSessionMinutes.coerceIn(1, 120))
            .putInt(KEY_MAX_DAILY_OPENS, rules.maxDailyOpensPerApp.coerceIn(0, 99))
            .putInt(KEY_MAX_DAILY_MINUTES, rules.maxDailyMinutesPerApp.coerceIn(0, 480))
            .apply()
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
            strictDuringSchedule = prefs.getBoolean(KEY_SCHEDULE_STRICT, true),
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
            .putBoolean(KEY_SCHEDULE_STRICT, config.strictDuringSchedule)
            .putInt(KEY_SCHEDULE_START_HOUR, config.startHour)
            .putInt(KEY_SCHEDULE_START_MINUTE, config.startMinute)
            .putInt(KEY_SCHEDULE_END_HOUR, config.endHour)
            .putInt(KEY_SCHEDULE_END_MINUTE, config.endMinute)
            .putStringSet(KEY_SCHEDULE_DAYS, HashSet(dayStrings))
            .apply()
    }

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

    fun isPackageBlocked(packageName: String): Boolean = getBlockedPackages().contains(packageName)

    fun setPackageBlocked(packageName: String, blocked: Boolean) {
        val updated = HashSet(getBlockedPackages())
        if (blocked) updated.add(packageName) else updated.remove(packageName)
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, updated).apply()
    }

    fun clearAllBlockedPackages() {
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, emptySet()).apply()
    }

    // --- Nhóm ứng dụng độc lập (AppGroup) ---
    fun getAppGroups(): List<AppGroup> {
        val raw = prefs.getString(KEY_APP_GROUPS_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val pkgs = mutableSetOf<String>()
                    val pkgArr = obj.optJSONArray("packages")
                    if (pkgArr != null) {
                        for (j in 0 until pkgArr.length()) {
                            val p = pkgArr.optString(j)
                            if (p.isNotBlank()) pkgs.add(p)
                        }
                    }
                    val rulesObj = obj.optJSONObject("rules")
                    val rules = if (rulesObj != null) {
                        ScreenZenRules(
                            mode = BlockMode.fromKey(rulesObj.optString("mode")),
                            basePauseSeconds = rulesObj.optInt("basePause", 5),
                            extraPausePerOpenSeconds = rulesObj.optInt("extraPause", 3),
                            maxSessionMinutes = rulesObj.optInt("maxSessionMin", 15),
                            maxDailyOpensPerApp = rulesObj.optInt("maxDailyOpens", 5),
                            maxDailyMinutesPerApp = rulesObj.optInt("maxDailyMinutes", 30)
                        )
                    } else {
                        getScreenZenRules()
                    }
                    val schedObj = obj.optJSONObject("schedule")
                    val schedule = if (schedObj != null) {
                        val days = mutableSetOf<Int>()
                        val dayArr = schedObj.optJSONArray("days")
                        if (dayArr != null) {
                            for (k in 0 until dayArr.length()) days.add(dayArr.optInt(k))
                        }
                        ScheduleConfig(
                            enabled = schedObj.optBoolean("enabled", false),
                            strictDuringSchedule = schedObj.optBoolean("strict", false),
                            startHour = schedObj.optInt("startHour", 8),
                            startMinute = schedObj.optInt("startMinute", 0),
                            endHour = schedObj.optInt("endHour", 22),
                            endMinute = schedObj.optInt("endMinute", 0),
                            activeDays = days.ifEmpty { DEFAULT_ACTIVE_DAYS }
                        )
                    } else {
                        getScheduleConfig()
                    }
                    add(
                        AppGroup(
                            id = obj.optString("id", "group_$i"),
                            name = obj.optString("name", "Nhóm $i"),
                            colorKey = obj.optString("colorKey", "teal"),
                            enabled = obj.optBoolean("enabled", true),
                            packages = pkgs,
                            rules = rules,
                            schedule = schedule
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveAppGroups(groups: List<AppGroup>) {
        val array = JSONArray()
        for (g in groups) {
            val pkgs = JSONArray().apply { g.packages.forEach { put(it) } }
            val rulesObj = JSONObject().apply {
                put("mode", g.rules.mode.key)
                put("basePause", g.rules.basePauseSeconds)
                put("extraPause", g.rules.extraPausePerOpenSeconds)
                put("maxSessionMin", g.rules.maxSessionMinutes)
                put("maxDailyOpens", g.rules.maxDailyOpensPerApp)
                put("maxDailyMinutes", g.rules.maxDailyMinutesPerApp)
            }
            val daysArr = JSONArray().apply { g.schedule.activeDays.forEach { put(it) } }
            val schedObj = JSONObject().apply {
                put("enabled", g.schedule.enabled)
                put("strict", g.schedule.strictDuringSchedule)
                put("startHour", g.schedule.startHour)
                put("startMinute", g.schedule.startMinute)
                put("endHour", g.schedule.endHour)
                put("endMinute", g.schedule.endMinute)
                put("days", daysArr)
            }
            array.put(
                JSONObject().apply {
                    put("id", g.id)
                    put("name", g.name)
                    put("colorKey", g.colorKey)
                    put("enabled", g.enabled)
                    put("packages", pkgs)
                    put("rules", rulesObj)
                    put("schedule", schedObj)
                }
            )
        }
        prefs.edit().putString(KEY_APP_GROUPS_JSON, array.toString()).apply()
    }

    fun findActiveGroupForPackage(packageName: String, nowMs: Long = System.currentTimeMillis()): AppGroup? {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMs }
        val groups = getAppGroups()
        if (groups.isNotEmpty()) {
            val matched = groups.firstOrNull { it.packages.contains(packageName) } ?: return null
            if (!matched.enabled) return null
            return if (ScheduleHelper.isWithinSchedule(matched.schedule, calendar)) matched else null
        }
        // Tương thích ngược nếu người dùng chưa chia nhóm.
        return if (getBlockedPackages().contains(packageName)) {
            AppGroup(
                id = "default",
                name = "Mặc định",
                colorKey = "teal",
                enabled = true,
                packages = getBlockedPackages(),
                rules = getScreenZenRules(),
                schedule = getScheduleConfig()
            )
        } else {
            null
        }
    }

    // --- Phiên mở tạm có hẹn giờ ---
    fun isTemporarilyUnlocked(packageName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val map = readUnlockedSessionsJson()
        val obj = map.optJSONObject(packageName) ?: return false
        return obj.optLong("exp", 0L) > nowMs
    }

    fun grantTimedSession(packageName: String, label: String, minutes: Int, nowMs: Long = System.currentTimeMillis()) {
        ensureTodayFresh(nowMs)
        val expiresAt = nowMs + minutes * 60_000L

        val sessions = readUnlockedSessionsJson()
        sessions.put(
            packageName,
            JSONObject().apply {
                put("label", label)
                put("exp", expiresAt)
            }
        )

        val opensMap = readDailyMapJson(KEY_DAILY_OPENS_JSON)
        opensMap.put(packageName, opensMap.optInt(packageName, 0) + 1)

        val minsMap = readDailyMapJson(KEY_DAILY_MINUTES_JSON)
        minsMap.put(packageName, minsMap.optInt(packageName, 0) + minutes)

        prefs.edit()
            .putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString())
            .putString(KEY_DAILY_OPENS_JSON, opensMap.toString())
            .putString(KEY_DAILY_MINUTES_JSON, minsMap.toString())
            .apply()

        recordLogEvent(type = "UNLOCK", packageName = packageName, label = label, minutes = minutes, nowMs = nowMs)
    }

    fun revokeTimedSession(packageName: String) {
        val sessions = readUnlockedSessionsJson()
        sessions.remove(packageName)
        prefs.edit().putString(KEY_UNLOCKED_SESSIONS_JSON, sessions.toString()).apply()
    }

    fun getActiveSessions(nowMs: Long = System.currentTimeMillis()): List<ActiveSessionInfo> {
        val sessions = readUnlockedSessionsJson()
        val result = mutableListOf<ActiveSessionInfo>()
        val keys = sessions.keys()
        while (keys.hasNext()) {
            val pkg = keys.next()
            val obj = sessions.optJSONObject(pkg) ?: continue
            val exp = obj.optLong("exp", 0L)
            if (exp > nowMs) {
                result.add(ActiveSessionInfo(pkg, obj.optString("label", pkg), exp))
            }
        }
        return result.sortedBy { it.expiresAtMs }
    }

    fun getNextSessionExpiryMs(nowMs: Long = System.currentTimeMillis()): Long? {
        return getActiveSessions(nowMs).firstOrNull()?.expiresAtMs
    }

    // --- Thống kê ngày & chuỗi kỷ luật ---
    fun getDailyOpens(packageName: String, nowMs: Long = System.currentTimeMillis()): Int {
        if (!isSameDayKey(nowMs)) return 0
        return readDailyMapJson(KEY_DAILY_OPENS_JSON).optInt(packageName, 0)
    }

    fun getDailyMinutesUsed(packageName: String, nowMs: Long = System.currentTimeMillis()): Int {
        if (!isSameDayKey(nowMs)) return 0
        return readDailyMapJson(KEY_DAILY_MINUTES_JSON).optInt(packageName, 0)
    }

    fun getTotalMinutesUsedToday(nowMs: Long = System.currentTimeMillis()): Int {
        if (!isSameDayKey(nowMs)) return 0
        val obj = readDailyMapJson(KEY_DAILY_MINUTES_JSON)
        var sum = 0
        val keys = obj.keys()
        while (keys.hasNext()) {
            sum += obj.optInt(keys.next(), 0)
        }
        return sum
    }

    fun getTodayTurnBacks(nowMs: Long = System.currentTimeMillis()): Int {
        return if (isSameDayKey(nowMs)) prefs.getInt(KEY_TODAY_TURNBACKS, 0) else 0
    }

    fun getCurrentStreakDays(): Int = prefs.getInt(KEY_STREAK_DAYS, 0)

    fun recordTurnBack(packageName: String, label: String, nowMs: Long = System.currentTimeMillis()) {
        ensureTodayFresh(nowMs)
        val turnBacks = prefs.getInt(KEY_TODAY_TURNBACKS, 0) + 1
        val todayKey = formatDateKey(nowMs)
        val lastStreakDate = prefs.getString(KEY_LAST_STREAK_DATE, "")
        var streak = prefs.getInt(KEY_STREAK_DAYS, 0)

        if (lastStreakDate != todayKey) {
            val yesterdayKey = formatDateKey(nowMs - 86_400_000L)
            streak = if (lastStreakDate == yesterdayKey) streak + 1 else 1
        }

        prefs.edit()
            .putInt(KEY_TODAY_TURNBACKS, turnBacks)
            .putInt(KEY_STREAK_DAYS, streak)
            .putString(KEY_LAST_STREAK_DATE, todayKey)
            .apply()

        recordLogEvent(type = "TURN_BACK", packageName = packageName, label = label, minutes = 0, nowMs = nowMs)
    }

    fun recordLogEvent(
        type: String,
        packageName: String,
        label: String,
        minutes: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        ensureTodayFresh(nowMs)
        val array = JSONArray()
        array.put(
            JSONObject().apply {
                put("type", type)
                put("pkg", packageName)
                put("label", label)
                put("min", minutes)
                put("ts", nowMs)
            }
        )
        for (item in getBlockHistory().take(MAX_HISTORY_ITEMS - 1)) {
            array.put(
                JSONObject().apply {
                    put("type", item.type)
                    put("pkg", item.packageName)
                    put("label", item.label)
                    put("min", item.minutes)
                    put("ts", item.timestampMs)
                }
            )
        }
        prefs.edit().putString(KEY_BLOCK_HISTORY_JSON, array.toString()).apply()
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
                            type = obj.optString("type", "BLOCK"),
                            packageName = pkg,
                            label = obj.optString("label", pkg),
                            minutes = obj.optInt("min", 0),
                            timestampMs = obj.optLong("ts", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun resetTodayStats() {
        prefs.edit()
            .putString(KEY_DAILY_OPENS_JSON, "{}")
            .putString(KEY_DAILY_MINUTES_JSON, "{}")
            .putInt(KEY_TODAY_TURNBACKS, 0)
            .apply()
    }

    fun clearBlockHistory() {
        prefs.edit().remove(KEY_BLOCK_HISTORY_JSON).apply()
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun isSameDayKey(nowMs: Long): Boolean {
        return prefs.getString(KEY_STATS_DATE, "") == formatDateKey(nowMs)
    }

    private fun ensureTodayFresh(nowMs: Long) {
        val today = formatDateKey(nowMs)
        if (prefs.getString(KEY_STATS_DATE, "") != today) {
            prefs.edit()
                .putString(KEY_STATS_DATE, today)
                .putString(KEY_DAILY_OPENS_JSON, "{}")
                .putString(KEY_DAILY_MINUTES_JSON, "{}")
                .putInt(KEY_TODAY_TURNBACKS, 0)
                .apply()
        }
    }

    private fun readUnlockedSessionsJson(): JSONObject {
        val raw = prefs.getString(KEY_UNLOCKED_SESSIONS_JSON, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun readDailyMapJson(key: String): JSONObject {
        val raw = prefs.getString(key, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun formatDateKey(timeMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timeMs))
    }

    companion object {
        const val PREFS_NAME = "coloros_shield_prefs"
        const val KEY_BLOCKING_ENABLED = "blocking_enabled"
        const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        const val KEY_APP_GROUPS_JSON = "app_groups_json"
        const val KEY_PAUSED_UNTIL_MS = "paused_until_ms"
        const val KEY_UNLOCKED_SESSIONS_JSON = "unlocked_sessions_json"

        const val KEY_BLOCK_MODE = "block_mode"
        const val KEY_BASE_PAUSE_SEC = "base_pause_sec"
        const val KEY_EXTRA_PAUSE_SEC = "extra_pause_sec"
        const val KEY_MAX_SESSION_MIN = "max_session_min"
        const val KEY_MAX_DAILY_OPENS = "max_daily_opens"
        const val KEY_MAX_DAILY_MINUTES = "max_daily_minutes"

        const val KEY_SCHEDULE_ENABLED = "schedule_enabled"
        const val KEY_SCHEDULE_STRICT = "schedule_strict"
        const val KEY_SCHEDULE_START_HOUR = "schedule_start_hour"
        const val KEY_SCHEDULE_START_MINUTE = "schedule_start_minute"
        const val KEY_SCHEDULE_END_HOUR = "schedule_end_hour"
        const val KEY_SCHEDULE_END_MINUTE = "schedule_end_minute"
        const val KEY_SCHEDULE_DAYS = "schedule_days"

        const val KEY_STATS_DATE = "stats_date"
        const val KEY_DAILY_OPENS_JSON = "daily_opens_json"
        const val KEY_DAILY_MINUTES_JSON = "daily_minutes_json"
        const val KEY_TODAY_TURNBACKS = "today_turnbacks"
        const val KEY_STREAK_DAYS = "streak_days"
        const val KEY_LAST_STREAK_DATE = "last_streak_date"
        const val KEY_BLOCK_HISTORY_JSON = "block_history_json"

        private const val MAX_HISTORY_ITEMS = 60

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
