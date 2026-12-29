using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Threading;
using System.Windows.Forms;
using ColorOSShield.Core;

namespace ColorOSShield.Gui;

public sealed class MainForm : Form
{
    private readonly Icon _appIcon;
    private readonly NotifyIcon _trayIcon;
    private readonly System.Windows.Forms.Timer _refreshTimer;
    private readonly EventWaitHandle _activateEvent;
    private readonly RegisteredWaitHandle _activateWaitHandle;
    private bool _allowExit;

    // Navigation & viewport
    private readonly Panel _contentViewport = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg };
    private readonly Panel _tabOverview = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, AutoScroll = true, Padding = new Padding(26, 22, 26, 26) };
    private readonly Panel _tabGroups = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, AutoScroll = true, Padding = new Padding(26, 22, 26, 26) };
    private readonly Panel _tabWeb = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, AutoScroll = true, Padding = new Padding(26, 22, 26, 26) };
    private readonly Panel _tabSettings = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, AutoScroll = true, Padding = new Padding(26, 22, 26, 26) };

    private readonly PillButton _navOverview;
    private readonly PillButton _navGroups;
    private readonly PillButton _navWeb;
    private readonly PillButton _navSettings;
    private readonly Label _lblSidebarMeta = new();

    // Overview tab
    private readonly RoundedCard _overviewHero = new();
    private readonly StatusPill _pillHeroStatus = new();
    private readonly Label _lblHeroTitle = new();
    private readonly Label _lblHeroSubtitle = new();
    private readonly PillButton _btnMasterToggle = new();
    private readonly TableLayoutPanel _statsGrid = new();
    private readonly Label _lblStatActiveGroups = new();
    private readonly Label _lblStatBlockedExes = new();
    private readonly Label _lblStatHosts = new();
    private readonly RoundedCard _quickFocusCard = new();
    private readonly ComboBox _cboFocusGroup = new();
    private readonly ComboBox _cboFocusDuration = new();
    private readonly FlowLayoutPanel _overviewCardsFlow = new();
    private readonly Label _lblOverviewEmpty = new();

    // Groups tab
    private readonly Panel _groupsHeader = new();
    private readonly FlowLayoutPanel _groupsCardsFlow = new();
    private readonly Label _lblGroupsEmpty = new();

    // Web & Shorts tab
    private readonly RoundedCard _webGroupBar = new();
    private readonly ComboBox _cboWebGroup = new();
    private readonly RoundedCard _webTogglesCard = new();
    private readonly FlowLayoutPanel _webTogglesFlow = new();
    private readonly RadioButton _rbWebBack = new() { Text = "Tự bấm Back về trang chủ (ưu tiên cả khi Detox)", AutoSize = true };
    private readonly RadioButton _rbWebOverlay = new() { Text = "Hiện màn che thông báo chặn", AutoSize = true };
    private readonly RoundedCard _webCustomCard = new();
    private readonly TextBox _txtQuickWeb = new();
    private readonly ListBox _lbWebRules = new();
    private readonly Label _lblWebFeedback = new();
    private bool _suppressWebEvents;

    // Settings tab
    private readonly TableLayoutPanel _statusTilesGrid = new();
    private readonly Label _lblTileGlobal = new();
    private readonly Label _lblTileNative = new();
    private readonly Label _lblTileDaemon = new();
    private readonly Label _lblTileHosts = new();
    private readonly TextBox _txtExtensionId = new();
    private readonly PillButton _btnToggleTask = new();
    private readonly PillButton _btnToggleDoh = new();
    private readonly RoundedCard _settingsFeedbackCard = new();
    private readonly Label _lblSettingsFeedback = new();

    private ShieldState _state = new();
    private Dictionary<string, List<string>> _appsMap = new(StringComparer.OrdinalIgnoreCase);
    private string _lastCardsSignature = string.Empty;
    private string? _selectedWebGroupId;

    public MainForm()
    {
        Text = "ColorOS Shield";
        Size = new Size(1140, 760);
        MinimumSize = new Size(940, 640);
        StartPosition = FormStartPosition.CenterScreen;
        Font = UiTheme.CreateFont(9.5f);
        BackColor = UiTheme.PageBg;
        ForeColor = UiTheme.TextMain;
        DoubleBuffered = true;

        _appIcon = LoadAppIcon();
        Icon = _appIcon;

        _activateEvent = new EventWaitHandle(false, EventResetMode.AutoReset, Program.ActivateEventName);
        _activateWaitHandle = ThreadPool.RegisterWaitForSingleObject(
            _activateEvent,
            (_, _) =>
            {
                if (!IsDisposed && IsHandleCreated)
                {
                    try { BeginInvoke(RestoreFromTray); } catch { }
                }
            },
            null,
            Timeout.Infinite,
            false
        );

        var rootLayout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 2,
            RowCount = 1,
            Margin = Padding.Empty,
            Padding = Padding.Empty,
            BackColor = UiTheme.PageBg
        };
        rootLayout.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 238));
        rootLayout.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));

        // Obsidian Indigo Sidebar
        var sidebar = new Panel
        {
            Dock = DockStyle.Fill,
            BackColor = UiTheme.SidebarBg,
            Padding = new Padding(16, 22, 16, 18)
        };

        var brandPanel = new Panel { Dock = DockStyle.Top, Height = 64, BackColor = UiTheme.SidebarBg };
        var picLogo = new PictureBox
        {
            Size = new Size(40, 40),
            Location = new Point(2, 6),
            SizeMode = PictureBoxSizeMode.Zoom,
            Image = _appIcon.ToBitmap(),
            BackColor = Color.Transparent
        };
        var lblBrand = new Label
        {
            Text = "ColorOS Shield",
            ForeColor = Color.White,
            Font = UiTheme.CreateFont(11.8f, FontStyle.Bold),
            Location = new Point(50, 5),
            AutoSize = true,
            BackColor = Color.Transparent
        };
        var lblSubBrand = new Label
        {
            Text = "Desktop Focus & Blocker",
            ForeColor = UiTheme.SidebarMuted,
            Font = UiTheme.CreateFont(8.2f),
            Location = new Point(51, 29),
            AutoSize = true,
            BackColor = Color.Transparent
        };
        brandPanel.Controls.AddRange(new Control[] { picLogo, lblBrand, lblSubBrand });

        var navPanel = new FlowLayoutPanel
        {
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            Padding = new Padding(0, 14, 0, 0),
            BackColor = UiTheme.SidebarBg
        };

        _navOverview = CreateNavButton("Tổng quan");
        _navGroups = CreateNavButton("Nhóm chặn app");
        _navWeb = CreateNavButton("Trang web & Shorts");
        _navSettings = CreateNavButton("Cài đặt");
        _navOverview.Click += (_, _) => SwitchTab(0);
        _navGroups.Click += (_, _) => SwitchTab(1);
        _navWeb.Click += (_, _) => SwitchTab(2);
        _navSettings.Click += (_, _) => SwitchTab(3);
        navPanel.Controls.AddRange(new Control[] { _navOverview, _navGroups, _navWeb, _navSettings });

        var sidebarFooter = new RoundedCard
        {
            Dock = DockStyle.Bottom,
            Height = 72,
            CornerRadius = 12,
            FillColor = Color.FromArgb(22, 31, 56),
            BorderColor = Color.FromArgb(39, 51, 86),
            Padding = new Padding(12, 10, 12, 10)
        };
        _lblSidebarMeta.Dock = DockStyle.Fill;
        _lblSidebarMeta.ForeColor = UiTheme.SidebarMuted;
        _lblSidebarMeta.Font = UiTheme.CreateFont(8.3f);
        _lblSidebarMeta.TextAlign = ContentAlignment.MiddleLeft;
        sidebarFooter.Controls.Add(_lblSidebarMeta);

        sidebar.Controls.Add(navPanel);
        sidebar.Controls.Add(brandPanel);
        sidebar.Controls.Add(sidebarFooter);

        BuildOverviewTab();
        BuildGroupsTab();
        BuildWebTab();
        BuildSettingsTab();

        _contentViewport.Controls.AddRange(new Control[] { _tabOverview, _tabGroups, _tabWeb, _tabSettings });
        rootLayout.Controls.Add(sidebar, 0, 0);
        rootLayout.Controls.Add(_contentViewport, 1, 0);
        Controls.Add(rootLayout);

        // Silent System Tray (NO BalloonTip popup spam on close!)
        var trayMenu = new ContextMenuStrip();
        trayMenu.Items.Add("Mở ColorOS Shield", null, (_, _) => RestoreFromTray());
        trayMenu.Items.Add("Xem trạng thái nhanh", null, (_, _) => ShowQuickStatusBalloon());
        trayMenu.Items.Add("Đồng bộ hosts ngay", null, (_, _) => SyncHostsNow(showSuccessDialog: true));
        trayMenu.Items.Add(new ToolStripSeparator());
        trayMenu.Items.Add("Thoát hoàn toàn", null, (_, _) => ExitCompletely());

        _trayIcon = new NotifyIcon
        {
            Icon = _appIcon,
            Text = "ColorOS Shield",
            Visible = true,
            ContextMenuStrip = trayMenu
        };
        _trayIcon.DoubleClick += (_, _) => RestoreFromTray();

        _refreshTimer = new System.Windows.Forms.Timer { Interval = 5000 };
        _refreshTimer.Tick += (_, _) => RefreshAllData(forceRebuildCards: false);
        _refreshTimer.Start();

        _tabOverview.SizeChanged += (_, _) => LayoutResponsiveTabs();
        _tabGroups.SizeChanged += (_, _) => LayoutResponsiveTabs();
        _tabWeb.SizeChanged += (_, _) => LayoutResponsiveTabs();
        _tabSettings.SizeChanged += (_, _) => LayoutResponsiveTabs();

        SwitchTab(0);
        RefreshAllData(forceRebuildCards: true);
        LayoutResponsiveTabs();
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        if (!_allowExit && e.CloseReason == CloseReason.UserClosing)
        {
            e.Cancel = true;
            Hide();
            return;
        }
        _refreshTimer.Stop();
        _activateWaitHandle.Unregister(null);
        _activateEvent.Dispose();
        _trayIcon.Visible = false;
        _trayIcon.Dispose();
        base.OnFormClosing(e);
    }

    private void ExitCompletely()
    {
        _allowExit = true;
        Close();
        Application.Exit();
    }

    private void RestoreFromTray()
    {
        Show();
        if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal;
        BringToFront();
        Activate();
        RefreshAllData(forceRebuildCards: false);
    }

    private void ShowQuickStatusBalloon()
    {
        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        var active = _state.Groups.Count(g => ScheduleEngine.GetActiveRank(g, nowMs) != null);
        var hosts = HostsBlocker.CountManagedHostsDomains();
        _trayIcon.ShowBalloonTip(
            3000,
            "ColorOS Shield",
            $"Nhóm đang chạy: {active}/{_state.Groups.Count}  •  Đang chặn: {hosts} tên miền",
            ToolTipIcon.Info
        );
    }

    private static PillButton CreateNavButton(string text) => new()
    {
        Text = text,
        Size = new Size(206, 42),
        Margin = new Padding(0, 0, 0, 6),
        CornerRadius = 11,
        AlignLeft = true,
        LeftTextPadding = 16,
        SurfaceBack = UiTheme.SidebarBg,
        UseRoundedRegion = true,
        NormalBack = UiTheme.SidebarBg,
        HoverBack = UiTheme.SidebarHover,
        PressedBack = UiTheme.SidebarHover,
        NormalFore = UiTheme.SidebarText,
        Font = UiTheme.CreateFont(9.5f)
    };

    private void SwitchTab(int index)
    {
        _tabOverview.Visible = index == 0;
        _tabGroups.Visible = index == 1;
        _tabWeb.Visible = index == 2;
        _tabSettings.Visible = index == 3;

        StyleNav(_navOverview, index == 0);
        StyleNav(_navGroups, index == 1);
        StyleNav(_navWeb, index == 2);
        StyleNav(_navSettings, index == 3);

        if (index == 2) RefreshWebTab();
        if (index == 3) RefreshRealSystemStatus();
        LayoutResponsiveTabs();
    }

    private static void StyleNav(PillButton btn, bool active)
    {
        btn.NormalBack = active ? UiTheme.SidebarActive : UiTheme.SidebarBg;
        btn.HoverBack = active ? UiTheme.AccentHover : UiTheme.SidebarHover;
        btn.PressedBack = active ? UiTheme.AccentDark : UiTheme.SidebarHover;
        btn.NormalFore = active ? Color.White : UiTheme.SidebarText;
        btn.Font = UiTheme.CreateFont(9.5f, active ? FontStyle.Bold : FontStyle.Regular);
        btn.Invalidate();
    }

    private void BuildOverviewTab()
    {
        var stack = new FlowLayoutPanel
        {
            Name = "overviewStack",
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            BackColor = UiTheme.PageBg
        };

        var header = new Label
        {
            Text = "Tổng quan bảo vệ",
            Font = UiTheme.CreateFont(17f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Margin = new Padding(2, 0, 0, 14)
        };

        // Standalone Desktop Hero Card
        _overviewHero.CornerRadius = 20;
        _overviewHero.GradientStart = UiTheme.HeroStart;
        _overviewHero.GradientMid = UiTheme.HeroCenter;
        _overviewHero.GradientEnd = UiTheme.HeroEnd;
        _overviewHero.BorderColor = Color.FromArgb(65, 75, 130);
        _overviewHero.Height = 168;
        _overviewHero.Margin = new Padding(0, 0, 0, 16);

        _pillHeroStatus.Location = new Point(24, 20);
        _pillHeroStatus.SurfaceBack = UiTheme.HeroCenter;
        _pillHeroStatus.UseRoundedRegion = true;
        _pillHeroStatus.SetBadge("ĐANG BẢO VỆ", Color.FromArgb(46, 42, 114), Color.FromArgb(224, 231, 255), Color.FromArgb(129, 140, 248));

        _lblHeroTitle.Location = new Point(24, 54);
        _lblHeroTitle.AutoSize = true;
        _lblHeroTitle.UseMnemonic = false;
        _lblHeroTitle.ForeColor = Color.White;
        _lblHeroTitle.Font = UiTheme.CreateFont(14.8f, FontStyle.Bold);
        _lblHeroTitle.BackColor = Color.Transparent;

        _lblHeroSubtitle.Location = new Point(24, 84);
        _lblHeroSubtitle.AutoSize = true;
        _lblHeroSubtitle.UseMnemonic = false;
        _lblHeroSubtitle.ForeColor = Color.FromArgb(199, 210, 254);
        _lblHeroSubtitle.Font = UiTheme.CreateFont(9.0f);
        _lblHeroSubtitle.BackColor = Color.Transparent;

        _btnMasterToggle.Text = "Tạm tắt bảo vệ";
        _btnMasterToggle.Location = new Point(24, 114);
        _btnMasterToggle.Size = new Size(148, 36);
        _btnMasterToggle.CornerRadius = 10;
        _btnMasterToggle.SurfaceBack = UiTheme.HeroStart;
        _btnMasterToggle.UseRoundedRegion = true;
        _btnMasterToggle.NormalBack = Color.White;
        _btnMasterToggle.HoverBack = Color.FromArgb(238, 242, 255);
        _btnMasterToggle.PressedBack = Color.FromArgb(224, 231, 255);
        _btnMasterToggle.NormalFore = UiTheme.HeroCenter;
        _btnMasterToggle.Click += (_, _) => ToggleMasterProtection();

        var btnNewGroup = new PillButton
        {
            Text = "+ Tạo nhóm mới",
            Location = new Point(182, 114),
            Size = new Size(142, 36),
            CornerRadius = 10,
            SurfaceBack = UiTheme.HeroCenter,
            UseRoundedRegion = true,
            NormalBack = Color.FromArgb(79, 70, 229),
            HoverBack = Color.FromArgb(99, 102, 241),
            PressedBack = Color.FromArgb(55, 48, 163),
            NormalFore = Color.White,
            BorderColor = Color.FromArgb(129, 140, 248)
        };
        btnNewGroup.Click += (_, _) => CreateNewGroup();

        var btnOpenWeb = new PillButton
        {
            Text = "Chặn web & Shorts",
            Location = new Point(334, 114),
            Size = new Size(154, 36),
            CornerRadius = 10,
            SurfaceBack = UiTheme.HeroCenter,
            UseRoundedRegion = true,
            NormalBack = Color.FromArgb(46, 42, 114),
            HoverBack = Color.FromArgb(67, 56, 202),
            PressedBack = Color.FromArgb(30, 27, 75),
            NormalFore = Color.White,
            BorderColor = Color.FromArgb(129, 140, 248)
        };
        btnOpenWeb.Click += (_, _) => SwitchTab(2);

        var btnSyncHosts = new PillButton
        {
            Text = "Đồng bộ hosts",
            Location = new Point(498, 114),
            Size = new Size(134, 36),
            CornerRadius = 10,
            SurfaceBack = UiTheme.HeroEnd,
            UseRoundedRegion = true,
            NormalBack = Color.FromArgb(46, 42, 114),
            HoverBack = Color.FromArgb(67, 56, 202),
            PressedBack = Color.FromArgb(30, 27, 75),
            NormalFore = Color.White,
            BorderColor = Color.FromArgb(129, 140, 248)
        };
        btnSyncHosts.Click += (_, _) => SyncHostsNow(showSuccessDialog: true);

        _overviewHero.Controls.AddRange(new Control[]
        {
            _pillHeroStatus, _lblHeroTitle, _lblHeroSubtitle,
            _btnMasterToggle, btnNewGroup, btnOpenWeb, btnSyncHosts
        });

        // 3 equal-width Stat Cards
        _statsGrid.ColumnCount = 3;
        _statsGrid.RowCount = 1;
        _statsGrid.Height = 96;
        _statsGrid.Margin = new Padding(0, 0, 0, 16);
        _statsGrid.BackColor = UiTheme.PageBg;
        _statsGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 33.33f));
        _statsGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 33.33f));
        _statsGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 33.34f));

        _statsGrid.Controls.Add(CreateStatCard("Nhóm đang chạy", _lblStatActiveGroups, UiTheme.Accent, new Padding(0, 0, 8, 0)), 0, 0);
        _statsGrid.Controls.Add(CreateStatCard("App Windows (.exe)", _lblStatBlockedExes, UiTheme.Amber, new Padding(6, 0, 6, 0)), 1, 0);
        _statsGrid.Controls.Add(CreateStatCard("Tên miền đang chặn", _lblStatHosts, UiTheme.Rose, new Padding(8, 0, 0, 0)), 2, 0);

        // Quick Focus / Detox card
        _quickFocusCard.Height = 84;
        _quickFocusCard.CornerRadius = 16;
        _quickFocusCard.FillColor = Color.White;
        _quickFocusCard.BorderColor = UiTheme.DividerSoft;
        _quickFocusCard.Margin = new Padding(0, 0, 0, 20);

        var lblFocusTitle = new Label
        {
            Text = "Khóa tập trung nhanh (Detox)",
            Font = UiTheme.CreateFont(10.0f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(20, 12),
            AutoSize = true
        };
        var lblFocusSub = new Label
        {
            Text = "Khóa cứng nhóm đã chọn ngay lập tức — không thể tắt hoặc xóa cho tới khi hết giờ.",
            Font = UiTheme.CreateFont(8.4f),
            ForeColor = UiTheme.TextMuted,
            Location = new Point(20, 34),
            AutoSize = true
        };

        var focusControls = new FlowLayoutPanel
        {
            FlowDirection = FlowDirection.LeftToRight,
            WrapContents = false,
            AutoSize = true,
            Anchor = AnchorStyles.Top | AnchorStyles.Right,
            BackColor = Color.White
        };

        _cboFocusGroup.Width = 180;
        _cboFocusGroup.DropDownStyle = ComboBoxStyle.DropDownList;
        _cboFocusGroup.Margin = new Padding(0, 5, 8, 0);
        _cboFocusGroup.Font = UiTheme.CreateFont(9.0f);

        _cboFocusDuration.Width = 112;
        _cboFocusDuration.DropDownStyle = ComboBoxStyle.DropDownList;
        _cboFocusDuration.Margin = new Padding(0, 5, 8, 0);
        _cboFocusDuration.Font = UiTheme.CreateFont(9.0f);
        _cboFocusDuration.Items.AddRange(new object[] { "30 phút", "1 giờ", "2 giờ", "4 giờ", "1 ngày" });
        _cboFocusDuration.SelectedIndex = 1;

        var btnStartDetox = new PillButton
        {
            Text = "Bắt đầu khóa",
            Size = new Size(118, 34),
            Margin = Padding.Empty,
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = true,
            NormalBack = UiTheme.Rose,
            HoverBack = Color.FromArgb(190, 18, 60),
            PressedBack = Color.FromArgb(159, 18, 57),
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnStartDetox.Click += (_, _) => StartQuickDetox();

        focusControls.Controls.AddRange(new Control[] { _cboFocusGroup, _cboFocusDuration, btnStartDetox });
        _quickFocusCard.Controls.AddRange(new Control[] { lblFocusTitle, lblFocusSub, focusControls });
        _quickFocusCard.SizeChanged += (_, _) =>
        {
            var compact = _quickFocusCard.Width < 790;
            if (compact)
            {
                _quickFocusCard.Height = 108;
                focusControls.Location = new Point(20, 60);
            }
            else
            {
                _quickFocusCard.Height = 76;
                focusControls.Location = new Point(Math.Max(20, _quickFocusCard.Width - focusControls.Width - 20), 21);
            }
        };

        // Group cards section header
        var sectionRow = new Panel { Height = 34, Margin = new Padding(0, 0, 0, 10), BackColor = UiTheme.PageBg };
        var lblSection = new Label
        {
            Text = "Các nhóm bảo vệ",
            Font = UiTheme.CreateFont(12f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Location = new Point(2, 5)
        };
        var btnGoGroups = new PillButton
        {
            Text = "Quản lý nhóm  →",
            Size = new Size(142, 32),
            CornerRadius = 9,
            SurfaceBack = UiTheme.PageBg,
            UseRoundedRegion = true,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnGoGroups.Click += (_, _) => SwitchTab(1);
        sectionRow.Controls.AddRange(new Control[] { lblSection, btnGoGroups });
        sectionRow.SizeChanged += (_, _) => btnGoGroups.Location = new Point(Math.Max(0, sectionRow.Width - btnGoGroups.Width), 1);

        _overviewCardsFlow.FlowDirection = FlowDirection.TopDown;
        _overviewCardsFlow.WrapContents = false;
        _overviewCardsFlow.AutoSize = true;
        _overviewCardsFlow.Margin = Padding.Empty;
        _overviewCardsFlow.BackColor = UiTheme.PageBg;

        _lblOverviewEmpty.Text = "Chưa có nhóm nào. Bấm “+ Tạo nhóm mới” để bắt đầu chặn ứng dụng hoặc web gây xao nhãng.";
        _lblOverviewEmpty.ForeColor = UiTheme.TextMuted;
        _lblOverviewEmpty.Font = UiTheme.CreateFont(9.5f);
        _lblOverviewEmpty.AutoSize = true;
        _lblOverviewEmpty.Padding = new Padding(4, 12, 4, 12);
        _lblOverviewEmpty.Visible = false;

        stack.Controls.AddRange(new Control[]
        {
            header, _overviewHero, _statsGrid, _quickFocusCard, sectionRow, _lblOverviewEmpty, _overviewCardsFlow
        });
        _tabOverview.Controls.Add(stack);
    }

    private void BuildGroupsTab()
    {
        var stack = new FlowLayoutPanel
        {
            Name = "groupsStack",
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            BackColor = UiTheme.PageBg
        };

        _groupsHeader.Height = 46;
        _groupsHeader.Margin = new Padding(0, 0, 0, 14);
        _groupsHeader.BackColor = UiTheme.PageBg;

        var title = new Label
        {
            Text = "Nhóm chặn ứng dụng",
            Font = UiTheme.CreateFont(17f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Location = new Point(2, 6)
        };

        var btnNew = new PillButton
        {
            Text = "+ Tạo nhóm mới",
            Size = new Size(148, 36),
            CornerRadius = 10,
            SurfaceBack = UiTheme.PageBg,
            UseRoundedRegion = true,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White
        };
        btnNew.Click += (_, _) => CreateNewGroup();

        _groupsHeader.Controls.AddRange(new Control[] { title, btnNew });
        _groupsHeader.SizeChanged += (_, _) =>
        {
            btnNew.Location = new Point(Math.Max(220, _groupsHeader.Width - btnNew.Width), 4);
        };

        _groupsCardsFlow.FlowDirection = FlowDirection.TopDown;
        _groupsCardsFlow.WrapContents = false;
        _groupsCardsFlow.AutoSize = true;
        _groupsCardsFlow.Margin = Padding.Empty;
        _groupsCardsFlow.BackColor = UiTheme.PageBg;

        _lblGroupsEmpty.Text = "Chưa có nhóm nào. Bấm “+ Tạo nhóm mới” để chọn ứng dụng Windows và đặt lịch giờ.";
        _lblGroupsEmpty.ForeColor = UiTheme.TextMuted;
        _lblGroupsEmpty.AutoSize = true;
        _lblGroupsEmpty.Padding = new Padding(4, 16, 4, 16);
        _lblGroupsEmpty.Visible = false;

        stack.Controls.AddRange(new Control[] { _groupsHeader, _lblGroupsEmpty, _groupsCardsFlow });
        _tabGroups.Controls.Add(stack);
    }

    private void BuildWebTab()
    {
        var stack = new FlowLayoutPanel
        {
            Name = "webStack",
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            BackColor = UiTheme.PageBg
        };

        var title = new Label
        {
            Text = "Trang web & Shorts",
            Font = UiTheme.CreateFont(17f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Margin = new Padding(2, 0, 0, 14)
        };

        // Group selector bar
        _webGroupBar.Height = 58;
        _webGroupBar.CornerRadius = 14;
        _webGroupBar.FillColor = Color.White;
        _webGroupBar.BorderColor = UiTheme.DividerSoft;
        _webGroupBar.Margin = new Padding(0, 0, 0, 16);

        var lblPick = new Label
        {
            Text = "Áp dụng quy tắc web/Shorts cho nhóm:",
            Font = UiTheme.CreateFont(9.5f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(18, 19),
            AutoSize = true
        };
        _cboWebGroup.Location = new Point(282, 15);
        _cboWebGroup.Size = new Size(260, 28);
        _cboWebGroup.DropDownStyle = ComboBoxStyle.DropDownList;
        _cboWebGroup.Font = UiTheme.CreateFont(9.5f);
        _cboWebGroup.SelectedIndexChanged += (_, _) =>
        {
            if (_suppressWebEvents) return;
            _selectedWebGroupId = (_cboWebGroup.SelectedItem as GroupChoice)?.Id;
            RefreshWebTab();
        };

        var btnNewForWeb = new PillButton
        {
            Text = "+ Nhóm mới",
            Size = new Size(112, 32),
            CornerRadius = 9,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnNewForWeb.Click += (_, _) => CreateNewGroup();
        _webGroupBar.Controls.AddRange(new Control[] { lblPick, _cboWebGroup, btnNewForWeb });
        _webGroupBar.SizeChanged += (_, _) => btnNewForWeb.Location = new Point(Math.Max(556, _webGroupBar.Width - btnNewForWeb.Width - 16), 13);

        // Quick toggle switches card
        _webTogglesCard.AutoSize = true;
        _webTogglesCard.MinimumSize = new Size(600, 320);
        _webTogglesCard.CornerRadius = 16;
        _webTogglesCard.FillColor = Color.White;
        _webTogglesCard.BorderColor = UiTheme.DividerSoft;
        _webTogglesCard.Padding = new Padding(20, 18, 20, 18);
        _webTogglesCard.Margin = new Padding(0, 0, 0, 16);

        var lblTogglesTitle = new Label
        {
            Text = "Chặn nhanh video ngắn & mạng xã hội",
            Font = UiTheme.CreateFont(11.0f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Dock = DockStyle.Top,
            Height = 28
        };

        _webTogglesFlow.FlowDirection = FlowDirection.TopDown;
        _webTogglesFlow.WrapContents = false;
        _webTogglesFlow.AutoSize = true;
        _webTogglesFlow.Dock = DockStyle.Top;
        _webTogglesFlow.BackColor = Color.White;

        var actionPanel = new Panel { Dock = DockStyle.Top, Height = 54, BackColor = Color.White, Padding = new Padding(2, 10, 0, 0) };
        var lblAction = new Label
        {
            Text = "Khi mở trúng Shorts / Reels / web bị chặn:",
            Font = UiTheme.CreateFont(9.2f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(0, 10),
            AutoSize = true
        };
        _rbWebBack.Location = new Point(2, 32);
        _rbWebBack.Font = UiTheme.CreateFont(8.9f);
        _rbWebBack.CheckedChanged += (_, _) => SaveWebActionIfChanged();
        _rbWebOverlay.Location = new Point(340, 32);
        _rbWebOverlay.Font = UiTheme.CreateFont(8.9f);
        _rbWebOverlay.CheckedChanged += (_, _) => SaveWebActionIfChanged();
        actionPanel.Controls.AddRange(new Control[] { lblAction, _rbWebBack, _rbWebOverlay });

        _webTogglesCard.Controls.Add(actionPanel);
        _webTogglesCard.Controls.Add(_webTogglesFlow);
        _webTogglesCard.Controls.Add(lblTogglesTitle);

        // Custom domain blocking card
        _webCustomCard.Height = 326;
        _webCustomCard.CornerRadius = 16;
        _webCustomCard.FillColor = Color.White;
        _webCustomCard.BorderColor = UiTheme.DividerSoft;
        _webCustomCard.Padding = new Padding(20, 18, 20, 18);
        _webCustomCard.Margin = new Padding(0, 0, 0, 12);

        var lblCustomTitle = new Label
        {
            Text = "Danh sách trang web tự thêm",
            Font = UiTheme.CreateFont(11.0f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(20, 16),
            AutoSize = true
        };

        var inputRow = new TableLayoutPanel
        {
            Location = new Point(20, 48),
            Height = 38,
            ColumnCount = 2,
            RowCount = 1,
            BackColor = Color.White
        };
        inputRow.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100f));
        inputRow.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 132f));

        _txtQuickWeb.Dock = DockStyle.Fill;
        _txtQuickWeb.Font = UiTheme.CreateFont(9.6f);
        _txtQuickWeb.BorderStyle = BorderStyle.FixedSingle;
        _txtQuickWeb.Margin = new Padding(0, 4, 10, 4);
        _txtQuickWeb.PlaceholderText = "Nhập tên miền (vd: reddit.com, x.com, youtube.com/shorts)";
        _txtQuickWeb.KeyDown += (_, e) =>
        {
            if (e.KeyCode == Keys.Enter)
            {
                e.SuppressKeyPress = true;
                AddQuickWebRule(_txtQuickWeb.Text);
            }
        };

        var btnAddWeb = new PillButton
        {
            Text = "+ Thêm web",
            Dock = DockStyle.Fill,
            CornerRadius = 9,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White
        };
        btnAddWeb.Click += (_, _) => AddQuickWebRule(_txtQuickWeb.Text);
        inputRow.Controls.Add(_txtQuickWeb, 0, 0);
        inputRow.Controls.Add(btnAddWeb, 1, 0);

        // Quick preset chips
        var presetsFlow = new FlowLayoutPanel
        {
            Location = new Point(18, 94),
            Height = 36,
            WrapContents = true,
            BackColor = Color.White
        };
        var lblPreset = new Label
        {
            Text = "Gợi ý nhanh:",
            AutoSize = true,
            ForeColor = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(8.4f, FontStyle.Bold),
            Padding = new Padding(2, 7, 4, 0)
        };
        presetsFlow.Controls.Add(lblPreset);
        foreach (var preset in new[] { "reddit.com", "x.com", "twitch.tv", "bilibili.com", "netflix.com", "shopee.vn" })
        {
            var p = preset;
            var chip = new PillButton
            {
                Text = "+ " + p,
                Size = new Size(TextRenderer.MeasureText("+ " + p, UiTheme.CreateFont(8.2f, FontStyle.Bold)).Width + 18, 26),
                Margin = new Padding(0, 2, 6, 0),
                CornerRadius = 13,
                NormalBack = UiTheme.AccentSoft,
                HoverBack = UiTheme.DividerSoft,
                PressedBack = UiTheme.DividerStrong,
                NormalFore = UiTheme.AccentDark,
                Font = UiTheme.CreateFont(8.2f, FontStyle.Bold)
            };
            chip.Click += (_, _) => AddQuickWebRule(p);
            presetsFlow.Controls.Add(chip);
        }

        _lbWebRules.Location = new Point(20, 138);
        _lbWebRules.Size = new Size(560, 130);
        _lbWebRules.BorderStyle = BorderStyle.FixedSingle;
        _lbWebRules.Font = new Font("Consolas", 9.6f);

        var btnRemoveWeb = new PillButton
        {
            Text = "Xóa trang đã chọn",
            Location = new Point(20, 276),
            Size = new Size(156, 32),
            CornerRadius = 9,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.6f, FontStyle.Bold)
        };
        btnRemoveWeb.Click += (_, _) => RemoveSelectedWebRule();

        _lblWebFeedback.Location = new Point(190, 282);
        _lblWebFeedback.AutoSize = true;
        _lblWebFeedback.ForeColor = UiTheme.Emerald;
        _lblWebFeedback.Font = UiTheme.CreateFont(8.8f, FontStyle.Bold);

        _webCustomCard.Controls.AddRange(new Control[] { lblCustomTitle, inputRow, presetsFlow, _lbWebRules, btnRemoveWeb, _lblWebFeedback });
        _webCustomCard.SizeChanged += (_, _) =>
        {
            var innerW = Math.Max(320, _webCustomCard.Width - 40);
            inputRow.Width = innerW;
            presetsFlow.Width = innerW + 2;
            _lbWebRules.Width = innerW;
        };

        stack.Controls.AddRange(new Control[] { title, _webGroupBar, _webTogglesCard, _webCustomCard });
        _tabWeb.Controls.Add(stack);
    }

    private void BuildSettingsTab()
    {
        var stack = new FlowLayoutPanel
        {
            Name = "settingsStack",
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            BackColor = UiTheme.PageBg
        };

        var title = new Label
        {
            Text = "Cài đặt hệ thống",
            Font = UiTheme.CreateFont(17f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Margin = new Padding(2, 0, 0, 14)
        };

        // 4 live status tiles
        _statusTilesGrid.ColumnCount = 4;
        _statusTilesGrid.RowCount = 1;
        _statusTilesGrid.Height = 86;
        _statusTilesGrid.Margin = new Padding(0, 0, 0, 16);
        _statusTilesGrid.BackColor = UiTheme.PageBg;
        _statusTilesGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 25f));
        _statusTilesGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 25f));
        _statusTilesGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 25f));
        _statusTilesGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 25f));
        _statusTilesGrid.Controls.Add(CreateMiniStatusTile("Bảo vệ chung", _lblTileGlobal, new Padding(0, 0, 6, 0)), 0, 0);
        _statusTilesGrid.Controls.Add(CreateMiniStatusTile("Extension", _lblTileNative, new Padding(4, 0, 4, 0)), 1, 0);
        _statusTilesGrid.Controls.Add(CreateMiniStatusTile("Chạy nền", _lblTileDaemon, new Padding(4, 0, 4, 0)), 2, 0);
        _statusTilesGrid.Controls.Add(CreateMiniStatusTile("File hosts", _lblTileHosts, new Padding(6, 0, 0, 0)), 3, 0);

        // Card 1: Browser extension
        var cardExt = new RoundedCard
        {
            Name = "cardExt",
            Height = 196,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(0, 0, 0, 16)
        };
        var lblExtTitle = new Label
        {
            Text = "Tiện ích trình duyệt (Edge / Chrome / Brave / Cốc Cốc)",
            Font = UiTheme.CreateFont(10.8f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Location = new Point(20, 16)
        };
        var lblEdgeGuide = new Label
        {
            Text = "Mở edge://extensions → bật Developer mode → Load unpacked chọn thư mục extension/ →\nbấm Details → bật Allow in InPrivate → dán Extension ID rồi bấm Kết nối:",
            ForeColor = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(8.9f),
            Location = new Point(20, 46),
            AutoSize = true
        };

        var extInputRow = new TableLayoutPanel
        {
            Location = new Point(20, 96),
            Height = 38,
            ColumnCount = 2,
            RowCount = 1,
            BackColor = Color.White
        };
        extInputRow.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100f));
        extInputRow.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 180f));

        _txtExtensionId.Dock = DockStyle.Fill;
        _txtExtensionId.Font = UiTheme.CreateFont(9.6f);
        _txtExtensionId.BorderStyle = BorderStyle.FixedSingle;
        _txtExtensionId.Margin = new Padding(0, 4, 12, 4);
        _txtExtensionId.PlaceholderText = "Dán Extension ID (vd: eloidlodjmiakhchoiagakfmjekalpli)";

        var btnConnectExt = new PillButton
        {
            Text = "Kết nối Extension",
            Dock = DockStyle.Fill,
            CornerRadius = 10,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White
        };
        btnConnectExt.Click += (_, _) => ConnectExtensionHost();
        extInputRow.Controls.Add(_txtExtensionId, 0, 0);
        extInputRow.Controls.Add(btnConnectExt, 1, 0);

        var btnOpenExtDir = new PillButton
        {
            Text = "Mở thư mục extension/",
            Location = new Point(20, 146),
            Size = new Size(192, 34),
            CornerRadius = 9,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnOpenExtDir.Click += (_, _) => OpenExtensionFolder();

        cardExt.Controls.AddRange(new Control[] { lblExtTitle, lblEdgeGuide, extInputRow, btnOpenExtDir });
        cardExt.SizeChanged += (_, _) => extInputRow.Width = Math.Max(260, cardExt.Width - 40);

        // Card 2: Background daemon & Anti-bypass
        var cardSys = new RoundedCard
        {
            Name = "cardSys",
            Height = 160,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(0, 0, 0, 16)
        };
        var lblSysTitle = new Label
        {
            Text = "Dịch vụ nền & Chống lách trên Windows",
            Font = UiTheme.CreateFont(10.8f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Location = new Point(20, 16)
        };
        var lblSysHint = new Label
        {
            Text = "Ứng dụng mở ở chế độ thường (không hiện dấu khiên Admin). Windows chỉ hỏi quyền UAC khi bạn thay đổi cấu hình hệ thống.",
            ForeColor = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(8.6f),
            Location = new Point(20, 42),
            AutoSize = true
        };

        var sysButtonsFlow = new FlowLayoutPanel
        {
            Location = new Point(18, 76),
            AutoSize = true,
            WrapContents = true,
            BackColor = Color.White
        };

        _btnToggleTask.Size = new Size(240, 38);
        _btnToggleTask.Margin = new Padding(2, 0, 10, 8);
        _btnToggleTask.CornerRadius = 10;
        _btnToggleTask.Click += (_, _) => ToggleScheduledTask();

        _btnToggleDoh.Size = new Size(236, 38);
        _btnToggleDoh.Margin = new Padding(0, 0, 10, 8);
        _btnToggleDoh.CornerRadius = 10;
        _btnToggleDoh.Click += (_, _) => ToggleSecureDns();

        var btnShortcut = new PillButton
        {
            Text = "Tạo shortcut Desktop",
            Size = new Size(170, 38),
            Margin = new Padding(0, 0, 0, 8),
            CornerRadius = 10,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark
        };
        btnShortcut.Click += (_, _) => CreateDesktopShortcut();

        sysButtonsFlow.Controls.AddRange(new Control[] { _btnToggleTask, _btnToggleDoh, btnShortcut });
        cardSys.Controls.AddRange(new Control[] { lblSysTitle, lblSysHint, sysButtonsFlow });

        // Card 3: Backup & Restore (optional)
        var cardBackup = new RoundedCard
        {
            Name = "cardBackup",
            Height = 122,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(0, 0, 0, 14)
        };
        var lblBackupTitle = new Label
        {
            Text = "Sao lưu & Khôi phục cấu hình (tùy chọn)",
            Font = UiTheme.CreateFont(10.8f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Location = new Point(20, 16)
        };
        var lblBackupHint = new Label
        {
            Text = "Lưu hoặc khôi phục toàn bộ nhóm chặn ra file JSON để chuyển máy hoặc dự phòng khi cài lại Windows.",
            ForeColor = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(8.6f),
            Location = new Point(20, 42),
            AutoSize = true
        };
        var btnExport = new PillButton
        {
            Text = "Xuất file sao lưu (.json)",
            Location = new Point(20, 72),
            Size = new Size(192, 34),
            CornerRadius = 9,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnExport.Click += (_, _) => ExportBackupJson();

        var btnImport = new PillButton
        {
            Text = "Nhập file sao lưu (.json)",
            Location = new Point(222, 72),
            Size = new Size(192, 34),
            CornerRadius = 9,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnImport.Click += (_, _) => ImportBackupJson();
        cardBackup.Controls.AddRange(new Control[] { lblBackupTitle, lblBackupHint, btnExport, btnImport });

        _settingsFeedbackCard.Height = 46;
        _settingsFeedbackCard.CornerRadius = 12;
        _settingsFeedbackCard.FillColor = UiTheme.EmeraldSoft;
        _settingsFeedbackCard.BorderColor = Color.FromArgb(167, 243, 208);
        _settingsFeedbackCard.Padding = new Padding(16, 0, 16, 0);
        _settingsFeedbackCard.Visible = false;
        _lblSettingsFeedback.Dock = DockStyle.Fill;
        _lblSettingsFeedback.ForeColor = UiTheme.Emerald;
        _lblSettingsFeedback.Font = UiTheme.CreateFont(9.0f, FontStyle.Bold);
        _lblSettingsFeedback.TextAlign = ContentAlignment.MiddleLeft;
        _settingsFeedbackCard.Controls.Add(_lblSettingsFeedback);

        stack.Controls.AddRange(new Control[] { title, _statusTilesGrid, cardExt, cardSys, cardBackup, _settingsFeedbackCard });
        _tabSettings.Controls.Add(stack);
    }

    private void LayoutResponsiveTabs()
    {
        var ovW = Math.Max(640, _tabOverview.ClientSize.Width - _tabOverview.Padding.Horizontal);
        if (_tabOverview.Controls["overviewStack"] is FlowLayoutPanel ovStack)
        {
            ovStack.Width = ovW;
            _overviewHero.Width = ovW;
            _statsGrid.Width = ovW;
            _quickFocusCard.Width = ovW;
            foreach (Control c in ovStack.Controls)
            {
                if (c is Panel p && p != _overviewCardsFlow && p != _statsGrid && p != _quickFocusCard && p != _overviewHero) p.Width = ovW;
            }
            _overviewCardsFlow.Width = ovW;
            foreach (Control card in _overviewCardsFlow.Controls) card.Width = ovW;
        }

        var grpW = Math.Max(640, _tabGroups.ClientSize.Width - _tabGroups.Padding.Horizontal);
        if (_tabGroups.Controls["groupsStack"] is FlowLayoutPanel grpStack)
        {
            grpStack.Width = grpW;
            _groupsHeader.Width = grpW;
            _groupsCardsFlow.Width = grpW;
            foreach (Control card in _groupsCardsFlow.Controls) card.Width = grpW;
        }

        var webW = Math.Max(640, _tabWeb.ClientSize.Width - _tabWeb.Padding.Horizontal);
        if (_tabWeb.Controls["webStack"] is FlowLayoutPanel webStack)
        {
            webStack.Width = webW;
            _webGroupBar.Width = webW;
            _webTogglesCard.Width = webW;
            _webTogglesFlow.Width = Math.Max(300, webW - 40);
            foreach (Control row in _webTogglesFlow.Controls) row.Width = Math.Max(280, webW - 44);
            _webCustomCard.Width = webW;
        }

        var setW = Math.Max(640, _tabSettings.ClientSize.Width - _tabSettings.Padding.Horizontal);
        if (_tabSettings.Controls["settingsStack"] is FlowLayoutPanel setStack)
        {
            setStack.Width = setW;
            _statusTilesGrid.Width = setW;
            if (setStack.Controls["cardExt"] is Control ce) ce.Width = setW;
            if (setStack.Controls["cardSys"] is Control cs) cs.Width = setW;
            if (setStack.Controls["cardBackup"] is Control cb) cb.Width = setW;
            _settingsFeedbackCard.Width = setW;
        }
    }

    private static Panel CreateStatCard(string label, Label valueLabel, Color accent, Padding outerMargin)
    {
        var wrapper = new Panel { Dock = DockStyle.Fill, Padding = outerMargin, BackColor = UiTheme.PageBg };
        var card = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft
        };
        var lblTitle = new Label
        {
            Text = label,
            Location = new Point(18, 14),
            AutoSize = true,
            ForeColor = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(8.9f, FontStyle.Bold)
        };
        valueLabel.Location = new Point(16, 38);
        valueLabel.AutoSize = true;
        valueLabel.ForeColor = accent;
        valueLabel.Font = UiTheme.CreateFont(22f, FontStyle.Bold);
        valueLabel.Text = "0";
        card.Controls.AddRange(new Control[] { lblTitle, valueLabel });
        wrapper.Controls.Add(card);
        return wrapper;
    }

    private static Panel CreateMiniStatusTile(string label, Label valueLabel, Padding outerPadding)
    {
        var wrapper = new Panel { Dock = DockStyle.Fill, Padding = outerPadding, BackColor = UiTheme.PageBg };
        var card = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 14,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft
        };
        var lblTitle = new Label
        {
            Text = label,
            Location = new Point(14, 14),
            AutoSize = true,
            ForeColor = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(8.4f, FontStyle.Bold)
        };
        valueLabel.Location = new Point(14, 38);
        valueLabel.AutoSize = true;
        valueLabel.ForeColor = UiTheme.TextMain;
        valueLabel.Font = UiTheme.CreateFont(10.8f, FontStyle.Bold);
        valueLabel.Text = "—";
        card.Controls.AddRange(new Control[] { lblTitle, valueLabel });
        wrapper.Controls.Add(card);
        return wrapper;
    }

    private sealed record GroupChoice(string Id, string Name)
    {
        public override string ToString() => Name;
    }

    private void RefreshAllData(bool forceRebuildCards)
    {
        try
        {
            _state = BackupStore.LoadState();
            _appsMap = BackupStore.LoadWindowsAppsMap();
        }
        catch (Exception ex)
        {
            _lblHeroSubtitle.Text = $"Lỗi đọc cấu hình: {ex.Message}";
            return;
        }

        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        var activeCount = 0;
        var detoxCount = 0;
        var totalExes = _appsMap.Values.SelectMany(x => x).Distinct(StringComparer.OrdinalIgnoreCase).Count();
        var hostsCount = HostsBlocker.CountManagedHostsDomains();

        foreach (var g in _state.Groups)
        {
            var rank = ScheduleEngine.GetActiveRank(g, nowMs);
            if (rank != null) activeCount++;
            if (rank == 3) detoxCount++;
        }

        if (detoxCount > 0)
        {
            _pillHeroStatus.SetBadge("DETOX ĐANG KHÓA CỨNG", Color.FromArgb(136, 19, 55), Color.FromArgb(255, 228, 230), Color.FromArgb(244, 63, 94));
            _lblHeroTitle.Text = $"{detoxCount} nhóm đang khóa tập trung";
            _btnMasterToggle.Text = "Đang khóa Detox";
        }
        else if (_state.BlockingEnabled)
        {
            _pillHeroStatus.SetBadge("ĐANG BẢO VỆ", Color.FromArgb(46, 42, 114), Color.FromArgb(224, 231, 255), Color.FromArgb(129, 140, 248));
            _lblHeroTitle.Text = activeCount > 0
                ? $"Đang áp dụng {activeCount}/{_state.Groups.Count} nhóm bảo vệ"
                : _state.Groups.Count > 0 ? "Đang canh lịch giờ trên máy tính" : "Sẵn sàng bảo vệ trên Windows";
            _btnMasterToggle.Text = "Tạm tắt bảo vệ";
        }
        else
        {
            _pillHeroStatus.SetBadge("ĐANG TẠM TẮT", Color.FromArgb(51, 65, 85), Color.FromArgb(226, 232, 240));
            _lblHeroTitle.Text = "Bảo vệ toàn cục đang tạm tắt";
            _btnMasterToggle.Text = "Bật bảo vệ ngay";
        }

        _lblHeroSubtitle.Text = $"{totalExes} ứng dụng .exe  •  {hostsCount} tên miền trong hosts  •  Extension {(WindowsPolicyHelper.GetNativeMessagingStatus().Connected ? "đã kết nối" : "chưa kết nối")}";

        _lblStatActiveGroups.Text = activeCount.ToString();
        _lblStatBlockedExes.Text = totalExes.ToString();
        _lblStatHosts.Text = hostsCount.ToString();

        var sig = string.Join("|", _state.Groups.Select(g =>
        {
            var exeList = _appsMap.TryGetValue(g.Id, out var l) ? string.Join(",", l) : "";
            return $"{g.Id}:{g.Name}:{g.Enabled}:{g.ColorKey}:{FormatGroupStatus(g, nowMs)}:{FormatScheduleSummary(g)}:{FormatContentSummary(g)}:{g.ContentRules.Action}:{exeList}";
        })) + $"||GLOBAL={_state.BlockingEnabled}";

        if (forceRebuildCards || sig != _lastCardsSignature)
        {
            _lastCardsSignature = sig;
            RefreshGroupDropdowns();
            RebuildOverviewCards(nowMs);
            RebuildGroupCards(nowMs);
            if (_tabWeb.Visible) RefreshWebTab();
            LayoutResponsiveTabs();
        }

        if (_tabSettings.Visible) RefreshRealSystemStatus();

        var daemonOn = Process.GetProcessesByName("ShieldApp").Length > 0;
        var roleText = IsAdministrator() ? "Administrator" : "Chế độ thường";
        _lblSidebarMeta.Text = $"{roleText}\nNền: {(daemonOn ? "Đang chạy" : "Chưa chạy")}\nCập nhật: {DateTime.Now:HH:mm:ss}";
        _trayIcon.Text = _state.BlockingEnabled ? $"ColorOS Shield ({activeCount} nhóm bật)" : "ColorOS Shield (Tạm tắt)";
    }

    private void RefreshGroupDropdowns()
    {
        var choices = _state.Groups.Select(g => new GroupChoice(g.Id, g.Name)).ToList();

        var prevFocusId = (_cboFocusGroup.SelectedItem as GroupChoice)?.Id;
        _cboFocusGroup.Items.Clear();
        foreach (var c in choices) _cboFocusGroup.Items.Add(c);
        if (choices.Count > 0)
        {
            var idx = choices.FindIndex(c => c.Id == prevFocusId);
            _cboFocusGroup.SelectedIndex = idx >= 0 ? idx : 0;
        }
        _cboFocusGroup.Enabled = choices.Count > 0;

        _suppressWebEvents = true;
        _cboWebGroup.Items.Clear();
        foreach (var c in choices) _cboWebGroup.Items.Add(c);
        if (choices.Count > 0)
        {
            var idx = choices.FindIndex(c => c.Id == _selectedWebGroupId);
            _cboWebGroup.SelectedIndex = idx >= 0 ? idx : 0;
            _selectedWebGroupId = choices[_cboWebGroup.SelectedIndex].Id;
        }
        else
        {
            _selectedWebGroupId = null;
        }
        _cboWebGroup.Enabled = choices.Count > 0;
        _suppressWebEvents = false;
    }

    private void RebuildOverviewCards(long nowMs)
    {
        _overviewCardsFlow.SuspendLayout();
        _overviewCardsFlow.Controls.Clear();
        _lblOverviewEmpty.Visible = _state.Groups.Count == 0;
        foreach (var g in _state.Groups) _overviewCardsFlow.Controls.Add(BuildOverviewGroupCard(g, nowMs));
        _overviewCardsFlow.ResumeLayout();
    }

    private RoundedCard BuildOverviewGroupCard(AppGroup g, long nowMs)
    {
        var accent = UiTheme.GroupAccent(g.ColorKey);
        var exeCount = _appsMap.TryGetValue(g.Id, out var exes) ? exes.Count : 0;
        var card = new RoundedCard
        {
            Width = Math.Max(620, _overviewCardsFlow.Width),
            Height = 90,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            AccentStripeColor = accent,
            AccentStripeWidth = 6,
            Margin = new Padding(0, 0, 0, 10),
            Cursor = Cursors.Hand
        };

        var lblName = new Label
        {
            Text = g.Name,
            UseMnemonic = false,
            Font = UiTheme.CreateFont(11.2f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(22, 16),
            AutoSize = true,
            Cursor = Cursors.Hand
        };
        var pill = CreateGroupStatusPill(g, nowMs);
        pill.Location = new Point(Math.Max(22, card.Width - pill.Width - 20), 16);

        var lblMeta = new Label
        {
            Text = $"Lịch: {FormatScheduleSummary(g)}   •   {exeCount} ứng dụng .exe   •   {(g.ContentRules.Action.Equals("overlay", StringComparison.OrdinalIgnoreCase) ? "Hiện màn che" : "Tự Back")}",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.8f),
            ForeColor = UiTheme.TextMuted,
            Location = new Point(22, 42),
            AutoSize = true,
            Cursor = Cursors.Hand
        };
        var lblContent = new Label
        {
            Text = FormatContentSummary(g),
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.5f, FontStyle.Bold),
            ForeColor = UiTheme.AccentDark,
            Location = new Point(22, 62),
            AutoSize = true,
            Cursor = Cursors.Hand
        };

        EventHandler openEdit = (_, _) => EditGroup(g);
        card.Click += openEdit;
        lblName.Click += openEdit;
        lblMeta.Click += openEdit;
        lblContent.Click += openEdit;
        card.SizeChanged += (_, _) => pill.Location = new Point(Math.Max(22, card.Width - pill.Width - 20), 16);

        card.Controls.AddRange(new Control[] { lblName, pill, lblMeta, lblContent });
        return card;
    }

    private void RebuildGroupCards(long nowMs)
    {
        _groupsCardsFlow.SuspendLayout();
        _groupsCardsFlow.Controls.Clear();
        _lblGroupsEmpty.Visible = _state.Groups.Count == 0;
        foreach (var g in _state.Groups) _groupsCardsFlow.Controls.Add(BuildDetailedGroupCard(g, nowMs));
        _groupsCardsFlow.ResumeLayout();
    }

    private RoundedCard BuildDetailedGroupCard(AppGroup g, long nowMs)
    {
        var accent = UiTheme.GroupAccent(g.ColorKey);
        var exes = _appsMap.TryGetValue(g.Id, out var list) ? list : new List<string>();
        var exeSummary = exes.Count > 0 ? string.Join(", ", exes) : "Chưa chọn ứng dụng nào";

        var card = new RoundedCard
        {
            Width = Math.Max(620, _groupsCardsFlow.Width),
            Height = 148,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            AccentStripeColor = accent,
            AccentStripeWidth = 6,
            Margin = new Padding(0, 0, 0, 12)
        };

        var lblName = new Label
        {
            Text = g.Name,
            UseMnemonic = false,
            Font = UiTheme.CreateFont(12f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(22, 16),
            AutoSize = true
        };
        var pill = CreateGroupStatusPill(g, nowMs);
        pill.Location = new Point(22, 44);

        var lblSchedule = new Label
        {
            Text = $"Lịch: {FormatScheduleSummary(g)}   •   Hành động: {(g.ContentRules.Action.Equals("overlay", StringComparison.OrdinalIgnoreCase) ? "Hiện màn che" : "Tự bấm Back")}",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.8f),
            ForeColor = UiTheme.TextMuted,
            Location = new Point(pill.Right + 12, 48),
            AutoSize = true
        };
        var lblContent = new Label
        {
            Text = $"Web & Shorts: {FormatContentSummary(g)}",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold),
            ForeColor = UiTheme.AccentDark,
            Location = new Point(22, 76),
            AutoSize = true
        };
        var lblExes = new Label
        {
            Text = $"Ứng dụng đã chặn ({exes.Count}): {exeSummary}",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.7f),
            ForeColor = UiTheme.TextMuted,
            Location = new Point(22, 104),
            AutoSize = false,
            Size = new Size(Math.Max(220, card.Width - 44), 22),
            AutoEllipsis = true
        };

        var actions = new FlowLayoutPanel
        {
            FlowDirection = FlowDirection.LeftToRight,
            WrapContents = false,
            AutoSize = true,
            BackColor = Color.White
        };

        var sw = new ToggleSwitch { Margin = new Padding(0, 3, 10, 0) };
        sw.SetCheckedSilent(g.Enabled);
        sw.CheckedChanged += (_, _) =>
        {
            if (sw.Checked == g.Enabled) return;
            if (!sw.Checked && !FrictionDialog.ConfirmSensitiveChange(this, g, $"Tắt nhóm “{g.Name}”"))
            {
                sw.SetCheckedSilent(true);
                return;
            }
            g.Enabled = sw.Checked;
            SaveAllAndRefresh();
        };

        var btnPickApps = new PillButton
        {
            Text = "+ Chọn app",
            Size = new Size(88, 32),
            Margin = new Padding(0, 0, 6, 0),
            CornerRadius = 8,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.5f, FontStyle.Bold)
        };
        btnPickApps.Click += (_, _) => PickAppsForGroup(g);

        var btnEdit = new PillButton
        {
            Text = "Sửa",
            Size = new Size(60, 32),
            Margin = new Padding(0, 0, 6, 0),
            CornerRadius = 8,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(8.5f, FontStyle.Bold)
        };
        btnEdit.Click += (_, _) => EditGroup(g);

        var btnCopy = new PillButton
        {
            Text = "Sao chép",
            Size = new Size(76, 32),
            Margin = new Padding(0, 0, 6, 0),
            CornerRadius = 8,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            Font = UiTheme.CreateFont(8.5f, FontStyle.Bold)
        };
        btnCopy.Click += (_, _) => DuplicateGroup(g);

        var btnDelete = new PillButton
        {
            Text = "Xóa",
            Size = new Size(56, 32),
            Margin = Padding.Empty,
            CornerRadius = 8,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.5f, FontStyle.Bold)
        };
        btnDelete.Click += (_, _) => DeleteGroup(g);

        actions.Controls.AddRange(new Control[] { sw, btnPickApps, btnEdit, btnCopy, btnDelete });
        actions.Location = new Point(Math.Max(22, card.Width - 380), 14);
        card.SizeChanged += (_, _) =>
        {
            actions.Location = new Point(Math.Max(22, card.Width - actions.Width - 18), 14);
            lblExes.Width = Math.Max(220, card.Width - 44);
        };

        card.Controls.AddRange(new Control[] { lblName, pill, lblSchedule, lblContent, lblExes, actions });
        return card;
    }

    private void RefreshWebTab()
    {
        var group = _state.Groups.FirstOrDefault(g => g.Id == _selectedWebGroupId) ?? _state.Groups.FirstOrDefault();
        _webTogglesCard.Enabled = group != null;
        _webCustomCard.Enabled = group != null;

        _webTogglesFlow.SuspendLayout();
        _webTogglesFlow.Controls.Clear();
        _lbWebRules.Items.Clear();

        if (group == null)
        {
            var lblEmpty = new Label { Text = "Hãy tạo ít nhất 1 nhóm để bật/tắt quy tắc chặn trang web và video ngắn.", ForeColor = UiTheme.TextMuted, AutoSize = true, Padding = new Padding(0, 8, 0, 8) };
            _webTogglesFlow.Controls.Add(lblEmpty);
            _webTogglesFlow.ResumeLayout();
            return;
        }

        _selectedWebGroupId = group.Id;
        var rowWidth = Math.Max(300, _webTogglesCard.Width - 44);

        AddWebToggleRow(group, rowWidth, "YouTube Shorts", "Tự động thoát hoặc che trang youtube.com/shorts (không khóa YouTube video dài).", group.ContentRules.BlockWebYoutubeShorts, v => group.ContentRules.BlockWebYoutubeShorts = v);
        AddWebToggleRow(group, rowWidth, "Facebook (toàn trang)", "Chặn facebook.com, fb.com, fb.watch trên cả trình duyệt và file hosts.", group.ContentRules.BlockWebFacebook, v => group.ContentRules.BlockWebFacebook = v);
        AddWebToggleRow(group, rowWidth, "Facebook Reels", "Chỉ chặn mục Reels khi bạn vẫn muốn giữ trang Facebook chính.", group.ContentRules.BlockFacebookReels, v => group.ContentRules.BlockFacebookReels = v);
        AddWebToggleRow(group, rowWidth, "Instagram (toàn trang)", "Chặn instagram.com trên cả trình duyệt và file hosts.", group.ContentRules.BlockWebInstagram, v => group.ContentRules.BlockWebInstagram = v);
        AddWebToggleRow(group, rowWidth, "Instagram Reels", "Chỉ chặn mục Reels khi truy cập Instagram trên web.", group.ContentRules.BlockInstagramReels, v => group.ContentRules.BlockInstagramReels = v);
        AddWebToggleRow(group, rowWidth, "TikTok (toàn trang)", "Chặn tiktok.com trên trình duyệt và file hosts.", group.ContentRules.BlockWebTiktok, v => group.ContentRules.BlockWebTiktok = v);

        _suppressWebEvents = true;
        if (string.Equals(group.ContentRules.Action, "overlay", StringComparison.OrdinalIgnoreCase)) _rbWebOverlay.Checked = true;
        else _rbWebBack.Checked = true;
        _suppressWebEvents = false;

        foreach (var rule in group.BlockedWebRules) _lbWebRules.Items.Add(rule);
        _webTogglesFlow.ResumeLayout();
    }

    private void AddWebToggleRow(AppGroup group, int width, string title, string desc, bool value, Action<bool> setter)
    {
        ToggleRow? row = null;
        row = new ToggleRow(title, desc, value, newVal =>
        {
            if (!newVal && !FrictionDialog.ConfirmSensitiveChange(this, group, $"Tắt “{title}” ở nhóm “{group.Name}”"))
            {
                row?.Switch.SetCheckedSilent(true);
                return;
            }
            setter(newVal);
            SaveAllAndRefresh();
            ShowWebFeedback($"Đã cập nhật “{title}” cho nhóm “{group.Name}”.", isError: false);
        })
        {
            Width = width,
            Margin = new Padding(0, 0, 0, 2)
        };
        _webTogglesFlow.Controls.Add(row);
    }

    private void SaveWebActionIfChanged()
    {
        if (_suppressWebEvents) return;
        var group = _state.Groups.FirstOrDefault(g => g.Id == _selectedWebGroupId);
        if (group == null) return;
        group.ContentRules.Action = _rbWebOverlay.Checked ? "overlay" : "back";
        SaveAllAndRefresh();
        ShowWebFeedback($"Đã đặt hành động: {(group.ContentRules.Action == "overlay" ? "Hiện màn che" : "Tự bấm Back")}.", isError: false);
    }

    private void AddQuickWebRule(string raw)
    {
        var group = _state.Groups.FirstOrDefault(g => g.Id == _selectedWebGroupId);
        if (group == null) return;
        var norm = NormalizeWebRule(raw);
        if (norm == null)
        {
            ShowWebFeedback("Tên miền không hợp lệ (vd: reddit.com hoặc youtube.com/shorts).", isError: true);
            return;
        }
        if (group.BlockedWebRules.Contains(norm, StringComparer.OrdinalIgnoreCase))
        {
            ShowWebFeedback($"“{norm}” đã có trong danh sách của nhóm này.", isError: false);
            return;
        }
        group.BlockedWebRules.Add(norm);
        _txtQuickWeb.Clear();
        SaveAllAndRefresh();
        ShowWebFeedback($"Đã thêm “{norm}” vào nhóm “{group.Name}”.", isError: false);
    }

    private void RemoveSelectedWebRule()
    {
        var group = _state.Groups.FirstOrDefault(g => g.Id == _selectedWebGroupId);
        if (group == null || _lbWebRules.SelectedItem is not string rule) return;
        if (!FrictionDialog.ConfirmSensitiveChange(this, group, $"Xóa trang web “{rule}” khỏi nhóm “{group.Name}”")) return;
        group.BlockedWebRules.RemoveAll(r => string.Equals(r, rule, StringComparison.OrdinalIgnoreCase));
        SaveAllAndRefresh();
        ShowWebFeedback($"Đã xóa “{rule}”.", isError: false);
    }

    private void ShowWebFeedback(string msg, bool isError)
    {
        _lblWebFeedback.ForeColor = isError ? UiTheme.Rose : UiTheme.Emerald;
        _lblWebFeedback.Text = msg;
    }

    private static string? NormalizeWebRule(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return null;
        var s = raw.Trim().ToLowerInvariant();
        if (s.StartsWith("https://")) s = s[8..];
        if (s.StartsWith("http://")) s = s[7..];
        s = s.Split('#')[0].Split('?')[0].TrimEnd('/');
        if (s.StartsWith("www.")) s = s[4..];
        var hostPart = s.Split('/')[0];
        if (hostPart.Length < 4 || !hostPart.Contains('.') || hostPart.StartsWith('.') || hostPart.EndsWith('.') || s.Contains(' '))
            return null;
        return s;
    }

    private void ToggleMasterProtection()
    {
        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        if (_state.BlockingEnabled)
        {
            var strictGroup = ScheduleEngine.FindActiveStrictGroup(_state.Groups, nowMs);
            if (strictGroup != null)
            {
                if (!FrictionDialog.ConfirmSensitiveChange(this, strictGroup, "Tạm tắt bảo vệ toàn cục")) return;
            }
            _state.BlockingEnabled = false;
        }
        else
        {
            _state.BlockingEnabled = true;
        }
        SaveAllAndRefresh();
    }

    private void StartQuickDetox()
    {
        if (_cboFocusGroup.SelectedItem is not GroupChoice choice)
        {
            MessageBox.Show(this, "Hãy tạo ít nhất 1 nhóm trước khi bắt đầu khóa Detox.", "Chưa có nhóm", MessageBoxButtons.OK, MessageBoxIcon.Information);
            return;
        }
        var group = _state.Groups.FirstOrDefault(g => g.Id == choice.Id);
        if (group == null) return;

        var addMs = _cboFocusDuration.SelectedIndex switch
        {
            0 => 30L * 60_000L,
            1 => 60L * 60_000L,
            2 => 2L * 3600_000L,
            3 => 4L * 3600_000L,
            4 => 24L * 3600_000L,
            _ => 60L * 60_000L
        };

        var confirm = MessageBox.Show(
            this,
            $"Khóa cứng nhóm “{group.Name}” trong {_cboFocusDuration.Text}?\nTrong thời gian này bạn không thể tắt, xóa hoặc nới lỏng nhóm.",
            "Xác nhận bật Detox",
            MessageBoxButtons.YesNo,
            MessageBoxIcon.Question
        );
        if (confirm != DialogResult.Yes) return;

        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        group.Enabled = true;
        group.DetoxUntilMs = Math.Max(nowMs, group.DetoxUntilMs) + addMs;
        SaveAllAndRefresh();
    }

    private static StatusPill CreateGroupStatusPill(AppGroup g, long nowMs)
    {
        var pill = new StatusPill();
        var text = FormatGroupStatus(g, nowMs);
        if (ScheduleEngine.IsDetoxActiveNow(g, nowMs)) pill.SetBadge(text, UiTheme.RoseSoft, UiTheme.Rose);
        else if (!g.Enabled) pill.SetBadge(text, UiTheme.SlateSoft, UiTheme.TextMuted);
        else if (ScheduleEngine.GetActiveRank(g, nowMs) == 2) pill.SetBadge(text, UiTheme.AmberSoft, UiTheme.Amber);
        else if (ScheduleEngine.GetActiveRank(g, nowMs) == 1) pill.SetBadge(text, UiTheme.AccentSoft, UiTheme.AccentDark);
        else pill.SetBadge(text, UiTheme.SlateSoft, UiTheme.TextMuted);
        return pill;
    }

    private void CreateNewGroup()
    {
        using var dlg = new GroupEditorDialog(null, null);
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        _state.Groups.Add(dlg.ResultGroup);
        if (dlg.ResultExes.Count > 0) _appsMap[dlg.ResultGroup.Id] = dlg.ResultExes;
        _selectedWebGroupId = dlg.ResultGroup.Id;
        SaveAllAndRefresh();
    }

    private void EditGroup(AppGroup group)
    {
        _appsMap.TryGetValue(group.Id, out var currentExes);
        using var dlg = new GroupEditorDialog(group, currentExes);
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var idx = _state.Groups.FindIndex(g => g.Id == group.Id);
        if (idx >= 0) _state.Groups[idx] = dlg.ResultGroup;
        _appsMap[group.Id] = dlg.ResultExes;
        SaveAllAndRefresh();
    }

    private void DuplicateGroup(AppGroup group)
    {
        _appsMap.TryGetValue(group.Id, out var currentExes);
        using var dlg = new GroupEditorDialog(group, currentExes, isCopy: true);
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        _state.Groups.Add(dlg.ResultGroup);
        if (dlg.ResultExes.Count > 0) _appsMap[dlg.ResultGroup.Id] = dlg.ResultExes;
        SaveAllAndRefresh();
    }

    private void DeleteGroup(AppGroup group)
    {
        if (!FrictionDialog.ConfirmSensitiveChange(this, group, $"Xóa nhóm “{group.Name}”")) return;
        if (MessageBox.Show(this, $"Xác nhận xóa vĩnh viễn nhóm “{group.Name}”?", "Xóa nhóm", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
        _state.Groups.RemoveAll(g => g.Id == group.Id);
        _appsMap.Remove(group.Id);
        SaveAllAndRefresh();
    }

    private void PickAppsForGroup(AppGroup group)
    {
        _appsMap.TryGetValue(group.Id, out var existing);
        using var picker = new AppPickerDialog(existing);
        if (picker.ShowDialog(this) != DialogResult.OK) return;

        var updated = picker.SelectedExes;
        var removed = (existing ?? new List<string>())
            .Where(old => !updated.Any(n => string.Equals(n, old, StringComparison.OrdinalIgnoreCase)))
            .ToList();
        if (removed.Count > 0 && !FrictionDialog.ConfirmSensitiveChange(this, group, $"Gỡ {removed.Count} app khỏi nhóm “{group.Name}”"))
        {
            return;
        }

        _appsMap[group.Id] = updated;
        SaveAllAndRefresh();
    }

    private void SaveAllAndRefresh()
    {
        try
        {
            _state.ImportedAtMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            BackupStore.SaveState(_state);
            BackupStore.SaveWindowsAppsMap(_appsMap);
            RefreshAllData(forceRebuildCards: true);
        }
        catch (UnauthorizedAccessException)
        {
            MessageBox.Show(
                this,
                "Không ghi được vào C:\\ProgramData\\ColorOSShield. Hãy chạy lại publish-install.ps1 bằng quyền Administrator để cấp quyền thư mục dữ liệu.",
                "Thiếu quyền ghi dữ liệu",
                MessageBoxButtons.OK,
                MessageBoxIcon.Warning
            );
        }
    }

    private void ImportBackupJson()
    {
        using var dlg = new OpenFileDialog { Title = "Chọn file sao lưu JSON", Filter = "JSON files (*.json)|*.json|All files (*.*)|*.*" };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var (ok, message) = BackupStore.ImportBackupSafely(dlg.FileName);
        RefreshAllData(forceRebuildCards: true);
        ShowSettingsFeedback(message, isError: !ok);
    }

    private void ExportBackupJson()
    {
        using var dlg = new SaveFileDialog
        {
            Title = "Xuất file sao lưu cấu hình JSON",
            Filter = "JSON files (*.json)|*.json",
            FileName = $"coloros-shield-backup-{DateTime.Now:yyyyMMdd-HHmm}.json"
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var json = BackupStore.ExportAndroidBackupJson(_state);
        File.WriteAllText(dlg.FileName, json);
        ShowSettingsFeedback($"Đã xuất bản sao lưu tại: {dlg.FileName}", isError: false);
    }

    private void OpenExtensionFolder()
    {
        var extDir = FindRepoRelativePath("extension");
        if (extDir != null && Directory.Exists(extDir))
        {
            Process.Start(new ProcessStartInfo("explorer.exe", extDir) { UseShellExecute = true });
            return;
        }
        MessageBox.Show(this, "Không tìm thấy thư mục extension/. Hãy mở edge://extensions và chọn Load unpacked thư mục extension/ trong repo.", "Mở Extension", MessageBoxButtons.OK, MessageBoxIcon.Information);
    }

    private void SyncHostsNow(bool showSuccessDialog)
    {
        try
        {
            if (IsAdministrator())
            {
                var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
                var domains = ScheduleEngine.CollectHostsFileDomains(_state, nowMs);
                var changed = HostsBlocker.SyncHostsFile(domains);
                if (_tabSettings.Visible) RefreshRealSystemStatus();
                if (showSuccessDialog) MessageBox.Show(this, $"Đã đồng bộ file hosts ({domains.Count} tên miền, thay đổi: {(changed ? "Có" : "Không")}).", "Đồng bộ hosts", MessageBoxButtons.OK, MessageBoxIcon.Information);
                return;
            }
            var shieldApp = ResolveShieldAppExePath();
            if (shieldApp == null) { MessageBox.Show(this, "Không tìm thấy ShieldApp.exe.", "Lỗi", MessageBoxButtons.OK, MessageBoxIcon.Error); return; }
            if (RunElevated(shieldApp, "--sync-hosts"))
            {
                RefreshAllData(forceRebuildCards: false);
                if (showSuccessDialog) MessageBox.Show(this, $"Đã đồng bộ file hosts ({HostsBlocker.CountManagedHostsDomains()} tên miền đang chặn).", "Đồng bộ hosts", MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show(this, $"Lỗi đồng bộ hosts: {ex.Message}", "Lỗi", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private void ConnectExtensionHost()
    {
        var extId = _txtExtensionId.Text.Trim();
        if (string.IsNullOrWhiteSpace(extId)) { ShowSettingsFeedback("Vui lòng nhập Extension ID trước khi kết nối.", isError: true); return; }
        var shieldAppExe = ResolveShieldAppExePath();
        if (shieldAppExe == null) { ShowSettingsFeedback("Không tìm thấy ShieldApp.exe.", isError: true); return; }

        var manifestPath = Path.Combine(BackupStore.DataDir, $"{WindowsPolicyHelper.NativeHostName}.json");
        var saved = WindowsPolicyHelper.RegisterNativeMessagingHost(shieldAppExe, extId, manifestPath);
        ShowSettingsFeedback($"Đã kết nối Extension thành công ({saved}). Quay lại edge://extensions bấm Reload 1 lần.", isError: false);
        RefreshRealSystemStatus();
    }

    private void RefreshRealSystemStatus()
    {
        var (nativeConnected, _) = WindowsPolicyHelper.GetNativeMessagingStatus();
        var taskRegistered = IsScheduledTaskRegistered();
        var daemonRunning = Process.GetProcessesByName("ShieldApp").Length > 0;
        var dohDisabled = WindowsPolicyHelper.IsSecureDnsDisabled();
        var hostsCount = HostsBlocker.CountManagedHostsDomains();

        _lblTileGlobal.Text = _state.BlockingEnabled ? "Đang bật" : "Đang tắt";
        _lblTileGlobal.ForeColor = _state.BlockingEnabled ? UiTheme.Emerald : UiTheme.TextMuted;

        _lblTileNative.Text = nativeConnected ? "Đã kết nối" : "Chưa kết nối";
        _lblTileNative.ForeColor = nativeConnected ? UiTheme.Emerald : UiTheme.Amber;

        _lblTileDaemon.Text = daemonRunning ? "Đang chạy nền" : taskRegistered ? "Đã đăng ký" : "Chưa bật";
        _lblTileDaemon.ForeColor = daemonRunning ? UiTheme.Emerald : taskRegistered ? UiTheme.Accent : UiTheme.TextMuted;

        _lblTileHosts.Text = $"{hostsCount} tên miền";
        _lblTileHosts.ForeColor = hostsCount > 0 ? UiTheme.AccentDark : UiTheme.TextMuted;

        _btnToggleTask.Text = taskRegistered ? "Tắt chạy nền (Daemon)" : "Bật chạy nền cùng Windows";
        _btnToggleTask.NormalBack = taskRegistered ? UiTheme.Rose : UiTheme.Accent;
        _btnToggleTask.HoverBack = taskRegistered ? Color.FromArgb(190, 18, 60) : UiTheme.AccentHover;
        _btnToggleTask.PressedBack = taskRegistered ? Color.FromArgb(159, 18, 57) : UiTheme.AccentDark;
        _btnToggleTask.NormalFore = Color.White;
        _btnToggleTask.Invalidate();

        _btnToggleDoh.Text = dohDisabled ? "Khôi phục Secure DNS" : "Tắt Secure DNS (chống lách)";
        _btnToggleDoh.NormalBack = dohDisabled ? UiTheme.AccentSoft : UiTheme.AmberSoft;
        _btnToggleDoh.HoverBack = UiTheme.DividerSoft;
        _btnToggleDoh.PressedBack = UiTheme.DividerStrong;
        _btnToggleDoh.NormalFore = dohDisabled ? UiTheme.AccentDark : UiTheme.Amber;
        _btnToggleDoh.Invalidate();
    }

    private void ToggleScheduledTask()
    {
        if (IsScheduledTaskRegistered())
        {
            if (RunPowerShellMaybeElevated("Unregister-ScheduledTask -TaskName 'ColorOSShieldDaemon' -Confirm:$false"))
                ShowSettingsFeedback("Đã tắt dịch vụ chạy nền cùng Windows.", isError: false);
        }
        else
        {
            var exe = ResolveShieldAppExePath();
            if (exe == null) { ShowSettingsFeedback("Không tìm thấy ShieldApp.exe.", isError: true); return; }
            var escapedExe = exe.Replace("'", "''");
            var workDir = (Path.GetDirectoryName(exe) ?? "").Replace("'", "''");
            var script = $@"
$action = New-ScheduledTaskAction -Execute '{escapedExe}' -Argument '--daemon' -WorkingDirectory '{workDir}'
$t1 = New-ScheduledTaskTrigger -AtLogOn
$t2 = New-ScheduledTaskTrigger -AtStartup
$p = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
$s = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1) -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
Register-ScheduledTask -TaskName 'ColorOSShieldDaemon' -Action $action -Trigger @($t1,$t2) -Principal $p -Settings $s -Force | Out-Null
Start-ScheduledTask -TaskName 'ColorOSShieldDaemon' -ErrorAction SilentlyContinue";
            if (RunPowerShellMaybeElevated(script))
                ShowSettingsFeedback("Đã bật dịch vụ chạy nền cùng Windows.", isError: false);
        }
        RefreshRealSystemStatus();
    }

    private void ToggleSecureDns()
    {
        var shieldApp = ResolveShieldAppExePath();
        var disabling = !WindowsPolicyHelper.IsSecureDnsDisabled();
        if (IsAdministrator())
        {
            if (disabling) WindowsPolicyHelper.DisableSecureDnsBypass();
            else WindowsPolicyHelper.EnableSecureDnsDefault();
            ShowSettingsFeedback(disabling ? "Đã tắt Secure DNS (DoH) trên Chrome, Edge và Brave." : "Đã khôi phục Secure DNS mặc định.", isError: false);
        }
        else if (shieldApp != null && RunElevated(shieldApp, disabling ? "--disable-doh" : "--enable-doh"))
        {
            ShowSettingsFeedback(disabling ? "Đã tắt Secure DNS (DoH) trên Chrome, Edge và Brave." : "Đã khôi phục Secure DNS mặc định.", isError: false);
        }
        RefreshRealSystemStatus();
    }

    private void ShowSettingsFeedback(string message, bool isError)
    {
        _settingsFeedbackCard.FillColor = isError ? UiTheme.RoseSoft : UiTheme.EmeraldSoft;
        _settingsFeedbackCard.BorderColor = isError ? Color.FromArgb(254, 205, 211) : Color.FromArgb(167, 243, 208);
        _lblSettingsFeedback.ForeColor = isError ? UiTheme.Rose : UiTheme.Emerald;
        _lblSettingsFeedback.Text = message;
        _settingsFeedbackCard.Visible = true;
    }

    private void CreateDesktopShortcut()
    {
        try
        {
            var exePath = Environment.ProcessPath ?? Application.ExecutablePath;
            var desktopDir = Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory);
            var lnkPath = Path.Combine(desktopDir, "ColorOS Shield.lnk");
            var icoPath = Path.Combine(AppContext.BaseDirectory, "shield.ico");

            var shellType = Type.GetTypeFromProgID("WScript.Shell") ?? throw new InvalidOperationException("Không khởi tạo được WScript.Shell.");
            dynamic shell = Activator.CreateInstance(shellType)!;
            dynamic shortcut = shell.CreateShortcut(lnkPath);
            shortcut.TargetPath = exePath;
            shortcut.WorkingDirectory = Path.GetDirectoryName(exePath);
            shortcut.Description = "ColorOS Shield — Desktop Focus & Blocker";
            if (File.Exists(icoPath)) shortcut.IconLocation = $"{icoPath},0";
            shortcut.Save();
            Marshal.FinalReleaseComObject(shortcut);
            Marshal.FinalReleaseComObject(shell);

            ShowSettingsFeedback($"Đã tạo shortcut ngoài Desktop: {lnkPath}", isError: false);
        }
        catch (Exception ex)
        {
            ShowSettingsFeedback($"Không tạo được shortcut: {ex.Message}", isError: true);
        }
    }

    private static string FormatGroupStatus(AppGroup g, long nowMs)
    {
        if (ScheduleEngine.IsDetoxActiveNow(g, nowMs)) return $"DETOX ({ScheduleEngine.FormatRemaining(g.DetoxUntilMs - nowMs)})";
        if (!g.Enabled) return "TẮT";
        if (ScheduleEngine.IsPausedNow(g, nowMs)) return "TẠM NGHỈ";
        return ScheduleEngine.GetActiveRank(g, nowMs) switch
        {
            2 => "CHẶN CỨNG",
            1 => "NHẮC NHỞ",
            _ => "NGOÀI GIỜ"
        };
    }

    private static string FormatScheduleSummary(AppGroup g)
    {
        if (!g.Schedule.Enabled) return g.Rules.Mode == "strict" ? "Luôn chặn cứng" : "Luôn nhắc nhở";
        var wins = ScheduleEngine.EffectiveWindows(g.Schedule);
        if (wins.Count == 0) return g.Schedule.OutsideAction;
        return string.Join(", ", wins.Select(w => $"{w.StartHour:00}:{w.StartMinute:00}-{w.EndHour:00}:{w.EndMinute:00}"));
    }

    private static string FormatContentSummary(AppGroup g)
    {
        var tags = new List<string>();
        if (g.ContentRules.BlockYoutubeShorts || g.ContentRules.BlockWebYoutubeShorts) tags.Add("YT Shorts");
        if (g.ContentRules.BlockFacebookReels) tags.Add("FB Reels");
        if (g.ContentRules.BlockInstagramReels) tags.Add("IG Reels");
        if (g.ContentRules.BlockWebFacebook) tags.Add("Facebook");
        if (g.ContentRules.BlockWebInstagram) tags.Add("Instagram");
        if (g.ContentRules.BlockWebTiktok) tags.Add("TikTok");
        if (g.BlockedWebRules.Count > 0) tags.Add($"+{g.BlockedWebRules.Count} web tự thêm");
        return tags.Count > 0 ? string.Join("  •  ", tags) : "Chỉ chặn app";
    }

    private static Icon LoadAppIcon()
    {
        var icoPath = Path.Combine(AppContext.BaseDirectory, "shield.ico");
        if (File.Exists(icoPath)) return new Icon(icoPath);
        return Icon.ExtractAssociatedIcon(Application.ExecutablePath) ?? SystemIcons.Shield;
    }

    private static string? ResolveShieldAppExePath()
    {
        var sameDir = Path.Combine(AppContext.BaseDirectory, "ShieldApp.exe");
        if (File.Exists(sameDir)) return sameDir;
        var sibling = FindRepoRelativePath(Path.Combine("windows", "ShieldApp", "bin", "Release", "net8.0", "ShieldApp.exe"));
        return sibling != null && File.Exists(sibling) ? sibling : null;
    }

    private static string? FindRepoRelativePath(string relativePath)
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        for (var i = 0; i < 7 && dir != null; i++)
        {
            var candidate = Path.Combine(dir.FullName, relativePath);
            if (File.Exists(candidate) || Directory.Exists(candidate)) return candidate;
            dir = dir.Parent;
        }
        return null;
    }

    private static bool IsAdministrator()
    {
        using var identity = WindowsIdentity.GetCurrent();
        return new WindowsPrincipal(identity).IsInRole(WindowsBuiltInRole.Administrator);
    }

    private static bool IsScheduledTaskRegistered()
    {
        try
        {
            var psi = new ProcessStartInfo("schtasks.exe", "/Query /TN ColorOSShieldDaemon")
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true
            };
            using var p = Process.Start(psi);
            p?.WaitForExit(3000);
            return p?.ExitCode == 0;
        }
        catch { return false; }
    }

    private static bool RunElevated(string exePath, string arguments)
    {
        try
        {
            var psi = new ProcessStartInfo(exePath, arguments) { UseShellExecute = true, Verb = "runas", WindowStyle = ProcessWindowStyle.Hidden };
            using var p = Process.Start(psi);
            p?.WaitForExit(15000);
            return p?.ExitCode == 0;
        }
        catch { return false; }
    }

    private static bool RunPowerShellMaybeElevated(string script)
    {
        try
        {
            if (IsAdministrator())
            {
                var psi = new ProcessStartInfo("powershell.exe") { UseShellExecute = false, CreateNoWindow = true };
                psi.ArgumentList.Add("-NoProfile");
                psi.ArgumentList.Add("-ExecutionPolicy");
                psi.ArgumentList.Add("Bypass");
                psi.ArgumentList.Add("-Command");
                psi.ArgumentList.Add(script);
                using var p = Process.Start(psi);
                p?.WaitForExit(15000);
                return p?.ExitCode == 0;
            }
            var encoded = Convert.ToBase64String(System.Text.Encoding.Unicode.GetBytes(script));
            return RunElevated("powershell.exe", $"-NoProfile -ExecutionPolicy Bypass -EncodedCommand {encoded}");
        }
        catch { return false; }
    }
}
