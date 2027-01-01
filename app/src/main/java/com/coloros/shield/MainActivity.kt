package com.coloros.shield

import android.app.Dialog
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.view.inputmethod.EditorInfo
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var previewOverlay: OverlayBlocker

    private lateinit var bottomNav: BottomNavigationView
    private lateinit var tabOverview: View
    private lateinit var tabGroups: View
    private lateinit var tabProtection: View

    // Tab 1: Overview (no casual OFF / Snooze buttons!)
    private lateinit var cardHeroStatus: View
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvStatusTitle: TextView
    private lateinit var tvStatusSubtitle: TextView
    private lateinit var btnQuickEnableProtection: MaterialButton
    private lateinit var btnGoToProtectionTab: MaterialButton
    private lateinit var tvStatTurnBacks: TextView
    private lateinit var tvStatStreak: TextView
    private lateinit var tvStatMinutes: TextView
    private lateinit var cardPermissionsWarning: View
    private lateinit var tvPermWarningSubtitle: TextView
    private lateinit var btnFixPermissions: MaterialButton
    private lateinit var btnWeeklyTurnBacks: MaterialButton
    private lateinit var btnWeeklyMinutes: MaterialButton
    private lateinit var tvWeeklySummary: TextView
    private lateinit var weeklyChartContainer: LinearLayout
    private lateinit var cardActiveSessions: View
    private lateinit var activeSessionsContainer: LinearLayout
    private lateinit var overviewGroupsContainer: LinearLayout
    private lateinit var btnOverviewManageGroups: MaterialButton

    // Tab 2: App Groups
    private lateinit var btnCreateGroup: MaterialButton
    private lateinit var groupsListContainer: LinearLayout
    private lateinit var tvFreeAppsSummary: TextView

    // Tab 3: Per-group Friction Overview, Permissions & ColorOS Setup
    private lateinit var protectionGroupsFrictionContainer: LinearLayout
    private lateinit var tvMonitoringModeHint: TextView
    private lateinit var rowPermissionUsageAccess: View
    private lateinit var tvUsageAccessStatus: TextView
    private lateinit var btnGrantUsageAccess: MaterialButton
    private lateinit var rowPermissionAccessibility: View
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnGrantAccessibility: MaterialButton
    private lateinit var rowPermissionOverlay: View
    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var rowPermissionBattery: View
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnGrantBattery: MaterialButton
    private lateinit var btnToggleGrantedPermissions: MaterialButton
    private var showGrantedPermissions = false
    private lateinit var btnAutoLaunch: MaterialButton
    private lateinit var btnTestOverlay: MaterialButton
    private lateinit var cardSmartExcludeSubApps: View
    private lateinit var switchSmartExcludeSubApps: MaterialSwitch
    private lateinit var tvUninstallGuardStatus: TextView
    private lateinit var switchUninstallGuard: MaterialSwitch
    private var updatingUninstallGuardSwitch = false
    private lateinit var btnExportBackup: MaterialButton
    private lateinit var btnImportBackup: MaterialButton
    private lateinit var btnEditCustomPrompts: MaterialButton
    private lateinit var btnPinQuickLockBarWidget: MaterialButton
    private lateinit var btnPinQuickLockWidget: MaterialButton
    private lateinit var btnPinQuickLockLargeWidget: MaterialButton
    private lateinit var previewContainerQLBar: android.widget.FrameLayout
    private lateinit var previewContainerQLMedium: android.widget.FrameLayout
    private lateinit var previewContainerQLLarge: android.widget.FrameLayout
    private lateinit var btnEditQuickLockPresets: MaterialButton
    private lateinit var btnFilterAll: MaterialButton
    private lateinit var btnFilterBlock: MaterialButton
    private lateinit var btnFilterUnlock: MaterialButton
    private lateinit var btnFilterTurnBack: MaterialButton
    private lateinit var btnFilterFriction: MaterialButton
    private lateinit var btnResetTodayStats: MaterialButton
    private lateinit var btnClearHistory: MaterialButton
    private lateinit var historyContainer: LinearLayout
    private lateinit var tvHistoryEmpty: TextView
    private lateinit var btnRequestSnooze15m: MaterialButton
    private lateinit var btnRequestDisableAll: MaterialButton

    private val executor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var allInstalledApps: List<AppEntry> = emptyList()
    private var appLabelsByPackage: Map<String, String> = emptyMap()
    private var activeFrictionTimer: CountDownTimer? = null
    private var selectedHistoryFilter: String = "ALL"
    private var showWeeklyTurnBacks: Boolean = true

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        UsageStatsBlockerService.syncState(this)
        refreshPermissionStatuses()
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val json = prefs.exportBackupJson()
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: throw IllegalStateException("Không thể mở luồng ghi tệp.")
            Toast.makeText(this, R.string.toast_backup_exported, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.toast_backup_export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val raw = try {
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        } catch (_: Exception) {
            null
        }
        if (raw.isNullOrBlank()) {
            Toast.makeText(this, "Không đọc được nội dung file sao lưu.", Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.import_confirm_title)
            .setMessage(R.string.import_confirm_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_confirm_import) { _, _ ->
                val result = prefs.importBackupJson(raw)
                result.onSuccess { count ->
                    refreshOverviewStatus()
                    refreshGroupsLists()
                    refreshProtectionFrictionOverview()
                    refreshWidgetPreviews()
                    refreshHistoryList()
                    updateKpiStats()
                    refreshActiveSessions()
                    UsageStatsBlockerService.syncState(this)
                    Toast.makeText(this, getString(R.string.toast_backup_imported, count), Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(this, err.message ?: "Không thể khôi phục sao lưu.", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private val liveTickerRunnable = object : Runnable {
        override fun run() {
            refreshOverviewStatus()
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
        prefs.ensureDefaultGroupsInitialized()

        previewOverlay = OverlayBlocker(
            context = this,
            onTurnBackHomeRequested = { _, _, _ -> previewOverlay.hide() },
            onUnlockMinutesRequested = { _, _, _ -> previewOverlay.hide() }
        )

        bindViews()
        setupBottomNavigation()
        setupOverviewTab()
        setupGroupsTab()
        setupProtectionTab()
        loadInstalledApps()

        handleLaunchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(launchIntent: Intent?) {
        val targetTab = launchIntent?.getStringExtra(EXTRA_OPEN_TAB)
        if (!targetTab.isNullOrBlank()) {
            launchIntent.removeExtra(EXTRA_OPEN_TAB)
            when (targetTab) {
                TAB_GROUPS -> bottomNav.selectedItemId = R.id.nav_groups
                TAB_PROTECTION -> bottomNav.selectedItemId = R.id.nav_protection
                else -> bottomNav.selectedItemId = R.id.nav_overview
            }
        }
        if (launchIntent?.getBooleanExtra(EXTRA_OPEN_FRICTION_PAUSE, false) == true) {
            // Xóa extra ngay để khi xoay màn hình / recreate Activity không tự bật lại hộp thoại.
            launchIntent.removeExtra(EXTRA_OPEN_FRICTION_PAUSE)
            bottomNav.selectedItemId = R.id.nav_protection
            uiHandler.postDelayed({
                val (strictestCfg, sourceName) = FrictionLogic.pickStrictestConfig(prefs.getAppGroups())
                val sourceHint = if (sourceName != null) " (áp dụng mức của nhóm $sourceName)" else ""
                requestSensitiveAction(
                    title = getString(R.string.friction_title_snooze),
                    subtitle = getString(R.string.friction_subtitle_snooze) + sourceHint,
                    frictionConfig = strictestCfg
                ) { reason ->
                    prefs.pauseForMinutes(15)
                    prefs.recordLogEvent("FRICTION", packageName, "Tạm nghỉ 15 phút", 15, reason = reason)
                    refreshOverviewStatus()
                    refreshHistoryList()
                    Toast.makeText(this, R.string.toast_snoozed_15m, Toast.LENGTH_SHORT).show()
                }
            }, 220L)
        }
    }

    override fun onResume() {
        super.onResume()
        isForeground = true
        lastResumeMs = System.currentTimeMillis()
        UsageStatsBlockerService.syncState(this)
        refreshPermissionStatuses()
        refreshProtectionFrictionOverview()
        refreshOverviewStatus()
        refreshGroupsLists()
        refreshHistoryList()
        updateKpiStats()
        refreshActiveSessions()
        uiHandler.removeCallbacks(liveTickerRunnable)
        uiHandler.postDelayed(liveTickerRunnable, 1000L)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        Companion.hasFocus = hasFocus
    }

    override fun onPause() {
        super.onPause()
        isForeground = false
        hasFocus = false
        uiHandler.removeCallbacks(liveTickerRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        activeFrictionTimer?.cancel()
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
        tabGroups = findViewById(R.id.tabGroups)
        tabProtection = findViewById(R.id.tabProtection)

        cardHeroStatus = findViewById(R.id.cardHeroStatus)
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvStatusTitle = findViewById(R.id.tvStatusTitle)
        tvStatusSubtitle = findViewById(R.id.tvStatusSubtitle)
        btnQuickEnableProtection = findViewById(R.id.btnQuickEnableProtection)
        btnGoToProtectionTab = findViewById(R.id.btnGoToProtectionTab)
        tvStatTurnBacks = findViewById(R.id.tvStatTurnBacks)
        tvStatStreak = findViewById(R.id.tvStatStreak)
        tvStatMinutes = findViewById(R.id.tvStatMinutes)
        cardPermissionsWarning = findViewById(R.id.cardPermissionsWarning)
        tvPermWarningSubtitle = findViewById(R.id.tvPermWarningSubtitle)
        btnFixPermissions = findViewById(R.id.btnFixPermissions)
        btnWeeklyTurnBacks = findViewById(R.id.btnWeeklyTurnBacks)
        btnWeeklyMinutes = findViewById(R.id.btnWeeklyMinutes)
        tvWeeklySummary = findViewById(R.id.tvWeeklySummary)
        weeklyChartContainer = findViewById(R.id.weeklyChartContainer)
        cardActiveSessions = findViewById(R.id.cardActiveSessions)
        activeSessionsContainer = findViewById(R.id.activeSessionsContainer)
        overviewGroupsContainer = findViewById(R.id.overviewGroupsContainer)
        btnOverviewManageGroups = findViewById(R.id.btnOverviewManageGroups)

        btnCreateGroup = findViewById(R.id.btnCreateGroup)
        groupsListContainer = findViewById(R.id.groupsListContainer)
        tvFreeAppsSummary = findViewById(R.id.tvFreeAppsSummary)

        protectionGroupsFrictionContainer = findViewById(R.id.protectionGroupsFrictionContainer)
        tvMonitoringModeHint = findViewById(R.id.tvMonitoringModeHint)
        rowPermissionUsageAccess = findViewById(R.id.rowPermissionUsageAccess)
        tvUsageAccessStatus = findViewById(R.id.tvUsageAccessStatus)
        btnGrantUsageAccess = findViewById(R.id.btnGrantUsageAccess)
        rowPermissionAccessibility = findViewById(R.id.rowPermissionAccessibility)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        btnGrantAccessibility = findViewById(R.id.btnGrantAccessibility)
        rowPermissionOverlay = findViewById(R.id.rowPermissionOverlay)
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        rowPermissionBattery = findViewById(R.id.rowPermissionBattery)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnGrantBattery = findViewById(R.id.btnGrantBattery)
        btnToggleGrantedPermissions = findViewById(R.id.btnToggleGrantedPermissions)
        btnAutoLaunch = findViewById(R.id.btnAutoLaunch)
        btnTestOverlay = findViewById(R.id.btnTestOverlay)
        cardSmartExcludeSubApps = findViewById(R.id.cardSmartExcludeSubApps)
        switchSmartExcludeSubApps = findViewById(R.id.switchSmartExcludeSubApps)
        tvUninstallGuardStatus = findViewById(R.id.tvUninstallGuardStatus)
        switchUninstallGuard = findViewById(R.id.switchUninstallGuard)
        btnExportBackup = findViewById(R.id.btnExportBackup)
        btnImportBackup = findViewById(R.id.btnImportBackup)
        btnEditCustomPrompts = findViewById(R.id.btnEditCustomPrompts)
        btnPinQuickLockBarWidget = findViewById(R.id.btnPinQuickLockBarWidget)
        btnPinQuickLockWidget = findViewById(R.id.btnPinQuickLockWidget)
        btnPinQuickLockLargeWidget = findViewById(R.id.btnPinQuickLockLargeWidget)
        previewContainerQLBar = findViewById(R.id.previewContainerQLBar)
        previewContainerQLMedium = findViewById(R.id.previewContainerQLMedium)
        previewContainerQLLarge = findViewById(R.id.previewContainerQLLarge)
        btnEditQuickLockPresets = findViewById(R.id.btnEditQuickLockPresets)
        btnFilterAll = findViewById(R.id.btnFilterAll)
        btnFilterBlock = findViewById(R.id.btnFilterBlock)
        btnFilterUnlock = findViewById(R.id.btnFilterUnlock)
        btnFilterTurnBack = findViewById(R.id.btnFilterTurnBack)
        btnFilterFriction = findViewById(R.id.btnFilterFriction)
        btnResetTodayStats = findViewById(R.id.btnResetTodayStats)
        btnClearHistory = findViewById(R.id.btnClearHistory)
        historyContainer = findViewById(R.id.historyContainer)
        tvHistoryEmpty = findViewById(R.id.tvHistoryEmpty)
        btnRequestSnooze15m = findViewById(R.id.btnRequestSnooze15m)
        btnRequestDisableAll = findViewById(R.id.btnRequestDisableAll)
    }

    private fun setupBottomNavigation() {
        bottomNav.setOnItemSelectedListener { item ->
            tabOverview.visibility = if (item.itemId == R.id.nav_overview) View.VISIBLE else View.GONE
            tabGroups.visibility = if (item.itemId == R.id.nav_groups) View.VISIBLE else View.GONE
            tabProtection.visibility = if (item.itemId == R.id.nav_protection) View.VISIBLE else View.GONE
            when (item.itemId) {
                R.id.nav_overview -> {
                    refreshOverviewStatus()
                    refreshGroupsLists()
                }
                R.id.nav_groups -> refreshGroupsLists()
                R.id.nav_protection -> {
                    refreshProtectionFrictionOverview()
                    refreshPermissionStatuses()
                    refreshHistoryList()
                }
            }
            true
        }
    }

    private fun setupOverviewTab() {
        btnQuickEnableProtection.setOnClickListener {
            prefs.setBlockingEnabled(true)
            prefs.resumeNow()
            refreshOverviewStatus()
            Toast.makeText(this, R.string.toast_resumed, Toast.LENGTH_SHORT).show()
        }
        btnGoToProtectionTab.setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_protection
        }
        btnFixPermissions.setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_protection
        }
        btnOverviewManageGroups.setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_groups
        }
        btnWeeklyTurnBacks.setOnClickListener {
            showWeeklyTurnBacks = true
            updateWeeklyChartButtons()
            refreshWeeklyChart()
        }
        btnWeeklyMinutes.setOnClickListener {
            showWeeklyTurnBacks = false
            updateWeeklyChartButtons()
            refreshWeeklyChart()
        }
        updateWeeklyChartButtons()
    }

    private fun updateWeeklyChartButtons() {
        val pairs = listOf(true to btnWeeklyTurnBacks, false to btnWeeklyMinutes)
        for ((isTurnBackBtn, btn) in pairs) {
            val selected = isTurnBackBtn == showWeeklyTurnBacks
            val activeColor = if (isTurnBackBtn) R.color.accent_primary else R.color.group_amber
            btn.backgroundTintList = ColorStateList.valueOf(
                getColor(if (selected) activeColor else R.color.card_bg)
            )
            btn.setTextColor(getColor(if (selected) R.color.card_bg else R.color.text_primary))
            btn.strokeColor = ColorStateList.valueOf(
                getColor(if (selected) activeColor else R.color.divider_soft)
            )
        }
    }

    private fun refreshWeeklyChart() {
        WeeklyStatsChartHelper.render(
            context = this,
            chartContainer = weeklyChartContainer,
            summaryTextView = tvWeeklySummary,
            points = prefs.getLast7DaysStats(),
            showTurnBacks = showWeeklyTurnBacks
        )
    }

    private fun refreshOverviewStatus() {
        val now = System.currentTimeMillis()
        prefs.clearExpiredEmergencyBreaks(now)
        val enabled = prefs.isBlockingEnabled()
        val pausedUntil = prefs.getPausedUntilMs()
        val activeEmergencyGroups = prefs.getActiveEmergencyBreakGroups(now)
        val groups = prefs.getAppGroups()
        val activeGroups = groups.count { it.enabled }
        val totalApps = groups.sumOf { it.packages.size }
        val strictNow = FrictionLogic.findActiveStrictGroup(groups)

        when {
            !enabled -> {
                cardHeroStatus.setBackgroundResource(R.drawable.bg_hero_off)
                tvStatusBadge.text = getString(R.string.status_badge_off)
                tvStatusBadge.setTextColor(Color.WHITE)
                tvStatusTitle.text = getString(R.string.master_state_off)
                tvStatusSubtitle.text = getString(R.string.status_subtitle_off)
                btnQuickEnableProtection.text = getString(R.string.btn_resume_now)
                btnQuickEnableProtection.visibility = View.VISIBLE
                btnGoToProtectionTab.visibility = View.GONE
            }
            pausedUntil > now -> {
                val left = ScreenZenLogic.formatCountdown(pausedUntil - now)
                cardHeroStatus.setBackgroundResource(R.drawable.bg_hero_paused)
                tvStatusBadge.text = getString(R.string.status_badge_snoozed)
                tvStatusBadge.setTextColor(Color.WHITE)
                tvStatusTitle.text = getString(R.string.master_state_snoozed, left)
                tvStatusSubtitle.text = getString(R.string.status_subtitle_snoozed)
                btnQuickEnableProtection.text = getString(R.string.btn_resume_now)
                btnQuickEnableProtection.visibility = View.VISIBLE
                btnGoToProtectionTab.visibility = View.GONE
            }
            else -> {
                cardHeroStatus.setBackgroundResource(
                    if (strictNow != null) R.drawable.bg_hero_strict else R.drawable.bg_card_mint
                )
                tvStatusBadge.text = if (strictNow != null) {
                    getString(R.string.status_badge_strict)
                } else {
                    getString(R.string.status_badge_active)
                }
                tvStatusBadge.setTextColor(Color.WHITE)
                tvStatusTitle.text = getString(R.string.status_title_active, activeGroups, totalApps)
                tvStatusSubtitle.text = when {
                    activeEmergencyGroups.isNotEmpty() -> {
                        val names = activeEmergencyGroups.joinToString(", ") { it.first.name }
                        getString(R.string.status_subtitle_emergency_groups, names)
                    }
                    strictNow != null -> getString(R.string.status_subtitle_strict, strictNow.name)
                    else -> getString(R.string.status_subtitle_friction_hint)
                }
                btnQuickEnableProtection.visibility = View.GONE
                btnGoToProtectionTab.visibility = View.VISIBLE
            }
        }
    }

    private fun updateKpiStats() {
        tvStatTurnBacks.text = prefs.getTodayTurnBacks().toString()
        tvStatStreak.text = getString(R.string.stat_days_value, prefs.getCurrentStreakDays())
        tvStatMinutes.text = getString(R.string.stat_minutes_value, prefs.getTotalMinutesUsedToday())
        refreshWeeklyChart()
    }

    private fun refreshActiveSessions() {
        val now = System.currentTimeMillis()
        val sessions = prefs.getActiveSessions(now)
        val activeEmergencyGroups = prefs.getActiveEmergencyBreakGroups(now)
        activeSessionsContainer.removeAllViews()

        if (sessions.isEmpty() && activeEmergencyGroups.isEmpty()) {
            cardActiveSessions.visibility = View.GONE
            return
        }

        cardActiveSessions.visibility = View.VISIBLE
        for ((group, untilMs) in activeEmergencyGroups) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 6, 0, 6)
            }
            val label = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = getString(
                    R.string.active_emergency_row,
                    group.name,
                    ScreenZenLogic.formatCountdown((untilMs - now).coerceAtLeast(0L))
                )
                textSize = 13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(getColor(R.color.warning_dark))
            }
            val endBtn = MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = getString(R.string.btn_end_emergency_early)
                isAllCaps = false
                textSize = 12f
                minHeight = (48 * resources.displayMetrics.density).toInt()
                setTextColor(getColor(R.color.status_missing))
                setOnClickListener {
                    val refund = prefs.endGroupEmergencyBreakEarly(group.id)
                    refreshActiveSessions()
                    refreshOverviewStatus()
                    refreshGroupsLists()
                    refreshHistoryList()
                    val msg = if (refund > 0) {
                        getString(R.string.emergency_toast_ended_refund, group.name, refund)
                    } else {
                        getString(R.string.emergency_toast_ended, group.name)
                    }
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(label)
            row.addView(endBtn)
            activeSessionsContainer.addView(row)
        }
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
                    val refundMinutes = prefs.revokeTimedSession(session.packageName)
                    refreshActiveSessions()
                    updateKpiStats()
                    val msg = if (refundMinutes > 0) {
                        getString(R.string.toast_locked_now_refund, refundMinutes)
                    } else {
                        getString(R.string.toast_locked_now)
                    }
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(label)
            row.addView(lockBtn)
            activeSessionsContainer.addView(row)
        }
    }

    // --- Tab 2: Per-App Groups ---
    private fun setupGroupsTab() {
        btnCreateGroup.setOnClickListener {
            val groups = prefs.getAppGroups().toMutableList()
            val colors = listOf("coral", "violet", "amber", "blue", "teal")
            val nextColor = colors[groups.size % colors.size]
            val defaultWin = ScheduleWindow(
                id = "win_${System.currentTimeMillis()}_0",
                startHour = 8,
                startMinute = 0,
                endHour = 22,
                endMinute = 0,
                activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS,
                strictDuringWindow = false,
                action = WindowAction.MINDFUL,
                enabled = true,
                label = "Khung kiểm soát"
            )
            val created = AppGroup(
                id = "group_${System.currentTimeMillis()}",
                name = "Nhóm mới ${groups.size + 1}",
                colorKey = nextColor,
                enabled = true,
                packages = emptySet(),
                rules = ScreenZenRules(BlockMode.MINDFUL, 5, 3, 15, 5, 30),
                schedule = ScheduleConfig(
                    enabled = true,
                    strictDuringSchedule = false,
                    startHour = 8,
                    startMinute = 0,
                    endHour = 22,
                    endMinute = 0,
                    activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS,
                    windows = listOf(defaultWin),
                    outsideAction = WindowAction.ALLOW
                )
            )
            groups.add(created)
            prefs.saveAppGroups(groups)
            refreshGroupsLists()
            openGroupEditorDialog(created.id)
        }
    }

    private fun refreshGroupsLists() {
        val groups = prefs.getAppGroups()
        overviewGroupsContainer.removeAllViews()
        groupsListContainer.removeAllViews()

        val inflater = LayoutInflater.from(this)
        val nowCal = Calendar.getInstance()

        for (group in groups) {
            val overviewCard = buildGroupCardView(
                inflater = inflater,
                group = group,
                nowCal = nowCal,
                onClick = {
                    bottomNav.selectedItemId = R.id.nav_groups
                    openGroupEditorDialog(group.id)
                },
                onDuplicate = {
                    bottomNav.selectedItemId = R.id.nav_groups
                    duplicateGroupAndOpenEditor(group)
                }
            )
            overviewGroupsContainer.addView(overviewCard)

            val fullCard = buildGroupCardView(
                inflater = inflater,
                group = group,
                nowCal = nowCal,
                onClick = {
                    openGroupEditorDialog(group.id)
                },
                onDuplicate = {
                    duplicateGroupAndOpenEditor(group)
                }
            )
            groupsListContainer.addView(fullCard)
        }

        val assignedCount = groups.flatMap { it.packages }.toSet().size
        val freeCount = (allInstalledApps.size - assignedCount).coerceAtLeast(0)
        tvFreeAppsSummary.text = if (allInstalledApps.isNotEmpty()) {
            getString(R.string.free_apps_summary_counted, freeCount)
        } else {
            getString(R.string.free_apps_summary_default)
        }
        refreshProtectionFrictionOverview()
    }

    private fun duplicateGroupAndOpenEditor(source: AppGroup) {
        val existing = prefs.getAppGroups()
        val copy = GroupCopyHelper.duplicateGroup(source, existing)
        val nextGroups = GroupCopyHelper.insertAfterSource(existing, source.id, copy)
        prefs.saveAppGroups(nextGroups)
        refreshGroupsLists()
        Toast.makeText(this, R.string.toast_group_duplicated, Toast.LENGTH_LONG).show()
        openGroupEditorDialog(copy.id)
    }

    private fun buildGroupCardView(
        inflater: LayoutInflater,
        group: AppGroup,
        nowCal: Calendar,
        onClick: () -> Unit,
        onDuplicate: () -> Unit
    ): View {
        val view = inflater.inflate(R.layout.item_group, groupsListContainer, false)
        val iconBg = view.findViewById<View>(R.id.viewGroupIconBg)
        val dot = view.findViewById<View>(R.id.viewGroupDot)
        val tvName = view.findViewById<TextView>(R.id.tvGroupName)
        val tvBadge = view.findViewById<TextView>(R.id.tvGroupStatusBadge)
        val tvMeta = view.findViewById<TextView>(R.id.tvGroupMeta)
        val tvApps = view.findViewById<TextView>(R.id.tvGroupAppsPreview)
        val btnDuplicateCard = view.findViewById<ImageButton>(R.id.btnDuplicateGroupCard)

        val groupColor = resolveGroupColor(group.colorKey)
        val softGroupBg = Color.argb(32, Color.red(groupColor), Color.green(groupColor), Color.blue(groupColor))
        iconBg.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14 * resources.displayMetrics.density
            setColor(softGroupBg)
        }
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(groupColor)
        }
        tvName.text = group.name

        val nowMs = System.currentTimeMillis()
        val inEmergency = prefs.isGroupEmergencyBreakActiveNow(group, nowMs)
        val emUntilMs = if (inEmergency) prefs.getGroupEmergencyState(group.id).activeUntilMs else 0L
        val inDetox = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
        val inPause = GroupTimerHelper.isPausedNow(group, nowMs)
        val resolvedAction = ScheduleHelper.resolveActionAt(group, nowCal)
        val statusText = when {
            inEmergency -> getString(
                R.string.group_status_emergency,
                ScreenZenLogic.formatCountdown((emUntilMs - nowMs).coerceAtLeast(0L))
            )
            inDetox -> getString(R.string.group_status_detox, GroupTimerHelper.formatRemainingDuration(group.detoxUntilMs - nowMs))
            inPause -> getString(R.string.group_status_paused, GroupTimerHelper.formatRemainingDuration(group.pausedUntilMs - nowMs))
            !group.enabled -> getString(R.string.group_status_off)
            resolvedAction == WindowAction.ALLOW -> getString(R.string.group_status_outside)
            resolvedAction == WindowAction.STRICT -> getString(R.string.group_status_strict)
            else -> getString(R.string.group_status_mindful)
        }
        val badgeTextColor = when {
            inEmergency -> getColor(R.color.warning_dark)
            inDetox -> getColor(R.color.group_violet)
            inPause -> getColor(R.color.status_warning)
            group.enabled && resolvedAction != WindowAction.ALLOW -> groupColor
            else -> getColor(R.color.text_secondary)
        }
        val badgeFillColor = Color.argb(26, Color.red(badgeTextColor), Color.green(badgeTextColor), Color.blue(badgeTextColor))
        tvBadge.text = statusText
        tvBadge.setTextColor(badgeTextColor)
        tvBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999 * resources.displayMetrics.density
            setColor(badgeFillColor)
        }

        val modeText = if (group.rules.mode == BlockMode.STRICT) {
            "Chặn cứng"
        } else {
            val cd = if (group.rules.cooldownMinutes > 0) " · nghỉ ${group.rules.cooldownMinutes}p" else ""
            "Chờ ${group.rules.basePauseSeconds}s · ${group.rules.maxSessionMinutes}p/lần$cd"
        }
        val schedText = ScheduleHelper.formatScheduleSummary(group.schedule)
        val reelCount = group.contentRules.enabledInAppCount()
        val combinedWebSet = linkedSetOf<String>().apply {
            addAll(group.contentRules.builtInWebDomains())
            addAll(group.blockedWebRules.sorted())
        }
        val reelMetaPart = if (reelCount > 0) {
            " · " + getString(R.string.group_content_meta_reel, reelCount)
        } else {
            ""
        }
        val webMetaPart = if (combinedWebSet.isNotEmpty()) {
            " · " + getString(R.string.group_web_meta_count, combinedWebSet.size)
        } else {
            ""
        }
        tvMeta.text = "${group.packages.size} app$reelMetaPart$webMetaPart · $modeText · $schedText"

        val appPreview = if (group.packages.isNotEmpty()) {
            group.packages.take(4).joinToString(", ") { pkg -> appLabelsByPackage[pkg] ?: pkg } +
                if (group.packages.size > 4) " +${group.packages.size - 4}" else ""
        } else {
            ""
        }
        val reelLabels = group.contentRules.shortInAppLabels()
        val reelPreview = if (reelLabels.isNotEmpty()) {
            val shown = reelLabels.take(2).joinToString(", ")
            val more = if (reelLabels.size > 2) " +${reelLabels.size - 2}" else ""
            "$shown$more"
        } else {
            ""
        }
        val webPreview = if (combinedWebSet.isNotEmpty()) {
            val shown = combinedWebSet.take(3).joinToString(", ")
            val more = if (combinedWebSet.size > 3) " +${combinedWebSet.size - 3}" else ""
            "Web: $shown$more"
        } else {
            ""
        }
        val previewParts = listOf(appPreview, reelPreview, webPreview).filter { it.isNotEmpty() }
        tvApps.text = if (previewParts.isNotEmpty()) {
            previewParts.joinToString(" · ")
        } else {
            getString(R.string.group_no_apps_yet)
        }

        view.setOnClickListener { onClick() }
        btnDuplicateCard.setOnClickListener { onDuplicate() }
        return view
    }

    private fun resolveGroupColor(colorKey: String): Int {
        return when (colorKey) {
            "coral" -> getColor(R.color.group_coral)
            "violet" -> getColor(R.color.group_violet)
            "amber" -> getColor(R.color.group_amber)
            "blue" -> getColor(R.color.group_blue)
            else -> getColor(R.color.group_teal)
        }
    }

    private fun openGroupEditorDialog(groupId: String) {
        val currentGroups = prefs.getAppGroups().toMutableList()
        val initialGroup = currentGroups.firstOrNull { it.id == groupId } ?: return

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_group_editor, null)
        val topBar = dialogView.findViewById<View>(R.id.layoutGroupEditorTopBar)
        val scrollEditor = dialogView.findViewById<View>(R.id.scrollGroupEditor)
        val btnCloseEditor = dialogView.findViewById<ImageButton>(R.id.btnCloseGroupEditor)
        val btnSaveTop = dialogView.findViewById<MaterialButton>(R.id.btnSaveGroupTop)
        val etName = dialogView.findViewById<EditText>(R.id.etGroupName)
        val colorDotViews = listOf(
            "coral" to dialogView.findViewById<View>(R.id.dotColorCoral),
            "violet" to dialogView.findViewById<View>(R.id.dotColorViolet),
            "amber" to dialogView.findViewById<View>(R.id.dotColorAmber),
            "blue" to dialogView.findViewById<View>(R.id.dotColorBlue),
            "teal" to dialogView.findViewById<View>(R.id.dotColorTeal)
        )
        val btnToggleEnabled = dialogView.findViewById<MaterialButton>(R.id.btnToggleGroupEnabled)
        val tvPauseStatus = dialogView.findViewById<TextView>(R.id.tvGroupPauseStatus)
        val layoutPauseInputs = dialogView.findViewById<View>(R.id.layoutPauseInputs)
        val etPauseDays = dialogView.findViewById<EditText>(R.id.etPauseDays)
        val etPauseHours = dialogView.findViewById<EditText>(R.id.etPauseHours)
        val etPauseMinutes = dialogView.findViewById<EditText>(R.id.etPauseMinutes)
        val btnPauseCustom = dialogView.findViewById<MaterialButton>(R.id.btnPauseGroupCustom)
        val btnResumeNow = dialogView.findViewById<MaterialButton>(R.id.btnResumeGroupNow)
        val tvDetoxStatus = dialogView.findViewById<TextView>(R.id.tvGroupDetoxStatus)
        val etDetoxDays = dialogView.findViewById<EditText>(R.id.etDetoxDays)
        val etDetoxHours = dialogView.findViewById<EditText>(R.id.etDetoxHours)
        val btnStartDetox = dialogView.findViewById<MaterialButton>(R.id.btnStartDetoxGroup)
        val rgGroupMode = dialogView.findViewById<RadioGroup>(R.id.rgGroupMode)
        val rbMindful = dialogView.findViewById<RadioButton>(R.id.rbGroupMindful)
        val rbStrict = dialogView.findViewById<RadioButton>(R.id.rbGroupStrict)
        val layoutStrictModeNotice = dialogView.findViewById<View>(R.id.layoutStrictModeNotice)
        val layoutMindfulSettings = dialogView.findViewById<View>(R.id.layoutMindfulSettings)
        val btnRulePresetRelaxed = dialogView.findViewById<MaterialButton>(R.id.btnRulePresetRelaxed)
        val btnRulePresetBalanced = dialogView.findViewById<MaterialButton>(R.id.btnRulePresetBalanced)
        val btnRulePresetFocused = dialogView.findViewById<MaterialButton>(R.id.btnRulePresetFocused)
        val btnRulePresetStrictMindful = dialogView.findViewById<MaterialButton>(R.id.btnRulePresetStrictMindful)
        val etBasePause = dialogView.findViewById<EditText>(R.id.etGroupBasePause)
        val etExtraPause = dialogView.findViewById<EditText>(R.id.etGroupExtraPause)
        val etCooldownMinutes = dialogView.findViewById<EditText>(R.id.etGroupCooldownMinutes)
        val etMaxSession = dialogView.findViewById<EditText>(R.id.etGroupMaxSession)
        val etMaxOpens = dialogView.findViewById<EditText>(R.id.etGroupMaxOpens)
        val etMaxMinutes = dialogView.findViewById<EditText>(R.id.etGroupMaxMinutes)
        val tvRulesLiveSummary = dialogView.findViewById<TextView>(R.id.tvRulesLiveSummary)
        val swSchedule = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupScheduleEnabled)
        val tvScheduleOffHint = dialogView.findViewById<TextView>(R.id.tvScheduleOffHint)
        val layoutScheduleWindowsSection = dialogView.findViewById<View>(R.id.layoutScheduleWindowsSection)
        val viewScheduleTimeline = dialogView.findViewById<ScheduleTimelineView>(R.id.viewScheduleTimeline)
        val tvScheduleLiveSummary = dialogView.findViewById<TextView>(R.id.tvScheduleLiveSummary)
        val btnOutsideAllow = dialogView.findViewById<MaterialButton>(R.id.btnOutsideAllow)
        val btnOutsideMindful = dialogView.findViewById<MaterialButton>(R.id.btnOutsideMindful)
        val btnOutsideStrict = dialogView.findViewById<MaterialButton>(R.id.btnOutsideStrict)
        val tvOutsideActionHint = dialogView.findViewById<TextView>(R.id.tvOutsideActionHint)
        val btnSchedPresetSleep = dialogView.findViewById<MaterialButton>(R.id.btnSchedPresetSleep)
        val btnSchedPresetWork = dialogView.findViewById<MaterialButton>(R.id.btnSchedPresetWork)
        val btnSchedPresetBreaksOnly = dialogView.findViewById<MaterialButton>(R.id.btnSchedPresetBreaksOnly)
        val btnSchedPresetControlled = dialogView.findViewById<MaterialButton>(R.id.btnSchedPresetControlled)
        val layoutScheduleWindowsContainer = dialogView.findViewById<LinearLayout>(R.id.layoutScheduleWindowsContainer)
        val btnAddScheduleWindow = dialogView.findViewById<MaterialButton>(R.id.btnAddScheduleWindow)
        val rgGroupFriction = dialogView.findViewById<RadioGroup>(R.id.rgGroupFrictionLevel)
        val etGroupWaitSec = dialogView.findViewById<EditText>(R.id.etGroupFrictionWaitSec)
        val cbGroupMath = dialogView.findViewById<CheckBox>(R.id.cbGroupRequireMath)
        val cbGroupPhrase = dialogView.findViewById<CheckBox>(R.id.cbGroupRequirePhrase)
        val swGroupReason = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupRequireReason)
        val etGroupMinReason = dialogView.findViewById<EditText>(R.id.etGroupMinReasonLen)
        val swGroupConfirm = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupRequireConfirm)
        val etGroupConfirmWait = dialogView.findViewById<EditText>(R.id.etGroupConfirmWaitSec)
        val swGroupLockStrict = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupLockStrict)
        val etSearchApps = dialogView.findViewById<EditText>(R.id.etGroupSearchApps)
        val btnFilterAll = dialogView.findViewById<MaterialButton>(R.id.btnPickerFilterAll)
        val btnFilterSelected = dialogView.findViewById<MaterialButton>(R.id.btnPickerFilterSelected)
        val btnFilterFree = dialogView.findViewById<MaterialButton>(R.id.btnPickerFilterFree)
        val rvGroupApps = dialogView.findViewById<RecyclerView>(R.id.rvGroupApps)
        val chipGroupWebPresets = dialogView.findViewById<ChipGroup>(R.id.chipGroupWebPresets)
        val tvGroupContentStatusBadge = dialogView.findViewById<TextView>(R.id.tvGroupContentStatusBadge)
        val btnGroupContentActionBack = dialogView.findViewById<MaterialButton>(R.id.btnGroupContentActionBack)
        val btnGroupContentActionOverlay = dialogView.findViewById<MaterialButton>(R.id.btnGroupContentActionOverlay)
        val switchGroupYtShorts = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupYtShorts)
        val switchGroupFbReels = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupFbReels)
        val switchGroupIgReels = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupIgReels)
        val switchGroupZaloVideo = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupZaloVideo)
        val switchGroupShopeeVideo = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupShopeeVideo)
        val switchGroupWebFb = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupWebFb)
        val switchGroupWebIg = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupWebIg)
        val switchGroupWebTiktok = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupWebTiktok)
        val switchGroupWebYtShorts = dialogView.findViewById<MaterialSwitch>(R.id.switchGroupWebYtShorts)
        val etGroupWebDomain = dialogView.findViewById<EditText>(R.id.etGroupWebDomain)
        val btnAddGroupWebDomain = dialogView.findViewById<MaterialButton>(R.id.btnAddGroupWebDomain)
        val tvGroupWebRulesEmpty = dialogView.findViewById<TextView>(R.id.tvGroupWebRulesEmpty)
        val chipGroupGroupWebRules = dialogView.findViewById<ChipGroup>(R.id.chipGroupGroupWebRules)
        val btnDuplicateGroup = dialogView.findViewById<MaterialButton>(R.id.btnDuplicateGroup)
        val btnDeleteGroup = dialogView.findViewById<MaterialButton>(R.id.btnDeleteGroup)
        val tvGroupEmergencyBadge = dialogView.findViewById<TextView>(R.id.tvGroupEmergencyBadge)
        val tvGroupEmergencyRules = dialogView.findViewById<TextView>(R.id.tvGroupEmergencyRules)
        val tvGroupEmergencyStatus = dialogView.findViewById<TextView>(R.id.tvGroupEmergencyStatus)
        val btnGroupEmergencyAction = dialogView.findViewById<MaterialButton>(R.id.btnGroupEmergencyAction)
        val btnGroupEmergencyConfig = dialogView.findViewById<MaterialButton>(R.id.btnGroupEmergencyConfig)

        var savedGroupSnapshot = initialGroup
        var editEnabled = initialGroup.enabled
        var editPausedUntilMs = initialGroup.pausedUntilMs
        var editDetoxUntilMs = initialGroup.detoxUntilMs
        var editEmergencyBreakConfig = initialGroup.emergencyBreak
        var editPackages = initialGroup.packages.toMutableSet()
        val editWebRules = initialGroup.blockedWebRules.toMutableSet()
        var editContentAction = initialGroup.contentRules.action
        val editWindows = ScheduleHelper.effectiveWindows(initialGroup.schedule)
            .map { it.copy(activeDays = it.activeDays.toSet()) }
            .toMutableList()
        val initialFric = initialGroup.friction
        var selectedColorKey = initialGroup.colorKey.takeIf { key ->
            colorDotViews.any { it.first == key }
        } ?: "teal"

        etPauseDays.setText("0")
        etPauseHours.setText("1")
        etPauseMinutes.setText("0")
        etDetoxDays.setText("3")
        etDetoxHours.setText("0")

        etName.setText(initialGroup.name)

        // Hàng 5 chấm sticker màu giống hệt bản xem trước web
        val dp = resources.displayMetrics.density
        fun refreshColorDots() {
            for ((key, dotView) in colorDotViews) {
                val fill = resolveGroupColor(key)
                if (key == selectedColorKey) {
                    val outerRing = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.WHITE)
                        setStroke((2.5f * dp).toInt(), getColor(R.color.divider_color))
                    }
                    val innerDot = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fill)
                    }
                    val inset = (4f * dp).toInt()
                    dotView.background = LayerDrawable(arrayOf(outerRing, innerDot)).apply {
                        setLayerInset(1, inset, inset, inset, inset)
                    }
                } else {
                    val unselected = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fill)
                        setStroke((1.5f * dp).toInt(), getColor(R.color.divider_color))
                    }
                    val inset = (2f * dp).toInt()
                    dotView.background = LayerDrawable(arrayOf(unselected)).apply {
                        setLayerInset(0, inset, inset, inset, inset)
                    }
                }
            }
        }
        refreshColorDots()
        for ((key, dotView) in colorDotViews) {
            dotView.setOnClickListener {
                selectedColorKey = key
                refreshColorDots()
            }
        }

        // Gắn preset & chi tiết ma sát riêng của nhóm này
        when (initialFric.level) {
            FrictionLevel.GENTLE -> rgGroupFriction.check(R.id.rbGroupFricGentle)
            FrictionLevel.HARD -> rgGroupFriction.check(R.id.rbGroupFricHard)
            FrictionLevel.EXTREME -> rgGroupFriction.check(R.id.rbGroupFricExtreme)
            else -> rgGroupFriction.check(R.id.rbGroupFricMedium)
        }
        etGroupWaitSec.setText(initialFric.waitSeconds.toString())
        cbGroupMath.isChecked = initialFric.requireMath
        cbGroupPhrase.isChecked = initialFric.requirePhrase
        swGroupReason.isChecked = initialFric.requireReason
        etGroupMinReason.setText(initialFric.minReasonLength.toString())
        swGroupConfirm.isChecked = initialFric.requireFinalConfirm
        etGroupConfirmWait.setText(initialFric.finalConfirmWaitSeconds.toString())
        swGroupLockStrict.isChecked = initialFric.lockDuringStrictSchedule

        rgGroupFriction.setOnCheckedChangeListener { _, checkedId ->
            val preset = when (checkedId) {
                R.id.rbGroupFricGentle -> FrictionLevel.GENTLE
                R.id.rbGroupFricHard -> FrictionLevel.HARD
                R.id.rbGroupFricExtreme -> FrictionLevel.EXTREME
                else -> FrictionLevel.MEDIUM
            }
            etGroupWaitSec.setText(preset.waitSeconds.toString())
            cbGroupMath.isChecked = preset.requireMath
            cbGroupPhrase.isChecked = preset.requirePhrase
            etGroupMinReason.setText(preset.minReasonLength.toString())
            etGroupConfirmWait.setText(preset.finalConfirmWaitSeconds.toString())
        }

        fun showDetoxLockedDialog(groupName: String, detoxUntilMs: Long) {
            val rem = GroupTimerHelper.formatRemainingDuration(detoxUntilMs - System.currentTimeMillis())
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.detox_locked_title)
                .setMessage(getString(R.string.detox_locked_message, groupName, rem))
                .setPositiveButton(R.string.btn_understand, null)
                .show()
        }

        fun updateTimerControls() {
            val nowMs = System.currentTimeMillis()
            val detoxActive = editDetoxUntilMs > nowMs
            val pausedActive = !detoxActive && editPausedUntilMs > nowMs

            if (detoxActive) {
                val rem = GroupTimerHelper.formatRemainingDuration(editDetoxUntilMs - nowMs)
                tvDetoxStatus.visibility = View.VISIBLE
                tvDetoxStatus.text = getString(R.string.group_detox_active_hint, rem)
                btnStartDetox.text = getString(R.string.btn_extend_detox_group)
                btnToggleEnabled.text = getString(R.string.btn_group_detox_locked, rem)
                btnToggleEnabled.backgroundTintList = ColorStateList.valueOf(getColor(R.color.card_violet))
                btnToggleEnabled.setTextColor(getColor(R.color.violet_dark))
                btnToggleEnabled.strokeColor = ColorStateList.valueOf(getColor(R.color.violet_dark))
            } else {
                tvDetoxStatus.visibility = View.GONE
                btnStartDetox.text = getString(R.string.btn_start_detox_group)
                btnToggleEnabled.text = getString(
                    if (editEnabled) R.string.btn_disable_group_friction else R.string.btn_enable_group_now
                )
                btnToggleEnabled.backgroundTintList = ColorStateList.valueOf(
                    getColor(if (editEnabled) R.color.card_cream else R.color.accent_primary)
                )
                btnToggleEnabled.setTextColor(
                    getColor(if (editEnabled) R.color.accent_dark else R.color.card_bg)
                )
                btnToggleEnabled.strokeColor = ColorStateList.valueOf(
                    getColor(R.color.divider_soft)
                )
            }

            if (pausedActive) {
                val rem = GroupTimerHelper.formatRemainingDuration(editPausedUntilMs - nowMs)
                tvPauseStatus.visibility = View.VISIBLE
                tvPauseStatus.text = getString(R.string.group_paused_active_hint, rem)
                layoutPauseInputs.visibility = View.GONE
                btnPauseCustom.visibility = View.GONE
                btnResumeNow.visibility = View.VISIBLE
            } else {
                tvPauseStatus.visibility = View.GONE
                layoutPauseInputs.visibility = View.VISIBLE
                btnPauseCustom.visibility = View.VISIBLE
                btnResumeNow.visibility = View.GONE
            }
        }
        updateTimerControls()

        fun persistGroupTimers(newEnabled: Boolean, newPausedUntil: Long, newDetoxUntil: Long) {
            editEnabled = newEnabled
            editPausedUntilMs = newPausedUntil
            editDetoxUntilMs = newDetoxUntil
            savedGroupSnapshot = savedGroupSnapshot.copy(
                enabled = newEnabled,
                pausedUntilMs = newPausedUntil,
                detoxUntilMs = newDetoxUntil
            )
            val nextGroups = prefs.getAppGroups().map { g ->
                if (g.id == groupId) g.copy(enabled = newEnabled, pausedUntilMs = newPausedUntil, detoxUntilMs = newDetoxUntil)
                else g
            }
            prefs.saveAppGroups(nextGroups)
            updateTimerControls()
            refreshGroupsLists()
            refreshOverviewStatus()
        }

        btnToggleEnabled.setOnClickListener {
            val nowMs = System.currentTimeMillis()
            val liveGroup = prefs.getAppGroups().firstOrNull { it.id == groupId } ?: savedGroupSnapshot
            val liveDetoxUntil = maxOf(editDetoxUntilMs, liveGroup.detoxUntilMs)
            if (liveDetoxUntil > nowMs) {
                editDetoxUntilMs = liveDetoxUntil
                updateTimerControls()
                showDetoxLockedDialog(liveGroup.name, liveDetoxUntil)
                return@setOnClickListener
            }
            if (!editEnabled) {
                persistGroupTimers(true, editPausedUntilMs, editDetoxUntilMs)
                Toast.makeText(this, R.string.toast_group_enabled, Toast.LENGTH_SHORT).show()
            } else {
                requestSensitiveAction(
                    title = getString(R.string.friction_title_disable_group, liveGroup.name),
                    subtitle = getString(R.string.friction_subtitle_disable_group),
                    frictionConfig = liveGroup.friction,
                    scopedGroupId = groupId
                ) { reason ->
                    persistGroupTimers(false, editPausedUntilMs, editDetoxUntilMs)
                    prefs.recordLogEvent("FRICTION", groupId, "Tạm tắt ${liveGroup.name}", 0, reason = reason)
                    refreshHistoryList()
                    Toast.makeText(this, R.string.toast_group_disabled, Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnPauseCustom.setOnClickListener {
            val nowMs = System.currentTimeMillis()
            val liveGroup = prefs.getAppGroups().firstOrNull { it.id == groupId } ?: savedGroupSnapshot
            val liveDetoxUntil = maxOf(editDetoxUntilMs, liveGroup.detoxUntilMs)
            if (liveDetoxUntil > nowMs) {
                editDetoxUntilMs = liveDetoxUntil
                updateTimerControls()
                showDetoxLockedDialog(liveGroup.name, liveDetoxUntil)
                return@setOnClickListener
            }
            val d = etPauseDays.text.toString().toIntOrNull() ?: 0
            val h = etPauseHours.text.toString().toIntOrNull() ?: 0
            val m = etPauseMinutes.text.toString().toIntOrNull() ?: 0
            val durationMs = GroupTimerHelper.computeDurationMs(d, h, m)
            if (durationMs <= 0L) {
                Toast.makeText(this, R.string.toast_invalid_duration, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val label = GroupTimerHelper.formatRemainingDuration(durationMs)
            requestSensitiveAction(
                title = getString(R.string.friction_title_pause_group, initialGroup.name, label),
                subtitle = getString(R.string.friction_subtitle_pause_group, label),
                frictionConfig = initialFric,
                scopedGroupId = groupId
            ) { reason ->
                val until = System.currentTimeMillis() + durationMs
                persistGroupTimers(editEnabled, until, editDetoxUntilMs)
                prefs.recordLogEvent("FRICTION", groupId, "Tạm dừng ${initialGroup.name} ($label)", 0, reason = reason)
                refreshHistoryList()
                Toast.makeText(this, getString(R.string.toast_group_paused, label), Toast.LENGTH_SHORT).show()
            }
        }

        btnResumeNow.setOnClickListener {
            persistGroupTimers(editEnabled, 0L, editDetoxUntilMs)
            Toast.makeText(this, R.string.toast_group_resumed, Toast.LENGTH_SHORT).show()
        }

        btnStartDetox.setOnClickListener {
            if (editPackages != savedGroupSnapshot.packages) {
                Toast.makeText(
                    this,
                    "Có thay đổi danh sách ứng dụng chưa lưu — hãy bấm Lưu trước khi bật Detox để không sót app.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            val d = etDetoxDays.text.toString().toIntOrNull() ?: 0
            val h = etDetoxHours.text.toString().toIntOrNull() ?: 0
            val durationMs = GroupTimerHelper.computeDurationMs(d, h, 0)
            if (durationMs <= 0L) {
                Toast.makeText(this, R.string.toast_invalid_detox_duration, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val nowMs = System.currentTimeMillis()
            val baseMs = if (editDetoxUntilMs > nowMs) editDetoxUntilMs else nowMs
            val nextUntil = (baseMs + durationMs).coerceAtMost(nowMs + GroupTimerHelper.MAX_CUSTOM_DAYS * 86_400_000L)
            val totalLabel = GroupTimerHelper.formatRemainingDuration(nextUntil - nowMs)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.detox_confirm_title)
                .setMessage(getString(R.string.detox_confirm_message, initialGroup.name, totalLabel))
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_confirm_detox) { _, _ ->
                    // Đảm bảo bảo vệ toàn cục được bật lại và hủy tạm nghỉ ngay khi bắt đầu Detox.
                    prefs.setBlockingEnabled(true)
                    prefs.revokeTimedSessionsForPackages(editPackages)
                    persistGroupTimers(newEnabled = true, newPausedUntil = 0L, newDetoxUntil = nextUntil)
                    UsageStatsBlockerService.syncState(this)
                    prefs.recordLogEvent("BLOCK", groupId, "Bật Detox ${initialGroup.name} ($totalLabel)", 0)
                    refreshHistoryList()
                    Toast.makeText(this, getString(R.string.toast_detox_started, totalLabel), Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        var editOutsideAction = initialGroup.schedule.outsideAction

        fun buildCurrentRulesPreview(): ScreenZenRules {
            return ScreenZenRules(
                mode = if (rbStrict.isChecked) BlockMode.STRICT else BlockMode.MINDFUL,
                basePauseSeconds = (etBasePause.text.toString().toIntOrNull() ?: 0).coerceIn(0, 60),
                extraPausePerOpenSeconds = (etExtraPause.text.toString().toIntOrNull() ?: 0).coerceIn(0, 15),
                maxSessionMinutes = (etMaxSession.text.toString().toIntOrNull() ?: 15).coerceIn(1, 120),
                maxDailyOpensPerApp = (etMaxOpens.text.toString().toIntOrNull() ?: 0).coerceIn(0, 99),
                maxDailyMinutesPerApp = (etMaxMinutes.text.toString().toIntOrNull() ?: 0).coerceIn(0, 480),
                cooldownMinutes = (etCooldownMinutes.text.toString().toIntOrNull() ?: 0).coerceIn(0, 240)
            )
        }

        fun refreshRulesCardUi() {
            val isStrict = rbStrict.isChecked
            layoutStrictModeNotice.visibility = if (isStrict) View.VISIBLE else View.GONE
            layoutMindfulSettings.visibility = if (isStrict) View.GONE else View.VISIBLE
            tvRulesLiveSummary.text = ScheduleHelper.formatRulesSummary(buildCurrentRulesPreview())
        }

        fun refreshScheduleTimelineAndHints() {
            GroupScheduleEditorHelper.styleThreeWayButtons(
                this,
                btnOutsideAllow,
                btnOutsideMindful,
                btnOutsideStrict,
                editOutsideAction
            )
            tvOutsideActionHint.text = GroupScheduleEditorHelper.outsideActionHint(editOutsideAction)
            val baseMode = if (rbStrict.isChecked) BlockMode.STRICT else BlockMode.MINDFUL
            GroupScheduleEditorHelper.refreshTimeline(
                scheduleEnabled = swSchedule.isChecked,
                outsideAction = editOutsideAction,
                baseMode = baseMode,
                windows = editWindows,
                timelineView = viewScheduleTimeline,
                summaryTv = tvScheduleLiveSummary
            )
        }

        fun refreshAllWindowsAndTimeline() {
            GroupScheduleEditorHelper.renderWindows(
                context = this,
                container = layoutScheduleWindowsContainer,
                editWindows = editWindows,
                onChanged = { refreshScheduleTimelineAndHints() }
            )
            refreshScheduleTimelineAndHints()
        }

        fun refreshScheduleOffHintUi() {
            val isOn = swSchedule.isChecked
            layoutScheduleWindowsSection.visibility = if (isOn) View.VISIBLE else View.GONE
            tvScheduleOffHint.visibility = if (isOn) View.GONE else View.VISIBLE
            if (!isOn) {
                if (rbStrict.isChecked) {
                    tvScheduleOffHint.setBackgroundResource(R.drawable.bg_card_rose)
                    tvScheduleOffHint.setTextColor(getColor(R.color.status_missing))
                    tvScheduleOffHint.text =
                        "⚠ Chưa bật khung giờ — Chặn cứng sẽ áp dụng cả ngày 24/7. Bạn vẫn sửa lại được qua Khóa ma sát, nhưng khuyên bật Lịch trình để an toàn hơn."
                } else {
                    tvScheduleOffHint.setBackgroundResource(R.drawable.bg_input_surface)
                    tvScheduleOffHint.setTextColor(getColor(R.color.text_secondary))
                    tvScheduleOffHint.text =
                        "Đang áp dụng quy tắc Nhắc nhở phía trên cả ngày (00:00–24:00)."
                }
            }
        }

        if (initialGroup.rules.mode == BlockMode.STRICT) rbStrict.isChecked = true else rbMindful.isChecked = true
        etBasePause.setText(initialGroup.rules.basePauseSeconds.toString())
        etExtraPause.setText(initialGroup.rules.extraPausePerOpenSeconds.toString())
        etCooldownMinutes.setText(initialGroup.rules.cooldownMinutes.toString())
        etMaxSession.setText(initialGroup.rules.maxSessionMinutes.toString())
        etMaxOpens.setText(initialGroup.rules.maxDailyOpensPerApp.toString())
        etMaxMinutes.setText(initialGroup.rules.maxDailyMinutesPerApp.toString())
        swSchedule.isChecked = initialGroup.schedule.enabled
        refreshRulesCardUi()
        refreshScheduleOffHintUi()

        rgGroupMode.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == R.id.rbGroupStrict && !swSchedule.isChecked) {
                swSchedule.isChecked = true
                Toast.makeText(
                    this,
                    "Đã tự bật Lịch trình khung giờ để tránh khóa cứng cả ngày nhầm.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            refreshRulesCardUi()
            refreshScheduleOffHintUi()
            refreshScheduleTimelineAndHints()
        }

        val ruleSummaryWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshRulesCardUi()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        }
        listOf(etBasePause, etExtraPause, etCooldownMinutes, etMaxSession, etMaxOpens, etMaxMinutes).forEach {
            it.addTextChangedListener(ruleSummaryWatcher)
        }

        fun applyRulePreset(base: Int, extra: Int, cooldown: Int, maxSess: Int, maxOpens: Int, maxMins: Int) {
            rbMindful.isChecked = true
            etBasePause.setText(base.toString())
            etExtraPause.setText(extra.toString())
            etCooldownMinutes.setText(cooldown.toString())
            etMaxSession.setText(maxSess.toString())
            etMaxOpens.setText(maxOpens.toString())
            etMaxMinutes.setText(maxMins.toString())
            refreshRulesCardUi()
        }

        btnRulePresetRelaxed.setOnClickListener { applyRulePreset(3, 0, 0, 20, 0, 60) }
        btnRulePresetBalanced.setOnClickListener { applyRulePreset(5, 3, 10, 15, 5, 35) }
        btnRulePresetFocused.setOnClickListener { applyRulePreset(10, 5, 20, 10, 4, 25) }
        btnRulePresetStrictMindful.setOnClickListener { applyRulePreset(20, 5, 30, 5, 3, 15) }

        refreshAllWindowsAndTimeline()

        swSchedule.setOnCheckedChangeListener { _, _ ->
            refreshScheduleOffHintUi()
            refreshScheduleTimelineAndHints()
        }

        btnOutsideAllow.setOnClickListener {
            editOutsideAction = WindowAction.ALLOW
            refreshScheduleTimelineAndHints()
        }
        btnOutsideMindful.setOnClickListener {
            editOutsideAction = WindowAction.MINDFUL
            refreshScheduleTimelineAndHints()
        }
        btnOutsideStrict.setOnClickListener {
            editOutsideAction = WindowAction.STRICT
            refreshScheduleTimelineAndHints()
        }

        val weekdays = setOf(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY
        )
        fun applyScheduleTemplate(outside: WindowAction, presetWindows: List<ScheduleWindow>) {
            editOutsideAction = outside
            editWindows.clear()
            editWindows.addAll(presetWindows)
            refreshAllWindowsAndTimeline()
        }

        btnSchedPresetSleep.setOnClickListener {
            val stamp = System.currentTimeMillis()
            applyScheduleTemplate(
                WindowAction.MINDFUL,
                listOf(
                    ScheduleWindow(
                        id = "win_${stamp}_sleep",
                        startHour = 22, startMinute = 0, endHour = 7, endMinute = 0,
                        activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS,
                        strictDuringWindow = true,
                        action = WindowAction.STRICT,
                        enabled = true,
                        label = "Giờ ngủ"
                    )
                )
            )
        }
        btnSchedPresetWork.setOnClickListener {
            val stamp = System.currentTimeMillis()
            applyScheduleTemplate(
                WindowAction.ALLOW,
                listOf(
                    ScheduleWindow(
                        id = "win_${stamp}_am",
                        startHour = 8, startMinute = 0, endHour = 11, endMinute = 30,
                        activeDays = weekdays, strictDuringWindow = true,
                        action = WindowAction.STRICT, enabled = true, label = "Học / làm sáng"
                    ),
                    ScheduleWindow(
                        id = "win_${stamp}_pm",
                        startHour = 13, startMinute = 30, endHour = 17, endMinute = 0,
                        activeDays = weekdays, strictDuringWindow = true,
                        action = WindowAction.STRICT, enabled = true, label = "Học / làm chiều"
                    )
                )
            )
        }
        btnSchedPresetBreaksOnly.setOnClickListener {
            val stamp = System.currentTimeMillis()
            applyScheduleTemplate(
                WindowAction.STRICT,
                listOf(
                    ScheduleWindow(
                        id = "win_${stamp}_lunch",
                        startHour = 12, startMinute = 0, endHour = 13, endMinute = 0,
                        activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS, strictDuringWindow = false,
                        action = WindowAction.ALLOW, enabled = true, label = "Nghỉ trưa"
                    ),
                    ScheduleWindow(
                        id = "win_${stamp}_eve",
                        startHour = 19, startMinute = 0, endHour = 20, endMinute = 0,
                        activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS, strictDuringWindow = false,
                        action = WindowAction.ALLOW, enabled = true, label = "Nghỉ tối"
                    )
                )
            )
        }
        btnSchedPresetControlled.setOnClickListener {
            val stamp = System.currentTimeMillis()
            applyScheduleTemplate(
                WindowAction.STRICT,
                listOf(
                    ScheduleWindow(
                        id = "win_${stamp}_noon",
                        startHour = 12, startMinute = 0, endHour = 13, endMinute = 0,
                        activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS, strictDuringWindow = false,
                        action = WindowAction.MINDFUL, enabled = true, label = "Giải lao trưa"
                    ),
                    ScheduleWindow(
                        id = "win_${stamp}_night",
                        startHour = 18, startMinute = 30, endHour = 20, endMinute = 30,
                        activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS, strictDuringWindow = false,
                        action = WindowAction.MINDFUL, enabled = true, label = "Giải trí tối"
                    )
                )
            )
        }

        btnAddScheduleWindow.setOnClickListener {
            val defaultAction = if (editOutsideAction == WindowAction.STRICT) WindowAction.ALLOW else WindowAction.STRICT
            val (defStartH, defStartM, defEndH, defEndM, defLabel) = when {
                defaultAction == WindowAction.ALLOW && editWindows.isEmpty() -> listOf(12, 0, 13, 0, "Nghỉ trưa")
                defaultAction == WindowAction.ALLOW -> listOf(19, 0, 20, 0, "Nghỉ tối")
                editWindows.isEmpty() -> listOf(8, 0, 12, 0, "Buổi sáng")
                editWindows.size == 1 -> listOf(13, 30, 17, 30, "Buổi chiều")
                else -> listOf(22, 0, 7, 0, "Giờ ngủ")
            }
            val inheritedDays = editWindows.lastOrNull()?.activeDays?.ifEmpty { PrefsManager.DEFAULT_ACTIVE_DAYS }
                ?: PrefsManager.DEFAULT_ACTIVE_DAYS
            editWindows.add(
                ScheduleWindow(
                    id = "win_${System.currentTimeMillis()}_${editWindows.size}",
                    startHour = defStartH as Int,
                    startMinute = defStartM as Int,
                    endHour = defEndH as Int,
                    endMinute = defEndM as Int,
                    activeDays = inheritedDays,
                    strictDuringWindow = defaultAction == WindowAction.STRICT,
                    action = defaultAction,
                    enabled = true,
                    label = defLabel as String
                )
            )
            refreshAllWindowsAndTimeline()
        }

        val otherGroups = currentGroups.filter { it.id != groupId }
        val otherGroupPackages = otherGroups.flatMap { it.packages }.toSet()
        var activePickerFilter = "all" // "all" | "selected" | "free"

        fun stylePickerFilterChips() {
            val selectedCount = allInstalledApps.count { editPackages.contains(it.packageName) }
            val freeCount = allInstalledApps.count {
                !editPackages.contains(it.packageName) && !otherGroupPackages.contains(it.packageName)
            }
            btnFilterAll.text = getString(R.string.picker_filter_all, allInstalledApps.size)
            btnFilterSelected.text = getString(R.string.picker_filter_selected, selectedCount)
            btnFilterFree.text = getString(R.string.picker_filter_free, freeCount)

            val entries = listOf(
                "all" to btnFilterAll,
                "selected" to btnFilterSelected,
                "free" to btnFilterFree
            )
            for ((key, btn) in entries) {
                val active = activePickerFilter == key
                btn.backgroundTintList = ColorStateList.valueOf(
                    getColor(if (active) R.color.accent_primary else R.color.card_bg)
                )
                btn.strokeColor = ColorStateList.valueOf(
                    getColor(if (active) R.color.accent_primary else R.color.divider_soft)
                )
                btn.setTextColor(if (active) Color.WHITE else getColor(R.color.text_secondary))
            }
        }

        lateinit var filterPickerRef: (String) -> Unit
        val pickerAdapter = AppListAdapter(
            isBlockedProvider = { pkg -> editPackages.contains(pkg) },
            usageMetaProvider = { pkg ->
                val opens = prefs.getDailyOpens(pkg)
                val mins = prefs.getDailyMinutesUsed(pkg)
                "Hôm nay: $opens lần · ${mins}p"
            },
            groupBadgeProvider = { pkg ->
                val alsoIn = otherGroups.filter { it.packages.contains(pkg) }.map { it.name }
                when {
                    editPackages.contains(pkg) && alsoIn.isNotEmpty() -> "Trong nhóm này · cũng ở: ${alsoIn.joinToString(", ")}"
                    editPackages.contains(pkg) -> "Trong nhóm này"
                    alsoIn.isNotEmpty() -> "Cũng ở: ${alsoIn.joinToString(", ")}"
                    else -> "Tự do"
                }
            },
            onToggleBlocked = { pkg, shouldInclude ->
                val nowMs = System.currentTimeMillis()
                val latestGroups = prefs.getAppGroups()
                val liveSelf = latestGroups.firstOrNull { it.id == groupId }
                val liveDetoxUntil = maxOf(editDetoxUntilMs, liveSelf?.detoxUntilMs ?: 0L)
                if (!shouldInclude && liveDetoxUntil > nowMs) {
                    editDetoxUntilMs = liveDetoxUntil
                    updateTimerControls()
                    editPackages.add(pkg)
                    showDetoxLockedDialog(liveSelf?.name ?: initialGroup.name, liveDetoxUntil)
                    rvGroupApps.post { rvGroupApps.adapter?.notifyDataSetChanged() }
                } else {
                    if (shouldInclude) {
                        editPackages.add(pkg)
                    } else {
                        editPackages.remove(pkg)
                    }
                    stylePickerFilterChips()
                    if (activePickerFilter != "all") {
                        rvGroupApps.post { filterPickerRef(etSearchApps.text?.toString().orEmpty()) }
                    }
                }
            }
        )
        rvGroupApps.layoutManager = LinearLayoutManager(this)
        rvGroupApps.adapter = pickerAdapter
        rvGroupApps.setOnTouchListener { v, _ ->
            v.parent?.requestDisallowInterceptTouchEvent(true)
            false
        }

        fun filterPicker(query: String) {
            val q = query.trim()
            val sorted = allInstalledApps
                .filter { entry ->
                    val matchesQuery = q.isEmpty() ||
                        entry.label.contains(q, true) ||
                        entry.packageName.contains(q, true)
                    val matchesFilter = when (activePickerFilter) {
                        "selected" -> editPackages.contains(entry.packageName)
                        "free" -> !editPackages.contains(entry.packageName) && !otherGroupPackages.contains(entry.packageName)
                        else -> true
                    }
                    matchesQuery && matchesFilter
                }
                .sortedWith(
                    compareByDescending<AppEntry> { editPackages.contains(it.packageName) }
                        .thenBy { it.label.lowercase() }
                )
            pickerAdapter.submitList(sorted)
        }
        filterPickerRef = ::filterPicker

        btnFilterAll.setOnClickListener {
            activePickerFilter = "all"
            stylePickerFilterChips()
            filterPicker(etSearchApps.text?.toString().orEmpty())
        }
        btnFilterSelected.setOnClickListener {
            activePickerFilter = "selected"
            stylePickerFilterChips()
            filterPicker(etSearchApps.text?.toString().orEmpty())
        }
        btnFilterFree.setOnClickListener {
            activePickerFilter = "free"
            stylePickerFilterChips()
            filterPicker(etSearchApps.text?.toString().orEmpty())
        }
        stylePickerFilterChips()
        filterPicker("")
        etSearchApps.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterPicker(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        // Chặn nội dung ngắn & trang web theo từng nhóm (mặc định đều tắt; áp dụng cả trình duyệt trong Messenger/Zalo/Instagram/Telegram).
        val initialContent = initialGroup.contentRules
        switchGroupYtShorts.isChecked = initialContent.blockYoutubeShorts
        switchGroupFbReels.isChecked = initialContent.blockFacebookReels
        switchGroupIgReels.isChecked = initialContent.blockInstagramReels
        switchGroupZaloVideo.isChecked = initialContent.blockZaloVideo
        switchGroupShopeeVideo.isChecked = initialContent.blockShopeeVideo
        switchGroupWebFb.isChecked = initialContent.blockWebFacebook
        switchGroupWebIg.isChecked = initialContent.blockWebInstagram
        switchGroupWebTiktok.isChecked = initialContent.blockWebTiktok
        switchGroupWebYtShorts.isChecked = initialContent.blockWebYoutubeShorts

        fun readCurrentContentRules(): GroupContentRules = GroupContentRules(
            blockYoutubeShorts = switchGroupYtShorts.isChecked,
            blockFacebookReels = switchGroupFbReels.isChecked,
            blockInstagramReels = switchGroupIgReels.isChecked,
            blockZaloVideo = switchGroupZaloVideo.isChecked,
            blockShopeeVideo = switchGroupShopeeVideo.isChecked,
            blockWebFacebook = switchGroupWebFb.isChecked,
            blockWebInstagram = switchGroupWebIg.isChecked,
            blockWebTiktok = switchGroupWebTiktok.isChecked,
            blockWebYoutubeShorts = switchGroupWebYtShorts.isChecked,
            action = editContentAction
        )

        fun refreshContentActionButtons() {
            val isBack = editContentAction == ContentBlockAction.BACK
            val activeBg = ColorStateList.valueOf(getColor(R.color.accent_soft))
            val inactiveBg = ColorStateList.valueOf(getColor(R.color.surface_bg))
            val activeStroke = ColorStateList.valueOf(getColor(R.color.accent_primary))
            val inactiveStroke = ColorStateList.valueOf(getColor(R.color.divider_soft))
            val activeText = getColor(R.color.accent_primary)
            val inactiveText = getColor(R.color.text_secondary)

            btnGroupContentActionBack.backgroundTintList = if (isBack) activeBg else inactiveBg
            btnGroupContentActionBack.strokeColor = if (isBack) activeStroke else inactiveStroke
            btnGroupContentActionBack.setTextColor(if (isBack) activeText else inactiveText)

            btnGroupContentActionOverlay.backgroundTintList = if (!isBack) activeBg else inactiveBg
            btnGroupContentActionOverlay.strokeColor = if (!isBack) activeStroke else inactiveStroke
            btnGroupContentActionOverlay.setTextColor(if (!isBack) activeText else inactiveText)
        }

        fun refreshGroupContentBadge() {
            val count = readCurrentContentRules().enabledTotalCount() + editWebRules.size
            if (count > 0) {
                tvGroupContentStatusBadge.text = getString(R.string.group_content_badge_on, count)
                tvGroupContentStatusBadge.setTextColor(getColor(R.color.accent_primary))
                tvGroupContentStatusBadge.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_soft))
            } else {
                tvGroupContentStatusBadge.text = getString(R.string.group_content_badge_off)
                tvGroupContentStatusBadge.setTextColor(getColor(R.color.text_secondary))
                tvGroupContentStatusBadge.backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_bg))
            }
        }

        btnGroupContentActionBack.setOnClickListener {
            editContentAction = ContentBlockAction.BACK
            refreshContentActionButtons()
        }
        btnGroupContentActionOverlay.setOnClickListener {
            editContentAction = ContentBlockAction.OVERLAY
            refreshContentActionButtons()
        }
        listOf(
            switchGroupYtShorts,
            switchGroupFbReels,
            switchGroupIgReels,
            switchGroupZaloVideo,
            switchGroupShopeeVideo,
            switchGroupWebFb,
            switchGroupWebIg,
            switchGroupWebTiktok,
            switchGroupWebYtShorts
        ).forEach { sw ->
            sw.setOnCheckedChangeListener { _, _ -> refreshGroupContentBadge() }
        }
        refreshContentActionButtons()

        val webPresets = listOf(
            "x.com",
            "reddit.com",
            "threads.net",
            "youtube.com",
            "shopee.vn"
        )
        val presetChipViews = LinkedHashMap<String, Chip>(webPresets.size)

        fun refreshWebRulesUi() {
            for ((domain, chip) in presetChipViews) {
                val active = domain in editWebRules
                chip.isChecked = active
                chip.chipBackgroundColor = ColorStateList.valueOf(
                    getColor(if (active) R.color.accent_soft else R.color.surface_bg)
                )
                chip.setTextColor(
                    getColor(if (active) R.color.accent_primary else R.color.text_primary)
                )
                chip.chipStrokeColor = ColorStateList.valueOf(
                    getColor(if (active) R.color.accent_primary else R.color.divider_soft)
                )
            }
            chipGroupGroupWebRules.removeAllViews()
            if (editWebRules.isEmpty()) {
                tvGroupWebRulesEmpty.visibility = View.VISIBLE
                chipGroupGroupWebRules.visibility = View.GONE
            } else {
                tvGroupWebRulesEmpty.visibility = View.GONE
                chipGroupGroupWebRules.visibility = View.VISIBLE
                for (rule in editWebRules.sorted()) {
                    val chip = Chip(this).apply {
                        text = rule
                        isCloseIconVisible = true
                        closeIconContentDescription = getString(R.string.content_block_chip_remove_desc, rule)
                        chipBackgroundColor = ColorStateList.valueOf(getColor(R.color.accent_soft))
                        setTextColor(getColor(R.color.accent_primary))
                        closeIconTint = ColorStateList.valueOf(getColor(R.color.accent_primary))
                        chipStrokeWidth = 0f
                        setEnsureMinTouchTargetSize(true)
                        setOnCloseIconClickListener {
                            editWebRules.remove(rule)
                            refreshWebRulesUi()
                        }
                    }
                    chipGroupGroupWebRules.addView(chip)
                }
            }
            refreshGroupContentBadge()
        }

        fun addWebRuleFromInput(rawInput: String, clearField: Boolean) {
            val normalized = ContentBlocker.normalizeCustomRule(rawInput)
            if (normalized == null) {
                Toast.makeText(this, R.string.content_block_toast_invalid_domain, Toast.LENGTH_SHORT).show()
                return
            }
            if (normalized in editWebRules) {
                Toast.makeText(this, R.string.content_block_toast_duplicate_domain, Toast.LENGTH_SHORT).show()
                return
            }
            if (editWebRules.size >= ContentBlocker.MAX_CUSTOM_DOMAINS) {
                Toast.makeText(this, R.string.content_block_toast_limit_domains, Toast.LENGTH_SHORT).show()
                return
            }
            editWebRules.add(normalized)
            if (clearField) {
                etGroupWebDomain.setText("")
            }
            refreshWebRulesUi()
            Toast.makeText(this, getString(R.string.content_block_toast_added_domain, normalized), Toast.LENGTH_SHORT).show()
        }

        for (preset in webPresets) {
            val chip = Chip(this).apply {
                text = preset
                isCheckable = true
                isCheckedIconVisible = false
                chipStrokeWidth = dp
                setEnsureMinTouchTargetSize(true)
                setOnClickListener {
                    if (preset in editWebRules) {
                        editWebRules.remove(preset)
                    } else if (editWebRules.size >= ContentBlocker.MAX_CUSTOM_DOMAINS) {
                        Toast.makeText(this@MainActivity, R.string.content_block_toast_limit_domains, Toast.LENGTH_SHORT).show()
                    } else {
                        editWebRules.add(preset)
                    }
                    refreshWebRulesUi()
                }
            }
            presetChipViews[preset] = chip
            chipGroupWebPresets.addView(chip)
        }
        refreshWebRulesUi()

        btnAddGroupWebDomain.setOnClickListener {
            addWebRuleFromInput(etGroupWebDomain.text?.toString().orEmpty(), clearField = true)
        }
        etGroupWebDomain.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addWebRuleFromInput(etGroupWebDomain.text?.toString().orEmpty(), clearField = true)
                true
            } else {
                false
            }
        }

        val dialog = Dialog(this, R.style.Theme_ColorOSShield_FullScreenDialog).apply {
            setContentView(dialogView)
            window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window?.setBackgroundDrawable(ColorDrawable(getColor(R.color.surface_bg)))
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        // Tránh đè thanh trạng thái / thanh điều hướng trên Oppo ColorOS 16
        val baseTopPad = (10f * dp).toInt()
        val baseSidePad = (16f * dp).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(dialogView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            topBar.setPadding(baseSidePad, bars.top + baseTopPad, baseSidePad, baseTopPad)
            scrollEditor.setPadding(0, 0, 0, maxOf(bars.bottom, ime.bottom))
            insets
        }

        fun buildCurrentDraftGroup(): AppGroup {
            val selectedFricLevel = when (rgGroupFriction.checkedRadioButtonId) {
                R.id.rbGroupFricGentle -> FrictionLevel.GENTLE
                R.id.rbGroupFricHard -> FrictionLevel.HARD
                R.id.rbGroupFricExtreme -> FrictionLevel.EXTREME
                else -> FrictionLevel.MEDIUM
            }
            val finalWindows = editWindows.toList().ifEmpty {
                listOf(
                    ScheduleWindow(
                        id = "win_${System.currentTimeMillis()}_0",
                        startHour = 8,
                        startMinute = 0,
                        endHour = 22,
                        endMinute = 0,
                        activeDays = PrefsManager.DEFAULT_ACTIVE_DAYS,
                        strictDuringWindow = false
                    )
                )
            }
            val primaryWin = finalWindows.first()
            return AppGroup(
                id = groupId,
                name = etName.text.toString().trim().ifEmpty { savedGroupSnapshot.name },
                colorKey = selectedColorKey,
                enabled = editEnabled,
                packages = editPackages.toSet(),
                blockedWebRules = editWebRules.toSet(),
                contentRules = readCurrentContentRules(),
                rules = ScreenZenRules(
                    mode = if (rbStrict.isChecked) BlockMode.STRICT else BlockMode.MINDFUL,
                    basePauseSeconds = (etBasePause.text.toString().toIntOrNull() ?: 5).coerceIn(0, 60),
                    extraPausePerOpenSeconds = (etExtraPause.text.toString().toIntOrNull() ?: 3).coerceIn(0, 15),
                    maxSessionMinutes = (etMaxSession.text.toString().toIntOrNull() ?: 15).coerceIn(1, 120),
                    maxDailyOpensPerApp = (etMaxOpens.text.toString().toIntOrNull() ?: 5).coerceIn(0, 99),
                    maxDailyMinutesPerApp = (etMaxMinutes.text.toString().toIntOrNull() ?: 30).coerceIn(0, 480),
                    cooldownMinutes = (etCooldownMinutes.text.toString().toIntOrNull() ?: 0).coerceIn(0, 240)
                ),
                schedule = ScheduleConfig(
                    enabled = swSchedule.isChecked,
                    strictDuringSchedule = finalWindows.any { it.enabled && it.action == WindowAction.STRICT },
                    startHour = primaryWin.startHour,
                    startMinute = primaryWin.startMinute,
                    endHour = primaryWin.endHour,
                    endMinute = primaryWin.endMinute,
                    activeDays = primaryWin.activeDays.ifEmpty { PrefsManager.DEFAULT_ACTIVE_DAYS },
                    windows = finalWindows,
                    outsideAction = editOutsideAction
                ),
                friction = GroupFrictionConfig(
                    level = selectedFricLevel,
                    waitSeconds = (etGroupWaitSec.text.toString().toIntOrNull() ?: selectedFricLevel.waitSeconds).coerceIn(0, 120),
                    requireMath = cbGroupMath.isChecked,
                    requirePhrase = cbGroupPhrase.isChecked,
                    requireReason = swGroupReason.isChecked,
                    minReasonLength = (etGroupMinReason.text.toString().toIntOrNull() ?: selectedFricLevel.minReasonLength).coerceIn(5, 80),
                    requireFinalConfirm = swGroupConfirm.isChecked,
                    finalConfirmWaitSeconds = (etGroupConfirmWait.text.toString().toIntOrNull() ?: selectedFricLevel.finalConfirmWaitSeconds).coerceIn(0, 30),
                    lockDuringStrictSchedule = swGroupLockStrict.isChecked
                ),
                pausedUntilMs = editPausedUntilMs,
                detoxUntilMs = editDetoxUntilMs,
                emergencyBreak = editEmergencyBreakConfig
            )
        }

        fun requestCloseEditor() {
            val draft = buildCurrentDraftGroup()
            if (!GroupCopyHelper.hasUnsavedChanges(savedGroupSnapshot, draft)) {
                dialog.dismiss()
                return
            }
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.unsaved_group_title)
                .setMessage(R.string.unsaved_group_message)
                .setPositiveButton(R.string.btn_save_short) { _, _ -> btnSaveTop.performClick() }
                .setNegativeButton(R.string.btn_discard_changes) { _, _ -> dialog.dismiss() }
                .setNeutralButton(R.string.btn_keep_editing, null)
                .show()
        }

        btnCloseEditor.setOnClickListener { requestCloseEditor() }
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                requestCloseEditor()
                true
            } else {
                false
            }
        }

        btnSaveTop.setOnClickListener {
            if (swSchedule.isChecked) {
                val emptyIdx = editWindows.indexOfFirst { it.activeDays.isEmpty() }
                if (emptyIdx >= 0) {
                    Toast.makeText(this, getString(R.string.toast_schedule_empty_days, emptyIdx + 1), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
            }
            val updatedGroup = buildCurrentDraftGroup()

            val performSave = {
                val saveNowMs = System.currentTimeMillis()
                val latestGroups = prefs.getAppGroups()
                val liveSelf = latestGroups.firstOrNull { it.id == groupId }
                val effectiveDetoxUntil = maxOf(updatedGroup.detoxUntilMs, liveSelf?.detoxUntilMs ?: 0L)
                val finalGroup = updatedGroup.copy(detoxUntilMs = effectiveDetoxUntil)
                val nextGroups = latestGroups.map { g ->
                    if (g.id == groupId) finalGroup else g
                }
                prefs.saveAppGroups(nextGroups)
                // Nếu nhóm vừa lưu đang ở Detox hoặc khung Khóa cứng, thu hồi ngay các phiên mở tạm của app trong nhóm.
                val shouldLockNow = GroupTimerHelper.isDetoxActiveNow(finalGroup, saveNowMs) ||
                    (finalGroup.enabled && !GroupTimerHelper.isPausedNow(finalGroup, saveNowMs) &&
                        ScheduleHelper.resolveActionAt(finalGroup, Calendar.getInstance().apply { timeInMillis = saveNowMs }) == WindowAction.STRICT)
                if (shouldLockNow && finalGroup.packages.isNotEmpty()) {
                    prefs.revokeTimedSessionsForPackages(finalGroup.packages, saveNowMs)
                }
                UsageStatsBlockerService.syncState(this)
                refreshGroupsLists()
                refreshOverviewStatus()
                Toast.makeText(this, R.string.toast_group_saved, Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }

            fun proceedSaveWithFrictionCheck() {
                // Đánh giá "tinh tế": chỉ bật ma sát / chặn Detox khi có thay đổi NỚI LỎNG bảo vệ.
                // Thêm app mới, thêm/mở rộng khung giờ, đổi tên/màu, tăng độ khó -> lưu ngay miễn phí!
                val nowMs = System.currentTimeMillis()
                val latestGroups = prefs.getAppGroups()
                val liveSelf = latestGroups.firstOrNull { it.id == groupId } ?: savedGroupSnapshot
                val liveDetoxUntil = maxOf(editDetoxUntilMs, liveSelf.detoxUntilMs)
                val eval = ProtectionChangeEvaluator.evaluateGroupEdit(
                    oldGroup = liveSelf,
                    newGroup = updatedGroup.copy(detoxUntilMs = liveDetoxUntil),
                    appLabels = appLabelsByPackage
                )
                val allReasons = eval.weakeningReasons.toMutableList()
                val requiredFriction = liveSelf.friction
                val blockingDetoxGroup: AppGroup? =
                    if (liveDetoxUntil > nowMs && eval.requiresFriction) liveSelf.copy(detoxUntilMs = liveDetoxUntil) else null

                val blockedByDetox = blockingDetoxGroup
                when {
                    blockedByDetox != null -> {
                        val rem = GroupTimerHelper.formatRemainingDuration(blockedByDetox.detoxUntilMs - nowMs)
                        val bulletList = allReasons.joinToString("\n• ", prefix = "• ")
                        MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.detox_locked_title)
                            .setMessage(getString(R.string.detox_weaken_blocked_message, blockedByDetox.name, rem, bulletList))
                            .setPositiveButton(R.string.btn_understand, null)
                            .show()
                    }
                    allReasons.isNotEmpty() -> {
                        val bulletList = allReasons.joinToString("\n• ", prefix = "• ")
                        requestSensitiveAction(
                            title = getString(R.string.friction_title_weaken_group, savedGroupSnapshot.name),
                            subtitle = "Các thay đổi nới lỏng cần qua Khóa ma sát:\n$bulletList",
                            frictionConfig = requiredFriction,
                            scopedGroupId = groupId
                        ) { reason ->
                            performSave()
                            prefs.recordLogEvent("FRICTION", groupId, "Nới lỏng ${savedGroupSnapshot.name}", 0, reason = reason)
                            refreshHistoryList()
                        }
                    }
                    else -> performSave()
                }
            }

            val isStrictNoSchedule = updatedGroup.rules.mode == BlockMode.STRICT && !updatedGroup.schedule.enabled
            val isStrictAllWeek = updatedGroup.schedule.enabled &&
                !ScheduleHelper.hasAnyNonStrictMinute(updatedGroup.schedule, updatedGroup.rules.mode)

            when {
                isStrictNoSchedule -> {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Chưa bật khung giờ")
                        .setMessage("Bạn đang chọn Chặn cứng nhưng đã tắt Lịch trình khung giờ. App sẽ bị chặn cả ngày 24/7 (bạn vẫn có thể đổi lại qua Khóa ma sát nếu cần).\n\nBật lại Lịch trình khung giờ để an toàn hơn nhé?")
                        .setPositiveButton("Bật khung giờ") { _, _ ->
                            swSchedule.isChecked = true
                            val cardTop = (layoutScheduleWindowsSection.parent as? View)?.top ?: 0
                            scrollEditor.post { (scrollEditor as? android.widget.ScrollView)?.smoothScrollTo(0, cardTop) }
                        }
                        .setNegativeButton("Vẫn lưu 24/7") { _, _ -> proceedSaveWithFrictionCheck() }
                        .show()
                }
                isStrictAllWeek -> {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Lịch đang khóa cứng cả tuần")
                        .setMessage("Toàn bộ 24/7 trong tuần đều đang ở chế độ Khóa cứng, không có giờ nghỉ hoặc nhắc nhở nào. App sẽ bị chặn liên tục (bạn vẫn có thể đổi lại qua Khóa ma sát nếu cần).\n\nBạn muốn quay lại thêm giờ nghỉ hay vẫn lưu?")
                        .setPositiveButton("Quay lại chỉnh", null)
                        .setNegativeButton("Vẫn lưu 24/7") { _, _ -> proceedSaveWithFrictionCheck() }
                        .show()
                }
                else -> proceedSaveWithFrictionCheck()
            }
        }

        btnDuplicateGroup.setOnClickListener {
            val draftSource = buildCurrentDraftGroup().copy(pausedUntilMs = 0L, detoxUntilMs = 0L)
            dialog.dismiss()
            duplicateGroupAndOpenEditor(draftSource)
        }

        btnDeleteGroup.visibility = if (currentGroups.size > 1) View.VISIBLE else View.GONE
        btnDeleteGroup.setOnClickListener {
            val nowMs = System.currentTimeMillis()
            val liveGroup = prefs.getAppGroups().firstOrNull { it.id == groupId } ?: savedGroupSnapshot
            val liveDetoxUntil = maxOf(editDetoxUntilMs, liveGroup.detoxUntilMs)
            if (liveDetoxUntil > nowMs) {
                editDetoxUntilMs = liveDetoxUntil
                updateTimerControls()
                showDetoxLockedDialog(liveGroup.name, liveDetoxUntil)
                return@setOnClickListener
            }
            val doDelete = {
                prefs.deleteGroupEmergencyState(groupId)
                prefs.saveAppGroups(prefs.getAppGroups().filterNot { it.id == groupId })
                dialog.dismiss()
                refreshGroupsLists()
                refreshOverviewStatus()
                refreshActiveSessions()
                Toast.makeText(this, R.string.toast_group_deleted, Toast.LENGTH_SHORT).show()
            }
            if (liveGroup.enabled && liveGroup.packages.isNotEmpty()) {
                requestSensitiveAction(
                    title = getString(R.string.friction_title_delete_group, liveGroup.name),
                    subtitle = getString(R.string.friction_subtitle_delete_group),
                    frictionConfig = liveGroup.friction,
                    scopedGroupId = groupId
                ) { reason ->
                    prefs.recordLogEvent("FRICTION", groupId, "Xóa nhóm ${liveGroup.name}", 0, reason = reason)
                    doDelete()
                    refreshHistoryList()
                }
            } else {
                doDelete()
            }
        }

        // Per-group Emergency Break card inside Group Editor
        fun refreshGroupEmergencyCard() {
            val nowMs = System.currentTimeMillis()
            prefs.clearExpiredEmergencyBreaks(nowMs)
            val liveGroup = (prefs.getAppGroups().firstOrNull { it.id == groupId } ?: savedGroupSnapshot)
                .copy(emergencyBreak = editEmergencyBreakConfig)
            val cfg = editEmergencyBreakConfig.normalized()
            val status = prefs.getGroupEmergencyBreakEligibility(liveGroup, nowMs)
            val extras = buildList {
                if (cfg.requireFriction) add("có ma sát")
                if (!cfg.allowDuringStrict) add("chặn khi khóa cứng")
                if (cfg.allowDuringDetox) add("vượt Detox")
            }
            val extraSuffix = if (extras.isNotEmpty()) " · ${extras.joinToString(" · ")}" else ""
            tvGroupEmergencyRules.text = EmergencyBreakLogic.summarizeConfig(cfg) + extraSuffix

            fun setPill(textRes: Int, colorRes: Int) {
                val c = getColor(colorRes)
                tvGroupEmergencyBadge.text = getString(textRes)
                tvGroupEmergencyBadge.setTextColor(c)
                tvGroupEmergencyBadge.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999 * resources.displayMetrics.density
                    setColor(Color.argb(26, Color.red(c), Color.green(c), Color.blue(c)))
                }
            }

            when {
                !cfg.enabled -> {
                    setPill(R.string.emergency_badge_off, R.color.text_secondary)
                    tvGroupEmergencyStatus.text = status.reason
                    tvGroupEmergencyStatus.setTextColor(getColor(R.color.text_secondary))
                    btnGroupEmergencyAction.text = getString(R.string.btn_emergency_start)
                    btnGroupEmergencyAction.isEnabled = false
                    btnGroupEmergencyAction.backgroundTintList = ColorStateList.valueOf(getColor(R.color.divider_color))
                }
                status.isActiveNow -> {
                    val left = ScreenZenLogic.formatCountdown(status.activeRemainingMs)
                    setPill(R.string.emergency_badge_active, R.color.warning_dark)
                    tvGroupEmergencyStatus.text = "Đang nghỉ khẩn cấp · còn $left (đã dùng ${status.usedMinutesToday}p / ${status.usedCountToday} lần hôm nay)."
                    tvGroupEmergencyStatus.setTextColor(getColor(R.color.warning_dark))
                    btnGroupEmergencyAction.text = getString(R.string.btn_end_emergency_early)
                    btnGroupEmergencyAction.isEnabled = true
                    btnGroupEmergencyAction.backgroundTintList = ColorStateList.valueOf(getColor(R.color.status_missing))
                }
                status.cooldownRemainingMs > 0L -> {
                    val left = ScreenZenLogic.formatCountdown(status.cooldownRemainingMs)
                    setPill(R.string.emergency_badge_cooldown, R.color.warning_dark)
                    tvGroupEmergencyStatus.text = "Đang chờ nghỉ liên tiếp · còn $left."
                    tvGroupEmergencyStatus.setTextColor(getColor(R.color.warning_dark))
                    btnGroupEmergencyAction.text = getString(R.string.btn_emergency_start)
                    btnGroupEmergencyAction.isEnabled = false
                    btnGroupEmergencyAction.backgroundTintList = ColorStateList.valueOf(getColor(R.color.divider_color))
                }
                !status.allowed -> {
                    val isLocked = status.reason.contains("Detox") || status.reason.contains("khóa cứng")
                    setPill(
                        if (isLocked) R.string.emergency_badge_locked else R.string.emergency_badge_limit,
                        R.color.status_missing
                    )
                    tvGroupEmergencyStatus.text = status.reason
                    tvGroupEmergencyStatus.setTextColor(getColor(R.color.status_missing))
                    btnGroupEmergencyAction.text = getString(R.string.btn_emergency_start)
                    btnGroupEmergencyAction.isEnabled = false
                    btnGroupEmergencyAction.backgroundTintList = ColorStateList.valueOf(getColor(R.color.divider_color))
                }
                else -> {
                    val remMinText = status.remainingDailyMinutes?.let { "còn ${it}p" } ?: "không giới hạn phút"
                    val remCntText = status.remainingBreaksToday?.let { " · còn $it lần" } ?: " · đã dùng ${status.usedCountToday} lần"
                    setPill(R.string.emergency_badge_ready, R.color.accent_dark)
                    tvGroupEmergencyStatus.text = "Hôm nay $remMinText$remCntText (tối đa ${status.maxGrantableMinutes}p lần này)."
                    tvGroupEmergencyStatus.setTextColor(getColor(R.color.text_primary))
                    btnGroupEmergencyAction.text = getString(R.string.btn_emergency_start)
                    btnGroupEmergencyAction.isEnabled = true
                    btnGroupEmergencyAction.backgroundTintList = ColorStateList.valueOf(getColor(R.color.status_warning))
                }
            }
        }

        val groupEmergencyTicker = object : Runnable {
            override fun run() {
                if (dialog.isShowing) {
                    refreshGroupEmergencyCard()
                    uiHandler.postDelayed(this, 1000L)
                }
            }
        }

        btnGroupEmergencyAction.setOnClickListener {
            val nowMs = System.currentTimeMillis()
            prefs.clearExpiredEmergencyBreaks(nowMs)
            val liveGroup = (prefs.getAppGroups().firstOrNull { it.id == groupId } ?: savedGroupSnapshot)
                .copy(emergencyBreak = editEmergencyBreakConfig)
            val status = prefs.getGroupEmergencyBreakEligibility(liveGroup, nowMs)
            if (status.isActiveNow) {
                val refund = prefs.endGroupEmergencyBreakEarly(groupId, nowMs)
                refreshGroupEmergencyCard()
                refreshGroupsLists()
                refreshOverviewStatus()
                refreshActiveSessions()
                refreshHistoryList()
                val msg = if (refund > 0) {
                    getString(R.string.emergency_toast_ended_refund, liveGroup.name, refund)
                } else {
                    getString(R.string.emergency_toast_ended, liveGroup.name)
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            EmergencyBreakDialogHelper.showStartDialog(this, prefs, liveGroup) { chosenMinutes, cfg ->
                val doStart: (String) -> Unit = { reason ->
                    val started = prefs.startGroupEmergencyBreak(groupId, chosenMinutes, reason = reason)
                    if (started != null) {
                        refreshGroupEmergencyCard()
                        refreshGroupsLists()
                        refreshOverviewStatus()
                        refreshActiveSessions()
                        refreshHistoryList()
                        Toast.makeText(
                            this,
                            getString(R.string.emergency_toast_started, liveGroup.name, started),
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val latest = prefs.getGroupEmergencyBreakEligibility(liveGroup)
                        Toast.makeText(this, latest.reason.ifBlank { "Không thể bắt đầu nghỉ khẩn cấp lúc này." }, Toast.LENGTH_LONG).show()
                        refreshGroupEmergencyCard()
                    }
                }
                if (cfg.requireFriction) {
                    requestSensitiveAction(
                        title = getString(R.string.emergency_friction_start_title, chosenMinutes, liveGroup.name),
                        subtitle = getString(R.string.emergency_friction_start_subtitle),
                        frictionConfig = liveGroup.friction,
                        scopedGroupId = groupId,
                        ignoreStrictLock = true
                    ) { reason ->
                        doStart(reason)
                    }
                } else {
                    doStart("")
                }
            }
        }

        btnGroupEmergencyConfig.setOnClickListener {
            val liveGroup = prefs.getAppGroups().firstOrNull { it.id == groupId } ?: savedGroupSnapshot
            EmergencyBreakDialogHelper.showConfigDialog(this, liveGroup.name, editEmergencyBreakConfig) { oldCfg, newCfg ->
                val nowMs = System.currentTimeMillis()
                val liveDetoxUntil = maxOf(editDetoxUntilMs, liveGroup.detoxUntilMs)
                if (!oldCfg.allowDuringDetox && newCfg.allowDuringDetox && liveDetoxUntil > nowMs) {
                    val rem = GroupTimerHelper.formatRemainingDuration(liveDetoxUntil - nowMs)
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.detox_locked_title)
                        .setMessage(getString(R.string.emergency_detox_bypass_blocked, liveGroup.name, rem))
                        .setPositiveButton(R.string.btn_understand, null)
                        .show()
                    return@showConfigDialog
                }

                val applyEmergencyCfg: () -> Unit = {
                    editEmergencyBreakConfig = newCfg
                    savedGroupSnapshot = savedGroupSnapshot.copy(emergencyBreak = newCfg)
                    val updatedGroups = prefs.getAppGroups().map { g ->
                        if (g.id == groupId) g.copy(emergencyBreak = newCfg) else g
                    }
                    prefs.saveAppGroups(updatedGroups)
                    refreshGroupEmergencyCard()
                    refreshGroupsLists()
                    refreshOverviewStatus()
                    refreshActiveSessions()
                    Toast.makeText(this, R.string.emergency_toast_config_saved, Toast.LENGTH_SHORT).show()
                }

                val weakening = EmergencyBreakLogic.detectWeakeningReasons(oldCfg, newCfg)
                if (weakening.isNotEmpty() && liveGroup.enabled) {
                    val bulletText = weakening.joinToString("\n") { "• $it" }
                    requestSensitiveAction(
                        title = getString(R.string.emergency_friction_config_title, liveGroup.name),
                        subtitle = bulletText,
                        frictionConfig = liveGroup.friction,
                        scopedGroupId = groupId
                    ) { reason ->
                        applyEmergencyCfg()
                        prefs.recordLogEvent("FRICTION", groupId, "Nới lỏng Nghỉ khẩn cấp · ${liveGroup.name}", 0, reason = reason)
                        refreshHistoryList()
                    }
                } else {
                    applyEmergencyCfg()
                }
            }
        }

        dialog.setOnDismissListener {
            uiHandler.removeCallbacks(groupEmergencyTicker)
        }

        refreshGroupEmergencyCard()
        dialog.show()
        uiHandler.postDelayed(groupEmergencyTicker, 1000L)
        ViewCompat.requestApplyInsets(dialogView)
    }

    // --- Tab 3: Protection Overview, ColorOS Setup & Danger Zone ---
    private fun setupProtectionTab() {
        refreshProtectionFrictionOverview()

        btnGrantUsageAccess.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            ColorOSIntents.openUsageAccessSettings(this)
        }

        btnToggleGrantedPermissions.setOnClickListener {
            showGrantedPermissions = !showGrantedPermissions
            refreshPermissionStatuses()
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
                val sampleNowMs = System.currentTimeMillis()
                val sampleNextMs = sampleNowMs + (6L * 3_600_000L + 18L * 60_000L + 40_000L)
                previewOverlay.show(
                    OverlayLaunchData(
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
                        isPreviewMode = true,
                        groupName = "Xem thử",
                        scheduleInfo = OverlayScheduleInfo(
                            currentWindowLabel = "Khung hiện tại",
                            currentWindowRange = "21:00–05:00",
                            nextUnlockLabel = "Mở tự do lúc",
                            nextUnlockAtMs = sampleNextMs,
                            nextUnlockClockText = ScheduleStatusCalculator.formatClockAndDay(sampleNextMs, sampleNowMs),
                            hasAutoUnlock = true
                        )
                    )
                )
            }
        }

        switchSmartExcludeSubApps.isChecked = prefs.isSmartExcludeSubAppsEnabled()
        switchSmartExcludeSubApps.setOnCheckedChangeListener { _, isChecked ->
            prefs.setSmartExcludeSubAppsEnabled(isChecked)
        }

        refreshUninstallGuardCard()
        switchUninstallGuard.setOnCheckedChangeListener { _, isChecked ->
            if (updatingUninstallGuardSwitch) return@setOnCheckedChangeListener
            if (isChecked) {
                prefs.setUninstallGuardEnabled(true)
                refreshUninstallGuardCard()
                Toast.makeText(this, R.string.uninstall_guard_toast_enabled, Toast.LENGTH_SHORT).show()
            } else {
                // Giữ switch ở trạng thái bật cho tới khi người dùng vượt qua khóa ma sát.
                refreshUninstallGuardCard()
                val (strictestCfg, sourceName) = FrictionLogic.pickStrictestConfig(prefs.getAppGroups())
                val sourceHint = if (sourceName != null) " (áp dụng mức của nhóm $sourceName)" else ""
                requestSensitiveAction(
                    title = getString(R.string.uninstall_guard_friction_disable_title),
                    subtitle = getString(R.string.uninstall_guard_friction_disable_subtitle) + sourceHint,
                    frictionConfig = strictestCfg
                ) { reason ->
                    prefs.setUninstallGuardEnabled(false)
                    prefs.recordLogEvent("FRICTION", packageName, "Tắt chặn Thông tin ứng dụng & hệ thống", 0, reason = reason)
                    refreshUninstallGuardCard()
                    refreshHistoryList()
                    Toast.makeText(this, R.string.uninstall_guard_toast_disabled, Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnExportBackup.setOnClickListener {
            val dateTag = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            exportBackupLauncher.launch("coloros-shield-backup-$dateTag.json")
        }
        btnImportBackup.setOnClickListener {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        btnEditCustomPrompts.setOnClickListener {
            CustomPromptsDialogHelper.show(this, prefs)
        }
        fun triggerPinWidget(providerClass: Class<*>) {
            val requested = ShieldWidgetUpdater.requestPinWidget(this, providerClass)
            Toast.makeText(
                this,
                if (requested) R.string.toast_widget_pin_requested else R.string.toast_widget_pin_manual,
                Toast.LENGTH_LONG
            ).show()
        }
        btnPinQuickLockBarWidget.setOnClickListener { triggerPinWidget(ShieldQuickLockBarWidgetProvider::class.java) }
        btnPinQuickLockWidget.setOnClickListener { triggerPinWidget(ShieldQuickLockWidgetProvider::class.java) }
        btnPinQuickLockLargeWidget.setOnClickListener { triggerPinWidget(ShieldQuickLockLargeWidgetProvider::class.java) }

        refreshWidgetPreviews()
        btnEditQuickLockPresets.setOnClickListener {
            QuickLockPresetsDialogHelper.show(this, prefs) {
                refreshWidgetPreviews()
            }
        }

        val filterButtons = listOf(
            "ALL" to btnFilterAll,
            "BLOCK" to btnFilterBlock,
            "UNLOCK" to btnFilterUnlock,
            "TURN_BACK" to btnFilterTurnBack,
            "FRICTION" to btnFilterFriction
        )
        fun updateFilterChipStyles() {
            for ((key, btn) in filterButtons) {
                val selected = key == selectedHistoryFilter
                btn.backgroundTintList = ColorStateList.valueOf(
                    getColor(if (selected) R.color.accent_primary else R.color.card_bg)
                )
                btn.setTextColor(getColor(if (selected) R.color.card_bg else R.color.text_primary))
                btn.strokeColor = ColorStateList.valueOf(
                    getColor(if (selected) R.color.accent_primary else R.color.divider_soft)
                )
            }
        }
        updateFilterChipStyles()
        for ((key, btn) in filterButtons) {
            btn.setOnClickListener {
                selectedHistoryFilter = key
                updateFilterChipStyles()
                refreshHistoryList()
            }
        }

        btnResetTodayStats.setOnClickListener {
            val activeWithCaps = prefs.getAppGroups().filter {
                it.enabled && (it.rules.maxDailyOpensPerApp > 0 || it.rules.maxDailyMinutesPerApp > 0)
            }
            if (activeWithCaps.isNotEmpty()) {
                val (strictestCfg, sourceName) = FrictionLogic.pickStrictestConfig(activeWithCaps)
                val hint = if (sourceName != null) " (áp dụng mức của nhóm $sourceName)" else ""
                requestSensitiveAction(
                    title = "Đặt lại thống kê & hạn mức hôm nay?",
                    subtitle = "Thao tác này sẽ xóa số lần mở và phút đã dùng hôm nay.$hint",
                    frictionConfig = strictestCfg
                ) { reason ->
                    prefs.resetTodayStats()
                    prefs.recordLogEvent("FRICTION", packageName, "Đặt lại hạn mức hôm nay", 0, reason = reason)
                    updateKpiStats()
                    refreshHistoryList()
                    Toast.makeText(this, R.string.toast_stats_reset, Toast.LENGTH_SHORT).show()
                }
            } else {
                prefs.resetTodayStats()
                updateKpiStats()
                Toast.makeText(this, R.string.toast_stats_reset, Toast.LENGTH_SHORT).show()
            }
        }
        btnClearHistory.setOnClickListener {
            prefs.clearBlockHistory()
            refreshHistoryList()
            Toast.makeText(this, R.string.toast_history_cleared, Toast.LENGTH_SHORT).show()
        }

        btnRequestSnooze15m.setOnClickListener {
            val (strictestCfg, sourceName) = FrictionLogic.pickStrictestConfig(prefs.getAppGroups())
            val sourceHint = if (sourceName != null) " (áp dụng mức của nhóm $sourceName)" else ""
            requestSensitiveAction(
                title = getString(R.string.friction_title_snooze),
                subtitle = getString(R.string.friction_subtitle_snooze) + sourceHint,
                frictionConfig = strictestCfg
            ) { reason ->
                prefs.pauseForMinutes(15)
                prefs.recordLogEvent("FRICTION", packageName, "Tạm nghỉ 15 phút", 15, reason = reason)
                refreshOverviewStatus()
                refreshHistoryList()
                Toast.makeText(this, R.string.toast_snoozed_15m, Toast.LENGTH_SHORT).show()
            }
        }

        btnRequestDisableAll.setOnClickListener {
            val (strictestCfg, sourceName) = FrictionLogic.pickStrictestConfig(prefs.getAppGroups())
            val sourceHint = if (sourceName != null) " (áp dụng mức của nhóm $sourceName)" else ""
            requestSensitiveAction(
                title = getString(R.string.friction_title_disable_all),
                subtitle = getString(R.string.friction_subtitle_disable_all) + sourceHint,
                frictionConfig = strictestCfg
            ) { reason ->
                prefs.setBlockingEnabled(false)
                prefs.recordLogEvent("FRICTION", packageName, "Tắt bảo vệ toàn bộ", 0, reason = reason)
                refreshOverviewStatus()
                refreshHistoryList()
                Toast.makeText(this, R.string.toast_protection_disabled, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun refreshWidgetPreviews() {
        if (!::btnEditQuickLockPresets.isInitialized ||
            !::previewContainerQLBar.isInitialized ||
            !::previewContainerQLMedium.isInitialized ||
            !::previewContainerQLLarge.isInitialized
        ) {
            return
        }
        val labels = prefs.getQuickLockPresetsMinutes()
            .joinToString(" · ") { WidgetStateBuilder.formatQuickLockChipLabel(it, isExtend = false) }
        btnEditQuickLockPresets.text = getString(R.string.btn_edit_quick_lock_presets, labels)

        val inflater = layoutInflater
        val density = resources.displayMetrics.density
        data class PreviewSpec(
            val container: android.widget.FrameLayout,
            val layoutRes: Int,
            val maxRows: Int,
            val widthPx: Int,
            val heightPx: Int,
            val gravity: Int
        )
        val totalGroupsCount = prefs.getAppGroups().size
        val mediumRows = if (totalGroupsCount == 0) 3 else totalGroupsCount.coerceIn(1, 3)
        val largeRows = if (totalGroupsCount == 0) 5 else totalGroupsCount.coerceIn(1, 5)
        val mediumHeightDp = (46 + mediumRows * 68).coerceAtMost(248)
        val largeHeightDp = (46 + largeRows * 59).coerceAtMost(340)

        val previewSpecs = listOf(
            PreviewSpec(
                container = previewContainerQLBar,
                layoutRes = R.layout.widget_shield_quick_lock_bar,
                maxRows = 1,
                widthPx = (176 * density).toInt(),
                heightPx = (72 * density).toInt(),
                gravity = android.view.Gravity.CENTER
            ),
            PreviewSpec(
                container = previewContainerQLMedium,
                layoutRes = R.layout.widget_shield_quick_lock,
                maxRows = 3,
                widthPx = android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                heightPx = (mediumHeightDp * density).toInt(),
                gravity = android.view.Gravity.CENTER
            ),
            PreviewSpec(
                container = previewContainerQLLarge,
                layoutRes = R.layout.widget_shield_quick_lock_large,
                maxRows = 5,
                widthPx = android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                heightPx = (largeHeightDp * density).toInt(),
                gravity = android.view.Gravity.CENTER
            )
        )
        for (spec in previewSpecs) {
            val child = if (spec.container.childCount == 1) {
                spec.container.getChildAt(0).also { existing ->
                    existing.layoutParams = android.widget.FrameLayout.LayoutParams(
                        spec.widthPx,
                        spec.heightPx,
                        spec.gravity
                    )
                }
            } else {
                spec.container.removeAllViews()
                inflater.inflate(spec.layoutRes, spec.container, false).also { inflated ->
                    inflated.layoutParams = android.widget.FrameLayout.LayoutParams(
                        spec.widthPx,
                        spec.heightPx,
                        spec.gravity
                    )
                    inflated.isClickable = false
                    inflated.isFocusable = false
                    spec.container.addView(inflated)
                }
            }
            ShieldWidgetUpdater.bindInAppPreview(this, child, spec.maxRows)
        }
    }

    private fun refreshUninstallGuardCard() {
        if (!::switchUninstallGuard.isInitialized || !::tvUninstallGuardStatus.isInitialized) return
        val enabled = prefs.isUninstallGuardEnabled()
        updatingUninstallGuardSwitch = true
        if (switchUninstallGuard.isChecked != enabled) {
            switchUninstallGuard.isChecked = enabled
        }
        updatingUninstallGuardSwitch = false

        tvUninstallGuardStatus.text = getString(
            if (enabled) R.string.uninstall_guard_desc_idle else R.string.uninstall_guard_desc_off
        )
    }

    private fun refreshProtectionFrictionOverview() {
        val desiredSmartExclude = prefs.isSmartExcludeSubAppsEnabled()
        if (::switchSmartExcludeSubApps.isInitialized && switchSmartExcludeSubApps.isChecked != desiredSmartExclude) {
            switchSmartExcludeSubApps.isChecked = desiredSmartExclude
        }
        refreshUninstallGuardCard()
        refreshWidgetPreviews()
        val groups = prefs.getAppGroups()
        protectionGroupsFrictionContainer.removeAllViews()
        for (group in groups) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(8, 14, 8, 14)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    bottomNav.selectedItemId = R.id.nav_groups
                    openGroupEditorDialog(group.id)
                }
            }
            val titleTv = TextView(this).apply {
                text = "${group.name} · ${group.friction.level.label.substringBefore(' ')}"
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(resolveGroupColor(group.colorKey))
            }
            val detailTv = TextView(this).apply {
                text = FrictionLogic.summarizeFriction(group.friction)
                textSize = 12f
                setTextColor(getColor(R.color.text_secondary))
            }
            row.addView(titleTv)
            row.addView(detailTv)
            protectionGroupsFrictionContainer.addView(row)
            protectionGroupsFrictionContainer.addView(
                View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    setBackgroundColor(getColor(R.color.divider_soft))
                }
            )
        }
    }

    /**
     * Cổng Khóa ma sát 3 bước (riêng theo từng nhóm):
     * Bước 1: Đợi đếm ngược (+ toán / cam kết nếu nhóm có bật)
     * Bước 2: Nhập lý do thật rõ ràng (chống bấm theo thói quen & chống gõ lặp)
     * Bước 3: Hỏi lại "Bạn có chắc chắn không?" + trích lại lý do + chờ ngắn
     */
    private fun requestSensitiveAction(
        title: String,
        subtitle: String,
        frictionConfig: GroupFrictionConfig,
        scopedGroupId: String? = null,
        ignoreStrictLock: Boolean = false,
        onApproved: (reason: String) -> Unit
    ) {
        val nowMs = System.currentTimeMillis()
        if (!ignoreStrictLock) {
            val strictGroup = FrictionLogic.findActiveStrictGroup(
                groups = prefs.getAppGroups(),
                nowMs = nowMs,
                scopedGroupId = scopedGroupId
            )
            if (strictGroup != null) {
                if (GroupTimerHelper.isDetoxActiveNow(strictGroup, nowMs)) {
                    val rem = GroupTimerHelper.formatRemainingDuration(strictGroup.detoxUntilMs - nowMs)
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.detox_locked_title)
                        .setMessage(getString(R.string.detox_locked_message, strictGroup.name, rem))
                        .setPositiveButton(R.string.btn_understand, null)
                        .show()
                } else {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.strict_lock_refused_title)
                        .setMessage(getString(R.string.strict_lock_refused_message, strictGroup.name))
                        .setPositiveButton(R.string.btn_understand, null)
                        .show()
                }
                return
            }
        }

        val challenge = FrictionLogic.createChallenge(
            cfg = frictionConfig,
            customPhrases = prefs.getCustomPhrases()
        )
        val steps = buildList {
            add("wait")
            if (challenge.requireReason) add("reason")
            if (challenge.requireFinalConfirm) add("confirm")
        }
        var currentStepIndex = 0
        var waitRemaining = challenge.waitSeconds
        var confirmRemaining = challenge.finalConfirmWaitSeconds
        var capturedReason = ""

        val view = LayoutInflater.from(this).inflate(R.layout.dialog_friction_gate, null)
        val tvStepBadge = view.findViewById<TextView>(R.id.tvFrictionStepBadge)
        val tvTitle = view.findViewById<TextView>(R.id.tvFrictionTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvFrictionSubtitle)

        val layoutWait = view.findViewById<View>(R.id.layoutFrictionStepWait)
        val tvCountdown = view.findViewById<TextView>(R.id.tvFrictionCountdown)
        val pbCountdown = view.findViewById<ProgressBar>(R.id.pbFrictionCountdown)
        val layoutMath = view.findViewById<View>(R.id.layoutFrictionMath)
        val tvMathPrompt = view.findViewById<TextView>(R.id.tvFrictionMathPrompt)
        val etMath = view.findViewById<EditText>(R.id.etFrictionMathInput)
        val layoutPhrase = view.findViewById<View>(R.id.layoutFrictionPhrase)
        val tvPhrasePrompt = view.findViewById<TextView>(R.id.tvFrictionPhrasePrompt)
        val etPhrase = view.findViewById<EditText>(R.id.etFrictionPhraseInput)

        val layoutReason = view.findViewById<View>(R.id.layoutFrictionStepReason)
        val tvReasonHint = view.findViewById<TextView>(R.id.tvFrictionReasonHint)
        val etReason = view.findViewById<EditText>(R.id.etFrictionReasonInput)

        val layoutConfirm = view.findViewById<View>(R.id.layoutFrictionStepConfirm)
        val tvConfirmReasonQuote = view.findViewById<TextView>(R.id.tvFrictionConfirmReasonQuote)
        val tvConfirmCountdown = view.findViewById<TextView>(R.id.tvFrictionConfirmCountdown)

        val tvError = view.findViewById<TextView>(R.id.tvFrictionError)

        tvTitle.text = title
        tvSubtitle.text = subtitle
        pbCountdown.max = challenge.waitSeconds.coerceAtLeast(1)
        pbCountdown.progress = challenge.waitSeconds
        tvReasonHint.text = getString(R.string.friction_reason_min_hint, challenge.minReasonLength)

        if (challenge.mathPrompt != null) {
            layoutMath.visibility = View.VISIBLE
            tvMathPrompt.text = challenge.mathPrompt
        } else {
            layoutMath.visibility = View.GONE
        }
        if (challenge.phrasePrompt != null) {
            layoutPhrase.visibility = View.VISIBLE
            tvPhrasePrompt.text = challenge.phrasePrompt
        } else {
            layoutPhrase.visibility = View.GONE
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(view)
            .setNegativeButton(R.string.btn_stay_protected, null)
            .setPositiveButton(R.string.btn_friction_next, null)
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            val negativeBtn = dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)
            negativeBtn.setTextColor(getColor(R.color.accent_primary))
            negativeBtn.setTypeface(null, android.graphics.Typeface.BOLD)

            fun renderStep() {
                activeFrictionTimer?.cancel()
                tvError.visibility = View.GONE
                val step = steps[currentStepIndex]
                tvStepBadge.text = getString(R.string.friction_step_badge, currentStepIndex + 1, steps.size)
                layoutWait.visibility = if (step == "wait") View.VISIBLE else View.GONE
                layoutReason.visibility = if (step == "reason") View.VISIBLE else View.GONE
                layoutConfirm.visibility = if (step == "confirm") View.VISIBLE else View.GONE

                when (step) {
                    "wait" -> {
                        positiveBtn.text = getString(
                            if (currentStepIndex < steps.lastIndex) R.string.btn_friction_next
                            else R.string.btn_confirm_unlock
                        )
                        if (waitRemaining > 0) {
                            positiveBtn.isEnabled = false
                            tvCountdown.text = getString(R.string.friction_wait_seconds, waitRemaining)
                            activeFrictionTimer = object : CountDownTimer(waitRemaining * 1000L, 1000L) {
                                override fun onTick(millisUntilFinished: Long) {
                                    waitRemaining = ((millisUntilFinished + 999L) / 1000L).toInt()
                                    tvCountdown.text = getString(R.string.friction_wait_seconds, waitRemaining)
                                    pbCountdown.progress = waitRemaining
                                }
                                override fun onFinish() {
                                    waitRemaining = 0
                                    tvCountdown.text = getString(R.string.friction_wait_done)
                                    pbCountdown.progress = 0
                                    positiveBtn.isEnabled = true
                                }
                            }.start()
                        } else {
                            tvCountdown.text = getString(R.string.friction_wait_done)
                            pbCountdown.progress = 0
                            positiveBtn.isEnabled = true
                        }
                    }
                    "reason" -> {
                        positiveBtn.text = getString(
                            if (currentStepIndex < steps.lastIndex) R.string.btn_friction_next
                            else R.string.btn_confirm_unlock
                        )
                        positiveBtn.isEnabled = true
                    }
                    "confirm" -> {
                        positiveBtn.text = getString(R.string.btn_friction_confirm_final)
                        if (capturedReason.isNotBlank()) {
                            tvConfirmReasonQuote.visibility = View.VISIBLE
                            tvConfirmReasonQuote.text = "“$capturedReason”"
                        } else {
                            tvConfirmReasonQuote.visibility = View.GONE
                        }
                        if (confirmRemaining > 0) {
                            positiveBtn.isEnabled = false
                            tvConfirmCountdown.text = getString(R.string.friction_confirm_wait_seconds, confirmRemaining)
                            activeFrictionTimer = object : CountDownTimer(confirmRemaining * 1000L, 1000L) {
                                override fun onTick(millisUntilFinished: Long) {
                                    confirmRemaining = ((millisUntilFinished + 999L) / 1000L).toInt()
                                    tvConfirmCountdown.text = getString(R.string.friction_confirm_wait_seconds, confirmRemaining)
                                }
                                override fun onFinish() {
                                    confirmRemaining = 0
                                    tvConfirmCountdown.text = getString(R.string.friction_confirm_ready)
                                    positiveBtn.isEnabled = true
                                }
                            }.start()
                        } else {
                            tvConfirmCountdown.text = getString(R.string.friction_confirm_ready)
                            positiveBtn.isEnabled = true
                        }
                    }
                }
            }

            renderStep()

            positiveBtn.setOnClickListener {
                when (steps[currentStepIndex]) {
                    "wait" -> {
                        val err = FrictionLogic.validateWaitAndChallenge(
                            challenge = challenge,
                            waitRemainingSeconds = waitRemaining,
                            mathInput = etMath.text.toString(),
                            phraseInput = etPhrase.text.toString()
                        )
                        if (err != null) {
                            tvError.visibility = View.VISIBLE
                            tvError.text = err
                            return@setOnClickListener
                        }
                    }
                    "reason" -> {
                        val err = FrictionLogic.validateReason(etReason.text.toString(), challenge.minReasonLength)
                        if (err != null) {
                            tvError.visibility = View.VISIBLE
                            tvError.text = err
                            return@setOnClickListener
                        }
                        capturedReason = etReason.text.toString().trim().replace(Regex("\\s+"), " ")
                    }
                    "confirm" -> {
                        if (confirmRemaining > 0) return@setOnClickListener
                    }
                }

                if (currentStepIndex < steps.lastIndex) {
                    currentStepIndex++
                    renderStep()
                } else {
                    activeFrictionTimer?.cancel()
                    dialog.dismiss()
                    onApproved(capturedReason)
                }
            }
        }

        dialog.setOnDismissListener { activeFrictionTimer?.cancel() }
        dialog.show()
    }

    private fun refreshPermissionStatuses() {
        val accSettingOn = isAccessibilityServiceEnabled()
        val accAlive = AppBlockerService.isServiceConnected
        val accOk = accSettingOn && accAlive
        val usagePermOk = ColorOSIntents.hasUsageStatsPermission(this)
        val usageAlive = UsageStatsBlockerService.isServiceRunning
        val overlayOk = Settings.canDrawOverlays(this)
        val batteryOk = ColorOSIntents.isIgnoringBatteryOptimizations(this)
        val blockingEnabled = prefs.isBlockingEnabled()

        val failoverActive = MonitoringModeHelper.isFailoverActive(
            preferredMode = MonitoringMode.ACCESSIBILITY,
            accessibilityConnected = accAlive,
            usageStatsGranted = usagePermOk,
            autoFallbackEnabled = true,
            blockingEnabled = blockingEnabled
        )

        val usageHealthy = usagePermOk && (!failoverActive || !blockingEnabled || usageAlive)
        val grantedCount = listOf(accOk, usageHealthy, overlayOk, batteryOk).count { it }

        // Trạng thái gộp bảo vệ 2 lớp tự động (luôn ưu tiên Trợ năng, tự chuyển Dữ liệu sử dụng khi tắt)
        val (bannerTextRes, bannerBgRes, bannerColorRes) = when {
            accOk && usagePermOk -> Triple(
                R.string.two_layer_status_both_ready,
                R.drawable.bg_card_cream,
                R.color.accent_dark
            )
            accOk && !usagePermOk -> Triple(
                R.string.two_layer_status_acc_only,
                R.drawable.bg_card_cream,
                R.color.accent_dark
            )
            failoverActive && (!blockingEnabled || usageAlive) -> Triple(
                R.string.two_layer_status_usage_failover,
                R.drawable.bg_card_cream,
                R.color.accent_dark
            )
            failoverActive && blockingEnabled && !usageAlive -> Triple(
                R.string.two_layer_status_usage_killed,
                R.drawable.bg_card_rose,
                R.color.status_warning
            )
            !accOk && usagePermOk -> Triple(
                R.string.two_layer_status_usage_ready_paused,
                R.drawable.bg_card_cream,
                R.color.accent_dark
            )
            accSettingOn && !accAlive -> Triple(
                R.string.two_layer_status_acc_killed,
                R.drawable.bg_card_rose,
                R.color.status_warning
            )
            else -> Triple(
                R.string.two_layer_status_none,
                R.drawable.bg_card_rose,
                R.color.status_missing
            )
        }
        tvMonitoringModeHint.setText(bannerTextRes)
        tvMonitoringModeHint.setBackgroundResource(bannerBgRes)
        tvMonitoringModeHint.setTextColor(getColor(bannerColorRes))

        // Cảnh báo ở Tab Tổng quan chỉ hiện khi cả 2 lớp chưa sẵn sàng hoặc thiếu Overlay
        val protectionCovered = (accOk || failoverActive) && overlayOk
        cardPermissionsWarning.visibility = if (protectionCovered) View.GONE else View.VISIBLE
        tvPermWarningSubtitle.setText(
            when {
                accSettingOn && !accAlive && !usagePermOk -> R.string.perm_warning_failover_ready
                accSettingOn && !accAlive -> R.string.perm_warning_killed_subtitle
                !accOk && !usagePermOk -> R.string.perm_warning_failover_ready
                else -> R.string.perm_warning_subtitle
            }
        )

        cardSmartExcludeSubApps.visibility = if (failoverActive) View.GONE else View.VISIBLE

        // Cập nhật nội dung từng dòng quyền
        when {
            failoverActive -> {
                tvAccessibilityStatus.setText(R.string.status_accessibility_failover)
                tvAccessibilityStatus.setTextColor(getColor(R.color.accent_primary))
                btnGrantAccessibility.setText(R.string.btn_open_settings)
            }
            accSettingOn && !accAlive -> {
                tvAccessibilityStatus.setText(R.string.status_accessibility_killed)
                tvAccessibilityStatus.setTextColor(getColor(R.color.status_warning))
                btnGrantAccessibility.setText(R.string.btn_open_settings)
            }
            accOk -> {
                tvAccessibilityStatus.setText(R.string.perm_hint_layer_primary)
                tvAccessibilityStatus.setTextColor(getColor(R.color.status_ok))
                btnGrantAccessibility.setText(R.string.btn_open_settings)
            }
            else -> {
                tvAccessibilityStatus.setText(R.string.status_missing)
                tvAccessibilityStatus.setTextColor(getColor(R.color.status_missing))
                btnGrantAccessibility.setText(R.string.btn_grant_permission)
            }
        }

        when {
            usagePermOk && failoverActive && blockingEnabled && !usageAlive -> {
                tvUsageAccessStatus.setText(R.string.status_usage_killed)
                tvUsageAccessStatus.setTextColor(getColor(R.color.status_warning))
                btnGrantUsageAccess.setText(R.string.btn_open_settings)
            }
            usagePermOk -> {
                tvUsageAccessStatus.setText(R.string.perm_hint_layer_backup)
                tvUsageAccessStatus.setTextColor(getColor(R.color.status_ok))
                btnGrantUsageAccess.setText(R.string.btn_open_settings)
            }
            else -> {
                tvUsageAccessStatus.setText(R.string.perm_hint_missing_backup)
                tvUsageAccessStatus.setTextColor(getColor(R.color.status_missing))
                btnGrantUsageAccess.setText(R.string.btn_grant_permission)
            }
        }

        applyPermissionRow(overlayOk, tvOverlayStatus, btnGrantOverlay, R.string.status_granted, R.string.status_missing)
        applyPermissionRow(batteryOk, tvBatteryStatus, btnGrantBattery, R.string.status_battery_ok, R.string.status_battery_restricted)

        // Ẩn mặc định các quyền đã bật xong; chỉ hiện các quyền còn thiếu (có nút Xem lại nếu muốn mở cài đặt)
        rowPermissionAccessibility.visibility = if (!accOk || showGrantedPermissions) View.VISIBLE else View.GONE
        rowPermissionUsageAccess.visibility = if (!usageHealthy || showGrantedPermissions) View.VISIBLE else View.GONE
        rowPermissionOverlay.visibility = if (!overlayOk || showGrantedPermissions) View.VISIBLE else View.GONE
        rowPermissionBattery.visibility = if (!batteryOk || showGrantedPermissions) View.VISIBLE else View.GONE

        if (grantedCount == 0) {
            btnToggleGrantedPermissions.visibility = View.GONE
        } else {
            btnToggleGrantedPermissions.visibility = View.VISIBLE
            when {
                showGrantedPermissions -> {
                    btnToggleGrantedPermissions.text = getString(R.string.perm_toggle_hide_granted, grantedCount)
                    btnToggleGrantedPermissions.setTextColor(getColor(R.color.text_secondary))
                }
                grantedCount == 4 -> {
                    btnToggleGrantedPermissions.text = getString(R.string.perm_toggle_all_ready, grantedCount, 4)
                    btnToggleGrantedPermissions.setTextColor(getColor(R.color.status_ok))
                }
                else -> {
                    btnToggleGrantedPermissions.text = getString(R.string.perm_toggle_show_granted, grantedCount, 4)
                    btnToggleGrantedPermissions.setTextColor(getColor(R.color.text_secondary))
                }
            }
        }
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

    private fun loadInstalledApps() {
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
            val sorted = unique.values.sortedBy { it.label.lowercase() }
            val labels = sorted.associate { it.packageName to it.label }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allInstalledApps = sorted
                appLabelsByPackage = labels
                refreshGroupsLists()
            }
        }
    }

    private fun refreshHistoryList() {
        val allEntries = prefs.getBlockHistory()
        val entries = if (selectedHistoryFilter == "ALL") {
            allEntries
        } else {
            allEntries.filter { it.type == selectedHistoryFilter }
        }
        historyContainer.removeAllViews()
        if (entries.isEmpty()) {
            tvHistoryEmpty.visibility = View.VISIBLE
            return
        }
        tvHistoryEmpty.visibility = View.GONE
        val fmt = SimpleDateFormat("HH:mm · dd/MM", Locale.getDefault())
        for (item in entries.take(50)) {
            val actionText = when (item.type) {
                "UNLOCK" -> "Mở tạm ${item.minutes}p"
                "TURN_BACK" -> "Tự chủ quay lại"
                "FRICTION" -> if (item.reason.isNotBlank()) "Qua 3 bước · Lý do: ${item.reason}" else "Qua Khóa ma sát"
                "EMERGENCY" -> when {
                    item.label.contains("sớm") && item.minutes > 0 -> "Hoàn ${item.minutes}p chưa dùng"
                    item.label.contains("sớm") -> "Kết thúc sớm"
                    item.reason.isNotBlank() -> "${item.minutes}p · Lý do: ${item.reason}"
                    else -> "${item.minutes}p"
                }
                else -> "Đã chặn"
            }
            val row = TextView(this).apply {
                text = "${item.label} — $actionText\n${item.packageName} · ${fmt.format(Date(item.timestampMs))}"
                textSize = 12f
                setTextColor(getColor(R.color.text_primary))
                setPadding(0, 10, 0, 10)
            }
            historyContainer.addView(row)
            historyContainer.addView(
                View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    setBackgroundColor(getColor(R.color.divider_soft))
                }
            )
        }
    }

    companion object {
        const val EXTRA_OPEN_FRICTION_PAUSE = "extra_open_friction_pause"
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_OVERVIEW = "overview"
        const val TAB_GROUPS = "groups"
        const val TAB_PROTECTION = "protection"

        @Volatile
        var isForeground: Boolean = false
            private set

        @Volatile
        var hasFocus: Boolean = false
            private set

        @Volatile
        var lastResumeMs: Long = 0L
            private set
    }
}
