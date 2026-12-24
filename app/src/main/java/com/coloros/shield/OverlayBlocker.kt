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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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

    private var contentController: OverlayContentController? = null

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
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout() or
                        WindowInsetsCompat.Type.ime()
                )
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        val controller = OverlayContentController(
            onTurnBackHomeRequested = onTurnBackHomeRequested,
            onUnlockMinutesRequested = onUnlockMinutesRequested
        )
        contentController = controller
        controller.bind(themedContext, contentView, data)

        return try {
            windowManager.addView(view, createOverlayLayoutParams())
            view.requestFocus()
            overlayView = view
            currentlyShowing = true
            Log.i(TAG, "Đã bật lớp phủ ScreenZen cho ${data.packageName} (preview=${data.isPreviewMode})")
            true
        } catch (e: Exception) {
            controller.release()
            contentController = null
            Log.e(TAG, "Không thể mở lớp phủ: ${e.message}")
            false
        }
    }

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hide() }
            return
        }

        contentController?.release()
        contentController = null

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
