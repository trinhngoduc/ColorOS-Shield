package com.coloros.shield

import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Lớp phủ toàn màn hình (TYPE_APPLICATION_OVERLAY) thiết kế lại theo phong cách ScreenZen:
 * - Tự nhận đúng hướng ngang/dọc theo màn hình thực tế (không bị kẹt cache hướng của Service).
 * - Phủ kín màu nền ở cả vùng tai thỏ/thanh điều hướng để không lộ ứng dụng bên dưới.
 */
class OverlayBlocker(
    private val context: Context,
    private val onTurnBackHomeRequested: (packageName: String, appLabel: String, countAsTurnBack: Boolean) -> Unit,
    private val onUnlockMinutesRequested: (packageName: String, appLabel: String, minutes: Int) -> Unit,
    private val useAccessibilityOverlay: Boolean = false,
    private val onUnexpectedDetach: (() -> Unit)? = null
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var overlayView: View? = null

    @Volatile
    private var currentlyShowing = false

    @Volatile
    private var isRemovingIntentionally = false

    private var contentController: OverlayContentController? = null

    fun isShowing(): Boolean = currentlyShowing && overlayView != null

    fun show(data: OverlayLaunchData): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(data) }
            return false
        }

        if (currentlyShowing || overlayView != null) {
            return false
        }

        if (!useAccessibilityOverlay && !Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Thiếu quyền Hiển thị trên ứng dụng khác (SYSTEM_ALERT_WINDOW).")
            return false
        }

        val isLandscape = isDisplayCurrentlyLandscape()
        val configContext = createOrientedThemedContext(isLandscape)
        val contentView = LayoutInflater.from(configContext).inflate(R.layout.overlay_blocker, null)

        val handleBackAction: () -> Unit = {
            onTurnBackHomeRequested(data.packageName, data.appLabel, data.unlockAllowed && !data.isPreviewMode)
        }

        val view = object : FrameLayout(configContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    handleBackAction()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            // Paint solid dark scrim behind cutout/system-bar insets so the blocked game never peeks through.
            setBackgroundColor(ContextCompat.getColor(configContext, R.color.overlay_scrim))
            addView(
                contentView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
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
        controller.bind(configContext, contentView, data)

        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                if (isRemovingIntentionally || overlayView !== v) return
                Log.w(TAG, "Lớp phủ bị hệ thống gỡ ngoài ý muốn — reset trạng thái để quét chặn lại.")
                contentController?.release()
                contentController = null
                overlayView = null
                currentlyShowing = false
                mainHandler.post { onUnexpectedDetach?.invoke() }
            }
        })

        return try {
            windowManager.addView(view, createOverlayLayoutParams())
            view.requestFocus()
            overlayView = view
            currentlyShowing = true
            Log.i(TAG, "Đã bật lớp phủ ScreenZen cho ${data.packageName} (landscape=$isLandscape, a11yOverlay=$useAccessibilityOverlay, preview=${data.isPreviewMode})")
            true
        } catch (e: Exception) {
            controller.release()
            contentController = null
            Log.e(TAG, "Không thể mở lớp phủ: ${e.message}")
            false
        }
    }

    private fun isDisplayCurrentlyLandscape(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            if (bounds.width() != bounds.height()) {
                return bounds.width() > bounds.height()
            }
        }
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            return true
        }
        val dm = context.resources.displayMetrics
        return dm.widthPixels > dm.heightPixels
    }

    private fun createOrientedThemedContext(isLandscape: Boolean): Context {
        val baseConfig = Configuration(context.resources.configuration).apply {
            orientation = if (isLandscape) {
                Configuration.ORIENTATION_LANDSCAPE
            } else {
                Configuration.ORIENTATION_PORTRAIT
            }
        }
        val oriented = context.createConfigurationContext(baseConfig)
        return ContextThemeWrapper(oriented, R.style.Theme_ColorOSShield)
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

        isRemovingIntentionally = true
        try {
            windowManager.removeViewImmediate(view)
            Log.i(TAG, "Đã ẩn lớp phủ chặn.")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "View đã được gỡ trước đó: ${e.message}")
        } finally {
            overlayView = null
            currentlyShowing = false
            isRemovingIntentionally = false
        }
    }

    private fun createOverlayLayoutParams(): WindowManager.LayoutParams {
        val flags = (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) and
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()

        val windowType = if (useAccessibilityOverlay) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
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
