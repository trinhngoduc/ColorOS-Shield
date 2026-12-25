package com.coloros.shield

/**
 * Theo dõi TẤT CẢ ứng dụng đang hiển thị trên màn hình (kể cả Cửa sổ nổi / Flexible Window
 * và Chia đôi màn hình), không chỉ riêng 1 app vừa bấm gần nhất.
 *
 * Trên Android 10+ (multi-resume):
 * - Cửa sổ nổi vẫn ở trạng thái giữa ACTIVITY_RESUMED và ACTIVITY_STOPPED kể cả khi bạn chạm app khác phía sau.
 * - Chỉ khi đóng / thu nhỏ hẳn cửa sổ nổi thì hệ thống mới bắn ACTIVITY_STOPPED / ACTIVITY_DESTROYED.
 */
class ForegroundWindowTracker {

    // key = "$packageName/$className" -> lastResumedTimestampMs
    private val activeComponents = linkedMapOf<String, Long>()
    private var lastResumedPackage: String? = null

    fun onEvent(
        packageName: String?,
        className: String?,
        eventType: Int,
        timestampMs: Long,
        trackMultiWindow: Boolean = true
    ) {
        if (packageName.isNullOrBlank()) return
        val safeClass = className.orEmpty()
        val key = "$packageName/$safeClass"
        when (eventType) {
            EVENT_ACTIVITY_RESUMED -> {
                activeComponents[key] = timestampMs
                lastResumedPackage = packageName
            }
            EVENT_ACTIVITY_STOPPED, EVENT_ACTIVITY_DESTROYED -> {
                if (safeClass.isBlank()) {
                    activeComponents.keys.removeAll { it.startsWith("$packageName/") }
                } else {
                    activeComponents.remove(key)
                }
            }
            EVENT_ACTIVITY_PAUSED -> {
                if (!trackMultiWindow) {
                    if (safeClass.isBlank()) {
                        activeComponents.keys.removeAll { it.startsWith("$packageName/") }
                    } else {
                        activeComponents.remove(key)
                    }
                }
            }
        }
    }

    /**
     * Danh sách các package đang mở/hiển thị trên màn hình, sắp xếp ưu tiên app mở gần nhất.
     */
    fun getVisiblePackages(excludePackage: String? = null): List<String> {
        return getVisibleEntries(excludePackage).map { it.first }
    }

    /**
     * Trả về danh sách (packageName, lastResumedTimestampMs) của các ứng dụng đang hiển thị,
     * sắp xếp mới nhất trước.
     */
    fun getVisibleEntries(excludePackage: String? = null): List<Pair<String, Long>> {
        val perPkg = linkedMapOf<String, Long>()
        for ((key, ts) in activeComponents) {
            val pkg = key.substringBefore('/')
            if (pkg.isBlank() || pkg == excludePackage) continue
            val prev = perPkg[pkg]
            if (prev == null || ts > prev) {
                perPkg[pkg] = ts
            }
        }
        return perPkg.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    fun getLatestResumedTimestamp(packageName: String): Long? {
        var latest: Long? = null
        for ((key, ts) in activeComponents) {
            if (key.substringBefore('/') == packageName) {
                if (latest == null || ts > latest) {
                    latest = ts
                }
            }
        }
        return latest
    }

    fun getLastResumedPackage(): String? = lastResumedPackage

    fun clear() {
        activeComponents.clear()
        lastResumedPackage = null
    }

    companion object {
        const val EVENT_ACTIVITY_RESUMED = 1
        const val EVENT_ACTIVITY_PAUSED = 2
        const val EVENT_ACTIVITY_STOPPED = 23
        const val EVENT_ACTIVITY_DESTROYED = 24
        const val MULTI_RESUME_TOLERANCE_MS = 2_000L

        /**
         * Khi MainActivity đang ở trạng thái resumed (Android 10+ multi-resume),
         * vẫn cho phép chặn cửa sổ nổi vừa mở đè lên nó mà không chặn nhầm app cũ (stale).
         */
        fun shouldAllowCandidateWhileHostResumed(
            candidateTs: Long,
            hostLastResumedTs: Long?,
            hostHasFocus: Boolean,
            toleranceMs: Long = MULTI_RESUME_TOLERANCE_MS
        ): Boolean {
            if (hostLastResumedTs == null) return !hostHasFocus
            return if (hostHasFocus) {
                candidateTs > hostLastResumedTs
            } else {
                candidateTs >= hostLastResumedTs - toleranceMs
            }
        }
    }
}
