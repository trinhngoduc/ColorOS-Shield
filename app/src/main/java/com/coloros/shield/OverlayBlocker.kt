package com.coloros.shield

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

/**
 * Lớp phủ toàn màn hình (TYPE_APPLICATION_OVERLAY) thiết kế lại theo phong cách ScreenZen:
 * - Giai đoạn 1: Đếm ngược hít thở + câu hỏi nhắc nhở tỉnh thức + thống kê hôm nay.
 * - Giai đoạn 2: Chọn nhanh (1p, 3p, 5p, 10p, 15p) hoặc NHẬP số phút mong muốn.
 * - Hết giờ phiên: AppBlockerService tự bật lại lớp phủ này ngay lập tức.
 */
class OverlayBlocker(
    private val context: Context,
    private val onTurnBackHomeRequested: (packageName: String, appLabel: String, countAsTurnBack: Boolean) -> Unit,
    private val onUnlockMinutesRequested: (packageName: String, appLabel: String, minutes: Int) -> Unit
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var overlayView: View? = null

    @Volatile
    private var currentlyShowing = false

    private var pauseTimer: CountDownTimer? = null
    private var breathingAnimator: ObjectAnimator? = null

    fun isShowing(): Boolean = currentlyShowing && overlayView != null

    fun show(data: OverlayLaunchData): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(data) }
            return false
        }

        // Nguyên tắc 2: Đã mở thì dừng ngay — không addView(), không updateViewLayout().
        if (currentlyShowing || overlayView != null) {
            return false
        }

        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Thiếu quyền Hiển thị trên ứng dụng khác (SYSTEM_ALERT_WINDOW).")
            return false
        }

        val themedContext = ContextThemeWrapper(context, R.style.Theme_ColorOSShield)
        val contentView = LayoutInflater.from(themedContext).inflate(R.layout.overlay_blocker, null)

        val handleBackAction: () -> Unit = {
            onTurnBackHomeRequested(data.packageName, data.appLabel, data.unlockAllowed && !data.isPreviewMode)
        }

        val view = object : android.widget.FrameLayout(themedContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    handleBackAction()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            addView(
                contentView,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setOnTouchListener { _, _ -> true }
        }

        bindOverlayContent(themedContext, contentView, data)

        return try {
            windowManager.addView(view, createOverlayLayoutParams())
            view.requestFocus()
            overlayView = view
            currentlyShowing = true
            Log.i(TAG, "Đã bật lớp phủ ScreenZen cho ${data.packageName} (preview=${data.isPreviewMode})")
            true
        } catch (e: Exception) {
            cancelPauseTimer()
            Log.e(TAG, "Không thể mở lớp phủ: ${e.message}")
            false
        }
    }

    private fun bindOverlayContent(themedContext: Context, view: View, data: OverlayLaunchData) {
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
            cancelPauseTimer()
            onTurnBackHomeRequested(data.packageName, data.appLabel, data.unlockAllowed)
        }

        if (!data.unlockAllowed) {
            // Chế độ chặn cứng hoặc đã hết hạn mức ngày.
            tvTitle.text = themedContext.getString(R.string.overlay_title_strict)
            tvPrompt.text = data.statusMessage
            pauseSection.visibility = View.GONE
            unlockSection.visibility = View.GONE
            btnUnlock.visibility = View.GONE
            btnTurnBack.text = themedContext.getString(R.string.overlay_button_home)
            return
        }

        // Chế độ ScreenZen: Nhắc nhở + Hẹn số phút mở tạm.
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

        etMinutes.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateUnlockButtonLabel()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        btnUnlock.setOnClickListener {
            val chosen = updateUnlockButtonLabel() ?: return@setOnClickListener
            btnUnlock.isEnabled = false
            btnTurnBack.isEnabled = false
            cancelPauseTimer()
            onUnlockMinutesRequested(data.packageName, data.appLabel, chosen)
        }

        // Giai đoạn hít thở trước khi mở khóa khung nhập số phút.
        if (data.pauseSeconds > 0) {
            pauseSection.visibility = View.VISIBLE
            unlockSection.visibility = View.GONE
            btnUnlock.visibility = View.GONE
            progressPause.max = data.pauseSeconds
            progressPause.progress = data.pauseSeconds
            tvPauseSeconds.text = themedContext.getString(R.string.overlay_pause_seconds, data.pauseSeconds)

            cancelPauseTimer()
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

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hide() }
            return
        }

        cancelPauseTimer()

        val view = overlayView ?: run {
            currentlyShowing = false
            return
        }

        try {
            windowManager.removeViewImmediate(view)
            Log.i(TAG, "Đã ẩn lớp phủ chặn.")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "View đã được gỡ trước đó: ${e.message}")
        } finally {
            overlayView = null
            currentlyShowing = false
        }
    }

    private fun startBreathingOrb(orb: ImageView?) {
        stopBreathingOrb()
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

    private fun stopBreathingOrb() {
        breathingAnimator?.cancel()
        breathingAnimator = null
    }

    private fun cancelPauseTimer() {
        pauseTimer?.cancel()
        pauseTimer = null
        stopBreathingOrb()
    }

    private fun createOverlayLayoutParams(): WindowManager.LayoutParams {
        // KHÔNG đặt FLAG_NOT_TOUCHABLE (chặn toàn bộ chạm bên dưới)
        // và KHÔNG đặt FLAG_NOT_FOCUSABLE (cho phép nhập số phút trực tiếp vào EditText).
        val flags = (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) and
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    companion object {
        private const val TAG = "OverlayBlocker"
    }
}
