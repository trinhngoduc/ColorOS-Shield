using System;
using System.Collections.Generic;
using System.Drawing;
using System.Windows.Forms;
using ColorOSShield.Core;

namespace ColorOSShield.Gui;

internal sealed record UiHideItemSpec(
    string Title,
    string Description,
    Func<GroupContentRules, bool> Getter,
    Action<GroupContentRules, bool> Setter,
    bool IsIndented = false,
    bool IsMasterSidebar = false
);

internal sealed record UiPlatformSectionSpec(
    string Key,
    string Title,
    string Subtitle,
    Color BadgeBack,
    Color BadgeFore,
    string BadgeText,
    List<UiHideItemSpec> Items
);

internal static class UiHideCatalog
{
    public static List<UiPlatformSectionSpec> BuildSections() => new()
    {
        new UiPlatformSectionSpec(
            "youtube",
            "YouTube — Ẩn giao diện gây xao nhãng",
            "Hoạt động như Unhook: giữ nguyên video học tập/công việc, chỉ ẩn các khu vực dễ gây nghiện.",
            Color.FromArgb(255, 235, 238),
            Color.FromArgb(220, 38, 38),
            "YOUTUBE",
            new List<UiHideItemSpec>
            {
                new("Chặn YouTube Shorts", "Ẩn kệ Shorts, nút Shorts và tự thoát khỏi /shorts.",
                    cr => cr.BlockWebYoutubeShorts || cr.BlockYoutubeShorts,
                    (cr, v) => { cr.BlockWebYoutubeShorts = v; cr.BlockYoutubeShorts = v; }),
                new("Ẩn Trang chủ (Home Feed)", "Biến trang chủ thành khoảng trống sạch sẽ, chỉ tìm khi cần.",
                    cr => cr.UiHide.YtHideHomeFeed, (cr, v) => cr.UiHide.YtHideHomeFeed = v),
                new("Ẩn toàn bộ cột bên phải (Video Sidebar)", "Tắt cùng lúc video đề xuất, live chat và danh sách phát khi đang xem.",
                    cr => cr.UiHide.YtHideSidebar, (cr, v) => cr.UiHide.YtHideSidebar = v, IsMasterSidebar: true),
                new("Ẩn Video đề xuất (Recommended)", "Không hiện danh sách video liên quan bên cạnh.",
                    cr => cr.UiHide.YtHideRecommended, (cr, v) => cr.UiHide.YtHideRecommended = v, IsIndented: true),
                new("Ẩn Live Chat", "Ẩn khung trò chuyện trực tiếp khi xem livestream.",
                    cr => cr.UiHide.YtHideLiveChat, (cr, v) => cr.UiHide.YtHideLiveChat = v, IsIndented: true),
                new("Ẩn Danh sách phát bên cạnh (Playlist)", "Thu gọn bảng playlist ở cột phải.",
                    cr => cr.UiHide.YtHidePlaylists, (cr, v) => cr.UiHide.YtHidePlaylists = v, IsIndented: true),
                new("Ẩn lưới video cuối màn hình (End Screen Feed)", "Không tự gợi ý hàng loạt video khi xem xong.",
                    cr => cr.UiHide.YtHideEndScreenFeed, (cr, v) => cr.UiHide.YtHideEndScreenFeed = v),
                new("Ẩn thẻ gợi ý nổi trên video (End Screen Cards)", "Ẩn popup thẻ chữ (i) và ô video đè lên khung phát.",
                    cr => cr.UiHide.YtHideEndScreenCards, (cr, v) => cr.UiHide.YtHideEndScreenCards = v),
                new("Ẩn Bình luận (Comments)", "Tập trung hoàn toàn vào nội dung video.",
                    cr => cr.UiHide.YtHideComments, (cr, v) => cr.UiHide.YtHideComments = v),
                new("Ẩn Danh sách phối (Mixes)", "Ẩn các playlist nhạc/video tự tạo vô tận.",
                    cr => cr.UiHide.YtHideMixes, (cr, v) => cr.UiHide.YtHideMixes = v),
                new("Ẩn mục Khám phá / Thịnh hành", "Ẩn tab Trending và Explore ở thanh menu trái.",
                    cr => cr.UiHide.YtHideExplore, (cr, v) => cr.UiHide.YtHideExplore = v),
                new("Ẩn toàn bộ Kênh đăng ký (danh sách + feed)", "Ẩn nút Kênh đăng ký, cả danh sách kênh bên trái và trang /feed/subscriptions.",
                    cr => cr.UiHide.YtHideSubscriptions, (cr, v) => cr.UiHide.YtHideSubscriptions = v),
                new("Ẩn mục Bạn (giữ lại Danh sách phát)", "Ẩn Lịch sử, Xem sau, Video đã thích... ở thanh menu trái nhưng giữ lại Danh sách phát.",
                    cr => cr.UiHide.YtHideYouSection, (cr, v) => cr.UiHide.YtHideYouSection = v),
                new("Ẩn mục Khác (Dịch vụ khác của YouTube)", "Ẩn khối Khác / Khám phá mở rộng ở cuối thanh menu trái.",
                    cr => cr.UiHide.YtHideMoreSection, (cr, v) => cr.UiHide.YtHideMoreSection = v)
            }
        ),
        new UiPlatformSectionSpec(
            "facebook",
            "Facebook — Tách lọc bảng tin & Reels",
            "Giữ Messenger / nhóm học tập nhưng tắt sạch bảng tin, Reels, Stories và gợi ý gây mất tập trung.",
            Color.FromArgb(232, 240, 254),
            Color.FromArgb(29, 78, 216),
            "FACEBOOK",
            new List<UiHideItemSpec>
            {
                new("Chặn toàn trang Facebook", "Khóa hẳn facebook.com, fb.com, fb.watch trên trình duyệt & hosts.",
                    cr => cr.BlockWebFacebook, (cr, v) => cr.BlockWebFacebook = v),
                new("Ẩn Facebook Reels", "Ẩn nút Reels và tự thoát khi mở /reel hoặc /reels.",
                    cr => cr.BlockFacebookReels, (cr, v) => cr.BlockFacebookReels = v),
                new("Ẩn Bảng tin chính (News Feed)", "Ẩn luồng bài đăng vô tận ở trang chủ.",
                    cr => cr.UiHide.FbHideNewsFeed, (cr, v) => cr.UiHide.FbHideNewsFeed = v),
                new("Ẩn Tin (Stories)", "Ẩn khay Stories ở đầu trang Facebook.",
                    cr => cr.UiHide.FbHideStories, (cr, v) => cr.UiHide.FbHideStories = v),
                new("Ẩn Watch / Video", "Ẩn tab Video và tự thoát khỏi /watch.",
                    cr => cr.UiHide.FbHideWatch, (cr, v) => cr.UiHide.FbHideWatch = v),
                new("Ẩn Marketplace", "Ẩn tab mua bán và tự thoát khỏi /marketplace.",
                    cr => cr.UiHide.FbHideMarketplace, (cr, v) => cr.UiHide.FbHideMarketplace = v),
                new("Ẩn Cột bên phải (Right Sidebar)", "Ẩn danh sách liên hệ, sinh nhật và gợi ý bên phải.",
                    cr => cr.UiHide.FbHideRightSidebar, (cr, v) => cr.UiHide.FbHideRightSidebar = v),
                new("Ẩn bài viết / nhóm gợi ý (Suggested)", "Loại bỏ các bài đề xuất từ trang bạn không theo dõi.",
                    cr => cr.UiHide.FbHideSuggested, (cr, v) => cr.UiHide.FbHideSuggested = v)
            }
        ),
        new UiPlatformSectionSpec(
            "instagram",
            "Instagram — Reels, Feed & Khám phá",
            "Chỉ giữ nhắn tin Direct hoặc hồ sơ khi cần, tắt các luồng lướt vô tận.",
            Color.FromArgb(253, 238, 245),
            Color.FromArgb(190, 24, 93),
            "INSTAGRAM",
            new List<UiHideItemSpec>
            {
                new("Chặn toàn trang Instagram", "Khóa hẳn instagram.com trên trình duyệt & hosts.",
                    cr => cr.BlockWebInstagram, (cr, v) => cr.BlockWebInstagram = v),
                new("Ẩn Instagram Reels", "Ẩn mục Reels và tự thoát khi mở /reel hoặc /reels.",
                    cr => cr.BlockInstagramReels, (cr, v) => cr.BlockInstagramReels = v),
                new("Ẩn Bảng tin chính (Feed)", "Ẩn các bài đăng cuộn ở trang chủ Instagram.",
                    cr => cr.UiHide.IgHideFeed, (cr, v) => cr.UiHide.IgHideFeed = v),
                new("Ẩn Stories", "Ẩn thanh Stories ở phía trên cùng.",
                    cr => cr.UiHide.IgHideStories, (cr, v) => cr.UiHide.IgHideStories = v),
                new("Ẩn Khám phá (Explore)", "Ẩn nút Khám phá và tự thoát khỏi /explore.",
                    cr => cr.UiHide.IgHideExplore, (cr, v) => cr.UiHide.IgHideExplore = v),
                new("Ẩn Gợi ý theo dõi (Suggested)", "Ẩn mục gợi ý tài khoản mới.",
                    cr => cr.UiHide.IgHideSuggested, (cr, v) => cr.UiHide.IgHideSuggested = v)
            }
        ),
        new UiPlatformSectionSpec(
            "tiktok",
            "TikTok — Kiểm soát bảng tin & LIVE",
            "Khóa cả trang hoặc ẩn riêng luồng For You, bình luận và phát trực tiếp.",
            Color.FromArgb(235, 238, 246),
            Color.FromArgb(15, 23, 42),
            "TIKTOK",
            new List<UiHideItemSpec>
            {
                new("Chặn toàn trang TikTok", "Khóa hẳn tiktok.com trên trình duyệt & hosts.",
                    cr => cr.BlockWebTiktok, (cr, v) => cr.BlockWebTiktok = v),
                new("Ẩn luồng Dành cho bạn (For You)", "Ẩn danh sách video đề xuất tự chạy.",
                    cr => cr.UiHide.TtHideForYou, (cr, v) => cr.UiHide.TtHideForYou = v),
                new("Ẩn Thanh điều hướng bên trái", "Ẩn Khám phá, LIVE và các mục lướt phụ.",
                    cr => cr.UiHide.TtHideSidebar, (cr, v) => cr.UiHide.TtHideSidebar = v),
                new("Ẩn Bình luận (Comments)", "Ẩn danh sách bình luận khi mở video.",
                    cr => cr.UiHide.TtHideComments, (cr, v) => cr.UiHide.TtHideComments = v),
                new("Ẩn TikTok LIVE", "Ẩn nút LIVE và tự thoát khỏi trang /live.",
                    cr => cr.UiHide.TtHideLive, (cr, v) => cr.UiHide.TtHideLive = v)
            }
        )
    };

