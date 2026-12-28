package com.coloros.shield

import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import java.util.Locale

/**
 * Phân loại và giữ miễn trừ cho các ứng dụng con chạy chung gói nền với Google
 * (`com.google.android.googlequicksearchbox`), như Gemini (Robin/Bard), Google Lens,
 * Trợ lý giọng nói / Assistant, Khoanh để tìm kiếm (Omnient), Thời tiết / Tìm nhạc.
 */
object SharedHostAppFilter {

    const val GOOGLE_HOST_PACKAGE = "com.google.android.googlequicksearchbox"

    const val COMPANION_GEMINI_PACKAGE = "com.google.android.apps.bard"
    const val COMPANION_LENS_PACKAGE = "com.google.ar.lens"
    const val COMPANION_ASSISTANT_PACKAGE = "com.google.android.apps.googleassistant"

    const val LAUNCHER_GRACE_MS = 5_000L
    private const val MAX_SCAN_NODES = 48
    private const val MAX_SCAN_DEPTH = 7

    enum class GoogleSubApp(val companionPackage: String? = null) {
        GEMINI(COMPANION_GEMINI_PACKAGE),
        LENS(COMPANION_LENS_PACKAGE),
        ASSISTANT(COMPANION_ASSISTANT_PACKAGE),
        CIRCLE_TO_SEARCH(null),
        UTILITY(null), // Thời tiết, Tìm bài hát / Sound Search
        SEARCH_MAIN(null),
        UNKNOWN(null)
    }

    private val FRAMEWORK_CLASS_PREFIXES = listOf(
        "android.widget.",
        "android.view.",
        "android.app.",
        "android.inputmethodservice.",
        "androidx."
    )

    private val GEMINI_CLASS_MARKERS = listOf(
        ".robin.", "robin.main", "robinactivity", "robinoverlay",
        ".bard.", "bardentrypoint", "bardactivity",
        ".gemini.", "geminiactivity"
    )

    private val LENS_CLASS_MARKERS = listOf(
        ".lens.", "lensactivity", "lens.ui", "lens_ui", "lensoverlay", "ar.lens",
        "googlelens", "lensentrypoint", "lensview", "lens_main", "lens_search", "visualsearch"
    )

    private val CIRCLE_TO_SEARCH_MARKERS = listOf(
        "omnient", "circletosearch", "circle_to_search"
    )

    private val ASSISTANT_CLASS_MARKERS = listOf(
        "assistant.surfaces", "surfaces.voice", ".nga.", ".opa.",
        "voicesearch", "voiceinteraction", "voiceplate", "hotword", "speakr",
        "assistantactivity"
    )

    private val UTILITY_CLASS_MARKERS = listOf(
        ".weather.", "weatheractivity", "froggy",
        "soundsearch", "musicsearch", "songsearch", "humtosearch"
    )

    private val SEARCH_MAIN_CLASS_MARKERS = listOf(
        "googleapp",
        "velvet.ui.homeactivity",
        "velvet.ui.searchactivity",
        "searchactivity",
        "discover",
        "tng.minusone",
        "minusone",
        "search.main"
    )

    // View ID cấp bề mặt (surface/container) — KHÔNG dùng id nút mic/lens đơn lẻ trên thanh tìm kiếm!
    private val GEMINI_VIEW_ID_MARKERS = listOf(
        "assistant_robin", "robin_chat", "robin_input", "robin_content",
        "robin_header", "robin_root", "robin_stream", "robin_toolbar",
        "robin_conversation", "robin_floaty", "gemini_root", "gemini_chat",
        "gemini_input", "bard_root", "bard_chat"
    )

    private val LENS_VIEW_ID_MARKERS = listOf(
        "lens_viewfinder", "lens_camera", "lens_overlay", "lens_root", "lens_shutter",
        "lens_search", "lens_container", "visual_search"
    )

    private val OMNIENT_VIEW_ID_MARKERS = listOf(
        "omnient_root", "omnient_overlay", "omnient_container", "circle_to_search"
    )

    private val ASSISTANT_VIEW_ID_MARKERS = listOf(
        "assistant_voice_plate", "voice_plate", "nga_root", "nga_floating", "assistant_plate"
    )

    private val SEARCH_HOME_VIEW_ID_MARKERS = listOf(
        "search_plate", "search_edit_frame", "search_widget",
        "googleapp_discover", "discover_feed", "minus_one_feed", "googleapp_search_box"
    )

    fun companionSubAppFor(pkg: String?): GoogleSubApp? {
        return when (pkg) {
            COMPANION_GEMINI_PACKAGE -> GoogleSubApp.GEMINI
            COMPANION_LENS_PACKAGE -> GoogleSubApp.LENS
            COMPANION_ASSISTANT_PACKAGE -> GoogleSubApp.ASSISTANT
            else -> null
        }
    }

