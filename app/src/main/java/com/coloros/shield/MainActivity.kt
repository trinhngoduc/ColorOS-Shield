package com.coloros.shield

import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var adapter: AppListAdapter
    private lateinit var previewOverlay: OverlayBlocker

    private lateinit var bottomNav: BottomNavigationView
    private lateinit var tabOverview: View
    private lateinit var tabApps: View
    private lateinit var tabRules: View

    // Overview tab views
    private lateinit var switchMasterBlock: MaterialSwitch
    private lateinit var tvMasterState: TextView
    private lateinit var btnSnooze15m: MaterialButton
    private lateinit var tvStatTurnBacks: TextView
    private lateinit var tvStatStreak: TextView
    private lateinit var tvStatMinutes: TextView
    private lateinit var activeSessionsCard: View
    private lateinit var activeSessionsContainer: LinearLayout
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnGrantAccessibility: MaterialButton
    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnGrantBattery: MaterialButton
    private lateinit var btnAutoLaunch: MaterialButton
    private lateinit var btnTestOverlay: MaterialButton

    // Apps tab views
    private lateinit var tvSelectedCount: TextView
    private lateinit var btnClearAllApps: MaterialButton
    private lateinit var btnFilterAll: MaterialButton
    private lateinit var btnFilterBlocked: MaterialButton
    private lateinit var etSearch: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var rvApps: RecyclerView
    private lateinit var tvEmptyState: TextView

    // Rules tab views
    private lateinit var rgBlockMode: RadioGroup
    private lateinit var rbModeMindful: RadioButton
    private lateinit var rbModeStrict: RadioButton
    private lateinit var etBasePause: EditText
    private lateinit var etExtraPause: EditText
    private lateinit var etMaxSessionMinutes: EditText
    private lateinit var etMaxDailyOpens: EditText
    private lateinit var etMaxDailyMinutes: EditText
    private lateinit var switchScheduleEnabled: MaterialSwitch
    private lateinit var switchScheduleStrict: MaterialSwitch
    private lateinit var btnPickStartTime: MaterialButton
    private lateinit var btnPickEndTime: MaterialButton
    private lateinit var dayChecks: Map<Int, CheckBox>
    private lateinit var btnSaveRules: MaterialButton
    private lateinit var btnResetTodayStats: MaterialButton
    private lateinit var btnClearHistory: MaterialButton
    private lateinit var historyContainer: LinearLayout
    private lateinit var tvHistoryEmpty: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var allInstalledApps: List<AppEntry> = emptyList()
    private var currentQuery: String = ""
    private var showBlockedOnly: Boolean = false

    private var editStartHour = 8
    private var editStartMinute = 0
    private var editEndHour = 22
    private var editEndMinute = 0

    private val liveTickerRunnable = object : Runnable {
        override fun run() {
            updateMasterStateLabel()
            refreshActiveSessions()
            updateKpiStats()
            uiHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarInsets(findViewById(R.id.rootContainer))

        prefs = PrefsManager.getInstance(applicationContext)
        previewOverlay = OverlayBlocker(
            context = this,
            onTurnBackHomeRequested = { _, _, _ -> previewOverlay.hide() },
            onUnlockMinutesRequested = { _, _, _ -> previewOverlay.hide() }
        )

        bindViews()
        setupBottomNavigation()
        setupOverviewControls()
        setupAppsTab()
        setupRulesTab()
        loadInstalledApps()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatuses()
        loadRulesIntoForm()
        refreshHistoryList()
        updateMasterStateLabel()
        updateKpiStats()
        refreshActiveSessions()
        updateSelectedCount()
        uiHandler.removeCallbacks(liveTickerRunnable)
        uiHandler.postDelayed(liveTickerRunnable, 1000L)
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(liveTickerRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        previewOverlay.hide()
        uiHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
    }

    private fun applySystemBarInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, 0)
            bottomNav.setPadding(0, 0, 0, bars.bottom)
            insets
        }
    }

    private fun bindViews() {
        bottomNav = findViewById(R.id.bottomNav)
        tabOverview = findViewById(R.id.tabOverview)
        tabApps = findViewById(R.id.tabApps)
        tabRules = findViewById(R.id.tabRules)

        switchMasterBlock = findViewById(R.id.switchMasterBlock)
        tvMasterState = findViewById(R.id.tvMasterState)
        btnSnooze15m = findViewById(R.id.btnSnooze15m)
        tvStatTurnBacks = findViewById(R.id.tvStatTurnBacks)
        tvStatStreak = findViewById(R.id.tvStatStreak)
        tvStatMinutes = findViewById(R.id.tvStatMinutes)
        activeSessionsCard = findViewById(R.id.cardActiveSessions)
        activeSessionsContainer = findViewById(R.id.activeSessionsContainer)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        btnGrantAccessibility = findViewById(R.id.btnGrantAccessibility)
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnGrantBattery = findViewById(R.id.btnGrantBattery)
        btnAutoLaunch = findViewById(R.id.btnAutoLaunch)
        btnTestOverlay = findViewById(R.id.btnTestOverlay)

        tvSelectedCount = findViewById(R.id.tvSelectedCount)
        btnClearAllApps = findViewById(R.id.btnClearAllApps)
        btnFilterAll = findViewById(R.id.btnFilterAll)
        btnFilterBlocked = findViewById(R.id.btnFilterBlocked)
        etSearch = findViewById(R.id.etSearchApps)
        progressBar = findViewById(R.id.progressLoadingApps)
        rvApps = findViewById(R.id.rvApps)
        tvEmptyState = findViewById(R.id.tvEmptyState)

        rgBlockMode = findViewById(R.id.rgBlockMode)
        rbModeMindful = findViewById(R.id.rbModeMindful)
        rbModeStrict = findViewById(R.id.rbModeStrict)
        etBasePause = findViewById(R.id.etBasePause)
        etExtraPause = findViewById(R.id.etExtraPause)
        etMaxSessionMinutes = findViewById(R.id.etMaxSessionMinutes)
        etMaxDailyOpens = findViewById(R.id.etMaxDailyOpens)
        etMaxDailyMinutes = findViewById(R.id.etMaxDailyMinutes)
        switchScheduleEnabled = findViewById(R.id.switchScheduleEnabled)
        switchScheduleStrict = findViewById(R.id.switchScheduleStrict)
        btnPickStartTime = findViewById(R.id.btnPickStartTime)
        btnPickEndTime = findViewById(R.id.btnPickEndTime)
        dayChecks = mapOf(
            Calendar.MONDAY to findViewById(R.id.cbDayMon),
            Calendar.TUESDAY to findViewById(R.id.cbDayTue),
            Calendar.WEDNESDAY to findViewById(R.id.cbDayWed),
            Calendar.THURSDAY to findViewById(R.id.cbDayThu),
            Calendar.FRIDAY to findViewById(R.id.cbDayFri),
            Calendar.SATURDAY to findViewById(R.id.cbDaySat),
            Calendar.SUNDAY to findViewById(R.id.cbDaySun)
        )
        btnSaveRules = findViewById(R.id.btnSaveRules)
        btnResetTodayStats = findViewById(R.id.btnResetTodayStats)
        btnClearHistory = findViewById(R.id.btnClearHistory)
        historyContainer = findViewById(R.id.historyContainer)
        tvHistoryEmpty = findViewById(R.id.tvHistoryEmpty)
    }

    private fun setupBottomNavigation() {
        bottomNav.setOnItemSelectedListener { item ->
            tabOverview.visibility = if (item.itemId == R.id.nav_overview) View.VISIBLE else View.GONE
            tabApps.visibility = if (item.itemId == R.id.nav_apps) View.VISIBLE else View.GONE
            tabRules.visibility = if (item.itemId == R.id.nav_rules) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_apps) {
                adapter.notifyDataSetChanged()
            } else if (item.itemId == R.id.nav_rules) {
                refreshHistoryList()
            }
            true
        }
    }

    private fun setupOverviewControls() {
        switchMasterBlock.isChecked = prefs.isBlockingEnabled()
        switchMasterBlock.setOnCheckedChangeListener { _, isChecked ->
            prefs.setBlockingEnabled(isChecked)
            updateMasterStateLabel()
        }

        btnSnooze15m.setOnClickListener {
            if (prefs.isPaused()) {
                prefs.resumeNow()
                Toast.makeText(this, R.string.toast_resumed, Toast.LENGTH_SHORT).show()
            } else {
                prefs.pauseForMinutes(15)
                Toast.makeText(this, R.string.toast_snoozed_15m, Toast.LENGTH_SHORT).show()
            }
            updateMasterStateLabel()
        }

        btnGrantAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        }

        btnGrantOverlay.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            )
        }

        btnGrantBattery.setOnClickListener { ColorOSIntents.openBatteryOptimizationSettings(this) }
        btnAutoLaunch.setOnClickListener { ColorOSIntents.openAutoLaunchSettings(this) }
        btnTestOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.toast_need_overlay_first, Toast.LENGTH_SHORT).show()
                btnGrantOverlay.performClick()
            } else {
                val preview = OverlayLaunchData(
                    packageName = packageName,
                    appLabel = getString(R.string.app_name),
                    pauseSeconds = 0,
                    opensToday = 1,
                    maxDailyOpens = 5,
                    minutesUsedToday = 5,
                    maxDailyMinutes = 30,
                    maxGrantableMinutes = 15,
                    unlockAllowed = true,
                    statusMessage = "",
                    promptText = "",
                    turnBacksToday = prefs.getTodayTurnBacks(),
                    isPreviewMode = true
                )
                previewOverlay.show(preview)
            }
        }
    }

    private fun updateMasterStateLabel() {
        val enabled = prefs.isBlockingEnabled()
        val pausedUntil = prefs.getPausedUntilMs()
        val now = System.currentTimeMillis()
        val schedule = prefs.getScheduleConfig()

        when {
            !enabled -> {
                tvMasterState.text = getString(R.string.master_state_off)
                tvMasterState.setTextColor(getColor(R.color.text_secondary))
                btnSnooze15m.visibility = View.GONE
            }
            pausedUntil > now -> {
                val left = ScreenZenLogic.formatCountdown(pausedUntil - now)
                tvMasterState.text = getString(R.string.master_state_snoozed, left)
                tvMasterState.setTextColor(getColor(R.color.status_warning))
                btnSnooze15m.visibility = View.VISIBLE
                btnSnooze15m.text = getString(R.string.btn_resume_now)
            }
            schedule.enabled && !ScheduleHelper.isWithinSchedule(schedule) -> {
                tvMasterState.text = getString(
                    R.string.master_state_outside_schedule,
                    ScheduleHelper.formatTime(schedule.startHour, schedule.startMinute),
                    ScheduleHelper.formatTime(schedule.endHour, schedule.endMinute)
                )
                tvMasterState.setTextColor(getColor(R.color.status_warning))
                btnSnooze15m.visibility = View.VISIBLE
                btnSnooze15m.text = getString(R.string.btn_snooze_15m)
            }
            else -> {
                val modeLabel = if (prefs.getScreenZenRules().mode == BlockMode.STRICT) {
                    getString(R.string.mode_strict_short)
                } else {
                    getString(R.string.mode_mindful_short)
                }
                tvMasterState.text = getString(R.string.master_state_on_mode, modeLabel)
                tvMasterState.setTextColor(getColor(R.color.status_ok))
                btnSnooze15m.visibility = View.VISIBLE
                btnSnooze15m.text = getString(R.string.btn_snooze_15m)
            }
        }
    }

    private fun updateKpiStats() {
        tvStatTurnBacks.text = prefs.getTodayTurnBacks().toString()
        tvStatStreak.text = getString(R.string.stat_days_value, prefs.getCurrentStreakDays())
        tvStatMinutes.text = getString(R.string.stat_minutes_value, prefs.getTotalMinutesUsedToday())
    }

    private fun refreshActiveSessions() {
        val now = System.currentTimeMillis()
        val sessions = prefs.getActiveSessions(now)
        activeSessionsContainer.removeAllViews()

        if (sessions.isEmpty()) {
            activeSessionsCard.visibility = View.GONE
            return
        }

        activeSessionsCard.visibility = View.VISIBLE
        for (session in sessions) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 8, 0, 8)
            }
            val label = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = getString(
                    R.string.active_session_row,
                    session.label,
                    ScreenZenLogic.formatCountdown(session.expiresAtMs - now)
                )
                textSize = 13f
                setTextColor(getColor(R.color.text_primary))
            }
            val lockBtn = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = getString(R.string.btn_lock_now)
                isAllCaps = false
                textSize = 12f
                setTextColor(getColor(R.color.status_missing))
                setOnClickListener {
                    prefs.revokeTimedSession(session.packageName)
                    refreshActiveSessions()
                    Toast.makeText(this@MainActivity, R.string.toast_locked_now, Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(label)
            row.addView(lockBtn)
            activeSessionsContainer.addView(row)
        }
    }

    private fun refreshPermissionStatuses() {
        applyPermissionRow(
            isAccessibilityServiceEnabled(),
            tvAccessibilityStatus,
            btnGrantAccessibility,
            R.string.status_granted,
            R.string.status_missing
        )
        applyPermissionRow(
            Settings.canDrawOverlays(this),
            tvOverlayStatus,
            btnGrantOverlay,
            R.string.status_granted,
            R.string.status_missing
        )
        applyPermissionRow(
            ColorOSIntents.isIgnoringBatteryOptimizations(this),
            tvBatteryStatus,
            btnGrantBattery,
            R.string.status_battery_ok,
            R.string.status_battery_restricted
        )
    }

    private fun applyPermissionRow(
        granted: Boolean,
        tvStatus: TextView,
        btnAction: MaterialButton,
        okText: Int,
        missingText: Int
    ) {
        tvStatus.text = getString(if (granted) okText else missingText)
        tvStatus.setTextColor(getColor(if (granted) R.color.status_ok else R.color.status_missing))
        btnAction.text = getString(if (granted) R.string.btn_open_settings else R.string.btn_grant_permission)
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, AppBlockerService::class.java)
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any {
            it.equals(expected.flattenToString(), true) || it.equals(expected.flattenToShortString(), true)
        }
    }

    // --- Apps Tab ---
    private fun setupAppsTab() {
        adapter = AppListAdapter(
            isBlockedProvider = { pkg -> prefs.isPackageBlocked(pkg) },
            usageMetaProvider = { pkg ->
                val rules = prefs.getScreenZenRules()
                val opens = prefs.getDailyOpens(pkg)
                val mins = prefs.getDailyMinutesUsed(pkg)
                val openPart = if (rules.maxDailyOpensPerApp > 0) "$opens/${rules.maxDailyOpensPerApp} lần" else "$opens lần"
                val minPart = if (rules.maxDailyMinutesPerApp > 0) "$mins/${rules.maxDailyMinutesPerApp}p" else "${mins}p"
                "Hôm nay: $openPart · $minPart"
            },
            onToggleBlocked = { pkg, shouldBlock ->
                prefs.setPackageBlocked(pkg, shouldBlock)
                updateSelectedCount()
                if (showBlockedOnly && !shouldBlock) filterApps()
            }
        )
        rvApps.layoutManager = LinearLayoutManager(this)
        rvApps.adapter = adapter

        updateFilterButtons()
        btnFilterAll.setOnClickListener {
            showBlockedOnly = false
            updateFilterButtons()
            filterApps()
        }
        btnFilterBlocked.setOnClickListener {
            showBlockedOnly = true
            updateFilterButtons()
            filterApps()
        }
        btnClearAllApps.setOnClickListener {
            if (prefs.getBlockedPackages().isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_clear_all_title)
                .setMessage(R.string.dialog_clear_all_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_clear_all) { _, _ ->
                    prefs.clearAllBlockedPackages()
                    updateSelectedCount()
                    filterApps()
                    adapter.notifyDataSetChanged()
                }
                .show()
        }
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim().orEmpty()
                filterApps()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun updateFilterButtons() {
        btnFilterAll.isEnabled = showBlockedOnly
        btnFilterBlocked.isEnabled = !showBlockedOnly
        btnFilterAll.alpha = if (!showBlockedOnly) 1f else 0.65f
        btnFilterBlocked.alpha = if (showBlockedOnly) 1f else 0.65f
    }

    private fun loadInstalledApps() {
        progressBar.visibility = View.VISIBLE
        rvApps.visibility = View.GONE
        tvEmptyState.visibility = View.GONE

        executor.execute {
            val pm = packageManager
            val launchIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    launchIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
            }
            val unique = linkedMapOf<String, AppEntry>()
            for (info in resolveInfos) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == packageName || unique.containsKey(pkg)) continue
                val label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
                val icon = try { info.loadIcon(pm) } catch (_: Exception) { null }
                unique[pkg] = AppEntry(pkg, label, icon)
            }
            val blocked = prefs.getBlockedPackages()
            val sorted = unique.values.sortedWith(
                compareByDescending<AppEntry> { blocked.contains(it.packageName) }
                    .thenBy { it.label.lowercase() }
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allInstalledApps = sorted
                progressBar.visibility = View.GONE
                filterApps()
                updateSelectedCount()
            }
        }
    }

    private fun filterApps() {
        val blocked = prefs.getBlockedPackages()
        val filtered = allInstalledApps.filter { app ->
            val matchBlock = !showBlockedOnly || blocked.contains(app.packageName)
            val matchQuery = currentQuery.isEmpty() ||
                app.label.contains(currentQuery, true) ||
                app.packageName.contains(currentQuery, true)
            matchBlock && matchQuery
        }
        adapter.submitList(filtered)
        val has = filtered.isNotEmpty()
        rvApps.visibility = if (has) View.VISIBLE else View.GONE
        tvEmptyState.visibility = if (has) View.GONE else View.VISIBLE
        tvEmptyState.text = getString(
            if (showBlockedOnly && currentQuery.isEmpty()) R.string.empty_blocked_filter else R.string.empty_search_result
        )
    }

    private fun updateSelectedCount() {
        val count = prefs.getBlockedPackages().size
        tvSelectedCount.text = getString(R.string.selected_apps_count, count)
        btnClearAllApps.visibility = if (count > 0) View.VISIBLE else View.GONE
    }

    // --- Rules Tab ---
    private fun setupRulesTab() {
        loadRulesIntoForm()
        btnPickStartTime.setOnClickListener {
            TimePickerDialog(this, { _, h, m ->
                editStartHour = h
                editStartMinute = m
                btnPickStartTime.text = ScheduleHelper.formatTime(h, m)
            }, editStartHour, editStartMinute, true).show()
        }
        btnPickEndTime.setOnClickListener {
            TimePickerDialog(this, { _, h, m ->
                editEndHour = h
                editEndMinute = m
                btnPickEndTime.text = ScheduleHelper.formatTime(h, m)
            }, editEndHour, editEndMinute, true).show()
        }
        btnSaveRules.setOnClickListener {
            val mode = if (rbModeStrict.isChecked) BlockMode.STRICT else BlockMode.MINDFUL
            val rules = ScreenZenRules(
                mode = mode,
                basePauseSeconds = etBasePause.text.toString().toIntOrNull() ?: 5,
                extraPausePerOpenSeconds = etExtraPause.text.toString().toIntOrNull() ?: 3,
                maxSessionMinutes = etMaxSessionMinutes.text.toString().toIntOrNull() ?: 30,
                maxDailyOpensPerApp = etMaxDailyOpens.text.toString().toIntOrNull() ?: 5,
                maxDailyMinutesPerApp = etMaxDailyMinutes.text.toString().toIntOrNull() ?: 30
            )
            prefs.saveScreenZenRules(rules)

            val selectedDays = dayChecks.filterValues { it.isChecked }.keys.toSet()
            prefs.saveScheduleConfig(
                ScheduleConfig(
                    enabled = switchScheduleEnabled.isChecked,
                    strictDuringSchedule = switchScheduleStrict.isChecked,
                    startHour = editStartHour,
                    startMinute = editStartMinute,
                    endHour = editEndHour,
                    endMinute = editEndMinute,
                    activeDays = selectedDays.ifEmpty { PrefsManager.DEFAULT_ACTIVE_DAYS }
                )
            )
            updateMasterStateLabel()
            Toast.makeText(this, R.string.toast_rules_saved, Toast.LENGTH_SHORT).show()
        }
        btnResetTodayStats.setOnClickListener {
            prefs.resetTodayStats()
            updateKpiStats()
            adapter.notifyDataSetChanged()
            Toast.makeText(this, R.string.toast_stats_reset, Toast.LENGTH_SHORT).show()
        }
        btnClearHistory.setOnClickListener {
            prefs.clearBlockHistory()
            refreshHistoryList()
            Toast.makeText(this, R.string.toast_history_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadRulesIntoForm() {
        val rules = prefs.getScreenZenRules()
        if (rules.mode == BlockMode.STRICT) rbModeStrict.isChecked = true else rbModeMindful.isChecked = true
        etBasePause.setText(rules.basePauseSeconds.toString())
        etExtraPause.setText(rules.extraPausePerOpenSeconds.toString())
        etMaxSessionMinutes.setText(rules.maxSessionMinutes.toString())
        etMaxDailyOpens.setText(rules.maxDailyOpensPerApp.toString())
        etMaxDailyMinutes.setText(rules.maxDailyMinutesPerApp.toString())

        val schedule = prefs.getScheduleConfig()
        switchScheduleEnabled.isChecked = schedule.enabled
        switchScheduleStrict.isChecked = schedule.strictDuringSchedule
        editStartHour = schedule.startHour
        editStartMinute = schedule.startMinute
        editEndHour = schedule.endHour
        editEndMinute = schedule.endMinute
        btnPickStartTime.text = ScheduleHelper.formatTime(editStartHour, editStartMinute)
        btnPickEndTime.text = ScheduleHelper.formatTime(editEndHour, editEndMinute)
        for ((day, cb) in dayChecks) {
            cb.isChecked = schedule.activeDays.contains(day)
        }
    }

    private fun refreshHistoryList() {
        val entries = prefs.getBlockHistory()
        historyContainer.removeAllViews()
        if (entries.isEmpty()) {
            tvHistoryEmpty.visibility = View.VISIBLE
            return
        }
        tvHistoryEmpty.visibility = View.GONE
        val fmt = SimpleDateFormat("HH:mm · dd/MM", Locale.getDefault())
        for (item in entries.take(25)) {
            val actionText = when (item.type) {
                "UNLOCK" -> "Mở tạm ${item.minutes}p"
                "TURN_BACK" -> "Tự chủ quay lại"
                else -> "Đã chặn"
            }
            val row = TextView(this).apply {
                text = "${item.label} — $actionText\n${item.packageName} · ${fmt.format(Date(item.timestampMs))}"
                textSize = 12f
                setTextColor(getColor(R.color.text_primary))
                setPadding(0, 12, 0, 12)
            }
            historyContainer.addView(row)
            historyContainer.addView(
                View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    setBackgroundColor(getColor(R.color.divider_color))
                }
            )
        }
    }
}
