package com.coloros.shield

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/**
 * Translucent popup Activity launched from the Quick Lock home screen widget.
 * Shows the user's 2 custom preset buttons prominently, plus 8g / Hết ngày and custom Ngày/Giờ/Phút.
 */
class QuickLockGroupActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var groupDot: View
    private lateinit var tvTitle: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var groupsScroll: View
    private lateinit var groupsContainer: LinearLayout
    private lateinit var etDays: TextInputEditText
    private lateinit var etHours: TextInputEditText
    private lateinit var etMinutes: TextInputEditText
    private lateinit var btnConfirm: MaterialButton

    private var groups: List<AppGroup> = emptyList()
    private var selectedGroupId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_quick_lock_group)

        prefs = PrefsManager.getInstance(this)
        groups = prefs.getAppGroups()
        if (groups.isEmpty()) {
            Toast.makeText(this, R.string.widget_groups_empty, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        groupDot = findViewById(R.id.quickLockGroupDot)
        tvTitle = findViewById(R.id.tvQuickLockDialogTitle)
        tvSubtitle = findViewById(R.id.tvQuickLockDialogSubtitle)
        groupsScroll = findViewById(R.id.scrollQuickLockGroups)
        groupsContainer = findViewById(R.id.quickLockGroupsContainer)
        etDays = findViewById(R.id.etQuickLockDays)
        etHours = findViewById(R.id.etQuickLockHours)
        etMinutes = findViewById(R.id.etQuickLockMinutes)
        btnConfirm = findViewById(R.id.btnQuickLockConfirm)

        val initialGroupId = intent?.getStringExtra(EXTRA_GROUP_ID)
        selectedGroupId = groups.firstOrNull { it.id == initialGroupId }?.id ?: groups.first().id

        val scrim = findViewById<View>(R.id.quickLockScrim)
        val basePad = (18 * resources.displayMetrics.density).toInt()
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scrim) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.ime()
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
        findViewById<View>(R.id.quickLockCard).setOnClickListener { /* swallow tap */ }
        findViewById<View>(R.id.btnQuickLockClose).setOnClickListener { finish() }

        renderGroupChips()
        renderSelectedGroupInfo()
        bindPresetButtons()

        findViewById<MaterialButton>(R.id.btnPreset8h).setOnClickListener { commitLock(8 * 60 * 60_000L) }
        findViewById<MaterialButton>(R.id.btnPresetEndOfDay).setOnClickListener {
            commitLock(WidgetStateBuilder.remainingUntilEndOfDayMs(System.currentTimeMillis()))
        }

        findViewById<View>(R.id.btnQuickLockEditPresetsInDialog).setOnClickListener {
            QuickLockPresetsDialogHelper.show(this, prefs) {
                bindPresetButtons()
            }
        }

        btnConfirm.setOnClickListener {
            val days = etDays.text?.toString()?.trim()?.toIntOrNull() ?: 0
            val hours = etHours.text?.toString()?.trim()?.toIntOrNull() ?: 0
            val minutes = etMinutes.text?.toString()?.trim()?.toIntOrNull() ?: 0
            val durationMs = GroupTimerHelper.computeDurationMs(days, hours, minutes)
            if (durationMs < 60_000L) {
                Toast.makeText(this, R.string.toast_invalid_detox_duration, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            commitLock(durationMs)
        }

        if (intent?.getBooleanExtra(EXTRA_OPEN_PRESETS_EDITOR, false) == true) {
            QuickLockPresetsDialogHelper.show(this, prefs) {
                bindPresetButtons()
            }
        }
    }

    private fun bindPresetButtons() {
        val presets = prefs.getQuickLockPresetsMinutes()
        val presetButtons = listOf(
            findViewById<MaterialButton>(R.id.btnPreset1),
            findViewById<MaterialButton>(R.id.btnPreset2)
        )
        presetButtons.forEachIndexed { idx, button ->
            val mins = presets.getOrElse(idx) { WidgetStateBuilder.DEFAULT_QUICK_LOCK_MINUTES[idx] }
            button.text = WidgetStateBuilder.formatQuickLockButtonTitle(mins)
            button.setOnClickListener { commitLock(mins * 60_000L) }
        }
    }

    private fun renderGroupChips() {
        groupsScroll.visibility = if (groups.size > 1) View.VISIBLE else View.GONE
        groupsContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val padH = (14 * density).toInt()
        val padV = (8 * density).toInt()
        val gap = (8 * density).toInt()

        for (group in groups) {
            val isSelected = group.id == selectedGroupId
            val chip = TextView(this).apply {
                text = group.name
                textSize = 13f
                setPadding(padH, padV, padH, padV)
                minHeight = (40 * density).toInt()
                gravity = android.view.Gravity.CENTER
                setTypeface(typeface, if (isSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setBackgroundResource(
                    if (isSelected) R.drawable.bg_widget_pill_indigo else R.drawable.bg_widget_pill_slate
                )
                setTextColor(
                    ContextCompat.getColor(
                        context,
                        if (isSelected) android.R.color.white else R.color.text_primary
                    )
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = gap
                }
                setOnClickListener {
                    selectedGroupId = group.id
                    renderGroupChips()
                    renderSelectedGroupInfo()
                }
            }
            groupsContainer.addView(chip)
        }
    }

    private fun renderSelectedGroupInfo() {
        val group = groups.firstOrNull { it.id == selectedGroupId } ?: return
        val nowMs = System.currentTimeMillis()
        groupDot.setBackgroundResource(
            when (group.colorKey) {
                "coral" -> R.drawable.bg_widget_dot_coral
                "violet" -> R.drawable.bg_widget_dot_violet
                "amber" -> R.drawable.bg_widget_dot_amber
                "blue" -> R.drawable.bg_widget_dot_blue
                else -> R.drawable.bg_widget_dot_teal
            }
        )
        tvTitle.text = group.name
        val isDetox = GroupTimerHelper.isDetoxActiveNow(group, nowMs)
        if (isDetox) {
            val rem = GroupTimerHelper.formatRemainingDuration(group.detoxUntilMs - nowMs)
            tvSubtitle.text = getString(R.string.quick_lock_dialog_desc_extend, rem)
            btnConfirm.text = getString(R.string.btn_quick_lock_extend)
            btnConfirm.backgroundTintList = ColorStateList.valueOf(getColor(R.color.status_missing))
        } else {
            tvSubtitle.text = getString(R.string.quick_lock_dialog_desc)
            btnConfirm.text = getString(R.string.btn_quick_lock_confirm)
            btnConfirm.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent_primary))
        }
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

        fun createIntent(context: Context, groupId: String?, openPresetsEditor: Boolean = false): Intent {
            return Intent(context, QuickLockGroupActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!groupId.isNullOrBlank()) {
                    putExtra(EXTRA_GROUP_ID, groupId)
                }
                if (openPresetsEditor) {
                    putExtra(EXTRA_OPEN_PRESETS_EDITOR, true)
                }
            }
        }
    }
}