    fun isMeaningfulComponentClass(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val lower = className.lowercase(Locale.ROOT)
        if (FRAMEWORK_CLASS_PREFIXES.any { lower.startsWith(it) }) return false
        return lower.contains('.')
    }

    fun classifyGoogleClassName(className: String?): GoogleSubApp {
        if (!isMeaningfulComponentClass(className)) return GoogleSubApp.UNKNOWN
        val lower = className!!.lowercase(Locale.ROOT)
        // Kiểm tra các app con trước vì Gemini/Lens/Assistant đều nằm dưới prefix com.google.android.apps.search.*
        if (GEMINI_CLASS_MARKERS.any { lower.contains(it) }) return GoogleSubApp.GEMINI
        if (CIRCLE_TO_SEARCH_MARKERS.any { lower.contains(it) }) return GoogleSubApp.CIRCLE_TO_SEARCH
        if (LENS_CLASS_MARKERS.any { lower.contains(it) }) return GoogleSubApp.LENS
        if (ASSISTANT_CLASS_MARKERS.any { lower.contains(it) }) return GoogleSubApp.ASSISTANT
        if (UTILITY_CLASS_MARKERS.any { lower.contains(it) }) return GoogleSubApp.UTILITY
        if (SEARCH_MAIN_CLASS_MARKERS.any { lower.contains(it) }) return GoogleSubApp.SEARCH_MAIN
        return GoogleSubApp.UNKNOWN
    }

