package com.coloros.shield

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

/**
 * Bộ gắn giao diện & vòng đời đếm ngược dùng chung cho cả [OverlayBlocker] (`TYPE_APPLICATION_OVERLAY`)
 * và [BlockerActivity] (Activity toàn màn hình dùng cho các màn hình hệ thống bật `HIDE_OVERLAY_WINDOWS`).
 */
internal class OverlayContentController(
    private val onTurnBackHomeRequested: (packageName: String, appLabel: String, countAsTurnBack: Boolean) -> Unit,
    private val onUnlockMinutesRequested: (packageName: String, appLabel: String, minutes: Int) -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pauseTimer: CountDownTimer? = null
    private var breathingAnimator: ObjectAnimator? = null
    private var activeTextWatcher: TextWatcher? = null
    private var activeMinutesInput: EditText? = null
    private var scheduleTicker: Runnable? = null

    fun bind(themedContext: Context, view: View, data: OverlayLaunchData) {
        release()

        val ivOrb = view.findViewById<ImageView?>(R.id.ivOverlayOrb)
        val tvTitle = view.findViewById<TextView>(R.id.tvOverlayTitle)
        val tvAppName = view.findViewById<TextView>(R.id.tvBlockedAppName)
        val tvContextMeta = view.findViewById<TextView>(R.id.tvOverlayContextMeta)
        val tvPrompt = view.findViewById<TextView>(R.id.tvOverlayMessage)
        val pauseSection = view.findViewById<LinearLayout>(R.id.layoutPauseSection)
        val tvPauseSeconds = view.findViewById<TextView>(R.id.tvPauseCountdown)
        val progressPause = view.findViewById<ProgressBar>(R.id.progressPause)
        val unlockSection = view.findViewById<LinearLayout>(R.id.layoutUnlockSection)
        val etMinutes = view.findViewById<EditText>(R.id.etSessionMinutes)
        val tvBudgetHint = view.findViewById<TextView>(R.id.tvSessionBudgetHint)
        val btnUnlock = view.findViewById<MaterialButton>(R.id.btnOverlayUnlock)
        val btnTurnBack = view.findViewById<MaterialButton>(R.id.btnOverlayGoHome)

        btnTurnBack.isEnabled = true
        btnUnlock.isEnabled = true
        startBreathingOrb(ivOrb)

        val presetButtons = listOf(
            view.findViewById<MaterialButton>(R.id.btnPreset1) to 1,
            view.findViewById<MaterialButton>(R.id.btnPreset3) to 3,
            view.findViewById<MaterialButton>(R.id.btnPreset5) to 5,
            view.findViewById<MaterialButton>(R.id.btnPreset10) to 10,
            view.findViewById<MaterialButton>(R.id.btnPreset15) to 15
        )

        tvAppName.text = data.appLabel
        tvContextMeta.text = buildContextMetaText(themedContext, data)
        bindScheduleCard(themedContext, view, data)
        bindFloatingNote(view, data.floatingWindowNote)

        if (data.isPreviewMode) {
            tvTitle.text = themedContext.getString(R.string.overlay_preview_title)
            tvPrompt.text = themedContext.getString(R.string.overlay_preview_message)
            btnTurnBack.text = themedContext.getString(R.string.overlay_preview_button)
            pauseSection.visibility = View.GONE
            unlockSection.visibility = View.VISIBLE
            tvBudgetHint.text = themedContext.getString(R.string.overlay_preview_hint)
            btnUnlock.visibility = View.GONE
            btnTurnBack.setOnClickListener {
                btnTurnBack.isEnabled = false
                onTurnBackHomeRequested(data.packageName, data.appLabel, false)
            }
            return
        }

        btnTurnBack.setOnClickListener {
            btnTurnBack.isEnabled = false
            btnUnlock.isEnabled = false
            release()
            onTurnBackHomeRequested(data.packageName, data.appLabel, data.unlockAllowed)
        }

        if (!data.unlockAllowed) {
            tvTitle.text = themedContext.getString(R.string.overlay_title_strict)
            tvPrompt.text = data.statusMessage
            pauseSection.visibility = View.GONE
            unlockSection.visibility = View.GONE
            btnUnlock.visibility = View.GONE
            btnTurnBack.text = themedContext.getString(R.string.overlay_button_home)
            return
        }

        tvTitle.text = themedContext.getString(R.string.overlay_title_mindful)
        tvPrompt.text = data.promptText
        btnTurnBack.text = themedContext.getString(R.string.overlay_button_turn_back)

        val defaultMinutes = minOf(5, data.maxGrantableMinutes.coerceAtLeast(1))
        etMinutes.setText(defaultMinutes.toString())
        tvBudgetHint.text = themedContext.getString(
            R.string.overlay_minutes_hint,
            data.maxGrantableMinutes
        )

        val selectedBg = ColorStateList.valueOf(ContextCompat.getColor(themedContext, R.color.overlay_accent))
        val selectedStroke = ColorStateList.valueOf(ContextCompat.getColor(themedContext, R.color.overlay_accent_bright))
        val unselectedBg = ColorStateList.valueOf(ContextCompat.getColor(themedContext, R.color.overlay_card_bg))
        val unselectedStroke = ColorStateList.valueOf(Color.parseColor("#34416E"))

        fun updatePresetChipHighlight(selectedMins: Int?) {
            for ((button, mins) in presetButtons) {
                val active = selectedMins != null && mins == selectedMins && button.isEnabled
                button.backgroundTintList = if (active) selectedBg else unselectedBg
                button.strokeColor = if (active) selectedStroke else unselectedStroke
                button.setTextColor(
                    if (active) Color.WHITE else ContextCompat.getColor(themedContext, R.color.overlay_text_primary)
                )
            }
        }

        fun updateUnlockButtonLabel(): Int? {
            val valid = ScreenZenLogic.clampSessionMinutes(
                etMinutes.text?.toString().orEmpty(),
                data.maxGrantableMinutes
            )
            if (valid != null) {
                btnUnlock.text = themedContext.getString(R.string.overlay_button_unlock_minutes, valid)
                btnUnlock.isEnabled = true
                btnUnlock.alpha = 1f
            } else {
                btnUnlock.text = themedContext.getString(R.string.overlay_button_enter_minutes)
                btnUnlock.isEnabled = false
                btnUnlock.alpha = 0.55f
            }
            updatePresetChipHighlight(valid)
            return valid
        }

        for ((button, mins) in presetButtons) {
            button.isEnabled = mins <= data.maxGrantableMinutes
            button.alpha = if (button.isEnabled) 1f else 0.35f
            button.setOnClickListener {
                etMinutes.setText(mins.toString())
                etMinutes.setSelection(etMinutes.text.length)
                updateUnlockButtonLabel()
            }
        }
        updatePresetChipHighlight(defaultMinutes)

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateUnlockButtonLabel()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        }
        etMinutes.addTextChangedListener(watcher)
        activeMinutesInput = etMinutes
        activeTextWatcher = watcher

        btnUnlock.setOnClickListener {
            val chosen = updateUnlockButtonLabel() ?: return@setOnClickListener
            btnUnlock.isEnabled = false
            btnTurnBack.isEnabled = false
            release()
            onUnlockMinutesRequested(data.packageName, data.appLabel, chosen)
        }

        if (data.pauseSeconds > 0) {
            pauseSection.visibility = View.VISIBLE
            unlockSection.visibility = View.GONE
            btnUnlock.visibility = View.GONE
            progressPause.max = data.pauseSeconds
            progressPause.progress = data.pauseSeconds
            tvPauseSeconds.text = themedContext.getString(R.string.overlay_pause_seconds, data.pauseSeconds)

            pauseTimer = object : CountDownTimer(data.pauseSeconds * 1000L, 250L) {
                override fun onTick(millisUntilFinished: Long) {
                    val secs = ((millisUntilFinished + 999L) / 1000L).toInt().coerceAtLeast(1)
                    tvPauseSeconds.text = themedContext.getString(R.string.overlay_pause_seconds, secs)
                    progressPause.progress = secs
                }

                override fun onFinish() {
                    pauseSection.visibility = View.GONE
                    unlockSection.visibility = View.VISIBLE
                    btnUnlock.visibility = View.VISIBLE
                    updateUnlockButtonLabel()
                }
            }.start()
        } else {
            pauseSection.visibility = View.GONE
            unlockSection.visibility = View.VISIBLE
            btnUnlock.visibility = View.VISIBLE
            updateUnlockButtonLabel()
        }
    }

    fun release() {
        scheduleTicker?.let { mainHandler.removeCallbacks(it) }
        scheduleTicker = null
        pauseTimer?.cancel()
        pauseTimer = null
        breathingAnimator?.cancel()
        breathingAnimator = null
        val watcher = activeTextWatcher
        if (watcher != null) {
            activeMinutesInput?.removeTextChangedListener(watcher)
        }
        activeTextWatcher = null
        activeMinutesInput = null
    }

    private fun bindScheduleCard(context: Context, view: View, data: OverlayLaunchData) {
        val card = view.findViewById<View?>(R.id.layoutScheduleCard) ?: return
        val tvCurrentLabel = view.findViewById<TextView?>(R.id.tvScheduleCurrentLabel) ?: return
        val tvCurrentRange = view.findViewById<TextView?>(R.id.tvScheduleCurrentRange) ?: return
        val tvNextLabel = view.findViewById<TextView?>(R.id.tvScheduleNextLabel) ?: return
        val tvNextValue = view.findViewById<TextView?>(R.id.tvScheduleNextValue) ?: return

        val info = data.scheduleInfo
        if (info == null) {
            card.visibility = View.GONE
            return
        }

        card.visibility = View.VISIBLE
        tvCurrentLabel.text = info.currentWindowLabel
        tvCurrentRange.text = info.currentWindowRange
        tvNextLabel.text = info.nextUnlockLabel

        val targetMs = info.nextUnlockAtMs
        val isWarningTone = info.currentWindowLabel.contains("Detox", ignoreCase = true) ||
            info.nextUnlockLabel.contains("nghỉ", ignoreCase = true) ||
            !info.hasAutoUnlock
        tvNextValue.setTextColor(
            ContextCompat.getColor(
                context,
                if (isWarningTone) R.color.overlay_warning_text else R.color.overlay_accent_bright
            )
        )

        if (targetMs == null) {
            tvNextValue.text = info.nextUnlockClockText
            return
        }

        val ticker = object : Runnable {
            override fun run() {
                val remaining = targetMs - System.currentTimeMillis()
                if (remaining <= 0L) {
                    tvNextValue.text = "${info.nextUnlockClockText} · đã đến giờ"
                    scheduleTicker = null
                    return
                }
                val countdown = ScheduleStatusCalculator.formatLiveCountdown(remaining)
                tvNextValue.text = "${info.nextUnlockClockText} · $countdown"
                mainHandler.postDelayed(this, 1000L)
            }
        }
        scheduleTicker = ticker
        ticker.run()
    }

    private fun bindFloatingNote(view: View, note: String?) {
        val tvNote = view.findViewById<TextView?>(R.id.tvFloatingCloseNote) ?: return
        if (note.isNullOrBlank()) {
            tvNote.visibility = View.GONE
        } else {
            tvNote.text = note
            tvNote.visibility = View.VISIBLE
        }
    }

    private fun startBreathingOrb(orb: ImageView?) {
        orb ?: return
        breathingAnimator = ObjectAnimator.ofPropertyValuesHolder(
            orb,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.05f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.05f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.88f, 1f)
        ).apply {
            duration = 2600L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun buildContextMetaText(context: Context, data: OverlayLaunchData): String {
        val openText = if (data.maxDailyOpens > 0) {
            context.getString(R.string.overlay_meta_opens_capped, data.opensToday, data.maxDailyOpens)
        } else {
            context.getString(R.string.overlay_meta_opens_free, data.opensToday)
        }
        val minText = if (data.maxDailyMinutes > 0) {
            context.getString(R.string.overlay_meta_minutes_capped, data.minutesUsedToday, data.maxDailyMinutes)
        } else {
            context.getString(R.string.overlay_meta_minutes_free, data.minutesUsedToday)
        }
        val base = "$openText · $minText"
        return if (data.groupName.isNotBlank()) "Nhóm ${data.groupName} · $base" else base
    }
}
