package com.coloros.shield

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Locale

enum class ContentBlockAction(val key: String) {
    BACK("back"),
    OVERLAY("overlay");

    companion object {
        fun fromKey(raw: String?): ContentBlockAction {
            return entries.firstOrNull { it.key == raw } ?: BACK
        }
    }
}

data class ContentBlockConfig(
    val blockYoutubeShorts: Boolean = false,
    val blockFacebookReels: Boolean = false,
    val blockInstagramReels: Boolean = false,
    val blockZaloVideo: Boolean = false,
    val blockShopeeVideo: Boolean = false,
    val blockWebFacebook: Boolean = false,
    val blockWebInstagram: Boolean = false,
    val blockWebTiktok: Boolean = false,
    val blockWebYoutubeShorts: Boolean = false,
    val customBlockedDomains: List<String> = emptyList(),
    val action: ContentBlockAction = ContentBlockAction.BACK,
    val disableFrictionEnabled: Boolean = true,
    val disableFrictionLevel: FrictionLevel = FrictionLevel.MEDIUM,
    val scheduleEnabled: Boolean = false,
    val scheduleWindows: List<ScheduleWindow> = emptyList()
) {
    fun effectiveFrictionConfig(): GroupFrictionConfig =
        GroupFrictionConfig.defaultFor(disableFrictionLevel, lockDuringStrict = false)

    fun needsFrictionToLowerLevel(nextLevel: FrictionLevel): Boolean =
        disableFrictionEnabled && nextLevel.severity < disableFrictionLevel.severity

    fun needsFrictionForScheduleWeakening(): Boolean =
        disableFrictionEnabled && hasAnyEnabled()

    fun activeScheduleWindow(calendar: Calendar = Calendar.getInstance()): ScheduleWindow? {
        if (!scheduleEnabled) return null
        return scheduleWindows.firstOrNull { ScheduleHelper.isWithinWindow(it, calendar) }
    }

    fun isScheduleActiveNow(calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!scheduleEnabled) return true
        return scheduleWindows.any { ScheduleHelper.isWithinWindow(it, calendar) }
    }

    fun isActiveNow(calendar: Calendar = Calendar.getInstance()): Boolean =
        hasAnyEnabled() && isScheduleActiveNow(calendar)
    fun hasInAppEnabled(): Boolean =
        blockYoutubeShorts || blockFacebookReels || blockInstagramReels || blockZaloVideo || blockShopeeVideo

    fun hasWebEnabled(): Boolean =
        blockWebFacebook ||
            blockWebInstagram ||
            blockWebTiktok ||
            blockWebYoutubeShorts ||
            customBlockedDomains.isNotEmpty()

    fun hasAnyEnabled(): Boolean = hasInAppEnabled() || hasWebEnabled()

    fun toJsonString(): String {
        val domains = JSONArray().apply {
            customBlockedDomains.forEach { put(it) }
        }
        val windowsArr = JSONArray().apply {
            scheduleWindows.take(ContentBlocker.MAX_SCHEDULE_WINDOWS).forEach { win ->
                put(
                    JSONObject().apply {
                        put("id", win.id)
                        put("startHour", win.startHour.coerceIn(0, 23))
                        put("startMinute", win.startMinute.coerceIn(0, 59))
                        put("endHour", win.endHour.coerceIn(0, 23))
                        put("endMinute", win.endMinute.coerceIn(0, 59))
                        put("enabled", win.enabled)
                        put(
                            "activeDays",
                            JSONArray().apply {
                                win.activeDays.sorted().forEach { put(it) }
                            }
                        )
                    }
                )
            }
        }
        return JSONObject().apply {
            put("blockYoutubeShorts", blockYoutubeShorts)
            put("blockFacebookReels", blockFacebookReels)
            put("blockInstagramReels", blockInstagramReels)
            put("blockZaloVideo", blockZaloVideo)
            put("blockShopeeVideo", blockShopeeVideo)
            put("blockWebFacebook", blockWebFacebook)
            put("blockWebInstagram", blockWebInstagram)
            put("blockWebTiktok", blockWebTiktok)
            put("blockWebYoutubeShorts", blockWebYoutubeShorts)
            put("customBlockedDomains", domains)
            put("action", action.key)
            put("disableFrictionEnabled", disableFrictionEnabled)
            put("disableFrictionLevel", disableFrictionLevel.key)
            put("scheduleEnabled", scheduleEnabled)
            put("scheduleWindows", windowsArr)
        }.toString()
    }

    companion object {
        fun fromJsonString(raw: String?): ContentBlockConfig {
            if (raw.isNullOrBlank()) return ContentBlockConfig()
            return try {
                val obj = JSONObject(raw)
                val domainsArr = obj.optJSONArray("customBlockedDomains")
                val domains = if (domainsArr != null) {
                    buildList(domainsArr.length()) {
                        for (i in 0 until domainsArr.length()) {
                            ContentBlocker.normalizeCustomRule(domainsArr.optString(i))?.let { add(it) }
                        }
                    }.distinct().take(ContentBlocker.MAX_CUSTOM_DOMAINS)
                } else {
                    emptyList()
                }
                val windowsArr = obj.optJSONArray("scheduleWindows")
                val windows = if (windowsArr != null) {
                    buildList(windowsArr.length()) {
                        for (i in 0 until windowsArr.length()) {
                            val w = windowsArr.optJSONObject(i) ?: continue
                            val daysArr = w.optJSONArray("activeDays")
                            val days = if (daysArr != null) {
                                buildSet {
                                    for (j in 0 until daysArr.length()) {
                                        val d = daysArr.optInt(j, -1)
                                        if (d in Calendar.SUNDAY..Calendar.SATURDAY) add(d)
                                    }
                                }
                            } else {
                                ScheduleHelper.DAY_ORDER.toSet()
                            }
                            add(
                                ScheduleWindow(
                                    id = w.optString("id").ifBlank { "cw_${i + 1}" },
                                    startHour = w.optInt("startHour", 8).coerceIn(0, 23),
                                    startMinute = w.optInt("startMinute", 0).coerceIn(0, 59),
                                    endHour = w.optInt("endHour", 22).coerceIn(0, 23),
                                    endMinute = w.optInt("endMinute", 0).coerceIn(0, 59),
                                    activeDays = days,
                                    strictDuringWindow = false,
                                    action = WindowAction.MINDFUL,
                                    enabled = w.optBoolean("enabled", true)
                                )
                            )
                        }
                    }.take(ContentBlocker.MAX_SCHEDULE_WINDOWS)
                } else {
                    emptyList()
                }
                ContentBlockConfig(
                    blockYoutubeShorts = obj.optBoolean("blockYoutubeShorts", false),
                    blockFacebookReels = obj.optBoolean("blockFacebookReels", false),
                    blockInstagramReels = obj.optBoolean("blockInstagramReels", false),
                    blockZaloVideo = obj.optBoolean("blockZaloVideo", false),
                    blockShopeeVideo = obj.optBoolean("blockShopeeVideo", false),
                    blockWebFacebook = obj.optBoolean("blockWebFacebook", false),
                    blockWebInstagram = obj.optBoolean("blockWebInstagram", false),
                    blockWebTiktok = obj.optBoolean("blockWebTiktok", false),
                    blockWebYoutubeShorts = obj.optBoolean("blockWebYoutubeShorts", false),
                    customBlockedDomains = domains,
                    action = ContentBlockAction.fromKey(obj.optString("action")),
                    disableFrictionEnabled = obj.optBoolean("disableFrictionEnabled", true),
                    disableFrictionLevel = FrictionLevel.fromKey(obj.optString("disableFrictionLevel")),
                    scheduleEnabled = obj.optBoolean("scheduleEnabled", false),
                    scheduleWindows = windows
                )
            } catch (_: Exception) {
                ContentBlockConfig()
            }
        }
    }
}

