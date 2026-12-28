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
    val detail: String,
    val groupName: String = "",
    val isStrict: Boolean = false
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
    private const val FACEBOOK_MAX_SCAN_NODES = 380
    private const val MAX_SCAN_DEPTH = 9
    private const val EXTENDED_MAX_SCAN_DEPTH = 15
    private const val FACEBOOK_MAX_SCAN_DEPTH = 22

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

    // Trình duyệt tích hợp bên trong các app chat/mạng xã hội (mở link gửi qua tin nhắn!).
    val IN_APP_BROWSER_PACKAGES: Set<String> = setOf(
        "com.facebook.orca",
        "com.facebook.mlite",
        "com.zing.zalo",
        "com.instagram.android",
        "com.facebook.katana",
        "org.telegram.messenger",
        "org.telegram.messenger.web"
    )

    val ALL_WEB_PACKAGES: Set<String> = BROWSER_PACKAGES + IN_APP_BROWSER_PACKAGES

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

    private val PURE_TUBER_COUNTER_REGEX = Regex(
        "^(\\d{1,3}([.,]\\d{3})+|\\d+([.,]\\d+)?\\s*(triệu|nghìn|tr|[kmbn])?)$",
        RegexOption.IGNORE_CASE
    )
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

    // Dấu hiệu phụ đặc trưng trên trình phát Reels/Video dọc mới của Facebook (không xuất hiện ở bài viết thường).
    private val FACEBOOK_REELS_RAIL_SECONDARY_LABELS = listOf(
        "toàn màn hình",
        "full screen",
        "tiếp theo:",
        "up next:",
        "âm thanh gốc",
        "original audio",
        "thước phim",
        "reels",
        "phối lại",
        "remix",
        "new for you",
        "mới dành cho bạn"
    )

    // Guard tránh chặn nhầm Bảng tin (Feed composer) hoặc khung nhập bình luận đang mở.
    private val FACEBOOK_NON_REELS_GUARD_LABELS = listOf(
        "bạn đang nghĩ gì",
        "what's on your mind",
        "viết bình luận",
        "write a comment",
        "nhập bình luận",
        "thêm bình luận",
        "add a comment",
        "bình luận dưới tên",
        "comment as"
    )

    private val FACEBOOK_HOME_TAB_LABELS = setOf(
        "trang chủ",
        "bảng tin",
        "home",
        "feed",
        "news feed",
        "tab trang chủ",
        "tab bảng tin",
        "home tab",
        "feed tab"
    )

    private val FACEBOOK_REELS_TAB_LABELS = setOf(
        "reels",
        "thước phim",
        "tab reels",
        "tab thước phim",
        "reels tab"
    )

    private val FACEBOOK_ACTION_COUNT_LIKE_REGEX = Regex(
        "^\\d[\\d.,\\s]*(triệu|nghìn|tr|[kmbn])?\\s*(lượt thích|cảm xúc|likes?|reactions?)(?:$|[\\s.,;:])",
        RegexOption.IGNORE_CASE
    )
    private val FACEBOOK_ACTION_COUNT_COMMENT_REGEX = Regex(
        "^\\d[\\d.,\\s]*(triệu|nghìn|tr|[kmbn])?\\s*(bình luận|comments?)(?:$|[\\s.,;:])",
        RegexOption.IGNORE_CASE
    )
    private val FACEBOOK_ACTION_COUNT_SHARE_REGEX = Regex(
        "^\\d[\\d.,\\s]*(triệu|nghìn|tr|[kmbn])?\\s*(lượt chia sẻ|shares?)(?:$|[\\s.,;:])",
        RegexOption.IGNORE_CASE
    )
    private val FACEBOOK_ACTION_COUNT_SAVE_REGEX = Regex(
        "^\\d[\\d.,\\s]*(triệu|nghìn|tr|[kmbn])?\\s*(lượt lưu|saves?)(?:$|[\\s.,;:])",
        RegexOption.IGNORE_CASE
    )

    data class FacebookRailNode(
        val centerX: Float,
        val centerY: Float,
        val isCounter: Boolean,
        val actionType: String?
    )

    data class FacebookRightRailSignal(
        val alignedCounterCount: Int = 0,
        val alignedActionTypes: Set<String> = emptySet()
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

    // Dấu hiệu màn phát toàn màn hình Zalo Video mở từ tab Khám phá → Zalo Video
    // (không còn tiêu đề "Zalo Video" hay dải chip chuyên mục).
    private val ZALO_VIDEO_FOR_YOU_EXACT_LABELS = setOf(
        "cho bạn",
        "dành cho bạn",
        "for you"
    )

    private val ZALO_VIDEO_FOLLOW_EXACT_LABELS = setOf(
        "theo dõi",
        "đang theo dõi",
        "đã theo dõi",
        "following",
        "follow"
    )

    private val ZALO_VIDEO_COMMENT_COMPOSER_MARKERS = listOf(
        "nhập bình luận",
        "viết bình luận",
        "thêm bình luận",
        "write a comment",
        "add a comment"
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

    private val WEB_HOST_ALIASES: Map<String, List<String>> = mapOf(
        "facebook.com" to FACEBOOK_WEB_HOSTS
    )

    private val IN_APP_BROWSER_ID_MARKERS = listOf(
        "iab_",
        "in_app_browser",
        "webview",
        "browser_title",
        "web_title",
        "domain_text",
        "secure_url",
        "toolbar_subtitle",
        "custom_tab",
        "chrome_custom"
    )

    private val IN_APP_BROWSER_HOST_SUBTITLES = setOf(
        "messenger",
        "messenger lite",
        "zalo",
        "instagram",
        "facebook",
        "telegram",
        "in-app browser",
        "trình duyệt"
    )

    private val IN_APP_BROWSER_CLOSE_LABELS = setOf(
        "đóng",
        "close",
        "dismiss",
        "tắt",
        "close browser",
        "đóng trình duyệt",
        "×",
        "✕",
        "✖"
    )

    private val IN_APP_BROWSER_OPEN_APP_LABELS = listOf(
        "mở ứng dụng",
        "open app",
        "open in app",
        "mở trong ứng dụng",
        "open in browser",
        "mở bằng trình duyệt",
        "mở bằng chrome"
    )

    private val IN_APP_BROWSER_CHAT_COMPOSER_LABELS = listOf(
        "nhập tin nhắn",
        "nhắn tin",
        "type a message",
        "soạn tin nhắn",
        "send a message"
    )

    fun isMonitoredPackage(
        pkg: String?,
        config: ContentBlockConfig,
        hasGroupWebRules: Boolean = false
    ): Boolean {
        if (pkg.isNullOrBlank()) return false
        if (!config.hasAnyEnabled() && !hasGroupWebRules) return false
        return (config.blockYoutubeShorts && (pkg in YOUTUBE_PACKAGES || pkg in PURE_TUBER_PACKAGES)) ||
            (config.blockFacebookReels && pkg in FACEBOOK_PACKAGES) ||
            (config.blockInstagramReels && pkg in INSTAGRAM_PACKAGES) ||
            (config.blockZaloVideo && pkg in ZALO_PACKAGES) ||
            (config.blockShopeeVideo && pkg in SHOPEE_PACKAGES) ||
            ((config.hasWebEnabled() || hasGroupWebRules) && pkg in ALL_WEB_PACKAGES)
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
        val candidateHosts = WEB_HOST_ALIASES[ruleHost] ?: listOf(ruleHost)
        if (candidateHosts.none { hostMatches(host, it) }) return false
        if (rulePath.isEmpty()) return true
        return path == rulePath || path.startsWith("$rulePath/")
    }

    /**
     * Trả về true khi có dấu hiệu rõ ràng đang ở trình duyệt tích hợp trong app (Messenger/Zalo/Instagram/Telegram)
     * thay vì màn hình chat bình thường.
     */
    fun isInAppBrowserHeaderSignal(
        topBarDomainCandidates: Collection<String>,
        hasChromeCue: Boolean,
        hasChatComposer: Boolean
    ): Boolean {
        if (topBarDomainCandidates.isEmpty() || hasChatComposer) return false
        return hasChromeCue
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
        if (trimmed.length > 14) return false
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

    fun classifyFacebookReelAction(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().lowercase(Locale.ROOT).trimEnd('.', ',', ';', ':')
        if (trimmed.isEmpty() || trimmed.length > 48) return null
        if (trimmed == "lưu ý" || trimmed.startsWith("lưu ý ")) return null

        if (trimmed in setOf("thích", "bỏ thích", "like", "unlike", "react", "cảm xúc", "nút thích", "like button", "bày tỏ cảm xúc") ||
            trimmed.startsWith("thích,") ||
            trimmed.startsWith("thích.") ||
            trimmed.startsWith("thích video") ||
            trimmed.startsWith("thích thước phim") ||
            trimmed.startsWith("like,") ||
            trimmed.startsWith("like.") ||
            trimmed.startsWith("like reel") ||
            trimmed.startsWith("like video") ||
            trimmed.startsWith("like button") ||
            trimmed.startsWith("nút thích") ||
            FACEBOOK_ACTION_COUNT_LIKE_REGEX.containsMatchIn(trimmed)
        ) {
            return "like"
        }

        if (trimmed in setOf("bình luận", "comment", "comments", "nút bình luận", "comment button", "xem bình luận") ||
            trimmed.startsWith("bình luận,") ||
            trimmed.startsWith("bình luận.") ||
            trimmed.startsWith("bình luận ") ||
            trimmed.startsWith("comment,") ||
            trimmed.startsWith("comment.") ||
            trimmed.startsWith("comment ") ||
            trimmed.startsWith("nút bình luận") ||
            trimmed.startsWith("comment button") ||
            FACEBOOK_ACTION_COUNT_COMMENT_REGEX.containsMatchIn(trimmed)
        ) {
            return "comment"
        }

        if (trimmed in setOf("chia sẻ", "share", "send", "nút chia sẻ", "share button", "gửi") ||
            trimmed.startsWith("chia sẻ,") ||
            trimmed.startsWith("chia sẻ.") ||
            trimmed.startsWith("chia sẻ ") ||
            trimmed.startsWith("share,") ||
            trimmed.startsWith("share.") ||
            trimmed.startsWith("share ") ||
            trimmed.startsWith("nút chia sẻ") ||
            trimmed.startsWith("share button") ||
            FACEBOOK_ACTION_COUNT_SHARE_REGEX.containsMatchIn(trimmed)
        ) {
            return "share"
        }

        if (trimmed in setOf("lưu", "đã lưu", "lưu lại", "lưu video", "lưu thước phim", "save", "saved", "save reel", "save video", "bookmark", "nút lưu", "save button") ||
            trimmed.startsWith("lưu,") ||
            trimmed.startsWith("lưu.") ||
            trimmed.startsWith("save,") ||
            trimmed.startsWith("save.") ||
            trimmed.startsWith("nút lưu") ||
            trimmed.startsWith("save button") ||
            FACEBOOK_ACTION_COUNT_SAVE_REGEX.containsMatchIn(trimmed)
        ) {
            return "save"
        }

        return null
    }

    private fun isFacebookTabLabel(raw: String?, tabSet: Set<String>): Boolean {
        if (raw.isNullOrBlank()) return false
        val normalized = raw.trim().lowercase(Locale.ROOT)
        if (normalized in tabSet) return true
        val prefix = normalized.substringBefore(',').substringBefore('.').trim()
        return prefix in tabSet
    }

    private fun isFacebookReelsTabSelected(
        node: AccessibilityNodeInfo,
        screenHeightPx: Int
    ): Boolean {
        val textMatch = isFacebookTabLabel(node.text?.toString(), FACEBOOK_REELS_TAB_LABELS)
        val descMatch = isFacebookTabLabel(node.contentDescription?.toString(), FACEBOOK_REELS_TAB_LABELS)
        if (!textMatch && !descMatch) return false
        if (!(node.isSelected || node.isChecked) && !isImmediateTabParentSelected(node)) {
            return false
        }
        if (screenHeightPx > 0) {
            val rect = Rect()
            try {
                node.getBoundsInScreen(rect)
                val inTopBar = rect.bottom <= screenHeightPx * 0.28f
                val inBottomBar = rect.top >= screenHeightPx * 0.82f
                if (!inTopBar && !inBottomBar) return false
            } catch (_: Throwable) {
                return false
            }
        }
        return true
    }

    /**
     * Bấm tab "Trang chủ"/"Bảng tin" ở thanh tab trên cùng (hoặc dưới đáy) của Facebook
     * khi đang đứng ở tab Reels để quay về Bảng tin thay vì thoát app.
     */
    fun clickFacebookHomeTab(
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
            while (queue.isNotEmpty() && visited < FACEBOOK_MAX_SCAN_NODES) {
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
                    val textMatch = isFacebookTabLabel(node.text?.toString(), FACEBOOK_HOME_TAB_LABELS)
                    val descMatch = isFacebookTabLabel(node.contentDescription?.toString(), FACEBOOK_HOME_TAB_LABELS)
                    if (textMatch || descMatch) {
                        val alreadySelected = node.isSelected || node.isChecked || isImmediateTabParentSelected(node)
                        if (!alreadySelected) {
                            val inTabBar = try {
                                node.getBoundsInScreen(rect)
                                rect.bottom <= screenHeightPx * 0.28f || rect.top >= screenHeightPx * 0.82f
                            } catch (_: Throwable) {
                                false
                            }
                            if (inTabBar && performClickOnNodeOrParent(node)) {
                                return true
                            }
                        }
                    }
                    if (depth < FACEBOOK_MAX_SCAN_DEPTH) {
                        val childCount = node.childCount.coerceAtMost(32)
                        for (i in 0 until childCount) {
                            if (visited + queue.size >= FACEBOOK_MAX_SCAN_NODES) break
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

    /**
     * Gom các nút/số đếm dọc theo mép phải màn hình Facebook thành một cột thẳng hàng
     * để phân biệt trình phát Reels dọc với hàng nút Like/Comment/Share nằm ngang của News Feed.
     */
    fun computeFacebookRightRailSignal(
        items: Collection<FacebookRailNode>,
        screenWidthPx: Int,
        screenHeightPx: Int
    ): FacebookRightRailSignal {
        if (items.isEmpty() || screenWidthPx <= 0 || screenHeightPx <= 0) {
            return FacebookRightRailSignal()
        }
        val maxHorizontalDrift = screenWidthPx * 0.14f
        val minVerticalGap = screenHeightPx * 0.04f

        var bestCounterCount = 0
        var bestActionTypes: Set<String> = emptySet()

        for (anchor in items) {
            val column = items.filter { kotlin.math.abs(it.centerX - anchor.centerX) <= maxHorizontalDrift }

            val counterYs = mutableListOf<Float>()
            for (c in column) {
                if (!c.isCounter) continue
                if (counterYs.none { kotlin.math.abs(it - c.centerY) < minVerticalGap }) {
                    counterYs.add(c.centerY)
                }
            }

            // Các actionType phải ở ít nhất 2 mức Y khác nhau để loại trừ nút ngang chồng nhãn.
            val actionsByType = mutableMapOf<String, Float>()
            for (a in column) {
                val type = a.actionType ?: continue
                if (!actionsByType.containsKey(type)) {
                    actionsByType[type] = a.centerY
                }
            }
            val distinctActionYs = mutableListOf<Float>()
            val stackedActionTypes = mutableSetOf<String>()
            for ((type, y) in actionsByType) {
                if (distinctActionYs.none { kotlin.math.abs(it - y) < minVerticalGap }) {
                    distinctActionYs.add(y)
                    stackedActionTypes.add(type)
                }
            }

            val currentScore = stackedActionTypes.size * 10 + counterYs.size
            val bestScore = bestActionTypes.size * 10 + bestCounterCount
            if (currentScore > bestScore) {
                bestCounterCount = counterYs.size
                bestActionTypes = stackedActionTypes
            }
        }
        return FacebookRightRailSignal(
            alignedCounterCount = bestCounterCount,
            alignedActionTypes = bestActionTypes
        )
    }

    fun isFacebookReelsSignal(
        viewIds: Collection<String>,
        labels: Collection<String>,
        rightRailSignal: FacebookRightRailSignal = FacebookRightRailSignal(),
        hasSelectedReelsTab: Boolean = false
    ): Boolean {
        for (raw in viewIds) {
            val id = raw.lowercase(Locale.ROOT)
            if (FACEBOOK_REELS_PLAYER_VIEW_IDS.any { id.contains(it) }) {
                return true
            }
        }
        var hasNonReelsGuard = false
        var hasStrongLabel = false
        var hasSupportLabel = false
        var hasRailSecondaryLabel = false
        for (raw in labels) {
            val lower = raw.lowercase(Locale.ROOT)
            if (FACEBOOK_NON_REELS_GUARD_LABELS.any { lower.contains(it) }) {
                hasNonReelsGuard = true
            }
            if (FACEBOOK_REELS_PLAYER_LABELS.any { lower.contains(it) }) {
                hasStrongLabel = true
            }
            if (FACEBOOK_REELS_SUPPORT_LABELS.any { lower.contains(it) }) {
                hasSupportLabel = true
            }
            if (FACEBOOK_REELS_RAIL_SECONDARY_LABELS.any { lower.contains(it) }) {
                hasRailSecondaryLabel = true
            }
        }
        // Cột nút dọc bên phải đặc trưng của Reels/Video mới (khi mở từ Bảng tin, Facebook thường giữ
        // "Bạn đang nghĩ gì?" ở nền hoặc thanh "Thêm/Viết bình luận..." ở đáy nên KHÔNG để guard chặn tín hiệu mạnh này).
        if (rightRailSignal.alignedActionTypes.size >= 2) {
            return true
        }
        if (rightRailSignal.alignedCounterCount >= 3) {
            return true
        }
        if (hasNonReelsGuard) {
            return false
        }
        if (hasSelectedReelsTab) {
            return true
        }
        if (hasStrongLabel && hasSupportLabel) {
            return true
        }
        if (rightRailSignal.alignedCounterCount >= 2 && hasRailSecondaryLabel) {
            return true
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
        var hasForYouTab = false
        var hasFollowTabOrButton = false
        var hasCommentComposer = false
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
            if (lower in ZALO_VIDEO_FOR_YOU_EXACT_LABELS) {
                hasForYouTab = true
            }
            if (lower in ZALO_VIDEO_FOLLOW_EXACT_LABELS) {
                hasFollowTabOrButton = true
            }
            if (ZALO_VIDEO_COMMENT_COMPOSER_MARKERS.any { lower.contains(it) }) {
                hasCommentComposer = true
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
        // Trường hợp mở trực tiếp trình phát Zalo Video từ Khám phá (có tab "Cho bạn" + ô "Nhập bình luận..." hoặc cặp "Cho bạn" + "Theo dõi").
        if (hasForYouTab && (hasCommentComposer || (hasFollowTabOrButton && supportHits >= 1))) {
            return true
        }
        if (hasForYouTab && hasFollowTabOrButton && labels.size >= 4) {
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
        screenHeightPx: Int = 0,
        groupWebMatcher: ((host: String, path: String) -> ContentBlockHit?)? = null
    ): ContentBlockHit? {
        val hasGroupWeb = groupWebMatcher != null
        if (pkg.isNullOrBlank() || root == null || !isMonitoredPackage(pkg, config, hasGroupWeb)) return null

        val checkPureTuber = config.blockYoutubeShorts && pkg in PURE_TUBER_PACKAGES
        val checkYoutube = config.blockYoutubeShorts && (pkg in YOUTUBE_PACKAGES || checkPureTuber)
        val checkFacebook = config.blockFacebookReels && pkg in FACEBOOK_PACKAGES
        val checkInstagram = config.blockInstagramReels && pkg in INSTAGRAM_PACKAGES
        val checkZalo = config.blockZaloVideo && pkg in ZALO_PACKAGES
        val checkShopee = config.blockShopeeVideo && pkg in SHOPEE_PACKAGES
        val checkStandardBrowserWeb = (config.hasWebEnabled() || hasGroupWeb) && pkg in BROWSER_PACKAGES
        val checkInAppBrowserWeb = (config.hasWebEnabled() || hasGroupWeb) && pkg in IN_APP_BROWSER_PACKAGES
        val checkWeb = checkStandardBrowserWeb || checkInAppBrowserWeb

        if (!checkYoutube && !checkFacebook && !checkInstagram && !checkZalo && !checkShopee && !checkWeb) return null

        fun matchWebHit(rawUrl: String?): ContentBlockHit? {
            val (host, path) = parseBrowserUrl(rawUrl) ?: return null
            if (groupWebMatcher != null) {
                val groupHit = groupWebMatcher(host, path)
                if (groupHit != null) return groupHit
            }
            return if (config.hasWebEnabled()) matchBlockedWebUrl(rawUrl, config) else null
        }

        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val rootCopy = try {
            AccessibilityNodeInfo.obtain(root)
        } catch (_: Throwable) {
            return null
        }
        queue.add(rootCopy to 0)

        var visited = 0
        val useExtendedScan = checkZalo || checkPureTuber || checkShopee || checkFacebook || checkInAppBrowserWeb
        val maxNodes = when {
            checkFacebook || checkInAppBrowserWeb -> FACEBOOK_MAX_SCAN_NODES
            useExtendedScan -> EXTENDED_MAX_SCAN_NODES
            else -> MAX_SCAN_NODES
        }
        val maxDepth = when {
            checkFacebook || checkInAppBrowserWeb -> FACEBOOK_MAX_SCAN_DEPTH
            useExtendedScan -> EXTENDED_MAX_SCAN_DEPTH
            else -> MAX_SCAN_DEPTH
        }
        val collectLabels = checkFacebook || checkZalo || checkPureTuber || checkShopee
        val collectedIds = if (checkFacebook || checkZalo || checkYoutube || checkInstagram || checkShopee) ArrayList<String>(32) else null
        val collectedLabels = if (collectLabels) ArrayList<String>(48) else null
        val checkRightRail = checkPureTuber || checkShopee
        val boundsRect = if ((checkRightRail || checkFacebook || checkInAppBrowserWeb) && screenWidthPx > 0 && screenHeightPx > 0) Rect() else null
        var pureTuberShareCenterX = -1f
        var pureTuberShareCenterY = -1f
        var pureTuberHasRightEdgeShare = false
        var pureTuberNonShortsHeader = false
        var shopeeVideoTabSelected = false
        var facebookReelsTabSelected = false
        val pureTuberCounterCenters = if (checkRightRail) ArrayList<Pair<Float, Float>>(8) else null
        val facebookRailNodes = if (checkFacebook && screenWidthPx > 0 && screenHeightPx > 0) ArrayList<FacebookRailNode>(16) else null
        val inAppHeaderCandidates = if (checkInAppBrowserWeb) ArrayList<String>(4) else null
        var inAppHasChromeCue = false
        var inAppHasChatComposer = false
        val maxChildCount = if (useExtendedScan) 32 else 24

        try {
            while (queue.isNotEmpty() && visited < maxNodes) {
                val (node, depth) = queue.removeFirst()
                try {
                    visited++
                    // Trong Zalo / Pure Tuber / Messenger (dùng ViewPager/multi-tab), bỏ qua node ẩn ngoài màn hình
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

                    if (checkStandardBrowserWeb && isBrowserUrlBarViewId(resId) && !node.isFocused) {
                        val hit = matchWebHit(node.text?.toString())
                        if (hit != null) return hit
                    }

                    if (checkInAppBrowserWeb) {
                        val resIdLower = resId?.lowercase(Locale.ROOT).orEmpty()
                        if (resIdLower.isNotEmpty() && IN_APP_BROWSER_ID_MARKERS.any { resIdLower.contains(it) }) {
                            inAppHasChromeCue = true
                            val candidateUrl = node.text?.toString()
                            val directHit = matchWebHit(candidateUrl)
                            if (directHit != null) return directHit
                        }
                        val tRaw = node.text?.toString()?.trim().orEmpty()
                        val dRaw = node.contentDescription?.toString()?.trim().orEmpty()
                        val tLower = tRaw.lowercase(Locale.ROOT)
                        val dLower = dRaw.lowercase(Locale.ROOT)
                        if (IN_APP_BROWSER_OPEN_APP_LABELS.any { tLower == it || dLower == it }) {
                            inAppHasChromeCue = true
                        }
                        if (IN_APP_BROWSER_CHAT_COMPOSER_LABELS.any { tLower.contains(it) || dLower.contains(it) }) {
                            inAppHasChatComposer = true
                        }
                        if (boundsRect != null) {
                            try {
                                node.getBoundsInScreen(boundsRect)
                                val topRatio = boundsRect.top.toFloat() / screenHeightPx
                                val bottomRatio = boundsRect.bottom.toFloat() / screenHeightPx
                                val centerYRatio = boundsRect.exactCenterY() / screenHeightPx
                                val inTopHeader = topRatio >= 0f && bottomRatio <= 0.18f && centerYRatio <= 0.15f
                                if (inTopHeader) {
                                    if (tLower in IN_APP_BROWSER_HOST_SUBTITLES ||
                                        dLower in IN_APP_BROWSER_HOST_SUBTITLES ||
                                        tLower in IN_APP_BROWSER_CLOSE_LABELS ||
                                        dLower in IN_APP_BROWSER_CLOSE_LABELS
                                    ) {
                                        inAppHasChromeCue = true
                                    }
                                    if (tRaw.isNotEmpty() && parseBrowserUrl(tRaw) != null) {
                                        inAppHeaderCandidates?.add(tRaw)
                                    } else if (dRaw.isNotEmpty() && parseBrowserUrl(dRaw) != null) {
                                        inAppHeaderCandidates?.add(dRaw)
                                    }
                                }
                            } catch (_: Throwable) {
                                // Bỏ qua lỗi đọc tọa độ tạm thời.
                            }
                        }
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

                    if (checkFacebook && isFacebookReelsTabSelected(node, screenHeightPx)) {
                        facebookReelsTabSelected = true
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
                        val labelMaxLen = if (checkPureTuber || checkFacebook) 100 else 60
                        rawDesc?.takeIf { it.isNotBlank() && it.length <= labelMaxLen }?.let {
                            collectedLabels.add(it)
                        }
                        rawText?.takeIf { it.isNotBlank() && it.length <= labelMaxLen }?.let {
                            collectedLabels.add(it)
                        }
                        if (checkFacebook && facebookRailNodes != null && boundsRect != null) {
                            val textTrim = rawText?.trim().orEmpty()
                            val descTrim = rawDesc?.trim().orEmpty()
                            val isCounter = isCompactCounterLabel(textTrim) || isCompactCounterLabel(descTrim)
                            val actionType = classifyFacebookReelAction(descTrim) ?: classifyFacebookReelAction(textTrim)
                            if (isCounter || actionType != null) {
                                try {
                                    node.getBoundsInScreen(boundsRect)
                                    val centerX = boundsRect.exactCenterX()
                                    val centerY = boundsRect.exactCenterY()
                                    val widthRatio = boundsRect.width().toFloat() / screenWidthPx
                                    val heightRatio = boundsRect.height().toFloat() / screenHeightPx
                                    val centerXRatio = centerX / screenWidthPx
                                    val topRatio = boundsRect.top.toFloat() / screenHeightPx
                                    val bottomRatio = boundsRect.bottom.toFloat() / screenHeightPx
                                    val onScreen = boundsRect.right > 0 &&
                                        boundsRect.left < screenWidthPx &&
                                        boundsRect.bottom > 0 &&
                                        boundsRect.top < screenHeightPx
                                    if (onScreen &&
                                        centerXRatio >= 0.76f &&
                                        widthRatio <= 0.36f &&
                                        heightRatio <= 0.24f &&
                                        topRatio >= 0.34f &&
                                        bottomRatio <= 0.98f
                                    ) {
                                        facebookRailNodes.add(
                                            FacebookRailNode(
                                                centerX = centerX,
                                                centerY = centerY,
                                                isCounter = isCounter,
                                                actionType = actionType
                                            )
                                        )
                                    }
                                } catch (_: Throwable) {
                                    // Bỏ qua lỗi đọc tọa độ tạm thời.
                                }
                            }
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
            val railSignal = if (facebookRailNodes != null) {
                computeFacebookRightRailSignal(facebookRailNodes, screenWidthPx, screenHeightPx)
            } else {
                FacebookRightRailSignal()
            }
            if (isFacebookReelsSignal(
                    viewIds = collectedIds,
                    labels = collectedLabels,
                    rightRailSignal = railSignal,
                    hasSelectedReelsTab = facebookReelsTabSelected
                )
            ) {
                return ContentBlockHit(
                    ruleKey = "app:facebook_reels",
                    displayTitle = "Facebook Reels",
                    isWeb = false,
                    detail = "Trình phát Reels"
                )
            }
        }
        if (checkInAppBrowserWeb && inAppHeaderCandidates != null &&
            isInAppBrowserHeaderSignal(inAppHeaderCandidates, inAppHasChromeCue, inAppHasChatComposer)
        ) {
            for (candidate in inAppHeaderCandidates) {
                val hit = matchWebHit(candidate)
                if (hit != null) return hit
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
