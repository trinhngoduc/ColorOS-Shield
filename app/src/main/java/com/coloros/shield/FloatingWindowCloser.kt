package com.coloros.shield

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Hỗ trợ phát hiện và tự động bấm nút đóng cửa sổ nổi (Flexible Window / Floating Window)
 * của đúng ứng dụng đang bị chặn trên ColorOS bằng dịch vụ Trợ năng.
 */
object FloatingWindowCloser {

    private const val MAX_NODES_SCANNED = 64

    private val CLOSE_ID_KEYWORDS = listOf(
        "flexible_close",
        "zoom_close",
        "float_close",
        "floating_close",
        "mini_close",
        "btn_close",
        "iv_close",
        "close_btn",
        "close_button",
        "window_close",
        "caption_close"
    )

    private val STRICT_CLOSE_LABELS = setOf(
        "đóng",
        "close",
        "close window",
        "đóng cửa sổ",
        "exit floating window",
        "tắt cửa sổ nổi"
    )

    private val FULLSCREEN_ZOOM_ID_KEYWORDS = listOf(
        "flexible_close",
        "zoom_close",
        "float_close",
        "floating_close",
        "mini_close",
        "caption_close",
        "window_close"
    )

    /**
     * Cửa sổ được xem là cửa sổ nổi nếu nhỏ hơn rõ rệt so với toàn màn hình
     * (loại trừ thanh trạng thái / IME rất nhỏ).
     */
    fun isLikelyFloatingWindowBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return false
        val w = (right - left).coerceAtLeast(0)
        val h = (bottom - top).coerceAtLeast(0)
        if (w < screenWidth / 5 || h < screenHeight / 6) return false
        return w < (screenWidth * 0.92f) || h < (screenHeight * 0.86f)
    }

    /**
     * Kiểm tra node có phải nút đóng cửa sổ nổi hay không.
     * - Với ID đặc trưng của cửa sổ nổi/Flexible Window: chấp nhận ngay.
     * - Với text/contentDescription: chỉ khớp chính xác nhãn đóng cửa sổ để tránh bấm nhầm nội dung trong app.
     */
    fun isCloseButtonCandidate(
        viewId: String?,
        contentDescription: String?,
        text: String?,
        isFloatingWindow: Boolean
    ): Boolean {
        val idLower = viewId.orEmpty().lowercase()
        if (FULLSCREEN_ZOOM_ID_KEYWORDS.any { idLower.contains(it) }) {
            return true
        }
        if (!isFloatingWindow) return false
        if (CLOSE_ID_KEYWORDS.any { idLower.contains(it) }) {
            return true
        }
        val descNorm = contentDescription.orEmpty().trim().lowercase()
        if (descNorm in STRICT_CLOSE_LABELS) return true
        val textNorm = text.orEmpty().trim().lowercase()
        if (textNorm in STRICT_CLOSE_LABELS) return true
        return false
    }

    fun hasFloatingWindowForPackage(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (targetPackage.isBlank()) return false
        val bounds = Rect()
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                if (root.packageName?.toString() != targetPackage) continue
                window.getBoundsInScreen(bounds)
                if (isLikelyFloatingWindowBounds(bounds.left, bounds.top, bounds.right, bounds.bottom, screenWidth, screenHeight)) {
                    return true
                }
            } catch (_: Throwable) {
                // Ignore transient window access failures.
            } finally {
                recycleSafely(root)
            }
        }
        return false
    }

    /**
     * Cố gắng tìm và bấm nút đóng cửa sổ nổi của [targetPackage].
     * Trả về true nếu đã gửi thành công `ACTION_CLICK` vào một nút đóng phù hợp.
     */
    fun tryCloseFloatingWindow(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (targetPackage.isBlank()) return false
        val bounds = Rect()

        // Quét cả cửa sổ của targetPackage lẫn cửa sổ SystemUI/OPlus Caption bar (một số bản ColorOS vẽ nút × trong thanh điều khiển nổi)
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.type != AccessibilityWindowInfo.TYPE_SYSTEM
            ) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                val isTargetPkg = pkg == targetPackage
                val isSystemCaption = pkg.contains("systemui") || pkg.contains("oplus") || pkg.contains("coloros")
                if (!isTargetPkg && !isSystemCaption) continue

                window.getBoundsInScreen(bounds)
                val floating = isLikelyFloatingWindowBounds(
                    bounds.left, bounds.top, bounds.right, bounds.bottom, screenWidth, screenHeight
                )
                if (!isTargetPkg && !floating) continue

                if (findAndClickCloseNode(root, floating && isTargetPkg, maxHeaderBottomY = bounds.top + (bounds.height() * 0.30f).toInt())) {
                    return true
                }
            } catch (_: Throwable) {
                // Ignore transient Accessibility errors.
            } finally {
                recycleSafely(root)
            }
        }
        return false
    }

    private fun findAndClickCloseNode(
        root: AccessibilityNodeInfo,
        isFloatingTargetWindow: Boolean,
        maxHeaderBottomY: Int
    ): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(AccessibilityNodeInfo.obtain(root))
        var scanned = 0
        val nodeRect = Rect()

        try {
            while (queue.isNotEmpty() && scanned < MAX_NODES_SCANNED) {
                val node = queue.removeFirst()
                scanned++
                try {
                    node.getBoundsInScreen(nodeRect)
                    val inHeaderBand = maxHeaderBottomY <= 0 || nodeRect.centerY() <= maxHeaderBottomY
                    val candidate = isCloseButtonCandidate(
                        viewId = node.viewIdResourceName,
                        contentDescription = node.contentDescription?.toString(),
                        text = node.text?.toString(),
                        isFloatingWindow = isFloatingTargetWindow && inHeaderBand
                    )
                    if (candidate && clickNodeOrClickableParent(node)) {
                        return true
                    }
                    val count = node.childCount
                    for (i in 0 until count) {
                        val child = node.getChild(i) ?: continue
                        queue.addLast(child)
                    }
                } finally {
                    recycleSafely(node)
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                recycleSafely(queue.removeFirst())
            }
        }
        return false
    }

    private fun clickNodeOrClickableParent(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        var parent: AccessibilityNodeInfo? = node.parent
        var hops = 0
        while (parent != null && hops < 3) {
            val next = parent.parent
            try {
                if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    recycleSafely(next)
                    return true
                }
            } finally {
                recycleSafely(parent)
            }
            parent = next
            hops++
        }
        recycleSafely(parent)
        return false
    }

    @Suppress("DEPRECATION")
    private fun recycleSafely(node: AccessibilityNodeInfo?) {
        if (node == null) return
        try {
            node.recycle()
        } catch (_: Throwable) {
            // Ignore.
        }
    }
}