data class ContentBlockHit(
    val ruleKey: String,
    val displayTitle: String,
    val isWeb: Boolean,
    val detail: String
)

/**
 * Nhận diện và chặn nội dung gây xao nhãng bên trong ứng dụng (YouTube Shorts,
 * Facebook Reels, Instagram Reels) và trên trình duyệt web (Facebook/Instagram/TikTok/
 * YouTube Shorts web + tên miền tùy chỉnh) hoàn toàn bằng AccessibilityNodeInfo.
 *
 * Chỉ quét đúng các gói đang được bật để tối ưu pin tối đa.
 */
object ContentBlocker {

    const val MAX_CUSTOM_DOMAINS = 40
    const val MAX_SCHEDULE_WINDOWS = 10

    fun defaultScheduleWindow(id: String = "cw_${System.currentTimeMillis()}"): ScheduleWindow =
        ScheduleWindow(
            id = id,
            startHour = 8,
            startMinute = 0,
            endHour = 22,
            endMinute = 0,
            activeDays = ScheduleHelper.DAY_ORDER.toSet(),
            strictDuringWindow = false,
            action = WindowAction.MINDFUL,
            enabled = true
        )

    private const val MAX_SCAN_NODES = 72
    private const val EXTENDED_MAX_SCAN_NODES = 180
    private const val MAX_SCAN_DEPTH = 9
    private const val EXTENDED_MAX_SCAN_DEPTH = 15

    val YOUTUBE_PACKAGES: Set<String> = setOf(
        "com.google.android.youtube",
        "app.revanced.android.youtube",
        "app.rvx.android.youtube",
        "com.google.android.apps.youtube.mango"
    )

    val PURE_TUBER_PACKAGES: Set<String> = setOf(
        "free.tube.premium.advanced.tuber"
    )

    val FACEBOOK_PACKAGES: Set<String> = setOf(
        "com.facebook.katana",
        "com.facebook.lite"
    )

    val INSTAGRAM_PACKAGES: Set<String> = setOf(
        "com.instagram.android",
        "com.instagram.lite"
    )

    val ZALO_PACKAGES: Set<String> = setOf(
        "com.zing.zalo"
    )

    val SHOPEE_PACKAGES: Set<String> = setOf(
        "com.shopee.vn",
        "com.shopee.lite.vn"
    )