    fun classifyViewIds(viewIds: Collection<String>): GoogleSubApp {
        var sawSearchHome = false
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (GEMINI_VIEW_ID_MARKERS.any { id.contains(it) }) return GoogleSubApp.GEMINI
            if (OMNIENT_VIEW_ID_MARKERS.any { id.contains(it) }) return GoogleSubApp.CIRCLE_TO_SEARCH
            if (LENS_VIEW_ID_MARKERS.any { id.contains(it) }) return GoogleSubApp.LENS
            if (ASSISTANT_VIEW_ID_MARKERS.any { id.contains(it) }) return GoogleSubApp.ASSISTANT
            if (SEARCH_HOME_VIEW_ID_MARKERS.any { id.contains(it) }) sawSearchHome = true
        }
        return if (sawSearchHome) GoogleSubApp.SEARCH_MAIN else GoogleSubApp.UNKNOWN
    }

    fun isExemptSubApp(
        subApp: GoogleSubApp,
        isCompanionBlocked: (String) -> Boolean
    ): Boolean {
        return when (subApp) {
            GoogleSubApp.GEMINI,
            GoogleSubApp.LENS,
            GoogleSubApp.ASSISTANT,
            GoogleSubApp.CIRCLE_TO_SEARCH,
            GoogleSubApp.UTILITY -> {
                val companion = subApp.companionPackage
                companion == null || !isCompanionBlocked(companion)
            }
            GoogleSubApp.SEARCH_MAIN,
            GoogleSubApp.UNKNOWN -> false
        }
    }

    /**
     * Quét nhẹ tối đa 48 node để lấy viewIdResourceName trên cửa sổ Google hiện tại
     * (chỉ chạy khi Google đang nằm trong nhóm bị chặn và vừa mở lên).
     */
    fun classifyFromAccessibilityRoot(root: AccessibilityNodeInfo?): GoogleSubApp {
        if (root == null) return GoogleSubApp.UNKNOWN
        val collectedIds = mutableListOf<String>()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        var visited = 0
        // KHÔNG recycle `root` do caller sở hữu; chỉ recycle các child tự obtain.
        val rootCopy = try {
            AccessibilityNodeInfo.obtain(root)
        } catch (_: Throwable) {
            return GoogleSubApp.UNKNOWN
        }
        queue.add(rootCopy to 0)

        try {
            while (queue.isNotEmpty() && visited < MAX_SCAN_NODES) {
                val (node, depth) = queue.removeFirst()
                try {
                    visited++
                    val resId = node.viewIdResourceName
                    if (!resId.isNullOrBlank()) {
                        collectedIds.add(resId)
                        // Nếu gặp ngay dấu hiệu bề mặt rõ ràng của Gemini/Lens/Omnient/Assistant thì dừng sớm.
                        val quick = classifyViewIds(listOf(resId))
                        if (quick != GoogleSubApp.UNKNOWN && quick != GoogleSubApp.SEARCH_MAIN) {
                            return quick
                        }
                    }
                    if (depth < MAX_SCAN_DEPTH) {
                        val childCount = node.childCount.coerceAtMost(16)
                        for (i in 0 until childCount) {
                            if (visited + queue.size >= MAX_SCAN_NODES) break
                            val child = try {
                                node.getChild(i)
                            } catch (_: Throwable) {
                                null
                            }
                            if (child != null) {
                                queue.add(child to (depth + 1))
                            }
                        }
                    }
                } finally {
                    recycleQuietly(node)
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                recycleQuietly(queue.removeFirst().first)
            }
        }
        return classifyViewIds(collectedIds)
    }

    @Suppress("DEPRECATION")
    private fun recycleQuietly(node: AccessibilityNodeInfo?) {
        if (node == null) return
        try {
            node.recycle()
        } catch (_: IllegalStateException) {
            // Đã recycle trước đó.
        }
    }

    /**
     * Bộ theo dõi phiên app con dùng chung gói nền trong vòng đời của AccessibilityService.
     */
    class SessionTracker {
        private var pendingCompanionSubApp: GoogleSubApp? = null
        private var pendingCompanionAtMs: Long = 0L
        private var activeExemptSubApp: GoogleSubApp? = null
        private var lastGoogleClassName: String? = null

        fun onWindowStateEvent(
            eventPackage: String?,
            eventClassName: String?,
            nowMs: Long,
            isCompanionBlocked: (String) -> Boolean
        ) {
            if (eventPackage.isNullOrBlank()) return

            val companion = companionSubAppFor(eventPackage)
            if (companion != null) {
                if (!isCompanionBlocked(eventPackage)) {
                    pendingCompanionSubApp = companion
                    pendingCompanionAtMs = nowMs
                    activeExemptSubApp = companion
                } else {
                    pendingCompanionSubApp = null
                    pendingCompanionAtMs = 0L
                    activeExemptSubApp = null
                }
                return
            }

            if (eventPackage == GOOGLE_HOST_PACKAGE) {
                if (isMeaningfulComponentClass(eventClassName)) {
                    lastGoogleClassName = eventClassName
                    val classified = classifyGoogleClassName(eventClassName)
                    when {
                        isExemptSubApp(classified, isCompanionBlocked) -> {
                            activeExemptSubApp = classified
                        }
                        classified == GoogleSubApp.SEARCH_MAIN -> {
                            // Đã chuyển thẳng sang màn hình Tìm kiếm / Discover của Google -> gỡ miễn trừ ngay.
                            activeExemptSubApp = null
                            pendingCompanionSubApp = null
                        }
                    }
                }
                // Nếu chưa rõ className nhưng vừa mở từ icon Gemini/Lens/Assistant trong 5s gần đây
                if (activeExemptSubApp == null) {
                    val pending = pendingCompanionSubApp
                    if (pending != null &&
                        (nowMs - pendingCompanionAtMs) in 0L..LAUNCHER_GRACE_MS &&
                        isExemptSubApp(pending, isCompanionBlocked)
                    ) {
                        activeExemptSubApp = pending
                    }
                }
            }
        }

        fun clearIfHostNotVisible(hostVisible: Boolean, nowMs: Long) {
            if (hostVisible) return
            val inPendingLaunch = pendingCompanionSubApp != null &&
                (nowMs - pendingCompanionAtMs) in 0L..LAUNCHER_GRACE_MS
            if (!inPendingLaunch) {
                activeExemptSubApp = null
                pendingCompanionSubApp = null
                lastGoogleClassName = null
            }
        }

        fun shouldExemptGoogleHost(
            rootNode: AccessibilityNodeInfo?,
            nowMs: Long,
            isCompanionBlocked: (String) -> Boolean
        ): Boolean {
            // 1. Đang ở trong phiên app con đã xác định
            val current = activeExemptSubApp
            if (current != null && isExemptSubApp(current, isCompanionBlocked)) {
                // Nếu vừa quét thấy thực chất đã sang Google Search Home thì gỡ miễn trừ
                val fromRoot = classifyFromAccessibilityRoot(rootNode)
                if (fromRoot == GoogleSubApp.SEARCH_MAIN) {
                    activeExemptSubApp = null
                    return false
                }
                return true
            }

            // 2. Vừa mở trực tiếp từ icon app con (Gemini / Lens / Assistant) trong 5 giây
            val pending = pendingCompanionSubApp
            if (pending != null &&
                (nowMs - pendingCompanionAtMs) in 0L..LAUNCHER_GRACE_MS &&
                isExemptSubApp(pending, isCompanionBlocked)
            ) {
                activeExemptSubApp = pending
                return true
            }

            // 3. Kiểm tra className gần nhất của Google host
            val fromClass = classifyGoogleClassName(lastGoogleClassName)
            if (isExemptSubApp(fromClass, isCompanionBlocked)) {
                activeExemptSubApp = fromClass
                return true
            }

            // 4. Kiểm tra viewId cấp bề mặt (bắt được trường hợp mở lại từ Đa nhiệm)
            val fromRoot = classifyFromAccessibilityRoot(rootNode)
            if (isExemptSubApp(fromRoot, isCompanionBlocked)) {
                activeExemptSubApp = fromRoot
                return true
            }

            return false
        }

        fun reset() {
            pendingCompanionSubApp = null
            pendingCompanionAtMs = 0L
            activeExemptSubApp = null
            lastGoogleClassName = null
        }
    }
}
