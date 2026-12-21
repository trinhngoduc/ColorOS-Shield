package com.coloros.shield

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.google.android.material.button.MaterialButton

/**
 * Hiển thị lớp phủ toàn màn hình qua WindowManager (TYPE_APPLICATION_OVERLAY).
 *
 * Nguyên tắc chống chớp tắt:
 * - Nếu [isShowing] == true thì return ngay, tuyệt đối không gọi addView()
 *   hay updateViewLayout() chồng lên View đang hiển thị.
 * - Kích thước MATCH_PARENT, loại TYPE_APPLICATION_OVERLAY, KHÔNG đặt
 *   FLAG_NOT_TOUCHABLE để chặn toàn bộ thao tác chạm xuống cửa sổ bên dưới.
 */
class OverlayBlocker(
    private val context: Context,
    private val onGoHomeRequested: () -> Unit
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var overlayView: View? = null

    @Volatile
    private var currentlyShowing = false

    fun isShowing(): Boolean = currentlyShowing && overlayView != null

    fun show(packageName: String, appLabel: String, isPreviewMode: Boolean = false): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(packageName, appLabel, isPreviewMode) }
            return false
        }

        // Nguyên tắc 2: Đã đang hiển thị thì return ngay — không addView(), không updateViewLayout().
        if (currentlyShowing || overlayView != null) {
            return false
        }

        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Thiếu quyền Hiển thị trên ứng dụng khác (SYSTEM_ALERT_WINDOW).")
            return false
        }

        val themedContext = ContextThemeWrapper(context, R.style.Theme_ColorOSShield)
        val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_blocker, null)

        // Nuốt toàn bộ sự kiện chạm và phím Back để không lọt xuống cửa sổ nổi phía dưới.
        view.isClickable = true
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.setOnTouchListener { _, _ -> true }
        view.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                onGoHomeRequested()
                true
            } else {
                false
            }
        }

        val tvTitle = view.findViewById<TextView>(R.id.tvOverlayTitle)
        val tvMessage = view.findViewById<TextView>(R.id.tvOverlayMessage)
        val tvAppName = view.findViewById<TextView>(R.id.tvBlockedAppName)
        val tvPackage = view.findViewById<TextView>(R.id.tvBlockedPackage)
        val btnCloseAndHome = view.findViewById<MaterialButton>(R.id.btnOverlayGoHome)

        if (isPreviewMode) {
            tvTitle.text = themedContext.getString(R.string.overlay_preview_title)
            tvMessage.text = themedContext.getString(R.string.overlay_preview_message)
            btnCloseAndHome.text = themedContext.getString(R.string.overlay_preview_button)
        } else {
            tvTitle.text = themedContext.getString(R.string.overlay_title)
            tvMessage.text = themedContext.getString(R.string.overlay_message)
            btnCloseAndHome.text = themedContext.getString(R.string.overlay_button_home)
        }

        tvAppName.text = appLabel
        tvPackage.text = packageName
        btnCloseAndHome.setOnClickListener {
            btnCloseAndHome.isEnabled = false
            onGoHomeRequested()
        }

        val layoutParams = createOverlayLayoutParams()

        return try {
            windowManager.addView(view, layoutParams)
            view.requestFocus()
            overlayView = view
            currentlyShowing = true
            Log.i(TAG, "Đã bật lớp phủ chặn: $packageName (preview=$isPreviewMode)")
            true
        } catch (e: WindowManager.BadTokenException) {
            Log.e(TAG, "BadTokenException khi thêm overlay: ${e.message}")
            false
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException khi thêm overlay: ${e.message}")
            false
        } catch (e: IllegalStateException) {
            Log.e(TAG, "IllegalStateException khi thêm overlay: ${e.message}")
            false
        }
    }

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hide() }
            return
        }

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
        // Không có FLAG_NOT_TOUCHABLE để chặn toàn bộ thao tác chạm vào cửa sổ bên dưới.
        val flags = (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) and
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
            // Phủ kín cả vùng camera đục lỗ và thanh trạng thái trên màn hình Oppo.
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
