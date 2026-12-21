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
 * Hiển thị lớp phủ toàn màn hình qua WindowManager (TYPE_APPLICATION_OVERLAY)
 * để chặn triệt để ứng dụng dù đang mở ở chế độ Flexible Window, Mini Window,
 * Smart Sidebar, Chia đôi màn hình hay PiP trên ColorOS 16.
 */
class OverlayBlocker(
    private val context: Context,
    private val onGoHomeRequested: () -> Unit
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: View? = null
    private var appNameText: TextView? = null
    private var packageNameText: TextView? = null
    private var currentlyShowing = false
    private var currentBlockedPackage: String? = null

    fun isShowing(): Boolean = currentlyShowing

    fun show(packageName: String, appLabel: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(packageName, appLabel) }
            return
        }

        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Thiếu quyền Hiển thị trên ứng dụng khác (SYSTEM_ALERT_WINDOW).")
            return
        }

        // Nếu lớp phủ đang mở, chỉ cập nhật tên app để giữ z-order và tránh nhấp nháy.
        if (currentlyShowing && overlayView != null) {
            if (currentBlockedPackage != packageName) {
                currentBlockedPackage = packageName
                appNameText?.text = appLabel
                packageNameText?.text = packageName
            }
            return
        }

        val themedContext = ContextThemeWrapper(context, R.style.Theme_ColorOSShield)
        val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_blocker, null)

        // Nuốt toàn bộ sự kiện chạm để không tương tác được với cửa sổ nổi bên dưới.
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

        val tvAppName = view.findViewById<TextView>(R.id.tvBlockedAppName)
        val tvPackage = view.findViewById<TextView>(R.id.tvBlockedPackage)
        val btnCloseAndHome = view.findViewById<MaterialButton>(R.id.btnOverlayGoHome)

        tvAppName.text = appLabel
        tvPackage.text = packageName
        btnCloseAndHome.setOnClickListener {
            onGoHomeRequested()
        }

        val layoutParams = createOverlayLayoutParams()

        try {
            windowManager.addView(view, layoutParams)
            view.requestFocus()
            overlayView = view
            appNameText = tvAppName
            packageNameText = tvPackage
            currentlyShowing = true
            currentBlockedPackage = packageName
            Log.i(TAG, "Đã bật lớp phủ chặn: $packageName")
        } catch (e: WindowManager.BadTokenException) {
            Log.e(TAG, "BadTokenException khi thêm overlay: ${e.message}")
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException khi thêm overlay: ${e.message}")
        } catch (e: IllegalStateException) {
            Log.e(TAG, "IllegalStateException khi thêm overlay: ${e.message}")
        }
    }

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hide() }
            return
        }

        val view = overlayView ?: run {
            currentlyShowing = false
            currentBlockedPackage = null
            return
        }

        try {
            windowManager.removeViewImmediate(view)
            Log.i(TAG, "Đã ẩn lớp phủ chặn.")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "View đã được gỡ trước đó: ${e.message}")
        } finally {
            overlayView = null
            appNameText = null
            packageNameText = null
            currentlyShowing = false
            currentBlockedPackage = null
        }
    }

    private fun createOverlayLayoutParams(): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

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
            // Đảm bảo phủ kín cả vùng camera đục lỗ / thanh trạng thái trên màn hình Oppo.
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
