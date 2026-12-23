package com.coloros.shield

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Hỗ trợ phát hiện và đóng cửa sổ nổi (Flexible Window / Floating / Mini Window) của đúng
 * ứng dụng đang bị chặn trên ColorOS bằng dịch vụ Trợ năng:
 * - Tầng 1: Bấm trực tiếp nút đóng (`×`) của cửa sổ nổi (không gửi Home để tránh bị ColorOS thu nhỏ về góc).
 * - Tầng 2: Nếu ColorOS ẩn nút `×`, bấm nút phóng to/toàn màn hình rồi mới gửi Home để thoát sạch, không còn khung nhỏ.
 */
object FloatingWindowCloser {

    private const val MAX_NODES_SCANNED = 120

    private val CLOSE_ID_KEYWORDS = listOf(
        "flexible_close",
        "zoom_close",
        "zoom_dismiss",
        "flexible_dismiss",
        "float_close",
        "floating_close",
        "mini_close",
        "compact_close",
        "pocket_close",
        "handle_close",
        "btn_close",
        "iv_close",
        "close_btn",
        "close_button",
        "close_icon",
        "window_close",
        "caption_close",
        "exit_zoom"
    )

    private val FULLSCREEN_ZOOM_CLOSE_KEYWORDS = listOf(
        "flexible_close",
        "zoom_close",
        "zoom_dismiss",
        "flexible_dismiss",
        "float_close",
        "floating_close",
        "mini_close",
        "compact_close",
        "pocket_close",
        "handle_close",
        "caption_close",
        "window_close",
        "exit_zoom"
    )

    private val STRICT_CLOSE_LABELS = setOf(
        "đóng",
        "tắt",
        "close",
        "close window",
        "đóng cửa sổ",
        "exit floating window",
        "tắt cửa sổ nổi",
        "dismiss"
    )

    private val EXPAND_ID_KEYWORDS = listOf(
        "flexible_full",
        "zoom_full",
        "zoom_to_full",
        "full_screen",
        "fullscreen",
        "btn_full",
        "maximize",
        "expand_window",
        "caption_maximize",
        "floating_expand"
    )

    private val STRICT_EXPAND_LABELS = setOf(
        "toàn màn hình",
        "phóng to",
        "full screen",
        "fullscreen",
        "maximize",
        "expand"
    )

    /**
     * Cửa sổ được xem là cửa sổ nổi/mini nếu nhỏ hơn rõ rệt so với toàn màn hình
     * (loại trừ IME/thanh trạng thái siêu mảnh).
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
        if (w < screenWidth / 7 || h < screenHeight / 9) return false
        return w < (screenWidth * 0.92f) || h < (screenHeight * 0.86f)
    }

    fun isCloseButtonCandidate(
        viewId: String?,
        contentDescription: String?,
        text: String?,
        isFloatingWindow: Boolean
    ): Boolean {
        val idLower = viewId.orEmpty().lowercase()
        if (FULLSCREEN_ZOOM_CLOSE_KEYWORDS.any { idLower.contains(it) }) {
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

    fun isExpandButtonCandidate(
        viewId: String?,
        contentDescription: String?,
        text: String?,
        isFloatingWindow: Boolean
    ): Boolean {
        val idLower = viewId.orEmpty().lowercase()
        if (EXPAND_ID_KEYWORDS.any { idLower.contains(it) }) {
            return true
        }
        if (!isFloatingWindow) return false
        val descNorm = contentDescription.orEmpty().trim().lowercase()
        if (descNorm in STRICT_EXPAND_LABELS) return true
        val textNorm = text.orEmpty().trim().lowercase()
        if (textNorm in STRICT_EXPAND_LABELS) return true
        return false
    }

    fun hasFloatingWindowForPackage(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        return findFloatingWindowBounds(windows, targetPackage, screenWidth, screenHeight) != null
    }

    private fun findFloatingWindowBounds(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Rect? {
        if (targetPackage.isBlank()) return null
        val bounds = Rect()
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                if (root.packageName?.toString() != targetPackage) continue
                window.getBoundsInScreen(bounds)
                if (isLikelyFloatingWindowBounds(bounds.left, bounds.top, bounds.right, bounds.bottom, screenWidth, screenHeight)) {
                    return Rect(bounds)
                }
            } catch (_: Throwable) {
                // Ignore transient window access failures.
            } finally {
                recycleSafely(root)
            }
        }
        return null
    }

    fun tryCloseFloatingWindow(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        return searchAndClickAction(windows, targetPackage, screenWidth, screenHeight, expandMode = false)
    }

    fun tryExpandFloatingWindow(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        return searchAndClickAction(windows, targetPackage, screenWidth, screenHeight, expandMode = true)
    }

    private fun searchAndClickAction(
        windows: List<AccessibilityWindowInfo>,
        targetPackage: String,
        screenWidth: Int,
        screenHeight: Int,
        expandMode: Boolean
    ): Boolean {
        if (targetPackage.isBlank()) return false
        val targetBounds = findFloatingWindowBounds(windows, targetPackage, screenWidth, screenHeight)
        val bounds = Rect()

        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.type != AccessibilityWindowInfo.TYPE_SYSTEM
            ) continue
            var root: AccessibilityNodeInfo? = null
            try {
                root = window.root ?: continue
                val pkg = root.packageName?.toString().orEmpty()
                val isTargetPkg = pkg == targetPackage
                val isSystemCaption = pkg.contains("systemui") ||
                    pkg.contains("oplus") ||
                    pkg.contains("coloros") ||
                    pkg.contains("flexible") ||
                    pkg.contains("zoom")
                if (!isTargetPkg && !isSystemCaption) continue

                window.getBoundsInScreen(bounds)
                val floating = isLikelyFloatingWindowBounds(
                    bounds.left, bounds.top, bounds.right, bounds.bottom, screenWidth, screenHeight
                )
                val nearTarget = targetBounds != null && Rect(
                    targetBounds.left - 48,
                    targetBounds.top - 180,
                    targetBounds.right + 48,
                    targetBounds.bottom + 48
                ).let { expanded -> Rect.intersects(expanded, bounds) }

                if (!isTargetPkg && !floating && !nearTarget) continue

                val headerBottomY = if (targetBounds != null) {
                    targetBounds.top + (targetBounds.height() * 0.35f).toInt()
                } else {
                    bounds.top + (bounds.height() * 0.35f).toInt()
                }
                if (findAndClickNode(
                        root = root,
                        allowLabelMatch = floating || nearTarget,
                        maxHeaderBottomY = headerBottomY,
                        expandMode = expandMode
                    )
                ) {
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

    private fun findAndClickNode(
        root: AccessibilityNodeInfo,
        allowLabelMatch: Boolean,
        maxHeaderBottomY: Int,
        expandMode: Boolean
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
                    val labelAllowed = allowLabelMatch && inHeaderBand
                    val candidate = if (expandMode) {
                        isExpandButtonCandidate(
                            viewId = node.viewIdResourceName,
                            contentDescription = node.contentDescription?.toString(),
                            text = node.text?.toString(),
                            isFloatingWindow = labelAllowed
                        )
                    } else {
                        isCloseButtonCandidate(
                            viewId = node.viewIdResourceName,
                            contentDescription = node.contentDescription?.toString(),
                            text = node.text?.toString(),
                            isFloatingWindow = labelAllowed
                        )
                    }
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