    val BROWSER_PACKAGES: Set<String> = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.microsoft.emmx",
        "com.brave.browser",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        "com.sec.android.app.sbrowser",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.opera.gx",
        "com.coccoc.trinhduyet",
        "com.heytap.browser",
        "com.coloros.browser",
        "com.oppo.browser",
        "com.vivaldi.browser",
        "com.kiwibrowser.browser",
        "com.duckduckgo.mobile.android",
        "com.UCMobile.intl",
        "com.transsion.phoenix",
        "mark.via.gp",
        "org.cromite.cromite"
    )

    // --- Dấu hiệu trình phát video ngắn (chỉ khớp trong trình phát, không khớp tab/kệ ở trang chủ) ---
    private val YOUTUBE_SHORTS_PLAYER_VIEW_IDS = listOf(
        "reel_player_page_container",
        "reel_player_overlay",
        "reel_watch_fragment_root",
        "reel_recycler",
        "reel_progress_bar",
        "reel_player_header",
        "reel_player_footer",
        "reel_video_player",
        "reel_channel_bar",
        "reel_pivot_button",
        "reel_like_button",
        "reel_dislike_button",
        "reel_comment_button",
        "reel_share_button",
        "reel_remix_button",
        "shorts_player_",
        "shorts_player",
        "short_player",
        "shorts_viewer",
        "shorts_fragment",
        "shorts_container",
        "shorts_recycler",
        "shorts_feed",
        "short_feed",
        "short_video_player",
        "short_video_viewer",
        "vertical_video"
    )

    // Dấu hiệu màn Trang chủ của Pure Tuber (dải tab lọc phía trên).
    private val PURE_TUBER_HOME_TAB_LABELS = setOf(
        "đăng ký",
        "tất cả",
        "trực tiếp",
        "trò chơi",
        "subscriptions",
        "all",
        "live",
        "gaming"
    )

    // Dấu hiệu các màn danh sách/lịch sử/thư viện trong Pure Tuber -> tuyệt đối không chặn nhầm.
    private val PURE_TUBER_NON_SHORTS_HEADER_LABELS = setOf(
        "lịch sử",
        "history",
        "đã thích",
        "liked videos",
        "xem sau",
        "watch later",
        "danh sách phát",
        "playlist",
        "playlists",
        "đã tải",
        "đã tải xuống",
        "downloads",
        "ngoại tuyến",
        "offline",
        "cài đặt",
        "settings",
        "thông báo",
        "notifications",
        "kênh đã đăng ký"
    )

    // Dấu hiệu thanh điều hướng dưới của Pure Tuber (chỉ có trên feed/Shorts, không có khi xem video dài toàn màn).
    private val PURE_TUBER_BOTTOM_NAV_LABELS = setOf(
        "fans zone",
        "video của tôi",
        "địa phương",
        "my video",
        "local"
    )

    // Dấu hiệu trang xem video dài thông thường trong Pure Tuber (tránh chặn nhầm video dài).
    private val PURE_TUBER_LONG_VIDEO_LABELS = setOf(
        "tải xuống",
        "download",
        "phát nền",
        "background",
        "cửa sổ nổi",
        "popup",
        "không thích",
        "dislike",
        "tiếp theo",
        "up next",
        "đề xuất",
        "related"
    )

    private val PURE_TUBER_SHARE_LABELS = setOf(
        "chia sẻ",
        "share"
    )

    private val PURE_TUBER_HOME_NAV_LABELS = setOf(
        "trang chủ",
        "home"
    )

    private val PURE_TUBER_COUNTER_REGEX = Regex("^\\d+([.,]\\d+)?\\s*[nkmbtr]?$", RegexOption.IGNORE_CASE)
    private val PURE_TUBER_SHORTS_HASHTAG_REGEX = Regex("#(shorts|short|trendingshorts|youtubeshorts|viralshorts|[a-z0-9_]*short)\\b", RegexOption.IGNORE_CASE)

    private val FACEBOOK_REELS_PLAYER_VIEW_IDS = listOf(
        "fb_shorts_",
        "reels_viewer",
        "reel_viewer",
        "unified_reel_player",
        "shorts_viewer",
        "reels_player",
        "reel_player_container",
        "reels_overlay",
        "short_form_video_player"
    )

    private val FACEBOOK_REELS_PLAYER_LABELS = listOf(
        "phối lại thước phim",
        "remix this reel",
        "tạo thước phim",
        "create reel"
    )

    private val FACEBOOK_REELS_SUPPORT_LABELS = listOf(
        "âm thanh gốc",
        "original audio",
        "thước phim",
        "reels"
    )

    private val INSTAGRAM_REELS_PLAYER_VIEW_IDS = listOf(
        "clips_viewer_",
        "clips_video_container",
        "clips_tab_container",
        "clips_swipe_refresh",
        "clips_media_component",
        "clips_action_bar",
        "clips_ufs_",
        "clips_item_",
        "reel_viewer_",
        "clips_caption_",
        "clips_audio_"
    )

    private val ZALO_VIDEO_PLAYER_VIEW_IDS = listOf(
        "zvideo_",
        "zalo_video_",
        "zshort_",
        "short_video_player",
        "short_video_viewer",
        "video_feed_player",
        "vertical_video_player"
    )

    private val ZALO_CHAT_OR_CALL_GUARD_IDS = listOf(
        "chat_input",
        "btn_send",
        "message_list",
        "chat_bar",
        "et_message",
        "input_msg",
        "chat_header",
        "incall_",
        "call_control",
        "end_call"
    )

    private val ZALO_VIDEO_STRONG_LABELS = listOf(
        "zalo video",
        "theo dõi kênh",
        "follow channel",
        "âm thanh gốc",
        "original audio",
        "remix video"
    )

    // Cụm đặc trưng chỉ xuất hiện trong feed/tab Zalo Video (không xuất hiện ở tab Nhật Ký).
    private val ZALO_VIDEO_FEED_MARKERS = listOf(
        "cho bạn",
        "dành cho bạn",
        "for you",
        "chủ đề bạn hay xem",
        "từ khóa hot",
        "đang theo dõi",
        "following",
        "remix video",
        "âm thanh gốc",
        "original audio",
        "theo dõi kênh",
        "follow channel"
    )

    private val ZALO_VIDEO_CATEGORY_CHIPS = listOf(
        "công nghệ",
        "thể thao",
        "du lịch",
        "mẹo",
        "ẩm thực",
        "giải trí",
        "đời sống",
        "hài hước",
        "âm nhạc",
        "làm đẹp",
        "thời trang",
        "xe cộ",
        "game"
    )

    private val ZALO_VIDEO_SUPPORT_LABELS = listOf(
        "bình luận",
        "comment",
        "chia sẻ",
        "share",
        "yêu thích",
        "like"
    )

    // --- Shopee Video (tránh tuyệt đối chặn nhầm Trang chủ có thẻ xem trước "SHOPEE VIDEO >", Giỏ hàng, Sản phẩm, Chat) ---
    private val SHOPEE_VIDEO_PLAYER_VIEW_IDS = listOf(
        "sv_player",
        "shopee_video_player",
        "sz_video_player",
        "video_feed_container",
        "video_feed_pager",
        "short_video_player",
        "short_video_viewer",
        "video_player_fragment",
        "sv_view_pager",
        "sv_feed_"
    )

    private val SHOPEE_HOME_GUARD_LABELS = setOf(
        "shopeepay",
        "spaylater",
        "điểm danh",
        "shopeefood",
        "shopeevip",
        "shopee home",
        "khách thân"
    )

    private val SHOPEE_SHOPPING_GUARD_LABELS = setOf(
        "giỏ hàng",
        "thêm vào giỏ",
        "mua ngay",
        "thanh toán",
        "chi tiết sản phẩm",
        "đơn mua",
        "chờ xác nhận",
        "trò chuyện",
        "nhập tin nhắn",
        "tìm kiếm",
        "mã giảm giá",
        "đặt hàng"
    )

    private val SHOPEE_VIDEO_TAB_LABELS = setOf(
        "live & video",
        "video & live"
    )

    private val SHOPEE_PLAYER_TOP_TABS = setOf(
        "khám phá",
        "đang theo dõi",
        "dành cho bạn",
        "cho bạn",
        "discover",
        "following",
        "for you",
        "video",
        "live"
    )

    // --- Màn mở trung gian có video/live to phía trên khi bấm vào sản phẩm (cần bấm tiêu đề để nhảy thẳng sang trang chi tiết) ---
    private val SHOPEE_VIDEO_LANDING_CTA_LABELS = listOf(
        "mua cùng voucher",
        "mua từ video",
        "mua trong live",
        "buy with voucher"
    )

    private val SHOPEE_VIDEO_LANDING_BADGE_LABELS = listOf(
        "voucher đặc biệt cho bạn",
        "special voucher for you"
    )

    private val SHOPEE_FOLLOW_LABELS = setOf(
        "+ theo dõi",
        "theo dõi",
        "+ follow",
        "follow"
    )

    private val SHOPEE_PRODUCT_DETAIL_GUARD_LABELS = listOf(
        "mua với voucher",
        "màu sắc",
        "phân loại hàng",
        "mô tả sản phẩm",
        "đánh giá sản phẩm"
    )

    private val BROWSER_URL_BAR_ID_MARKERS = listOf(
        "url_bar",
        "mozac_browser_toolbar_url_view",
        "location_bar_edit_text",
        "omnibox_text",
        "search_box_text",
        "address_bar",
        "url_field",
        "browser_url",
        "toolbar_url",
        "edit_url",
        "url_text",
        "addressbar",
        "input_url"
    )

    private val FACEBOOK_WEB_HOSTS = listOf(
        "facebook.com",
        "fb.com",
        "fb.watch"
    )

    private val INSTAGRAM_WEB_HOSTS = listOf(
        "instagram.com"
    )

    private val TIKTOK_WEB_HOSTS = listOf(
        "tiktok.com"
    )

    private val YOUTUBE_WEB_HOSTS = listOf(
        "youtube.com"
    )

    fun isMonitoredPackage(pkg: String?, config: ContentBlockConfig): Boolean {
        if (pkg.isNullOrBlank() || !config.hasAnyEnabled()) return false
        return (config.blockYoutubeShorts && (pkg in YOUTUBE_PACKAGES || pkg in PURE_TUBER_PACKAGES)) ||
            (config.blockFacebookReels && pkg in FACEBOOK_PACKAGES) ||
            (config.blockInstagramReels && pkg in INSTAGRAM_PACKAGES) ||
            (config.blockZaloVideo && pkg in ZALO_PACKAGES) ||
            (config.blockShopeeVideo && pkg in SHOPEE_PACKAGES) ||
            (config.hasWebEnabled() && pkg in BROWSER_PACKAGES)
    }

    /**
     * Chuẩn hóa tên miền / đường dẫn người dùng nhập (vd: "https://www.Facebook.com/reel/" -> "facebook.com/reel").
     */
    fun normalizeCustomRule(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var s = raw.trim().lowercase(Locale.ROOT)
        s = s.removePrefix("https://").removePrefix("http://")
        s = s.substringBefore('#').substringBefore('?')
        if (s.contains(' ') || s.contains('\n') || s.contains('\t')) return null
        s = s.trimEnd('/')
        if (s.startsWith("www.")) s = s.removePrefix("www.")
        val hostPart = s.substringBefore('/')
        if (hostPart.length < 4 || !hostPart.contains('.') || hostPart.startsWith('.') || hostPart.endsWith('.')) {
            return null
        }
        return s
    }

    /**
     * Tách `(host, path)` từ chuỗi hiển thị trên thanh địa chỉ trình duyệt.
     * Bỏ qua từ khóa tìm kiếm (có khoảng trắng hoặc không có dấu chấm).
     */
    fun parseBrowserUrl(rawText: String?): Pair<String, String>? {
        if (rawText.isNullOrBlank()) return null
        var s = rawText.trim().lowercase(Locale.ROOT)
        if (s.contains(' ') || s.contains('\n') || s.contains('\t')) return null
        s = s.removePrefix("https://").removePrefix("http://")
        s = s.substringBefore('#').substringBefore('?')
        if (s.isBlank()) return null
        val slashIndex = s.indexOf('/')
        val rawHost = (if (slashIndex >= 0) s.substring(0, slashIndex) else s)
            .substringAfter('@')
            .substringBefore(':')
        val path = if (slashIndex >= 0) s.substring(slashIndex).trimEnd('/') else ""
        val host = rawHost.removePrefix("www.")
        if (host.length < 4 || !host.contains('.') || host.startsWith('.') || host.endsWith('.')) {
            return null
        }
        // Loại trừ các chuỗi số/tệp cục bộ vô nghĩa.
        if (host.all { it.isDigit() || it == '.' }) return null
        return host to path
    }

    fun hostMatches(actualHost: String, ruleHost: String): Boolean {
        return actualHost == ruleHost || actualHost.endsWith(".$ruleHost")
    }

    fun matchRule(host: String, path: String, rule: String): Boolean {
        val norm = normalizeCustomRule(rule) ?: return false
        val slashIndex = norm.indexOf('/')
        val ruleHost = if (slashIndex >= 0) norm.substring(0, slashIndex) else norm
        val rulePath = if (slashIndex >= 0) norm.substring(slashIndex) else ""
        if (!hostMatches(host, ruleHost)) return false
        if (rulePath.isEmpty()) return true
        return path == rulePath || path.startsWith("$rulePath/")
    }

    fun matchBlockedWebUrl(rawUrlText: String?, config: ContentBlockConfig): ContentBlockHit? {
        if (!config.hasWebEnabled()) return null
        val (host, path) = parseBrowserUrl(rawUrlText) ?: return null

        if (config.blockWebFacebook && FACEBOOK_WEB_HOSTS.any { hostMatches(host, it) }) {
            return ContentBlockHit(
                ruleKey = "web:facebook",
                displayTitle = "Facebook trên web",
                isWeb = true,
                detail = host
            )
        }
        if (config.blockWebInstagram && INSTAGRAM_WEB_HOSTS.any { hostMatches(host, it) }) {
            return ContentBlockHit(
                ruleKey = "web:instagram",
                displayTitle = "Instagram trên web",
                isWeb = true,
                detail = host
            )
        }
        if (config.blockWebTiktok && TIKTOK_WEB_HOSTS.any { hostMatches(host, it) }) {
            return ContentBlockHit(
                ruleKey = "web:tiktok",
                displayTitle = "TikTok trên web",
                isWeb = true,
                detail = host
            )
        }
        if (config.blockWebYoutubeShorts &&
            YOUTUBE_WEB_HOSTS.any { hostMatches(host, it) } &&
            (path == "/shorts" || path.startsWith("/shorts/"))
        ) {
            return ContentBlockHit(
                ruleKey = "web:youtube_shorts",
                displayTitle = "YouTube Shorts (web)",
                isWeb = true,
                detail = "$host/shorts"
            )
        }
        for (customRule in config.customBlockedDomains) {
            if (matchRule(host, path, customRule)) {
                return ContentBlockHit(
                    ruleKey = "web:custom:$customRule",
                    displayTitle = customRule,
                    isWeb = true,
                    detail = if (path.isNotEmpty() && customRule.contains('/')) "$host$path" else host
                )
            }
        }
        return null
    }

    fun isYoutubeShortsViewIds(viewIds: Collection<String>): Boolean {
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (YOUTUBE_SHORTS_PLAYER_VIEW_IDS.any { id.contains(it) }) {
                return true
            }
        }
        return false
    }

    /**
     * Khớp nhãn tab "Shorts" chính xác (tránh nhầm tiêu đề video dài có chứa từ "shorts").
     */
    fun isExactShortsTabLabel(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val normalized = raw.trim().lowercase(Locale.ROOT)
        return normalized == "shorts" || normalized == "shorts tab" || normalized == "tab shorts"
    }

    /**
     * Khớp khi đang đứng trên tab Shorts của YouTube / Pure Tuber.
     * Kiểm tra cả isSelected lẫn isChecked, giới hạn container <= 4 con và (khi có screenHeightPx)
     * bắt buộc nằm ở thanh điều hướng dưới cùng để không bao giờ nhận nhầm mục "Shorts" trong Lịch sử.
     */
    private fun isShortsTabSelected(
        node: AccessibilityNodeInfo,
        screenHeightPx: Int = 0,
        requireBottomBar: Boolean = false
    ): Boolean {
        val textMatch = isExactShortsTabLabel(node.text?.toString())
        val descMatch = isExactShortsTabLabel(node.contentDescription?.toString())
        if (!textMatch && !descMatch) return false
        if (!(node.isSelected || node.isChecked) && !isImmediateTabParentSelected(node)) {
            return false
        }
        if (requireBottomBar && screenHeightPx > 0) {
            val rect = Rect()
            try {
                node.getBoundsInScreen(rect)
                if (rect.top < screenHeightPx * 0.82f) return false
            } catch (_: Throwable) {
                return false
            }
        }
        return true
    }

    private fun isImmediateTabParentSelected(node: AccessibilityNodeInfo): Boolean {
        var current = try {
            node.parent
        } catch (_: Throwable) {
            null
        }
        var depth = 0
        try {
            while (current != null && depth < 2) {
                if (current.childCount <= 4 && (current.isSelected || current.isChecked)) {
                    return true
                }
                val next = try {
                    current.parent
                } catch (_: Throwable) {
                    null
                }
                recycleQuietly(current)
                current = next
                depth++
            }
        } finally {
            recycleQuietly(current)
        }
        return false
    }

    fun isCompactCounterLabel(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val trimmed = raw.trim()
        if (trimmed.length > 10) return false
        return PURE_TUBER_COUNTER_REGEX.matches(trimmed)
    }

    fun isPureTuberShortsHashtag(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return PURE_TUBER_SHORTS_HASHTAG_REGEX.containsMatchIn(raw)
    }

    /**
     * Nhận diện trình phát video dọc Shorts của Pure Tuber một cách chặt chẽ:
     * - KHÔNG dùng fallback chữ trần ("Chia sẻ" + bottom nav) để tránh nhận nhầm Lịch sử / Thư viện / Video của tôi.
     * - Bắt buộc có nút "Chia sẻ"/"Share" nằm dọc bên mép phải màn hình VÀ ít nhất 1 bộ đếm (tim/bình luận)
     *   xếp thẳng cột ngay phía trên nút Chia sẻ, kèm loại trừ các màn Trang chủ / Lịch sử / Video dài.
     */
    fun isPureTuberShortVideoSignal(
        labels: Collection<String>,
        hasRightEdgeShare: Boolean,
        rightEdgeCounterCount: Int,
        hasAlignedCounterAboveShare: Boolean = rightEdgeCounterCount >= 1,
        hasNonShortsHeader: Boolean = false
    ): Boolean {
        if (hasNonShortsHeader) {
            return false
        }
        var homeTabHits = 0
        val matchedHomeTabs = mutableSetOf<String>()
        var hasBottomNav = false
        var hasLongVideoMarker = false

        for (raw in labels) {
            val lower = raw.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty()) continue
            if (lower in PURE_TUBER_HOME_TAB_LABELS && matchedHomeTabs.add(lower)) {
                homeTabHits++
            }
            if (lower in PURE_TUBER_BOTTOM_NAV_LABELS) {
                hasBottomNav = true
            }
            if (lower in PURE_TUBER_LONG_VIDEO_LABELS) {
                hasLongVideoMarker = true
            }
        }

        // Màn Trang chủ (có >= 2 tab lọc: Đăng ký / Tất cả / Trực tiếp / Trò chơi) -> KHÔNG bao giờ chặn.
        if (homeTabHits >= 2) {
            return false
        }

        // Màn xem video dài thông thường -> KHÔNG bao giờ chặn.
        if (hasLongVideoMarker) {
            return false
        }

        // Chỉ khớp khi thấy rõ cột nút phải của trình phát Shorts:
        // thanh dưới của Pure Tuber + nút "Chia sẻ" mép phải + ít nhất 1 bộ đếm (tim/bình luận) thẳng hàng phía trên.
        return hasBottomNav && hasRightEdgeShare && hasAlignedCounterAboveShare && rightEdgeCounterCount >= 1
    }

    /**
     * Tìm và bấm tab "Trang chủ" ở thanh điều hướng dưới của Pure Tuber (hoặc container cha có clickable)
     * để quay thẳng về Trang chủ trong app thay vì bấm Back/Home gây thoát ứng dụng.
     */
    fun clickBottomHomeTab(
        root: AccessibilityNodeInfo?,
        screenHeightPx: Int
    ): Boolean {
        if (root == null || screenHeightPx <= 0) return false
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val rootCopy = try {
            AccessibilityNodeInfo.obtain(root)
        } catch (_: Throwable) {
            return false
        }
        queue.add(rootCopy to 0)
        var visited = 0
        val rect = Rect()
        try {
            while (queue.isNotEmpty() && visited < EXTENDED_MAX_SCAN_NODES) {
                val (node, depth) = queue.removeFirst()
                try {
                    visited++
                    if (depth > 0) {
                        val visible = try {
                            node.isVisibleToUser
                        } catch (_: Throwable) {
                            true
                        }
                        if (!visible) continue
                    }
                    val textLower = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    val descLower = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    if (textLower in PURE_TUBER_HOME_NAV_LABELS || descLower in PURE_TUBER_HOME_NAV_LABELS) {
                        val inBottomBar = try {
                            node.getBoundsInScreen(rect)
                            rect.top >= screenHeightPx * 0.82f
                        } catch (_: Throwable) {
                            false
                        }
                        if (inBottomBar) {
                            if (performClickOnNodeOrParent(node)) {
                                return true
                            }
                        }
                    }
                    if (depth < EXTENDED_MAX_SCAN_DEPTH) {
                        val childCount = node.childCount.coerceAtMost(32)
                        for (i in 0 until childCount) {
                            if (visited + queue.size >= EXTENDED_MAX_SCAN_NODES) break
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
        return false
    }

    private fun performClickOnNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable) {
            return try {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } catch (_: Throwable) {
                false
            }
        }
        var current = try {
            node.parent
        } catch (_: Throwable) {
            null
        }
        var depth = 0
        try {
            while (current != null && depth < 3) {
                if (current.childCount <= 4 && current.isClickable) {
                    return try {
                        current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } catch (_: Throwable) {
                        false
                    }
                }
                val next = try {
                    current.parent
                } catch (_: Throwable) {
                    null
                }
                recycleQuietly(current)
                current = next
                depth++
            }
        } finally {
            recycleQuietly(current)
        }
        return false
    }

    fun isFacebookReelsSignal(
        viewIds: Collection<String>,
        labels: Collection<String>
    ): Boolean {
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (FACEBOOK_REELS_PLAYER_VIEW_IDS.any { id.contains(it) }) {
                return true
            }
        }
        var hasStrongLabel = false
        var hasSupportLabel = false
        for (raw in labels) {
            val lower = raw.lowercase(Locale.ROOT)
            if (FACEBOOK_REELS_PLAYER_LABELS.any { lower.contains(it) }) {
                hasStrongLabel = true
            }
            if (FACEBOOK_REELS_SUPPORT_LABELS.any { lower.contains(it) }) {
                hasSupportLabel = true
            }
            if (hasStrongLabel && hasSupportLabel) {
                return true
            }
        }
        return false
    }

    fun isInstagramReelsViewIds(viewIds: Collection<String>): Boolean {
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (INSTAGRAM_REELS_PLAYER_VIEW_IDS.any { id.contains(it) }) {
                return true
            }
        }
        return false
    }

    /**
     * Nhận diện trình phát hoặc tab/feed Zalo Video ngắn (ví dụ: Tường nhà → Zalo Video → Cho bạn).
     * Bỏ qua ngay nếu phát hiện dấu hiệu màn hình nhắn tin hoặc gọi điện đang hiển thị,
     * nhưng vẫn không bị đánh lừa khi đang ở tab Nhật Ký (chữ "Zalo Video" nằm ở thanh tab chưa được chọn).
     */
    fun isZaloShortVideoSignal(
        viewIds: Collection<String>,
        labels: Collection<String>,
        hasSelectedVideoTab: Boolean = false
    ): Boolean {
        if (hasSelectedVideoTab) {
            return true
        }
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (ZALO_CHAT_OR_CALL_GUARD_IDS.any { id.contains(it) }) {
                return false
            }
        }
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (ZALO_VIDEO_PLAYER_VIEW_IDS.any { id.contains(it) }) {
                return true
            }
        }
        var hasZaloVideoHeader = false
        var hasPlayerStrongLabel = false
        var hasFeedMarker = false
        var categoryChipHits = 0
        val matchedCategories = mutableSetOf<String>()
        var supportHits = 0
        for (raw in labels) {
            val lower = raw.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty()) continue
            if (lower.contains("zalo video")) {
                hasZaloVideoHeader = true
            }
            if (ZALO_VIDEO_STRONG_LABELS.any { it != "zalo video" && lower.contains(it) }) {
                hasPlayerStrongLabel = true
            }
            if (ZALO_VIDEO_FEED_MARKERS.any { lower == it || lower.contains(it) }) {
                hasFeedMarker = true
            }
            for (chip in ZALO_VIDEO_CATEGORY_CHIPS) {
                if (lower == chip || (chip.length >= 4 && lower.startsWith(chip))) {
                    if (matchedCategories.add(chip)) {
                        categoryChipHits++
                    }
                }
            }
            if (ZALO_VIDEO_SUPPORT_LABELS.any { lower.contains(it) }) {
                supportHits++
            }
        }
        if (hasZaloVideoHeader && (hasFeedMarker || categoryChipHits >= 2 || hasPlayerStrongLabel)) {
            return true
        }
        if (hasPlayerStrongLabel && (hasFeedMarker || supportHits >= 1)) {
            return true
        }
        // Trường hợp đang phát video ngắn full màn hình hoặc cuộn sâu mất chữ "Zalo Video" nhưng còn rõ dải chip chuyên mục + "Cho bạn".
        if (hasFeedMarker && categoryChipHits >= 2) {
            return true
        }
        return false
    }

    private fun isZaloVideoTabSelected(node: AccessibilityNodeInfo): Boolean {
        val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (!text.contains("zalo video") && !desc.contains("zalo video")) {
            return false
        }
        if (node.isSelected) return true
        val parent = try {
            node.parent
        } catch (_: Throwable) {
            null
        }
        return try {
            parent?.isSelected == true
        } finally {
            recycleQuietly(parent)
        }
    }

    fun isShopeeVideoViewIds(viewIds: Collection<String>): Boolean {
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (SHOPEE_VIDEO_PLAYER_VIEW_IDS.any { id.contains(it) }) {
                return true
            }
        }
        return false
    }

    private fun isShopeeVideoTabSelected(
        node: AccessibilityNodeInfo,
        screenHeightPx: Int = 0
    ): Boolean {
        val textLower = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val descLower = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (textLower !in SHOPEE_VIDEO_TAB_LABELS && descLower !in SHOPEE_VIDEO_TAB_LABELS) {
            return false
        }
        if (!(node.isSelected || node.isChecked) && !isImmediateTabParentSelected(node)) {
            return false
        }
        if (screenHeightPx > 0) {
            val rect = Rect()
            try {
                node.getBoundsInScreen(rect)
                if (rect.top < screenHeightPx * 0.82f) return false
            } catch (_: Throwable) {
                return false
            }
        }
        return true
    }

    fun isShopeeShortVideoSignal(
        labels: Collection<String>,
        hasRightEdgeShare: Boolean,
        hasAlignedCounterAboveShare: Boolean,
        hasShopeeVideoTabSelected: Boolean = false
    ): Boolean {
        var homeGuardHits = 0
        val matchedHomeGuards = mutableSetOf<String>()
        var hasShoppingGuard = false
        var playerTopTabHits = 0
        val matchedTopTabs = mutableSetOf<String>()

        for (raw in labels) {
            val lower = raw.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty()) continue
            if (lower in SHOPEE_HOME_GUARD_LABELS && matchedHomeGuards.add(lower)) {
                homeGuardHits++
            }
            if (lower in SHOPEE_SHOPPING_GUARD_LABELS) {
                hasShoppingGuard = true
            }
            if (lower in SHOPEE_PLAYER_TOP_TABS && matchedTopTabs.add(lower)) {
                playerTopTabHits++
            }
        }

        // Trang chủ Shopee (có ShopeePay / SPayLater / Điểm danh / ShopeeFood...) -> KHÔNG bao giờ chặn.
        if (homeGuardHits >= 2) return false
        if (hasShopeeVideoTabSelected) return true
        // Màn Giỏ hàng / Sản phẩm / Đơn mua / Chat -> KHÔNG bao giờ chặn.
        if (hasShoppingGuard) return false
        // Trình phát video ngắn mở từ thẻ "SHOPEE VIDEO >" trên Trang chủ:
        // cần thấy rõ cột nút dọc bên phải (Chia sẻ + bộ đếm thẳng hàng phía trên) hoặc tab đầu trình phát + Chia sẻ bên phải.
        return hasRightEdgeShare && (hasAlignedCounterAboveShare || playerTopTabHits >= 1)
    }

    /**
     * Nhận diện màn mở trung gian của Shopee khi bấm vào sản phẩm từ Live/Video:
     * có video/live lớn ở nửa trên + "Voucher Đặc Biệt cho bạn" + nút "Mua cùng Voucher",
     * khác với trang Chi tiết sản phẩm thật (nút "Mua với voucher", có "Màu sắc" / "Phân loại hàng").
     */
    fun isShopeeVideoProductLandingSignal(labels: Collection<String>): Boolean {
        var hasVideoLandingCta = false
        var hasSpecialVoucherBanner = false
        var hasFollowButton = false
        var hasDetailGuard = false
        for (raw in labels) {
            val lower = raw.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty()) continue
            if (SHOPEE_PRODUCT_DETAIL_GUARD_LABELS.any { lower.contains(it) }) {
                hasDetailGuard = true
            }
            if (SHOPEE_VIDEO_LANDING_CTA_LABELS.any { lower.contains(it) }) {
                hasVideoLandingCta = true
            }
            if (SHOPEE_VIDEO_LANDING_BADGE_LABELS.any { lower.contains(it) }) {
                hasSpecialVoucherBanner = true
            }
            if (lower in SHOPEE_FOLLOW_LABELS) {
                hasFollowButton = true
            }
        }
        if (hasDetailGuard) return false
        return hasVideoLandingCta || (hasSpecialVoucherBanner && hasFollowButton)
    }

    /**
     * Trên màn mở trung gian Live/Video sản phẩm của Shopee, tìm và bấm thẳng vào vùng tiêu đề sản phẩm
     * (nằm giữa nhãn giá/đã bán và nút "Mua cùng Voucher", khoảng y = 64%–84% màn hình) để nhảy sang
     * trang Chi tiết sản phẩm thật không còn video lớn phía trên.
     */
    fun clickShopeeProductTitleToSkipVideo(
        root: AccessibilityNodeInfo?,
        screenWidthPx: Int,
        screenHeightPx: Int
    ): Boolean {
        if (root == null || screenWidthPx <= 0 || screenHeightPx <= 0) return false
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val rootCopy = try {
            AccessibilityNodeInfo.obtain(root)
        } catch (_: Throwable) {
            return false
        }
        queue.add(rootCopy to 0)
        var visited = 0
        val rect = Rect()
        var bestCandidate: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE
        try {
            while (queue.isNotEmpty() && visited < EXTENDED_MAX_SCAN_NODES) {
                val (node, depth) = queue.removeFirst()
                var keepNode = false
                try {
                    visited++
                    if (depth > 0) {
                        val visible = try {
                            node.isVisibleToUser
                        } catch (_: Throwable) {
                            true
                        }
                        if (!visible) continue
                    }
                    val text = node.text?.toString()?.trim().orEmpty()
                    val lower = text.lowercase(Locale.ROOT)
                    if (text.length >= 10 &&
                        !lower.contains("voucher") &&
                        !lower.contains("đã bán") &&
                        !lower.contains("giảm giá") &&
                        !lower.contains("kết thúc sau") &&
                        !lower.contains("mua cùng") &&
                        !lower.contains("giá sau")
                    ) {
                        val boundsOk = try {
                            node.getBoundsInScreen(rect)
                            val topR = rect.top.toFloat() / screenHeightPx
                            val botR = rect.bottom.toFloat() / screenHeightPx
                            val widthR = rect.width().toFloat() / screenWidthPx
                            topR >= 0.62f && botR <= 0.86f && widthR >= 0.35f
                        } catch (_: Throwable) {
                            false
                        }
                        if (boundsOk) {
                            // Ưu tiên dòng tiêu đề dài nhất (tên sản phẩm), điểm cộng nếu là node clickable hoặc không chứa "đánh giá".
                            val score = text.length +
                                (if (node.isClickable) 40 else 0) +
                                (if (lower.contains("đánh giá")) -15 else 25)
                            if (score > bestScore) {
                                recycleQuietly(bestCandidate)
                                bestCandidate = node
                                bestScore = score
                                keepNode = true
                            }
                        }
                    }
                    if (depth < EXTENDED_MAX_SCAN_DEPTH) {
                        val childCount = node.childCount.coerceAtMost(32)
                        for (i in 0 until childCount) {
                            if (visited + queue.size >= EXTENDED_MAX_SCAN_NODES) break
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
                    if (!keepNode) {
                        recycleQuietly(node)
                    }
                }
            }
            val target = bestCandidate ?: return false
            return performClickOnNodeOrParent(target)
        } finally {
            recycleQuietly(bestCandidate)
            while (queue.isNotEmpty()) {
                recycleQuietly(queue.removeFirst().first)
            }
        }
    }

    fun isBrowserUrlBarViewId(viewId: String?): Boolean {
        if (viewId.isNullOrBlank()) return false
        val id = viewId.lowercase(Locale.ROOT)
        return BROWSER_URL_BAR_ID_MARKERS.any { id.contains(it) }
    }

    /**
     * Quét nhẹ cửa sổ hiện tại để tìm nội dung ngắn / trang web bị chặn.
     * Caller vẫn sở hữu `root`; hàm này chỉ recycle các node con tự obtain.
     */
    fun inspectWindow(
        pkg: String?,
        root: AccessibilityNodeInfo?,
        config: ContentBlockConfig,
        screenWidthPx: Int = 0,
        screenHeightPx: Int = 0
    ): ContentBlockHit? {
        if (pkg.isNullOrBlank() || root == null || !isMonitoredPackage(pkg, config)) return null

        val checkPureTuber = config.blockYoutubeShorts && pkg in PURE_TUBER_PACKAGES
        val checkYoutube = config.blockYoutubeShorts && (pkg in YOUTUBE_PACKAGES || checkPureTuber)
        val checkFacebook = config.blockFacebookReels && pkg in FACEBOOK_PACKAGES
        val checkInstagram = config.blockInstagramReels && pkg in INSTAGRAM_PACKAGES
        val checkZalo = config.blockZaloVideo && pkg in ZALO_PACKAGES
        val checkShopee = config.blockShopeeVideo && pkg in SHOPEE_PACKAGES
        val checkWeb = config.hasWebEnabled() && pkg in BROWSER_PACKAGES

        if (!checkYoutube && !checkFacebook && !checkInstagram && !checkZalo && !checkShopee && !checkWeb) return null

        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val rootCopy = try {
            AccessibilityNodeInfo.obtain(root)
        } catch (_: Throwable) {
            return null
        }
        queue.add(rootCopy to 0)

        var visited = 0
        val useExtendedScan = checkZalo || checkPureTuber || checkShopee
        val maxNodes = if (useExtendedScan) EXTENDED_MAX_SCAN_NODES else MAX_SCAN_NODES
        val maxDepth = if (useExtendedScan) EXTENDED_MAX_SCAN_DEPTH else MAX_SCAN_DEPTH
        val collectLabels = checkFacebook || checkZalo || checkPureTuber || checkShopee
        val collectedIds = if (checkFacebook || checkZalo || checkYoutube || checkInstagram || checkShopee) ArrayList<String>(32) else null
        val collectedLabels = if (collectLabels) ArrayList<String>(40) else null
        val checkRightRail = checkPureTuber || checkShopee
        val boundsRect = if (checkRightRail && screenWidthPx > 0 && screenHeightPx > 0) Rect() else null
        var pureTuberShareCenterX = -1f
        var pureTuberShareCenterY = -1f
        var pureTuberHasRightEdgeShare = false
        var pureTuberNonShortsHeader = false
        var shopeeVideoTabSelected = false
        val pureTuberCounterCenters = if (checkRightRail) ArrayList<Pair<Float, Float>>(8) else null
        val maxChildCount = if (useExtendedScan) 32 else 24

        try {
            while (queue.isNotEmpty() && visited < maxNodes) {
                val (node, depth) = queue.removeFirst()
                try {
                    visited++
                    // Trong Zalo / Pure Tuber (dùng ViewPager/multi-tab), bỏ qua node ẩn ngoài màn hình
                    // để không bị tab vô hình chặn nhầm guard hoặc chiếm hết lượt quét node.
                    if (useExtendedScan && depth > 0) {
                        val visible = try {
                            node.isVisibleToUser
                        } catch (_: Throwable) {
                            true
                        }
                        if (!visible) continue
                    }

                    val resId = node.viewIdResourceName

                    if (checkWeb && isBrowserUrlBarViewId(resId) && !node.isFocused) {
                        val urlText = node.text?.toString()
                        val hit = matchBlockedWebUrl(urlText, config)
                        if (hit != null) return hit
                    }

                    if (checkZalo && isZaloVideoTabSelected(node)) {
                        return ContentBlockHit(
                            ruleKey = "app:zalo_video",
                            displayTitle = "Zalo Video",
                            isWeb = false,
                            detail = "Video ngắn Zalo"
                        )
                    }

                    if (checkShopee && isShopeeVideoTabSelected(node, screenHeightPx)) {
                        shopeeVideoTabSelected = true
                    }

                    if (checkYoutube && isShortsTabSelected(node, screenHeightPx, requireBottomBar = checkPureTuber)) {
                        return if (checkPureTuber) {
                            ContentBlockHit(
                                ruleKey = "app:pure_tuber_shorts",
                                displayTitle = "Pure Tuber Shorts",
                                isWeb = false,
                                detail = "Shorts trên Pure Tuber"
                            )
                        } else {
                            ContentBlockHit(
                                ruleKey = "app:youtube_shorts",
                                displayTitle = "YouTube Shorts",
                                isWeb = false,
                                detail = "Tab Shorts"
                            )
                        }
                    }

                    if (!resId.isNullOrBlank()) {
                        collectedIds?.add(resId)
                        if (checkYoutube && isYoutubeShortsViewIds(listOf(resId))) {
                            return if (checkPureTuber) {
                                ContentBlockHit(
                                    ruleKey = "app:pure_tuber_shorts",
                                    displayTitle = "Pure Tuber Shorts",
                                    isWeb = false,
                                    detail = "Trình phát Shorts"
                                )
                            } else {
                                ContentBlockHit(
                                    ruleKey = "app:youtube_shorts",
                                    displayTitle = "YouTube Shorts",
                                    isWeb = false,
                                    detail = "Trình phát Shorts"
                                )
                            }
                        }
                        if (checkInstagram && isInstagramReelsViewIds(listOf(resId))) {
                            return ContentBlockHit(
                                ruleKey = "app:instagram_reels",
                                displayTitle = "Instagram Reels",
                                isWeb = false,
                                detail = "Trình phát Reels"
                            )
                        }
                        if (checkFacebook && isFacebookReelsSignal(listOf(resId), emptyList())) {
                            return ContentBlockHit(
                                ruleKey = "app:facebook_reels",
                                displayTitle = "Facebook Reels",
                                isWeb = false,
                                detail = "Trình phát Reels"
                            )
                        }
                        if (checkShopee && isShopeeVideoViewIds(listOf(resId))) {
                            return ContentBlockHit(
                                ruleKey = "app:shopee_video",
                                displayTitle = "Shopee Video",
                                isWeb = false,
                                detail = "Trình phát Shopee Video"
                            )
                        }
                    }

                    if (collectLabels && collectedLabels != null) {
                        val rawDesc = node.contentDescription?.toString()
                        val rawText = node.text?.toString()
                        val labelMaxLen = if (checkPureTuber) 100 else 60
                        rawDesc?.takeIf { it.isNotBlank() && it.length <= labelMaxLen }?.let {
                            collectedLabels.add(it)
                        }
                        rawText?.takeIf { it.isNotBlank() && it.length <= labelMaxLen }?.let {
                            collectedLabels.add(it)
                        }
                        if (checkRightRail && boundsRect != null) {
                            val candidate = rawText?.trim()?.takeIf { it.isNotEmpty() }
                                ?: rawDesc?.trim()?.takeIf { it.isNotEmpty() }
                            if (candidate != null) {
                                val lowerCand = candidate.lowercase(Locale.ROOT)
                                val isShare = lowerCand in PURE_TUBER_SHARE_LABELS
                                val isCounter = !isShare && isCompactCounterLabel(candidate)
                                val isHeaderGuard = checkPureTuber && lowerCand in PURE_TUBER_NON_SHORTS_HEADER_LABELS
                                if (isShare || isCounter || isHeaderGuard) {
                                    try {
                                        node.getBoundsInScreen(boundsRect)
                                        val topRatio = boundsRect.top.toFloat() / screenHeightPx
                                        val bottomRatio = boundsRect.bottom.toFloat() / screenHeightPx
                                        val leftRatio = boundsRect.left.toFloat() / screenWidthPx
                                        val centerX = boundsRect.exactCenterX()
                                        val centerY = boundsRect.exactCenterY()
                                        if (isHeaderGuard && topRatio < 0.82f) {
                                            pureTuberNonShortsHeader = true
                                        } else if (isShare && leftRatio >= 0.72f && topRatio >= 0.50f && bottomRatio <= 0.92f) {
                                            pureTuberHasRightEdgeShare = true
                                            pureTuberShareCenterX = centerX
                                            pureTuberShareCenterY = centerY
                                        } else if (isCounter && leftRatio >= 0.72f && topRatio >= 0.45f && bottomRatio <= 0.86f) {
                                            pureTuberCounterCenters?.add(centerX to centerY)
                                        }
                                    } catch (_: Throwable) {
                                        // Bỏ qua lỗi đọc tọa độ tạm thời.
                                    }
                                }
                            }
                        }
                    }

                    if (depth < maxDepth) {
                        val childCount = node.childCount.coerceAtMost(maxChildCount)
                        for (i in 0 until childCount) {
                            if (visited + queue.size >= maxNodes) break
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

        if (checkShopee && collectedLabels != null) {
            if (isShopeeVideoProductLandingSignal(collectedLabels)) {
                return ContentBlockHit(
                    ruleKey = "app:shopee_video_skip_to_product",
                    displayTitle = "Shopee Video",
                    isWeb = false,
                    detail = "Chuyển thẳng sang chi tiết sản phẩm"
                )
            }
            val alignedCounterCount = if (pureTuberHasRightEdgeShare && pureTuberCounterCenters != null && screenWidthPx > 0) {
                val maxHorizontalDrift = screenWidthPx * 0.14f
                pureTuberCounterCenters.count { (cx, cy) ->
                    cy < pureTuberShareCenterY && kotlin.math.abs(cx - pureTuberShareCenterX) <= maxHorizontalDrift
                }
            } else {
                0
            }
            if (isShopeeShortVideoSignal(
                    labels = collectedLabels,
                    hasRightEdgeShare = pureTuberHasRightEdgeShare,
                    hasAlignedCounterAboveShare = alignedCounterCount >= 1,
                    hasShopeeVideoTabSelected = shopeeVideoTabSelected
                )
            ) {
                return ContentBlockHit(
                    ruleKey = "app:shopee_video",
                    displayTitle = "Shopee Video",
                    isWeb = false,
                    detail = "Video ngắn Shopee"
                )
            }
        }

        if (checkPureTuber && collectedLabels != null) {
            val alignedCounterCount = if (pureTuberHasRightEdgeShare && pureTuberCounterCenters != null && screenWidthPx > 0) {
                val maxHorizontalDrift = screenWidthPx * 0.14f
                pureTuberCounterCenters.count { (cx, cy) ->
                    cy < pureTuberShareCenterY && kotlin.math.abs(cx - pureTuberShareCenterX) <= maxHorizontalDrift
                }
            } else {
                0
            }
            if (isPureTuberShortVideoSignal(
                    labels = collectedLabels,
                    hasRightEdgeShare = pureTuberHasRightEdgeShare,
                    rightEdgeCounterCount = alignedCounterCount,
                    hasAlignedCounterAboveShare = alignedCounterCount >= 1,
                    hasNonShortsHeader = pureTuberNonShortsHeader
                )
            ) {
                return ContentBlockHit(
                    ruleKey = "app:pure_tuber_shorts",
                    displayTitle = "Pure Tuber Shorts",
                    isWeb = false,
                    detail = "Video ngắn Pure Tuber"
                )
            }
        }

        if (checkFacebook && collectedIds != null && collectedLabels != null) {
            if (isFacebookReelsSignal(collectedIds, collectedLabels)) {
                return ContentBlockHit(
                    ruleKey = "app:facebook_reels",
                    displayTitle = "Facebook Reels",
                    isWeb = false,
                    detail = "Trình phát Reels"
                )
            }
        }
        if (checkZalo && collectedIds != null && collectedLabels != null) {
            if (isZaloShortVideoSignal(collectedIds, collectedLabels, hasSelectedVideoTab = false)) {
                return ContentBlockHit(
                    ruleKey = "app:zalo_video",
                    displayTitle = "Zalo Video",
                    isWeb = false,
                    detail = "Video ngắn Zalo"
                )
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun recycleQuietly(node: AccessibilityNodeInfo?) {
        if (node == null) return
        try {
            node.recycle()
        } catch (_: Throwable) {
            // Đã recycle trước đó.
        }
    }
}
