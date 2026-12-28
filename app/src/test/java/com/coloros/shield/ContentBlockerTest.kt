package com.coloros.shield

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentBlockerTest {

    @Test
    fun normalizeCustomRule_cleansAndValidatesInput() {
        assertEquals("facebook.com/reel", ContentBlocker.normalizeCustomRule("  https://www.Facebook.com/reel/ "))
        assertEquals("x.com", ContentBlocker.normalizeCustomRule("http://x.com?ref=home#top"))
        assertEquals("reddit.com", ContentBlocker.normalizeCustomRule("reddit.com/"))
        assertNull(ContentBlocker.normalizeCustomRule(""))
        assertNull(ContentBlocker.normalizeCustomRule("facebook"))
        assertNull(ContentBlocker.normalizeCustomRule("not a url"))
        assertNull(ContentBlocker.normalizeCustomRule(".com"))
    }

    @Test
    fun parseBrowserUrl_ignoresSearchQueriesAndNumericStrings() {
        assertEquals("m.facebook.com" to "/reel/12345", ContentBlocker.parseBrowserUrl("https://m.facebook.com/reel/12345?s=1"))
        assertEquals("youtube.com" to "/shorts/abc", ContentBlocker.parseBrowserUrl("www.youtube.com/shorts/abc"))
        assertEquals("tiktok.com" to "", ContentBlocker.parseBrowserUrl("tiktok.com/"))
        assertNull(ContentBlocker.parseBrowserUrl("facebook tutorial"))
        assertNull(ContentBlocker.parseBrowserUrl("123.456.789"))
        assertNull(ContentBlocker.parseBrowserUrl("localhost"))
    }

    @Test
    fun matchBlockedWebUrl_matchesConfiguredPlatformsAndPaths() {
        val config = ContentBlockConfig(
            blockWebFacebook = true,
            blockWebInstagram = true,
            blockWebTiktok = true,
            blockWebYoutubeShorts = true,
            customBlockedDomains = listOf("x.com", "reddit.com/r/all")
        )

        assertEquals("web:facebook", ContentBlocker.matchBlockedWebUrl("m.facebook.com/home.php", config)?.ruleKey)
        assertEquals("web:facebook", ContentBlocker.matchBlockedWebUrl("https://fb.watch/abc123/", config)?.ruleKey)
        assertEquals("web:instagram", ContentBlocker.matchBlockedWebUrl("www.instagram.com/reels/", config)?.ruleKey)
        assertEquals("web:tiktok", ContentBlocker.matchBlockedWebUrl("vt.tiktok.com/ZS2abc/", config)?.ruleKey)
        assertEquals("web:youtube_shorts", ContentBlocker.matchBlockedWebUrl("m.youtube.com/shorts/xyz", config)?.ruleKey)
        // Video thường trên YouTube web KHÔNG bị chặn khi chỉ bật YouTube Shorts web
        assertNull(ContentBlocker.matchBlockedWebUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ", config))
        assertNull(ContentBlocker.matchBlockedWebUrl("https://m.youtube.com/", config))
        // Tên miền & đường dẫn tùy chỉnh
        assertEquals("web:custom:x.com", ContentBlocker.matchBlockedWebUrl("mobile.x.com/home", config)?.ruleKey)
        assertEquals("web:custom:reddit.com/r/all", ContentBlocker.matchBlockedWebUrl("reddit.com/r/all/top", config)?.ruleKey)
        assertNull(ContentBlocker.matchBlockedWebUrl("reddit.com/r/android", config))
        // Không chặn nhầm trang có chứa tên miền trong query hoặc tên miền khác
        assertNull(ContentBlocker.matchBlockedWebUrl("google.com/search?q=facebook.com", config))
        assertNull(ContentBlocker.matchBlockedWebUrl("notfacebook.com", config))
    }

    @Test
    fun inAppDetectors_avoidFalsePositivesOnTabsAndMatchActivePlayers() {
        // YouTube & Pure Tuber Shorts
        assertTrue(ContentBlocker.isYoutubeShortsViewIds(listOf("com.google.android.youtube:id/reel_player_page_container")))
        assertTrue(ContentBlocker.isYoutubeShortsViewIds(listOf("com.google.android.youtube:id/shorts_player_overlay")))
        assertTrue(ContentBlocker.isYoutubeShortsViewIds(listOf("free.tube.premium.advanced.tuber:id/shorts_fragment_container")))
        assertFalse(ContentBlocker.isYoutubeShortsViewIds(listOf("com.google.android.youtube:id/pivot_bar")))
        assertFalse(ContentBlocker.isYoutubeShortsViewIds(listOf("free.tube.premium.advanced.tuber:id/tab_shorts")))
        assertTrue(ContentBlocker.isExactShortsTabLabel("Shorts"))
        assertTrue(ContentBlocker.isExactShortsTabLabel(" shorts "))
        assertTrue(ContentBlocker.isExactShortsTabLabel("Shorts tab"))
        assertFalse(ContentBlocker.isExactShortsTabLabel("Trang chủ"))
        assertFalse(ContentBlocker.isExactShortsTabLabel("FANS ZONE"))
        assertFalse(ContentBlocker.isExactShortsTabLabel("Shorts compilation 2026"))

        // Instagram Reels
        assertTrue(ContentBlocker.isInstagramReelsViewIds(listOf("com.instagram.android:id/clips_viewer_view_pager")))
        assertTrue(ContentBlocker.isInstagramReelsViewIds(listOf("com.instagram.android:id/clips_action_bar")))
        assertFalse(ContentBlocker.isInstagramReelsViewIds(listOf("com.instagram.android:id/clips_tab")))

        // Facebook Reels
        assertTrue(ContentBlocker.isFacebookReelsSignal(listOf("com.facebook.katana:id/fb_shorts_viewer"), emptyList()))
        assertTrue(ContentBlocker.isFacebookReelsSignal(emptyList(), listOf("Phối lại thước phim", "Âm thanh gốc")))
        assertFalse(ContentBlocker.isFacebookReelsSignal(emptyList(), listOf("Reels")))

        // Zalo Video (theo đúng màn hình Tường nhà → Zalo Video thực tế)
        assertTrue(ContentBlocker.isZaloShortVideoSignal(listOf("com.zing.zalo:id/zvideo_player_container"), emptyList()))
        assertTrue(ContentBlocker.isZaloShortVideoSignal(emptyList(), listOf("Zalo Video", "Cho bạn")))
        assertTrue(ContentBlocker.isZaloShortVideoSignal(emptyList(), listOf("Nhật Ký", "Zalo Video", "Công nghệ", "Thể thao", "Du lịch")))
        assertTrue(ContentBlocker.isZaloShortVideoSignal(emptyList(), listOf("Cho bạn", "Công nghệ", "Thể thao", "Chủ đề bạn hay xem")))
        assertTrue(ContentBlocker.isZaloShortVideoSignal(emptyList(), emptyList(), hasSelectedVideoTab = true))
        assertTrue(ContentBlocker.isZaloShortVideoSignal(emptyList(), listOf("Zalo Video", "Dành cho bạn")))
        // Mở trình phát toàn màn hình từ Khám phá → Zalo Video (không còn chữ "Zalo Video" hay chip chuyên mục) -> CHẶN
        assertTrue(
            ContentBlocker.isZaloShortVideoSignal(
                emptyList(),
                listOf("Theo dõi", "Cho bạn", "MinVi Couple", "Nhập bình luận...", "24", "2", "7")
            )
        )
        assertTrue(
            ContentBlocker.isZaloShortVideoSignal(
                emptyList(),
                listOf("Cho bạn", "Nhập bình luận...")
            )
        )
        assertTrue(
            ContentBlocker.isZaloShortVideoSignal(
                emptyList(),
                listOf("Theo dõi", "Cho bạn", "MinVi Couple", "Cuối năm xem gì?")
            )
        )
        // Tab Khám phá có dòng "Zalo Video" nhưng chưa mở trình phát -> KHÔNG chặn nhầm
        assertFalse(
            ContentBlocker.isZaloShortVideoSignal(
                emptyList(),
                listOf("Zalo Video", "Trang tin tổng hợp", "Game Center", "Dịch vụ đời sống", "Mini App", "Khám phá")
            )
        )
        // Tab Nhật Ký vẫn có chữ "Zalo Video" trên thanh tab nhưng CHƯA được chọn -> KHÔNG chặn nhầm
        assertFalse(ContentBlocker.isZaloShortVideoSignal(emptyList(), listOf("Nhật Ký", "Zalo Video", "Bạn đang nghĩ gì?")))
        // Màn hình chat / gọi điện -> KHÔNG bao giờ chặn nhầm
        assertFalse(
            ContentBlocker.isZaloShortVideoSignal(
                listOf("com.zing.zalo:id/chat_input_bar"),
                listOf("Zalo Video", "Chia sẻ")
            )
        )
    }

    @Test
    fun isMonitoredPackage_respectsActiveTogglesOnly() {
        val ytOnly = ContentBlockConfig(blockYoutubeShorts = true)
        assertTrue(ContentBlocker.isMonitoredPackage("com.google.android.youtube", ytOnly))
        assertTrue(ContentBlocker.isMonitoredPackage("free.tube.premium.advanced.tuber", ytOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("com.facebook.katana", ytOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("com.android.chrome", ytOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("com.zing.zalo", ytOnly))

        val zaloOnly = ContentBlockConfig(blockZaloVideo = true)
        assertTrue(ContentBlocker.isMonitoredPackage("com.zing.zalo", zaloOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("com.google.android.youtube", zaloOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("free.tube.premium.advanced.tuber", zaloOnly))

        val webOnly = ContentBlockConfig(blockWebFacebook = true)
        assertTrue(ContentBlocker.isMonitoredPackage("com.android.chrome", webOnly))
        assertTrue(ContentBlocker.isMonitoredPackage("com.coccoc.trinhduyet", webOnly))
        assertTrue(ContentBlocker.isMonitoredPackage("com.heytap.browser", webOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("com.google.android.youtube", webOnly))
    }

    @Test
    fun configFlagsAndUrlBarMatching_behaveCorrectly() {
        val empty = ContentBlockConfig()
        assertFalse(empty.hasInAppEnabled())
        assertFalse(empty.hasWebEnabled())
        assertFalse(empty.hasAnyEnabled())

        val webCustomOnly = ContentBlockConfig(customBlockedDomains = listOf("x.com"))
        assertFalse(webCustomOnly.hasInAppEnabled())
        assertTrue(webCustomOnly.hasWebEnabled())
        assertTrue(webCustomOnly.hasAnyEnabled())

        assertEquals(ContentBlockAction.BACK, ContentBlockAction.fromKey("unknown"))
        assertEquals(ContentBlockAction.OVERLAY, ContentBlockAction.fromKey("overlay"))

        assertTrue(ContentBlocker.isBrowserUrlBarViewId("com.android.chrome:id/url_bar"))
        assertTrue(ContentBlocker.isBrowserUrlBarViewId("org.mozilla.firefox:id/mozac_browser_toolbar_url_view"))
        assertTrue(ContentBlocker.isBrowserUrlBarViewId("com.heytap.browser:id/search_box_text"))
        assertFalse(ContentBlocker.isBrowserUrlBarViewId("com.android.chrome:id/tab_switcher_button"))

        val config = ContentBlockConfig(blockWebFacebook = true)
        assertNotNull(ContentBlocker.matchBlockedWebUrl("facebook.com", config))
    }

    @Test
    fun disableFriction_defaultsOnAndRequiresFrictionOnlyWhenLoweringSeverity() {
        val defaultCfg = ContentBlockConfig()
        assertTrue(defaultCfg.disableFrictionEnabled)
        assertEquals(FrictionLevel.MEDIUM, defaultCfg.disableFrictionLevel)
        assertEquals(FrictionLevel.MEDIUM, defaultCfg.effectiveFrictionConfig().level)
        assertFalse(defaultCfg.effectiveFrictionConfig().lockDuringStrictSchedule)

        assertTrue(defaultCfg.needsFrictionToLowerLevel(FrictionLevel.GENTLE))
        assertFalse(defaultCfg.needsFrictionToLowerLevel(FrictionLevel.MEDIUM))
        assertFalse(defaultCfg.needsFrictionToLowerLevel(FrictionLevel.HARD))
        assertFalse(defaultCfg.needsFrictionToLowerLevel(FrictionLevel.EXTREME))

        val extremeCfg = defaultCfg.copy(disableFrictionLevel = FrictionLevel.EXTREME)
        assertTrue(extremeCfg.needsFrictionToLowerLevel(FrictionLevel.HARD))
        assertTrue(extremeCfg.needsFrictionToLowerLevel(FrictionLevel.GENTLE))

        val disabledCfg = defaultCfg.copy(disableFrictionEnabled = false, disableFrictionLevel = FrictionLevel.EXTREME)
        assertFalse(disabledCfg.needsFrictionToLowerLevel(FrictionLevel.GENTLE))
    }

    @Test
    fun schedule_evaluatesRegularOvernightAndDisabledWindows() {
        fun calAt(dayOfWeek: Int, hour: Int, minute: Int): java.util.Calendar {
            return java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.DAY_OF_WEEK, dayOfWeek)
                set(java.util.Calendar.HOUR_OF_DAY, hour)
                set(java.util.Calendar.MINUTE, minute)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
        }

        val alwaysOn = ContentBlockConfig(blockYoutubeShorts = true, scheduleEnabled = false)
        assertTrue(alwaysOn.isScheduleActiveNow(calAt(java.util.Calendar.MONDAY, 3, 0)))
        assertTrue(alwaysOn.isActiveNow(calAt(java.util.Calendar.MONDAY, 3, 0)))

        val morningWin = ScheduleWindow(
            id = "w1",
            startHour = 8,
            startMinute = 0,
            endHour = 12,
            endMinute = 0,
            activeDays = setOf(java.util.Calendar.MONDAY, java.util.Calendar.TUESDAY),
            enabled = true
        )
        val nightWin = ScheduleWindow(
            id = "w2",
            startHour = 22,
            startMinute = 0,
            endHour = 7,
            endMinute = 0,
            activeDays = setOf(java.util.Calendar.SUNDAY),
            enabled = true
        )
        val disabledWin = ScheduleWindow(
            id = "w3",
            startHour = 0,
            startMinute = 0,
            endHour = 23,
            endMinute = 59,
            activeDays = ScheduleHelper.DAY_ORDER.toSet(),
            enabled = false
        )
        val scheduled = ContentBlockConfig(
            blockYoutubeShorts = true,
            scheduleEnabled = true,
            scheduleWindows = listOf(morningWin, nightWin, disabledWin)
        )

        assertTrue(scheduled.isActiveNow(calAt(java.util.Calendar.MONDAY, 9, 30)))
        assertFalse(scheduled.isActiveNow(calAt(java.util.Calendar.MONDAY, 13, 0)))
        assertFalse(scheduled.isActiveNow(calAt(java.util.Calendar.WEDNESDAY, 9, 30)))
        // Qua đêm: Chủ nhật 23:00 và sáng thứ Hai 06:30 đều thuộc khung của Chủ nhật
        assertTrue(scheduled.isActiveNow(calAt(java.util.Calendar.SUNDAY, 23, 0)))
        assertTrue(scheduled.isActiveNow(calAt(java.util.Calendar.MONDAY, 6, 30)))
        assertFalse(scheduled.isActiveNow(calAt(java.util.Calendar.MONDAY, 7, 15)))
        // Không có mục chặn nào bật -> luôn false kể cả trong khung giờ
        val noRules = scheduled.copy(blockYoutubeShorts = false)
        assertFalse(noRules.isActiveNow(calAt(java.util.Calendar.MONDAY, 9, 30)))
        assertFalse(noRules.needsFrictionForScheduleWeakening())
        assertTrue(scheduled.needsFrictionForScheduleWeakening())
    }

    @Test
    fun pureTuberShorts_matchesBothScreenshotsAndIgnoresHomeAndLongVideo() {
        // Ảnh 1: mở từ tab Shorts (bottom nav có Shorts, FANS ZONE, VIDEO CỦA TÔI, Địa phương + cột phải Chia sẻ / 178 N / 2,2 N)
        assertTrue(
            ContentBlocker.isPureTuberShortVideoSignal(
                labels = listOf(
                    "Tìm kiếm", "Manan mp3 Live", "Feeling Bad For Clock! #trendingshorts #chesspuzzle",
                    "178 N", "2,2 N", "Chia sẻ", "Trang chủ", "Shorts", "FANS ZONE", "VIDEO CỦA TÔI", "Địa phương"
                ),
                hasRightEdgeShare = true,
                rightEdgeCounterCount = 2
            )
        )
        // Ảnh 2: mở Shorts từ Trang chủ (bottom nav vẫn tô xanh "Trang chủ"!)
        assertTrue(
            ContentBlocker.isPureTuberShortVideoSignal(
                labels = listOf(
                    "Tìm kiếm", "History Nè", "Tiếng ma trong máy ghi âm từ đâu ra? #dualeo #dualeoshort #historyne",
                    "53", "1", "Chia sẻ", "Trang chủ", "Shorts", "FANS ZONE", "VIDEO CỦA TÔI", "Địa phương"
                ),
                hasRightEdgeShare = true,
                rightEdgeCounterCount = 2,
                hasAlignedCounterAboveShare = true
            )
        )
        // Không có tọa độ cột nút phải -> KHÔNG đoán mò để tránh chặn nhầm Lịch sử / Video của tôi
        assertFalse(
            ContentBlocker.isPureTuberShortVideoSignal(
                labels = listOf("Chia sẻ", "Trang chủ", "Shorts", "FANS ZONE", "VIDEO CỦA TÔI", "Địa phương"),
                hasRightEdgeShare = false,
                rightEdgeCounterCount = 0,
                hasAlignedCounterAboveShare = false
            )
        )
        // Màn Lịch sử / Thư viện có chữ "Lịch sử" -> KHÔNG bao giờ chặn nhầm
        assertFalse(
            ContentBlocker.isPureTuberShortVideoSignal(
                labels = listOf("Lịch sử", "Chia sẻ", "12", "Trang chủ", "Shorts", "FANS ZONE", "VIDEO CỦA TÔI", "Địa phương"),
                hasRightEdgeShare = true,
                rightEdgeCounterCount = 1,
                hasAlignedCounterAboveShare = true,
                hasNonShortsHeader = true
            )
        )
        // Trang chủ Pure Tuber (có dải tab Đăng ký / Tất cả / Trực tiếp / Trò chơi) -> KHÔNG chặn nhầm
        assertFalse(
            ContentBlocker.isPureTuberShortVideoSignal(
                labels = listOf(
                    "Tìm kiếm", "Đăng ký", "Tất cả", "Trực tiếp", "Trò chơi",
                    "4:37", "Trang chủ", "Shorts", "FANS ZONE", "VIDEO CỦA TÔI", "Địa phương"
                ),
                hasRightEdgeShare = false,
                rightEdgeCounterCount = 0
            )
        )
        // Trang xem video dài (không có bottom nav, có nút Tải xuống / Không thích / Chia sẻ ngang) -> KHÔNG chặn nhầm
        assertFalse(
            ContentBlocker.isPureTuberShortVideoSignal(
                labels = listOf("Thích", "Không thích", "Chia sẻ", "Tải xuống", "Phát nền", "Tiếp theo"),
                hasRightEdgeShare = false,
                rightEdgeCounterCount = 0
            )
        )
        assertTrue(ContentBlocker.isCompactCounterLabel("178 N"))
        assertTrue(ContentBlocker.isCompactCounterLabel("2,2 N"))
        assertTrue(ContentBlocker.isCompactCounterLabel("53"))
        assertTrue(ContentBlocker.isCompactCounterLabel("1.2K"))
        assertFalse(ContentBlocker.isCompactCounterLabel("4:37"))
        assertFalse(ContentBlocker.isCompactCounterLabel("16 N xem"))
        assertTrue(ContentBlocker.isPureTuberShortsHashtag("#trendingshorts #chesspuzzle"))
        assertTrue(ContentBlocker.isPureTuberShortsHashtag("#dualeoshort"))
        assertFalse(ContentBlocker.isPureTuberShortsHashtag("#music #vietnam"))
    }

    @Test
    fun shopeeVideo_protectsHomeAndShoppingWhileBlockingVideoPlayer() {
        val shopeeOnly = ContentBlockConfig(blockShopeeVideo = true)
        assertTrue(ContentBlocker.isMonitoredPackage("com.shopee.vn", shopeeOnly))
        assertTrue(ContentBlocker.isMonitoredPackage("com.shopee.lite.vn", shopeeOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("com.google.android.youtube", shopeeOnly))
        assertFalse(ContentBlocker.isMonitoredPackage("com.zing.zalo", shopeeOnly))

        assertTrue(ContentBlocker.isShopeeVideoViewIds(listOf("com.shopee.vn:id/shopee_video_player_root")))
        assertTrue(ContentBlocker.isShopeeVideoViewIds(listOf("com.shopee.vn:id/sv_feed_pager")))
        assertFalse(ContentBlocker.isShopeeVideoViewIds(listOf("com.shopee.vn:id/home_video_preview_card")))

        // Trang chủ Shopee (có ShopeePay, SPayLater, Điểm danh, thẻ xem trước SHOPEE VIDEO >) -> KHÔNG chặn nhầm
        assertFalse(
            ContentBlocker.isShopeeShortVideoSignal(
                labels = listOf(
                    "ShopeePay", "Điểm danh", "SPayLater", "ShopeeFood", "SHOPEE LIVE", "SHOPEE VIDEO",
                    "Home", "Deals", "Mall", "Live & Video", "Thông báo", "Tôi"
                ),
                hasRightEdgeShare = false,
                hasAlignedCounterAboveShare = false,
                hasShopeeVideoTabSelected = false
            )
        )
        // Trang sản phẩm / Giỏ hàng -> KHÔNG chặn nhầm
        assertFalse(
            ContentBlocker.isShopeeShortVideoSignal(
                labels = listOf("Thêm vào giỏ", "Mua ngay", "Giỏ hàng", "Chia sẻ"),
                hasRightEdgeShare = true,
                hasAlignedCounterAboveShare = true,
                hasShopeeVideoTabSelected = false
            )
        )
        // Bấm tab Live & Video dưới đáy -> CHẶN
        assertTrue(
            ContentBlocker.isShopeeShortVideoSignal(
                labels = listOf("Khám phá", "Đang theo dõi", "Home", "Live & Video"),
                hasRightEdgeShare = false,
                hasAlignedCounterAboveShare = false,
                hasShopeeVideoTabSelected = true
            )
        )
        // Mở video từ thẻ SHOPEE VIDEO trên Trang chủ (có cột Chia sẻ + bộ đếm bên phải) -> CHẶN
        assertTrue(
            ContentBlocker.isShopeeShortVideoSignal(
                labels = listOf("Dành cho bạn", "Chia sẻ", "1,5k"),
                hasRightEdgeShare = true,
                hasAlignedCounterAboveShare = true,
                hasShopeeVideoTabSelected = false
            )
        )
    }

    @Test
    fun facebookReels_matchesNewVerticalLayoutAndProtectsFeedAndComments() {
        // Số đếm có dấu chấm hàng nghìn theo định dạng Việt Nam trên Facebook (7.036, 25.876, 1.234.567)
        assertTrue(ContentBlocker.isCompactCounterLabel("7.036"))
        assertTrue(ContentBlocker.isCompactCounterLabel("25.876"))
        assertTrue(ContentBlocker.isCompactCounterLabel("1.234"))
        assertTrue(ContentBlocker.isCompactCounterLabel("5.007"))
        assertTrue(ContentBlocker.isCompactCounterLabel("1.233"))
        assertTrue(ContentBlocker.isCompactCounterLabel("1.234.567"))
        assertTrue(ContentBlocker.isCompactCounterLabel("2,5 triệu"))
        assertFalse(ContentBlocker.isCompactCounterLabel("0:42"))
        assertFalse(ContentBlocker.isCompactCounterLabel("1/1"))
        assertFalse(ContentBlocker.isCompactCounterLabel("16.000đ"))

        // Phân loại nhãn hành động cột phải Reels
        assertEquals("like", ContentBlocker.classifyFacebookReelAction("Thích"))
        assertEquals("like", ContentBlocker.classifyFacebookReelAction("7.036 lượt thích"))
        assertEquals("like", ContentBlocker.classifyFacebookReelAction("25.876 cảm xúc"))
        assertEquals("comment", ContentBlocker.classifyFacebookReelAction("Bình luận"))
        assertEquals("comment", ContentBlocker.classifyFacebookReelAction("47 bình luận"))
        assertEquals("share", ContentBlocker.classifyFacebookReelAction("Chia sẻ"))
        assertEquals("share", ContentBlocker.classifyFacebookReelAction("1.234 lượt chia sẻ"))
        assertEquals("save", ContentBlocker.classifyFacebookReelAction("Lưu"))
        assertEquals("save", ContentBlocker.classifyFacebookReelAction("5.007 lượt lưu"))
        assertNull(ContentBlocker.classifyFacebookReelAction("Lưu ý khi xem phim này"))
        assertNull(ContentBlocker.classifyFacebookReelAction("Ta thích cô ấy lắm luôn"))

        val w = 1080
        val h = 2400

        // Ảnh 1 (tab Reels/Video trên cùng): cột dọc phải chỉ lộ 4 số đếm (7.036, 47, 1.234, 5.007), không có chữ "Reels"
        val shot1CountersOnly = listOf(
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 1560f, isCounter = true, actionType = null),
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 1760f, isCounter = true, actionType = null),
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 1960f, isCounter = true, actionType = null),
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 2160f, isCounter = true, actionType = null)
        )
        val shot1Signal = ContentBlocker.computeFacebookRightRailSignal(shot1CountersOnly, w, h)
        assertEquals(4, shot1Signal.alignedCounterCount)
        assertTrue(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("facebook", "Toàn màn hình", "Lâm Review Phim AI", "New for you • 1/1", "xem thêm"),
                rightRailSignal = shot1Signal
            )
        )

        // Ảnh 2 (trình phát toàn màn hình): chỉ cần nhãn hành động dọc phải (Thích / Bình luận / Chia sẻ / Lưu) cũng CHẶN
        val shot2ActionsOnly = listOf(
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 1400f, isCounter = false, actionType = "like"),
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 1600f, isCounter = false, actionType = "comment"),
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 1800f, isCounter = false, actionType = "share"),
            ContentBlocker.FacebookRailNode(centerX = 1000f, centerY = 2000f, isCounter = false, actionType = "save")
        )
        val shot2Signal = ContentBlocker.computeFacebookRightRailSignal(shot2ActionsOnly, w, h)
        assertEquals(4, shot2Signal.alignedActionTypes.size)
        assertTrue(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("V79 Yêu Sử Việt Nam", "Theo dõi", "TIẾP THEO: Dấu chấm cảm • 0:42"),
                rightRailSignal = shot2Signal
            )
        )

        // Trường hợp chỉ còn 2 số đếm dọc phải nhưng có nhãn phụ đặc trưng "Toàn màn hình" -> CHẶN
        val partialSignal = ContentBlocker.computeFacebookRightRailSignal(shot1CountersOnly.take(2), w, h)
        assertTrue(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("Toàn màn hình"),
                rightRailSignal = partialSignal
            )
        )

        // News Feed thường (2 bài viết đều chỉ có nút Chia sẻ bên phải, cùng 1 actionType) -> KHÔNG chặn nhầm
        val feedShareOnly = listOf(
            ContentBlocker.FacebookRailNode(centerX = 950f, centerY = 1100f, isCounter = false, actionType = "share"),
            ContentBlocker.FacebookRailNode(centerX = 950f, centerY = 1900f, isCounter = false, actionType = "share")
        )
        val feedSignal = ContentBlocker.computeFacebookRightRailSignal(feedShareOnly, w, h)
        assertFalse(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("Theo dõi", "xem thêm"),
                rightRailSignal = feedSignal
            )
        )

        // Mở Reels trực tiếp từ Trang chủ (nền vẫn còn "Bạn đang nghĩ gì?" hoặc đáy có "Viết bình luận...")
        // nhưng rõ cột dọc 4 nút/số đếm bên phải -> VẪN CHẶN
        assertTrue(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("Bạn đang nghĩ gì?", "Toàn màn hình"),
                rightRailSignal = shot1Signal
            )
        )
        assertTrue(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("Viết bình luận..."),
                rightRailSignal = shot2Signal
            )
        )

        // Tín hiệu yếu (chỉ 2 số đếm) kèm guard Bảng tin/Bình luận -> KHÔNG chặn nhầm
        assertFalse(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("Bạn đang nghĩ gì?", "Toàn màn hình"),
                rightRailSignal = partialSignal
            )
        )

        // Đang đứng ở tab Reels đã được chọn -> CHẶN
        assertTrue(
            ContentBlocker.isFacebookReelsSignal(
                viewIds = emptyList(),
                labels = listOf("Reels"),
                hasSelectedReelsTab = true
            )
        )
    }

    @Test
    fun inAppBrowserAndGroupWebRules_matchMessengerSafelyWithoutBlockingNormalChat() {
        assertTrue("com.facebook.orca" in ContentBlocker.IN_APP_BROWSER_PACKAGES)
        assertTrue("com.zing.zalo" in ContentBlocker.IN_APP_BROWSER_PACKAGES)
        assertTrue("com.instagram.android" in ContentBlocker.IN_APP_BROWSER_PACKAGES)
        assertTrue("org.telegram.messenger" in ContentBlocker.IN_APP_BROWSER_PACKAGES)

        val emptyGlobalConfig = ContentBlockConfig()
        assertFalse(ContentBlocker.isMonitoredPackage("com.facebook.orca", emptyGlobalConfig, hasGroupWebRules = false))
        assertTrue(ContentBlocker.isMonitoredPackage("com.facebook.orca", emptyGlobalConfig, hasGroupWebRules = true))
        assertTrue(ContentBlocker.isMonitoredPackage("com.android.chrome", emptyGlobalConfig, hasGroupWebRules = true))

        // Quy tắc "facebook.com" trong nhóm tự động khớp thêm m.facebook.com, fb.com, fb.watch
        assertTrue(ContentBlocker.matchRule("m.facebook.com", "/watch", "facebook.com"))
        assertTrue(ContentBlocker.matchRule("fb.watch", "/abc123", "facebook.com"))
        assertTrue(ContentBlocker.matchRule("fb.com", "", "facebook.com"))
        assertFalse(ContentBlocker.matchRule("example.com", "/facebook.com", "facebook.com"))

        // Trình duyệt trong Messenger: header có domain + cue ("Messenger"/"×"/"Mở ứng dụng"), không có ô nhập chat
        assertTrue(
            ContentBlocker.isInAppBrowserHeaderSignal(
                topBarDomainCandidates = listOf("facebook.com"),
                hasChromeCue = true,
                hasChatComposer = false
            )
        )
        // Màn hình chat bình thường: có ô nhập tin nhắn -> KHÔNG bao giờ chặn nhầm
        assertFalse(
            ContentBlocker.isInAppBrowserHeaderSignal(
                topBarDomainCandidates = listOf("facebook.com"),
                hasChromeCue = true,
                hasChatComposer = true
            )
        )
        // Không có dấu hiệu trình duyệt trong app -> KHÔNG chặn nhầm tên liên hệ kiểu "shop.vn"
        assertFalse(
            ContentBlocker.isInAppBrowserHeaderSignal(
                topBarDomainCandidates = listOf("shop.vn"),
                hasChromeCue = false,
                hasChatComposer = false
            )
        )
    }
}
