package com.coloros.shield

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/**
 * Translucent popup Activity launched from the Quick Lock home screen widgets.
 * Supports standalone preset editor launch (no double stacked dialog), Detox-aware labels,
 * live duration preview on the confirm button, and consistent group status/color badges.
 */
class QuickLockGroupActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var scrim: View
    private lateinit var card: View
    private lateinit var groupDot: View
    private lateinit var tvTitle: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var groupsScroll: HorizontalScrollView
    private lateinit var groupsContainer: LinearLayout
    private lateinit var tvBarPinHint: TextView
    private lateinit var btnPreset1: MaterialButton
    private lateinit var btnPreset2: MaterialButton
    private lateinit var btnPreset8h: MaterialButton
    private lateinit var btnPresetEndOfDay: MaterialButton
    private lateinit var etDays: TextInputEditText
    private lateinit var etHours: TextInputEditText
    private lateinit var etMinutes: TextInputEditText
    private lateinit var btnConfirm: MaterialButton

    private var groups: List<AppGroup> = emptyList()
    private var selectedGroupId: String? = null
    private var targetBarWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var isStandalonePresetsMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_quick_lock_group)

        prefs = PrefsManager.getInstance(this)
        scrim = findViewById(R.id.quickLockScrim)
        card = findViewById(R.id.quickLockCard)
        groupDot = findViewById(R.id.quickLockGroupDot)
        tvTitle = findViewById(R.id.tvQuickLockDialogTitle)
        tvStatusBadge = findViewById(R.id.tvQuickLockStatusBadge)
        tvSubtitle = findViewById(R.id.tvQuickLockDialogSubtitle)
        groupsScroll = findViewById(R.id.scrollQuickLockGroups)
        groupsContainer = findViewById(R.id.quickLockGroupsContainer)
        tvBarPinHint = findViewById(R.id.tvQuickLockBarPinHint)
        btnPreset1 = findViewById(R.id.btnPreset1)
        btnPreset2 = findViewById(R.id.btnPreset2)
        btnPreset8h = findViewById(R.id.btnPreset8h)
        btnPresetEndOfDay = findViewById(R.id.btnPresetEndOfDay)
        etDays = findViewById(R.id.etQuickLockDays)
        etHours = findViewById(R.id.etQuickLockHours)
        etMinutes = findViewById(R.id.etQuickLockMinutes)
        btnConfirm = findViewById(R.id.btnQuickLockConfirm)

        val basePad = (18 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(scrim) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(
                basePad + bars.left,
                basePad + bars.top,
                basePad + bars.right,
                basePad + bars.bottom
            )
            insets
        }
        scrim.setOnClickListener { finish() }
        card.setOnClickListener { /* swallow tap */ }
        findViewById<View>(R.id.btnQuickLockClose).setOnClickListener { finish() }

        val durationWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                updateConfirmButtonState()
            }
        }
        etDays.addTextChangedListener(durationWatcher)
        etHours.addTextChangedListener(durationWatcher)
        etMinutes.addTextChangedListener(durationWatcher)

        findViewById<View>(R.id.btnQuickLockEditPresetsInDialog).setOnClickListener {
            QuickLockPresetsDialogHelper.show(
                context = this,
                prefs = prefs,
                onSaved = { bindPresetButtons() }
            )
        }

        btnConfirm.setOnClickListener {
            val durationMs = readCustomDurationMs()
            if (durationMs < 60_000L) {
                Toast.makeText(this, R.string.toast_invalid_detox_duration, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            commitLock(durationMs)
        }

        applyIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!isStandalonePresetsMode) {
            reloadGroupsAndUi()
        }
    }

    private fun applyIncomingIntent(incoming: Intent?) {
        val openPresetsEditor = incoming?.getBooleanExtra(EXTRA_OPEN_PRESETS_EDITOR, false) == true
        if (openPresetsEditor) {
            isStandalonePresetsMode = true
            targetBarWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
            // Avoid stacking two visible dialogs/scrims when launched from the widget's "Chỉnh nút" pill.
            scrim.setBackgroundColor(Color.TRANSPARENT)
            card.visibility = View.GONE
            QuickLockPresetsDialogHelper.show(
                context = this,
                prefs = prefs,
                onDismiss = { finish() }
            )
            return
        }

        isStandalonePresetsMode = false
        scrim.setBackgroundColor(Color.parseColor("#80070B16"))
        card.visibility = View.VISIBLE
        targetBarWidgetId = incoming?.getIntExtra(
            EXTRA_APP_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val initialGroupId = incoming?.getStringExtra(EXTRA_GROUP_ID)
        selectedGroupId = initialGroupId ?: selectedGroupId
        reloadGroupsAndUi()
    }

    private fun reloadGroupsAndUi() {
        groups = prefs.getAppGroups()
        if (groups.isEmpty()) {
            Toast.makeText(this, R.string.widget_groups_empty, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        selectedGroupId = groups.firstOrNull { it.id == selectedGroupId }?.id ?: groups.first().id
        renderGroupChips()
        renderSelectedGroupInfo()
        bindPresetButtons()
        updateConfirmButtonState()
    }

    private fun selectedGroup(): AppGroup? = groups.firstOrNull { it.id == selectedGroupId }

    private fun isSelectedGroupDetoxNow(nowMs: Long = System.currentTimeMillis()): Boolean {
        val group = selectedGroup() ?: return false
        return GroupTimerHelper.isDetoxActiveNow(group, nowMs)
    }

    private fun bindPresetButtons() {
        val isDetox = isSelectedGroupDetoxNow()
        val presets = prefs.getQuickLockPresetsMinutes()
        val roseFill = ColorStateList.valueOf(Color.parseColor("#FFE4E6"))
        val roseStroke = ColorStateList.valueOf(Color.parseColor("#FECDD3"))
        val roseTintOutline = ColorStateList.valueOf(Color.parseColor("#FFF1F2"))
        val roseText = getColor(R.color.status_missing)
        val indigoFill = ColorStateList.valueOf(getColor(R.color.accent_soft))
        val indigoStroke = ColorStateList.valueOf(Color.parseColor("#D2D7FA"))
        val indigoText = getColor(R.color.accent_dark)
        val neutralStroke = ColorStateList.valueOf(getColor(R.color.divider_color))
        val neutralText = getColor(R.color.text_primary)

        val primaryButtons = listOf(btnPreset1, btnPreset2)
        primaryButtons.forEachIndexed { idx, button ->
            val mins = presets.getOrElse(idx) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[idx] }
            val title = WidgetStateBuilder.formatQuickLockButtonTitle(mins)
            button.text = if (isDetox) "+$title" else title
            button.backgroundTintList = if (isDetox) roseFill else indigoFill
            button.strokeColor = if (isDetox) roseStroke else indigoStroke
            button.setTextColor(if (isDetox) roseText else indigoText)
            button.setOnClickListener { commitLock(mins * 60_000L) }
        }

        if (isDetox) {
            btnPreset8h.text = "+8 giờ"
            btnPreset8h.backgroundTintList = roseTintOutline
            btnPreset8h.strokeColor = roseStroke
            btnPreset8h.setTextColor(roseText)
            btnPreset8h.setOnClickListener { commitLock(8 * 60 * 60_000L) }

            // Avoid confusing "Hết ngày" math that would add hours onto an existing multi-day Detox.
            btnPresetEndOfDay.text = "+1 ngày"
            btnPresetEndOfDay.backgroundTintList = roseTintOutline
            btnPresetEndOfDay.strokeColor = roseStroke
            btnPresetEndOfDay.setTextColor(roseText)
            btnPresetEndOfDay.setOnClickListener { commitLock(24 * 60 * 60_000L) }
        } else {
            btnPreset8h.text = "8 giờ"
            btnPreset8h.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            btnPreset8h.strokeColor = neutralStroke
            btnPreset8h.setTextColor(neutralText)
            btnPreset8h.setOnClickListener { commitLock(8 * 60 * 60_000L) }

            btnPresetEndOfDay.text = "Hết ngày"
            btnPresetEndOfDay.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            btnPresetEndOfDay.strokeColor = neutralStroke
            btnPresetEndOfDay.setTextColor(neutralText)
            btnPresetEndOfDay.setOnClickListener {
                commitLock(WidgetStateBuilder.remainingUntilEndOfDayMs(System.currentTimeMillis()))
            }
        }
    }

    private fun renderGroupChips() {
        groupsScroll.visibility = if (groups.size > 1) View.VISIBLE else View.GONE
        tvBarPinHint.visibility = if (
            groups.size > 1 && targetBarWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }
        groupsContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val padH = (10 * density).toInt()
        val padV = (7 * density).toInt()
        val gap = (6 * density).toInt()
        val dotSize = (8 * density).toInt()
        var selectedView: View? = null

        for (group in groups) {
            val isSelected = group.id == selectedGroupId
            val touchWrapper = FrameLayout(this).apply {
                minimumHeight = (48 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (48 * density).toInt()
                ).apply {
                    marginEnd = gap
                }
                setOnClickListener {
                    selectedGroupId = group.id
                    if (targetBarWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                        prefs.saveQuickLockBarGroupId(targetBarWidgetId, group.id)
                        ShieldWidgetUpdater.requestRefresh(this@QuickLockGroupActivity)
                    }
                    renderGroupChips()
                    renderSelectedGroupInfo()
                    bindPresetButtons()
                    updateConfirmButtonState()
                }
            }

            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, padV, padH, padV)
                setBackgroundResource(
                    if (isSelected) R.drawable.bg_widget_pill_indigo else R.drawable.bg_widget_pill_slate
                )
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL
                )
            }

            val dot = ImageView(this).apply {
                setImageResource(
                    if (isSelected) R.drawable.bg_widget_dot_white else dotDrawableForKey(group.colorKey)
                )
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                    marginEnd = (6 * density).toInt()
                }
            }

            val label = TextView(this).apply {
                text = group.name
                textSize = 12.5f
                maxLines = 1
                includeFontPadding = false
                setTypeface(typeface, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (isSelected) android.R.color.white else R.color.text_primary
                    )
                )
            }

            pill.addView(dot)
            pill.addView(label)
            touchWrapper.addView(pill)
            if (isSelected) selectedView = touchWrapper
            groupsContainer.addView(touchWrapper)
        }

        val targetChip = selectedView
        if (targetChip != null) {
            groupsScroll.post {
                val targetX = (targetChip.left - (groupsScroll.width - targetChip.width) / 2).coerceAtLeast(0)
                groupsScroll.smoothScrollTo(targetX, 0)
            }
        }
    }

    private fun renderSelectedGroupInfo() {
        val group = selectedGroup() ?: return
        val nowMs = System.currentTimeMillis()
        groupDot.setBackgroundResource(dotDrawableForKey(group.colorKey))
        tvTitle.text = group.name

        val snapshot = WidgetStateBuilder.buildSnapshot(
            blockingEnabled = prefs.isBlockingEnabled(),
            pausedUntilMs = prefs.getPausedUntilMs(),
            groups = groups,
            legacyBlockedCount = prefs.getBlockedPackages().size,
            turnBacksToday = 0,
            streakDays = 0,
            minutesUsedToday = 0,
            activeSessions = emptyList(),
            nowMs = nowMs,
            quickLockPresetsMinutes = prefs.getQuickLockPresetsMinutes()
        )
        val row = snapshot.largeGroups.firstOrNull { it.id == group.id }
            ?: snapshot.topGroups.firstOrNull { it.id == group.id }
        if (row != null) {
            tvStatusBadge.visibility = View.VISIBLE
            tvStatusBadge.text = row.statusText
            val (pillBg, pillTextColor) = when (row.tone) {
                WidgetShieldTone.ACTIVE -> R.drawable.bg_widget_pill_soft to getColor(R.color.accent_dark)
                WidgetShieldTone.STRICT, WidgetShieldTone.DETOX -> R.drawable.bg_widget_pill_rose to getColor(R.color.status_missing)
                WidgetShieldTone.PAUSED -> R.drawable.bg_widget_pill_amber to getColor(R.color.warning_dark)
                WidgetShieldTone.OFF -> R.drawable.bg_widget_pill_slate to getColor(R.color.text_secondary)
            }
            tvStatusBadge.setBackgroundResource(pillBg)
            tvStatusBadge.setTextColor(pillTextColor)
        } else {
            tvStatusBadge.visibility = View.GONE
        }

        val isDetox = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
        tvSubtitle.text = if (isDetox) {
            val rem = GroupTimerHelper.formatRemainingDuration(group.detoxUntilMs - nowMs)
            getString(R.string.quick_lock_dialog_desc_extend, rem)
        } else {
            getString(R.string.quick_lock_dialog_desc)
        }
    }

    private fun readCustomDurationMs(): Long {
        val days = etDays.text?.toString()?.trim()?.toIntOrNull() ?: 0
        val hours = etHours.text?.toString()?.trim()?.toIntOrNull() ?: 0
        val minutes = etMinutes.text?.toString()?.trim()?.toIntOrNull() ?: 0
        return GroupTimerHelper.computeDurationMs(days, hours, minutes)
    }

    private fun updateConfirmButtonState() {
        val isDetox = isSelectedGroupDetoxNow()
        val durationMs = readCustomDurationMs()
        if (durationMs < 60_000L) {
            btnConfirm.isEnabled = false
            btnConfirm.alpha = 1f
            btnConfirm.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E8ECF4"))
            btnConfirm.setTextColor(Color.parseColor("#64748B"))
            btnConfirm.text = getString(
                if (isDetox) R.string.btn_quick_lock_enter_extend else R.string.btn_quick_lock_enter_duration
            )
        } else {
            btnConfirm.isEnabled = true
            btnConfirm.alpha = 1f
            btnConfirm.backgroundTintList = ColorStateList.valueOf(
                getColor(if (isDetox) R.color.status_missing else R.color.accent_primary)
            )
            btnConfirm.setTextColor(Color.WHITE)
            val totalLabel = GroupTimerHelper.formatRemainingDuration(durationMs)
            btnConfirm.text = getString(
                if (isDetox) R.string.btn_quick_lock_extend_duration else R.string.btn_quick_lock_confirm_duration,
                totalLabel
            )
        }
    }

    private fun dotDrawableForKey(colorKey: String): Int = when (colorKey) {
        "coral" -> R.drawable.bg_widget_dot_coral
        "violet" -> R.drawable.bg_widget_dot_violet
        "amber" -> R.drawable.bg_widget_dot_amber
        "blue" -> R.drawable.bg_widget_dot_blue
        else -> R.drawable.bg_widget_dot_teal
    }

    private fun commitLock(durationMs: Long) {
        val targetId = selectedGroupId ?: return
        val msg = ShieldWidgetUpdater.commitQuickLock(this, targetId, durationMs)
        if (msg != null) {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    companion object {
        const val EXTRA_GROUP_ID = "extra_quick_lock_group_id"
        const val EXTRA_OPEN_PRESETS_EDITOR = "extra_open_presets_editor"
        const val EXTRA_APP_WIDGET_ID = "extra_quick_lock_app_widget_id"

        fun createIntent(
            context: Context,
            groupId: String?,
            openPresetsEditor: Boolean = false,
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
        ): Intent {
            return Intent(context, QuickLockGroupActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!groupId.isNullOrBlank()) {
                    putExtra(EXTRA_GROUP_ID, groupId)
                }
                if (openPresetsEditor) {
                    putExtra(EXTRA_OPEN_PRESETS_EDITOR, true)
                }
                if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    putExtra(EXTRA_APP_WIDGET_ID, appWidgetId)
                }
            }
        }
    }
}