    public static RoundedCard BuildPlatformCard(
        UiPlatformSectionSpec section,
        GroupContentRules rules,
        int cardWidth,
        bool isInsideGroupEditor,
        Func<UiHideItemSpec, bool, bool>? onBeforeToggle,
        Action<UiHideItemSpec, bool>? onAfterToggle,
        Action<UiPlatformSectionSpec, bool>? onBulkToggle)
    {
        var card = new RoundedCard
        {
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Width = cardWidth,
            Padding = new Padding(20, 16, 20, 16),
            Margin = new Padding(0, 0, 0, 14),
            Tag = "uiPlatformCard"
        };

        // Header bar
        var header = new Panel
        {
            Dock = DockStyle.Top,
            Height = 52,
            BackColor = Color.White
        };

        var badge = new StatusPill
        {
            Location = new Point(0, 2),
            SurfaceBack = Color.White,
            UseRoundedRegion = false
        };
        badge.SetBadge(section.BadgeText, section.BadgeBack, section.BadgeFore);

        var lblTitle = new Label
        {
            Text = section.Title,
            Font = UiTheme.CreateFont(10.8f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            UseMnemonic = false,
            AutoSize = true,
            Location = new Point(badge.Right + 10, 4),
            BackColor = Color.White
        };

        var lblSub = new Label
        {
            Text = section.Subtitle,
            Font = UiTheme.CreateFont(8.4f),
            ForeColor = UiTheme.TextMuted,
            UseMnemonic = false,
            AutoSize = true,
            Location = new Point(2, 30),
            BackColor = Color.White
        };

        var btnEnableAll = new PillButton
        {
            Text = "Ẩn hết",
            Size = new Size(76, 28),
            CornerRadius = 8,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.2f, FontStyle.Bold)
        };

        var btnClearAll = new PillButton
        {
            Text = "Bỏ hết",
            Size = new Size(72, 28),
            CornerRadius = 8,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(8.2f, FontStyle.Bold)
        };

        header.Controls.AddRange(new Control[] { badge, lblTitle, lblSub, btnEnableAll, btnClearAll });
        header.SizeChanged += (_, _) =>
        {
            btnClearAll.Location = new Point(Math.Max(300, header.Width - btnClearAll.Width), 2);
            btnEnableAll.Location = new Point(btnClearAll.Left - btnEnableAll.Width - 6, 2);
        };

        var divider = new Panel
        {
            Dock = DockStyle.Top,
            Height = 1,
            BackColor = UiTheme.DividerSoft,
            Margin = new Padding(0, 6, 0, 6)
        };

        var rowsFlow = new FlowLayoutPanel
        {
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            BackColor = Color.White,
            Padding = new Padding(0, 6, 0, 0),
            Tag = "rowsFlow"
        };

        var rowMap = new List<(UiHideItemSpec Spec, ToggleRow Row)>();
        var innerW = Math.Max(320, cardWidth - 42);

        foreach (var spec in section.Items)
        {
            var localSpec = spec;
            ToggleRow? row = null;
            row = new ToggleRow(
                localSpec.Title,
                localSpec.Description,
                localSpec.Getter(rules),
                newVal =>
                {
                    if (onBeforeToggle != null && !onBeforeToggle(localSpec, newVal))
                    {
                        row?.Switch.SetCheckedSilent(!newVal);
                        return;
                    }
                    localSpec.Setter(rules, newVal);
                    if (localSpec.IsMasterSidebar)
                    {
                        foreach (var child in rowMap)
                        {
                            if (child.Spec.IsIndented)
                            {
                                child.Row.Switch.Enabled = !newVal;
                            }
                        }
                    }
                    onAfterToggle?.Invoke(localSpec, newVal);
                },
                indent: localSpec.IsIndented
            )
            {
                Width = innerW,
                Margin = new Padding(0, 0, 0, 2)
            };

            if (localSpec.IsIndented && rules.UiHide.YtHideSidebar)
            {
                row.Switch.Enabled = false;
            }

            rowMap.Add((localSpec, row));
            rowsFlow.Controls.Add(row);
        }

        btnEnableAll.Click += (_, _) =>
        {
            if (onBulkToggle != null)
            {
                onBulkToggle(section, true);
                return;
            }
            foreach (var pair in rowMap)
            {
                pair.Spec.Setter(rules, true);
                pair.Row.Switch.SetCheckedSilent(true);
                if (pair.Spec.IsIndented && section.Key == "youtube")
                {
                    pair.Row.Switch.Enabled = false;
                }
            }
        };

        btnClearAll.Click += (_, _) =>
        {
            if (onBulkToggle != null)
            {
                onBulkToggle(section, false);
                return;
            }
            foreach (var pair in rowMap)
            {
                pair.Spec.Setter(rules, false);
                pair.Row.Switch.SetCheckedSilent(false);
                pair.Row.Switch.Enabled = true;
            }
        };

        // Add bottom-to-top for Dock=Top ordering
        card.Controls.Add(rowsFlow);
        card.Controls.Add(divider);
        card.Controls.Add(header);

        // Compute exact height so WinForms FlowLayoutPanel never clips any row!
        var totalHeight = card.Padding.Vertical + header.Height + divider.Height + 12;
        foreach (var (_, r) in rowMap) totalHeight += r.Height + r.Margin.Vertical;
        card.Height = isInsideGroupEditor ? totalHeight + 2 : totalHeight;

        card.SizeChanged += (_, _) =>
        {
            var rw = Math.Max(300, card.Width - card.Padding.Horizontal - 2);
            rowsFlow.Width = rw;
            foreach (Control c in rowsFlow.Controls) c.Width = rw;
        };

        return card;
    }
}
