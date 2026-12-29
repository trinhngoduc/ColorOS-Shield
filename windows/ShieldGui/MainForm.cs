using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Windows.Forms;
using ColorOSShield.Core;

namespace ColorOSShield.Gui;

public sealed class MainForm : Form
{
    private readonly Icon _appIcon;
    private readonly NotifyIcon _trayIcon;
    private readonly System.Windows.Forms.Timer _refreshTimer;
    private bool _allowExit;

    private readonly Panel _contentHost = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, Padding = new Padding(22) };
    private readonly Panel _tabOverview = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, AutoScroll = true };
    private readonly Panel _tabGroups = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg };
    private readonly Panel _tabSettings = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, AutoScroll = true };
    private readonly Button _navOverview;
    private readonly Button _navGroups;
    private readonly Button _navSettings;
    private readonly Label _lblSidebarMeta = new();

    // Overview
    private readonly Label _lblProtectionBadge = new();
    private readonly Label _lblOverviewSubtitle = new();
    private readonly Label _lblStatActive = new();
    private readonly Label _lblStatStrict = new();
    private readonly Label _lblStatDetox = new();
    private readonly ListView _lvOverviewGroups = new();

    // Groups
    private readonly DataGridView _dgvGroups = new();
    private readonly Label _lblSelectedGroupTitle = new();
    private readonly Label _lblSelectedGroupInfo = new();
    private readonly ListBox _lbGroupExes = new();
    private readonly Button _btnToggleGroup = new();
    private readonly Button _btnEditGroup = new();
    private readonly Button _btnCopyGroup = new();
    private readonly Button _btnDeleteGroup = new();
    private readonly Button _btnAddExe = new();
    private readonly Button _btnRemoveExe = new();
    private string? _selectedGroupId;

    // Settings
    private readonly TextBox _txtExtensionId = new();
    private readonly Label _lblRealStatus = new();
    private readonly Button _btnToggleTask = new();
    private readonly Button _btnToggleDoh = new();
    private readonly Label _lblSettingsFeedback = new();

    private ShieldState _state = new();
    private Dictionary<string, List<string>> _appsMap = new(StringComparer.OrdinalIgnoreCase);

    public MainForm()
    {
        Text = "ColorOS Shield";
        Size = new Size(1060, 700);
        MinimumSize = new Size(940, 620);
        StartPosition = FormStartPosition.CenterScreen;
        Font = UiTheme.CreateFont(9.5f);
        BackColor = UiTheme.PageBg;
        ForeColor = UiTheme.TextMain;

        _appIcon = LoadAppIcon();
        Icon = _appIcon;

        var rootLayout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 2,
            RowCount = 1,
            Margin = Padding.Empty,
            Padding = Padding.Empty
        };
        rootLayout.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 228));
        rootLayout.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));

        var sidebar = new Panel { Dock = DockStyle.Fill, BackColor = UiTheme.SidebarBg, Padding = new Padding(14, 18, 14, 14) };
        var brandPanel = new Panel { Dock = DockStyle.Top, Height = 58 };
        var picLogo = new PictureBox
        {
            Size = new Size(36, 36),
            Location = new Point(2, 6),
            SizeMode = PictureBoxSizeMode.Zoom,
            Image = _appIcon.ToBitmap()
        };
        var lblBrand = new Label
        {
            Text = "ColorOS Shield",
            ForeColor = Color.White,
            Font = UiTheme.CreateFont(11.5f, FontStyle.Bold),
            Location = new Point(46, 5),
            AutoSize = true
        };
        var lblSubBrand = new Label
        {
            Text = "Windows Companion",
            ForeColor = Color.FromArgb(148, 163, 184),
            Font = UiTheme.CreateFont(8.5f),
            Location = new Point(47, 27),
            AutoSize = true
        };
        brandPanel.Controls.AddRange(new Control[] { picLogo, lblBrand, lblSubBrand });

        _navOverview = CreateNavButton("  Tổng quan", 76);
        _navGroups = CreateNavButton("  Nhóm chặn", 122);
        _navSettings = CreateNavButton("  Cài đặt hệ thống", 168);

        _navOverview.Click += (_, _) => SwitchTab(0);
        _navGroups.Click += (_, _) => SwitchTab(1);
        _navSettings.Click += (_, _) => SwitchTab(2);

        _lblSidebarMeta.Dock = DockStyle.Bottom;
        _lblSidebarMeta.Height = 52;
        _lblSidebarMeta.ForeColor = Color.FromArgb(148, 163, 184);
        _lblSidebarMeta.Font = UiTheme.CreateFont(8.2f);
        _lblSidebarMeta.TextAlign = ContentAlignment.BottomLeft;

        sidebar.Controls.AddRange(new Control[] { _lblSidebarMeta, _navSettings, _navGroups, _navOverview, brandPanel });

        BuildOverviewTab();
        BuildGroupsTab();
        BuildSettingsTab();

        _contentHost.Controls.AddRange(new Control[] { _tabOverview, _tabGroups, _tabSettings });
        rootLayout.Controls.Add(sidebar, 0, 0);
        rootLayout.Controls.Add(_contentHost, 1, 0);
        Controls.Add(rootLayout);

        var trayMenu = new ContextMenuStrip();
        trayMenu.Items.Add("Mở lại ColorOS Shield", null, (_, _) => RestoreFromTray());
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
        _refreshTimer.Tick += (_, _) => RefreshAllData();
        _refreshTimer.Start();

        SwitchTab(0);
        RefreshAllData();
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        if (!_allowExit && e.CloseReason == CloseReason.UserClosing)
        {
            e.Cancel = true;
            Hide();
            _trayIcon.ShowBalloonTip(
                2000,
                "ColorOS Shield",
                "Ứng dụng đang chạy thu gọn ở khay hệ thống. Nhấp đúp để mở lại.",
                ToolTipIcon.Info
            );
            return;
        }
        _refreshTimer.Stop();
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
        Activate();
        RefreshAllData();
    }

    private void ShowQuickStatusBalloon()
    {
        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        var active = _state.Groups.Count(g => ScheduleEngine.GetActiveRank(g, nowMs) != null);
        var detox = _state.Groups.Count(g => ScheduleEngine.IsDetoxActiveNow(g, nowMs));
        var hosts = HostsBlocker.CountManagedHostsDomains();
        _trayIcon.ShowBalloonTip(
            3500,
            "Trạng thái ColorOS Shield",
            $"Nhóm đang chạy: {active}/{_state.Groups.Count}\nĐang Detox: {detox} • Tên miền hosts: {hosts}",
            ToolTipIcon.Info
        );
    }

    private Button CreateNavButton(string text, int top)
    {
        var btn = new Button
        {
            Text = text,
            Location = new Point(0, top),
            Size = new Size(200, 40),
            FlatStyle = FlatStyle.Flat,
            ForeColor = Color.FromArgb(203, 213, 225),
            BackColor = UiTheme.SidebarBg,
            Font = UiTheme.CreateFont(9.8f),
            TextAlign = ContentAlignment.MiddleLeft,
            Cursor = Cursors.Hand
        };
        btn.FlatAppearance.BorderSize = 0;
        btn.FlatAppearance.MouseOverBackColor = UiTheme.SidebarHover;
        return btn;
    }

    private void SwitchTab(int index)
    {
        _tabOverview.Visible = index == 0;
        _tabGroups.Visible = index == 1;
        _tabSettings.Visible = index == 2;

        StyleNav(_navOverview, index == 0);
        StyleNav(_navGroups, index == 1);
        StyleNav(_navSettings, index == 2);

        if (index == 2) RefreshRealSystemStatus();
    }

    private static void StyleNav(Button btn, bool active)
    {
        btn.BackColor = active ? UiTheme.TealDark : UiTheme.SidebarBg;
        btn.ForeColor = active ? Color.White : Color.FromArgb(203, 213, 225);
        btn.Font = UiTheme.CreateFont(9.8f, active ? FontStyle.Bold : FontStyle.Regular);
    }

    private void BuildOverviewTab()
    {
        var title = new Label
        {
            Text = "Tổng quan bảo vệ",
            Font = UiTheme.CreateFont(16f, FontStyle.Bold),
            Location = new Point(0, 0),
            AutoSize = true
        };

        var heroCard = CreateCard(0, 42, 770, 134);
        _lblProtectionBadge.Location = new Point(18, 16);
        _lblProtectionBadge.AutoSize = true;
        _lblProtectionBadge.Padding = new Padding(10, 4, 10, 4);
        _lblProtectionBadge.Font = UiTheme.CreateFont(9.5f, FontStyle.Bold);

        _lblOverviewSubtitle.Location = new Point(18, 52);
        _lblOverviewSubtitle.Size = new Size(734, 22);
        _lblOverviewSubtitle.ForeColor = UiTheme.TextMuted;

        var btnImport = CreateActionButton("Nhập JSON từ Android", UiTheme.TealDark, Color.White, 18, 84, 178);
        btnImport.Click += (_, _) => ImportAndroidJson();

        var btnExport = CreateActionButton("Xuất JSON sang Android", Color.White, UiTheme.TealDark, 204, 84, 182);
        btnExport.FlatAppearance.BorderColor = UiTheme.TealMid;
        btnExport.FlatAppearance.BorderSize = 1;
        btnExport.Click += (_, _) => ExportAndroidJson();

        var btnOpenExt = CreateActionButton("Mở Extension", Color.White, UiTheme.TextMain, 394, 84, 132);
        btnOpenExt.FlatAppearance.BorderColor = UiTheme.CardBorder;
        btnOpenExt.FlatAppearance.BorderSize = 1;
        btnOpenExt.Click += (_, _) => OpenExtensionFolder();

        var btnSyncHosts = CreateActionButton("Đồng bộ hosts ngay", Color.White, UiTheme.TealDark, 534, 84, 168);
        btnSyncHosts.FlatAppearance.BorderColor = UiTheme.TealMid;
        btnSyncHosts.FlatAppearance.BorderSize = 1;
        btnSyncHosts.Click += (_, _) => SyncHostsNow(showSuccessDialog: true);

        heroCard.Controls.AddRange(new Control[]
        {
            _lblProtectionBadge, _lblOverviewSubtitle, btnImport, btnExport, btnOpenExt, btnSyncHosts
        });

        var cardActive = CreateStatCard(0, 190, 246, "Nhóm đang chạy", _lblStatActive, UiTheme.TealDark);
        var cardStrict = CreateStatCard(262, 190, 246, "Đang chặn cứng", _lblStatStrict, Color.FromArgb(180, 83, 9));
        var cardDetox = CreateStatCard(524, 190, 246, "Đang Detox", _lblStatDetox, Color.FromArgb(185, 28, 28));

        var lblListHeader = new Label
        {
            Text = "Trạng thái các nhóm hiện tại",
            Font = UiTheme.CreateFont(11f, FontStyle.Bold),
            Location = new Point(0, 300),
            AutoSize = true
        };

        _lvOverviewGroups.Location = new Point(0, 330);
        _lvOverviewGroups.Size = new Size(770, 260);
        _lvOverviewGroups.View = View.Details;
        _lvOverviewGroups.FullRowSelect = true;
        _lvOverviewGroups.GridLines = true;
        _lvOverviewGroups.BackColor = Color.White;
        _lvOverviewGroups.Columns.Add("Nhóm", 200);
        _lvOverviewGroups.Columns.Add("Trạng thái", 160);
        _lvOverviewGroups.Columns.Add("App .exe", 90);
        _lvOverviewGroups.Columns.Add("Web & Short", 300);

        _tabOverview.Controls.AddRange(new Control[]
        {
            title, heroCard, cardActive, cardStrict, cardDetox, lblListHeader, _lvOverviewGroups
        });
    }

    private void BuildGroupsTab()
    {
        var layout = new TableLayoutPanel { Dock = DockStyle.Fill, RowCount = 3, ColumnCount = 1 };
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 46));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 56));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 44));

        var toolbar = new Panel { Dock = DockStyle.Fill };
        var title = new Label
        {
            Text = "Nhóm chặn",
            Font = UiTheme.CreateFont(15f, FontStyle.Bold),
            Location = new Point(0, 6),
            AutoSize = true
        };

        var btnNew = CreateActionButton("+ Tạo nhóm", UiTheme.TealDark, Color.White, 160, 4, 118);
        btnNew.Click += (_, _) => CreateNewGroup();

        _btnEditGroup.Text = "Sửa";
        ConfigureToolbarButton(_btnEditGroup, 286, 82, UiTheme.TextMain);
        _btnEditGroup.Click += (_, _) => EditSelectedGroup();

        _btnCopyGroup.Text = "Sao chép";
        ConfigureToolbarButton(_btnCopyGroup, 376, 95, UiTheme.TextMain);
        _btnCopyGroup.Click += (_, _) => DuplicateSelectedGroup();

        _btnToggleGroup.Text = "Bật/Tắt";
        ConfigureToolbarButton(_btnToggleGroup, 479, 96, UiTheme.TealDark);
        _btnToggleGroup.Click += (_, _) => ToggleSelectedGroup();

        _btnDeleteGroup.Text = "Xóa nhóm";
        ConfigureToolbarButton(_btnDeleteGroup, 583, 98, Color.FromArgb(185, 28, 28));
        _btnDeleteGroup.Click += (_, _) => DeleteSelectedGroup();

        toolbar.Controls.AddRange(new Control[]
        {
            title, btnNew, _btnEditGroup, _btnCopyGroup, _btnToggleGroup, _btnDeleteGroup
        });

        _dgvGroups.Dock = DockStyle.Fill;
        _dgvGroups.BackgroundColor = Color.White;
        _dgvGroups.BorderStyle = BorderStyle.FixedSingle;
        _dgvGroups.AllowUserToAddRows = false;
        _dgvGroups.AllowUserToDeleteRows = false;
        _dgvGroups.ReadOnly = true;
        _dgvGroups.SelectionMode = DataGridViewSelectionMode.FullRowSelect;
        _dgvGroups.MultiSelect = false;
        _dgvGroups.RowHeadersVisible = false;
        _dgvGroups.AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill;
        _dgvGroups.ColumnHeadersHeight = 34;
        _dgvGroups.RowTemplate.Height = 30;
        _dgvGroups.Columns.Add("Id", "ID");
        _dgvGroups.Columns["Id"]!.Visible = false;
        _dgvGroups.Columns.Add("Name", "Tên nhóm");
        _dgvGroups.Columns.Add("Status", "Trạng thái");
        _dgvGroups.Columns.Add("Schedule", "Lịch giờ");
        _dgvGroups.Columns.Add("Content", "Shorts / Reels / Web");
        _dgvGroups.Columns.Add("Action", "Hành động");
        _dgvGroups.SelectionChanged += (_, _) => OnGroupRowSelected();
        _dgvGroups.CellDoubleClick += (_, _) => EditSelectedGroup();

        var detailCard = new Panel
        {
            Dock = DockStyle.Fill,
            BackColor = Color.White,
            Padding = new Padding(16),
            Margin = new Padding(0, 12, 0, 0)
        };
        detailCard.Paint += DrawCardBorder;

        _lblSelectedGroupTitle.Location = new Point(16, 12);
        _lblSelectedGroupTitle.AutoSize = true;
        _lblSelectedGroupTitle.Font = UiTheme.CreateFont(11.5f, FontStyle.Bold);

        _lblSelectedGroupInfo.Location = new Point(16, 38);
        _lblSelectedGroupInfo.Size = new Size(730, 22);
        _lblSelectedGroupInfo.ForeColor = UiTheme.TextMuted;

        var lblExeTitle = new Label
        {
            Text = "Ứng dụng Windows (.exe) thuộc nhóm này (windows-apps.json — tách biệt với packages Android):",
            Location = new Point(16, 66),
            AutoSize = true,
            Font = UiTheme.CreateFont(9.2f, FontStyle.Bold)
        };

        _lbGroupExes.Location = new Point(16, 90);
        _lbGroupExes.Size = new Size(490, 118);
        _lbGroupExes.Font = new Font("Consolas", 9.5f);

        _btnAddExe.Text = "+ Duyệt thêm .exe...";
        _btnAddExe.Location = new Point(522, 90);
        _btnAddExe.Size = new Size(175, 36);
        _btnAddExe.FlatStyle = FlatStyle.Flat;
        _btnAddExe.FlatAppearance.BorderSize = 0;
        _btnAddExe.BackColor = UiTheme.TealDark;
        _btnAddExe.ForeColor = Color.White;
        _btnAddExe.Font = UiTheme.CreateFont(9.3f, FontStyle.Bold);
        _btnAddExe.Cursor = Cursors.Hand;
        _btnAddExe.Click += (_, _) => AddExeToSelectedGroup();

        _btnRemoveExe.Text = "Xóa .exe đã chọn";
        _btnRemoveExe.Location = new Point(522, 134);
        _btnRemoveExe.Size = new Size(175, 34);
        _btnRemoveExe.FlatStyle = FlatStyle.Flat;
        _btnRemoveExe.FlatAppearance.BorderColor = UiTheme.CardBorder;
        _btnRemoveExe.FlatAppearance.BorderSize = 1;
        _btnRemoveExe.BackColor = Color.White;
        _btnRemoveExe.ForeColor = Color.FromArgb(185, 28, 28);
        _btnRemoveExe.Cursor = Cursors.Hand;
        _btnRemoveExe.Click += (_, _) => RemoveSelectedExeFromGroup();

        detailCard.Controls.AddRange(new Control[]
        {
            _lblSelectedGroupTitle, _lblSelectedGroupInfo, lblExeTitle, _lbGroupExes, _btnAddExe, _btnRemoveExe
        });

        layout.Controls.Add(toolbar, 0, 0);
        layout.Controls.Add(_dgvGroups, 0, 1);
        layout.Controls.Add(detailCard, 0, 2);
        _tabGroups.Controls.Add(layout);
    }

    private void BuildSettingsTab()
    {
        var title = new Label
        {
            Text = "Cài đặt hệ thống & Trình duyệt",
            Font = UiTheme.CreateFont(16f, FontStyle.Bold),
            Location = new Point(0, 0),
            AutoSize = true
        };

        // Real status card
        var cardStatus = CreateCard(0, 40, 770, 88);
        var lblStatusTitle = new Label
        {
            Text = "Trạng thái hệ thống thực tế",
            Font = UiTheme.CreateFont(10.5f, FontStyle.Bold),
            Location = new Point(18, 12),
            AutoSize = true
        };
        _lblRealStatus.Location = new Point(18, 38);
        _lblRealStatus.Size = new Size(734, 42);
        _lblRealStatus.ForeColor = UiTheme.TextMuted;
        cardStatus.Controls.AddRange(new Control[] { lblStatusTitle, _lblRealStatus });

        // Edge + Chrome/Brave/CocCoc Native Messaging card
        var cardExt = CreateCard(0, 140, 770, 186);
        var lblExtTitle = new Label
        {
            Text = "1. Kết nối Microsoft Edge / Chrome / Brave / Cốc Cốc (Native Messaging)",
            Font = UiTheme.CreateFont(10.5f, FontStyle.Bold),
            Location = new Point(18, 14),
            AutoSize = true
        };
        var lblEdgeGuide = new Label
        {
            Text = "Hướng dẫn Edge: mở edge://extensions → bật Developer mode → Load unpacked chọn thư mục extension/ →\n" +
                   "bấm Details → bật Allow in InPrivate → copy Extension ID dán vào ô dưới:",
            ForeColor = UiTheme.TextMuted,
            Location = new Point(18, 42),
            Size = new Size(734, 42)
        };
        _txtExtensionId.Location = new Point(18, 92);
        _txtExtensionId.Size = new Size(490, 28);
        _txtExtensionId.PlaceholderText = "Dán Extension ID (vd: eloidlodjmiakhchoiagakfmjekalpli)";

        var btnConnectExt = CreateActionButton("Kết nối Extension", UiTheme.TealDark, Color.White, 520, 89, 210);
        btnConnectExt.Click += (_, _) => ConnectExtensionHost();

        var btnOpenEdgeExt = CreateActionButton("Mở thư mục extension/", Color.White, UiTheme.TextMain, 18, 134, 210);
        btnOpenEdgeExt.FlatAppearance.BorderColor = UiTheme.CardBorder;
        btnOpenEdgeExt.FlatAppearance.BorderSize = 1;
        btnOpenEdgeExt.Click += (_, _) => OpenExtensionFolder();

        cardExt.Controls.AddRange(new Control[] { lblExtTitle, lblEdgeGuide, _txtExtensionId, btnConnectExt, btnOpenEdgeExt });

        // Daemon + DoH + Shortcut card
        var cardSys = CreateCard(0, 340, 770, 178);
        var lblSysTitle = new Label
        {
            Text = "2. Dịch vụ nền, Secure DNS (DoH) & Tiện ích",
            Font = UiTheme.CreateFont(10.5f, FontStyle.Bold),
            Location = new Point(18, 14),
            AutoSize = true
        };

        _btnToggleTask.Location = new Point(18, 48);
        _btnToggleTask.Size = new Size(340, 38);
        _btnToggleTask.FlatStyle = FlatStyle.Flat;
        _btnToggleTask.FlatAppearance.BorderSize = 0;
        _btnToggleTask.ForeColor = Color.White;
        _btnToggleTask.Font = UiTheme.CreateFont(9.3f, FontStyle.Bold);
        _btnToggleTask.Cursor = Cursors.Hand;
        _btnToggleTask.Click += (_, _) => ToggleScheduledTask();

        _btnToggleDoh.Location = new Point(372, 48);
        _btnToggleDoh.Size = new Size(358, 38);
        _btnToggleDoh.FlatStyle = FlatStyle.Flat;
        _btnToggleDoh.FlatAppearance.BorderSize = 1;
        _btnToggleDoh.Font = UiTheme.CreateFont(9.3f, FontStyle.Bold);
        _btnToggleDoh.Cursor = Cursors.Hand;
        _btnToggleDoh.Click += (_, _) => ToggleSecureDns();

        var btnShortcut = CreateActionButton("Tạo shortcut ngoài Desktop", Color.White, UiTheme.TealDark, 18, 102, 230);
        btnShortcut.FlatAppearance.BorderColor = UiTheme.TealMid;
        btnShortcut.FlatAppearance.BorderSize = 1;
        btnShortcut.Click += (_, _) => CreateDesktopShortcut();

        cardSys.Controls.AddRange(new Control[] { lblSysTitle, _btnToggleTask, _btnToggleDoh, btnShortcut });

        _lblSettingsFeedback.Location = new Point(0, 530);
        _lblSettingsFeedback.Size = new Size(770, 44);
        _lblSettingsFeedback.ForeColor = UiTheme.TealDark;
        _lblSettingsFeedback.Font = UiTheme.CreateFont(9.5f, FontStyle.Bold);

        _tabSettings.Controls.AddRange(new Control[] { title, cardStatus, cardExt, cardSys, _lblSettingsFeedback });
    }

    private static void ConfigureToolbarButton(Button btn, int x, int width, Color fore)
    {
        btn.Location = new Point(x, 4);
        btn.Size = new Size(width, 34);
        btn.FlatStyle = FlatStyle.Flat;
        btn.FlatAppearance.BorderColor = UiTheme.CardBorder;
        btn.FlatAppearance.BorderSize = 1;
        btn.BackColor = Color.White;
        btn.ForeColor = fore;
        btn.Font = UiTheme.CreateFont(9.2f, FontStyle.Bold);
        btn.Cursor = Cursors.Hand;
    }

    private Panel CreateCard(int x, int y, int width, int height)
    {
        var panel = new Panel { Location = new Point(x, y), Size = new Size(width, height), BackColor = Color.White };
        panel.Paint += DrawCardBorder;
        return panel;
    }

    private Panel CreateStatCard(int x, int y, int width, string label, Label valueLabel, Color accent)
    {
        var card = CreateCard(x, y, width, 92);
        var lblTitle = new Label
        {
            Text = label,
            Location = new Point(16, 14),
            AutoSize = true,
            ForeColor = UiTheme.TextMuted,
            Font = UiTheme.CreateFont(9.2f, FontStyle.Bold)
        };
        valueLabel.Location = new Point(14, 38);
        valueLabel.AutoSize = true;
        valueLabel.ForeColor = accent;
        valueLabel.Font = UiTheme.CreateFont(22f, FontStyle.Bold);
        valueLabel.Text = "0";
        card.Controls.AddRange(new Control[] { lblTitle, valueLabel });
        return card;
    }

    private static Button CreateActionButton(string text, Color back, Color fore, int x, int y, int width)
    {
        var btn = new Button
        {
            Text = text,
            Location = new Point(x, y),
            Size = new Size(width, 34),
            FlatStyle = FlatStyle.Flat,
            BackColor = back,
            ForeColor = fore,
            Font = UiTheme.CreateFont(9.2f, FontStyle.Bold),
            Cursor = Cursors.Hand
        };
        btn.FlatAppearance.BorderSize = 0;
        return btn;
    }

    private static void DrawCardBorder(object? sender, PaintEventArgs e)
    {
        if (sender is not Control c) return;
        using var pen = new Pen(UiTheme.CardBorder, 1);
        e.Graphics.DrawRectangle(pen, 0, 0, c.Width - 1, c.Height - 1);
    }

    private void RefreshAllData()
    {
        try
        {
            _state = BackupStore.LoadState();
            _appsMap = BackupStore.LoadWindowsAppsMap();
        }
        catch (Exception ex)
        {
            _lblOverviewSubtitle.Text = $"Lỗi đọc cấu hình: {ex.Message}";
            return;
        }

        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        var activeCount = 0;
        var strictCount = 0;
        var detoxCount = 0;

        foreach (var g in _state.Groups)
        {
            var rank = ScheduleEngine.GetActiveRank(g, nowMs);
            if (rank != null) activeCount++;
            if (rank == 2) strictCount++;
            if (rank == 3) detoxCount++;
        }

        if (detoxCount > 0)
        {
            _lblProtectionBadge.Text = "DETOX ĐANG KHÓA CỨNG";
            _lblProtectionBadge.BackColor = Color.FromArgb(254, 226, 226);
            _lblProtectionBadge.ForeColor = Color.FromArgb(185, 28, 28);
        }
        else if (_state.BlockingEnabled)
        {
            _lblProtectionBadge.Text = "ĐANG BẢO VỆ";
            _lblProtectionBadge.BackColor = UiTheme.TealSoft;
            _lblProtectionBadge.ForeColor = UiTheme.TealDark;
        }
        else
        {
            _lblProtectionBadge.Text = "ĐANG TẠM TẮT";
            _lblProtectionBadge.BackColor = Color.FromArgb(226, 232, 240);
            _lblProtectionBadge.ForeColor = UiTheme.TextMuted;
        }

        var importedText = _state.ImportedAtMs > 0
            ? DateTimeOffset.FromUnixTimeMilliseconds(_state.ImportedAtMs).LocalDateTime.ToString("dd/MM/yyyy HH:mm:ss")
            : "Chưa nhập";
        _lblOverviewSubtitle.Text = $"Dữ liệu: {BackupStore.StateFilePath}  •  Cập nhật: {importedText}";

        _lblStatActive.Text = activeCount.ToString();
        _lblStatStrict.Text = strictCount.ToString();
        _lblStatDetox.Text = detoxCount.ToString();

        _lvOverviewGroups.BeginUpdate();
        _lvOverviewGroups.Items.Clear();
        foreach (var g in _state.Groups)
        {
            var exeCount = _appsMap.TryGetValue(g.Id, out var exes) ? exes.Count : 0;
            var item = new ListViewItem(g.Name);
            item.SubItems.Add(FormatGroupStatus(g, nowMs));
            item.SubItems.Add($"{exeCount} app");
            item.SubItems.Add(FormatContentSummary(g));
            _lvOverviewGroups.Items.Add(item);
        }
        _lvOverviewGroups.EndUpdate();

        RefreshGroupsGrid(nowMs);
        if (_tabSettings.Visible) RefreshRealSystemStatus();

        var roleText = IsAdministrator() ? "Administrator" : "Standard User";
        _lblSidebarMeta.Text = $"Quyền: {roleText}\nLàm mới: {DateTime.Now:HH:mm:ss}";
        _trayIcon.Text = $"ColorOS Shield ({activeCount} nhóm bật)";
    }

    private void RefreshGroupsGrid(long nowMs)
    {
        var previousId = _selectedGroupId;
        _dgvGroups.Rows.Clear();
        foreach (var g in _state.Groups)
        {
            var rowIndex = _dgvGroups.Rows.Add(
                g.Id,
                g.Name,
                FormatGroupStatus(g, nowMs),
                FormatScheduleSummary(g),
                FormatContentSummary(g),
                g.ContentRules.Action.Equals("overlay", StringComparison.OrdinalIgnoreCase) ? "Overlay" : "Back"
            );
            if (g.Id == previousId) _dgvGroups.Rows[rowIndex].Selected = true;
        }

        if (_dgvGroups.SelectedRows.Count == 0 && _dgvGroups.Rows.Count > 0)
        {
            _dgvGroups.Rows[0].Selected = true;
        }
        OnGroupRowSelected();
    }

    private AppGroup? GetSelectedGroup()
    {
        if (string.IsNullOrWhiteSpace(_selectedGroupId)) return null;
        return _state.Groups.FirstOrDefault(g => g.Id == _selectedGroupId);
    }

    private void OnGroupRowSelected()
    {
        if (_dgvGroups.SelectedRows.Count == 0)
        {
            _selectedGroupId = null;
            _lblSelectedGroupTitle.Text = "Chưa có nhóm nào — bấm '+ Tạo nhóm' hoặc 'Nhập JSON từ Android'";
            _lblSelectedGroupInfo.Text = string.Empty;
            _lbGroupExes.Items.Clear();
            _btnEditGroup.Enabled = _btnCopyGroup.Enabled = _btnToggleGroup.Enabled = _btnDeleteGroup.Enabled = false;
            _btnAddExe.Enabled = _btnRemoveExe.Enabled = false;
            return;
        }

        _selectedGroupId = _dgvGroups.SelectedRows[0].Cells["Id"].Value?.ToString();
        var group = GetSelectedGroup();
        if (group == null) return;

        _btnEditGroup.Enabled = _btnCopyGroup.Enabled = _btnToggleGroup.Enabled = _btnDeleteGroup.Enabled = true;
        _btnAddExe.Enabled = _btnRemoveExe.Enabled = true;
        _btnToggleGroup.Text = group.Enabled ? "Tắt nhanh" : "Bật nhanh";

        _lblSelectedGroupTitle.Text = $"{group.Name} (id: {group.Id})";
        _lblSelectedGroupInfo.Text = $"Lịch: {FormatScheduleSummary(group)}  •  Hành động: {group.ContentRules.Action}  •  {FormatContentSummary(group)}";

        _lbGroupExes.Items.Clear();
        if (_appsMap.TryGetValue(group.Id, out var list))
        {
            foreach (var exe in list) _lbGroupExes.Items.Add(exe);
        }
    }

    private void CreateNewGroup()
    {
        using var dlg = new GroupEditorDialog(null, null);
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        _state.Groups.Add(dlg.ResultGroup);
        if (dlg.ResultExes.Count > 0) _appsMap[dlg.ResultGroup.Id] = dlg.ResultExes;
        SaveAllAndRefresh(dlg.ResultGroup.Id);
    }

    private void EditSelectedGroup()
    {
        var group = GetSelectedGroup();
        if (group == null) return;

        _appsMap.TryGetValue(group.Id, out var currentExes);
        using var dlg = new GroupEditorDialog(group, currentExes);
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var idx = _state.Groups.FindIndex(g => g.Id == group.Id);
        if (idx >= 0) _state.Groups[idx] = dlg.ResultGroup;
        _appsMap[group.Id] = dlg.ResultExes;
        SaveAllAndRefresh(group.Id);
    }

    private void DuplicateSelectedGroup()
    {
        var group = GetSelectedGroup();
        if (group == null) return;

        _appsMap.TryGetValue(group.Id, out var currentExes);
        using var dlg = new GroupEditorDialog(group, currentExes, isCopy: true);
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        _state.Groups.Add(dlg.ResultGroup);
        if (dlg.ResultExes.Count > 0) _appsMap[dlg.ResultGroup.Id] = dlg.ResultExes;
        SaveAllAndRefresh(dlg.ResultGroup.Id);
    }

    private void ToggleSelectedGroup()
    {
        var group = GetSelectedGroup();
        if (group == null) return;

        if (group.Enabled && !FrictionDialog.ConfirmSensitiveChange(this, group, $"Tắt nhóm “{group.Name}”"))
        {
            return;
        }

        group.Enabled = !group.Enabled;
        SaveAllAndRefresh(group.Id);
    }

    private void DeleteSelectedGroup()
    {
        var group = GetSelectedGroup();
        if (group == null) return;

        if (!FrictionDialog.ConfirmSensitiveChange(this, group, $"Xóa nhóm “{group.Name}”"))
        {
            return;
        }

        if (MessageBox.Show(this, $"Xác nhận xóa vĩnh viễn nhóm “{group.Name}”?", "Xóa nhóm", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
        {
            return;
        }

        _state.Groups.RemoveAll(g => g.Id == group.Id);
        _appsMap.Remove(group.Id);
        SaveAllAndRefresh(null);
    }

    private void SaveAllAndRefresh(string? selectId)
    {
        _state.ImportedAtMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        BackupStore.SaveState(_state);
        BackupStore.SaveWindowsAppsMap(_appsMap);
        _selectedGroupId = selectId;
        RefreshAllData();
    }

    private void ImportAndroidJson()
    {
        using var dlg = new OpenFileDialog
        {
            Title = "Chọn file sao lưu JSON từ ColorOS Shield (Android)",
            Filter = "JSON files (*.json)|*.json|All files (*.*)|*.*"
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var (ok, message) = BackupStore.ImportBackupSafely(dlg.FileName);
        RefreshAllData();
        MessageBox.Show(this, message, "Nhập cấu hình Android", MessageBoxButtons.OK, ok ? MessageBoxIcon.Information : MessageBoxIcon.Warning);
    }

    private void ExportAndroidJson()
    {
        using var dlg = new SaveFileDialog
        {
            Title = "Xuất file sao lưu JSON v2 cho Android",
            Filter = "JSON files (*.json)|*.json",
            FileName = $"coloros-shield-backup-{DateTime.Now:yyyyMMdd-HHmm}.json"
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var json = BackupStore.ExportAndroidBackupJson(_state);
        File.WriteAllText(dlg.FileName, json);
        MessageBox.Show(this, $"Đã xuất chuẩn Android v2 tại:\n{dlg.FileName}", "Xuất JSON sang Android", MessageBoxButtons.OK, MessageBoxIcon.Information);
    }

    private void OpenExtensionFolder()
    {
        var extDir = FindRepoRelativePath("extension");
        if (extDir != null && Directory.Exists(extDir))
        {
            Process.Start(new ProcessStartInfo("explorer.exe", extDir) { UseShellExecute = true });
            return;
        }
        MessageBox.Show(
            this,
            "Không tìm thấy thư mục extension/. Hãy mở edge://extensions hoặc chrome://extensions và chọn Load unpacked thư mục extension/.",
            "Mở Extension",
            MessageBoxButtons.OK,
            MessageBoxIcon.Information
        );
    }

    private void SyncHostsNow(bool showSuccessDialog)
    {
        try
        {
            var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            var domains = ScheduleEngine.CollectHostsFileDomains(_state, nowMs);
            var changed = HostsBlocker.SyncHostsFile(domains);
            if (_tabSettings.Visible) RefreshRealSystemStatus();
            if (showSuccessDialog)
            {
                MessageBox.Show(
                    this,
                    $"Đã đồng bộ file hosts ({domains.Count} tên miền, thay đổi: {(changed ? "Có" : "Không")}).",
                    "Đồng bộ hosts",
                    MessageBoxButtons.OK,
                    MessageBoxIcon.Information
                );
            }
        }
        catch (UnauthorizedAccessException)
        {
            MessageBox.Show(this, "Cần quyền Administrator để ghi file hosts Windows.", "Thiếu quyền Administrator", MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
        catch (Exception ex)
        {
            MessageBox.Show(this, $"Lỗi đồng bộ hosts: {ex.Message}", "Lỗi", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private void AddExeToSelectedGroup()
    {
        if (string.IsNullOrWhiteSpace(_selectedGroupId)) return;
        using var dlg = new OpenFileDialog { Title = "Chọn ứng dụng Windows (.exe)", Filter = "Ứng dụng (*.exe)|*.exe" };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var exeName = Path.GetFileName(dlg.FileName);
        if (string.IsNullOrWhiteSpace(exeName)) return;

        if (!_appsMap.TryGetValue(_selectedGroupId, out var list))
        {
            list = new List<string>();
            _appsMap[_selectedGroupId] = list;
        }
        if (!list.Any(x => string.Equals(x, exeName, StringComparison.OrdinalIgnoreCase)))
        {
            list.Add(exeName);
            BackupStore.SaveWindowsAppsMap(_appsMap);
        }
        RefreshAllData();
    }

    private void RemoveSelectedExeFromGroup()
    {
        var group = GetSelectedGroup();
        if (group == null || _lbGroupExes.SelectedItem is not string selectedExe) return;

        if (!FrictionDialog.ConfirmSensitiveChange(this, group, $"Gỡ “{selectedExe}” khỏi nhóm “{group.Name}”"))
        {
            return;
        }

        if (_appsMap.TryGetValue(group.Id, out var list))
        {
            list.RemoveAll(x => string.Equals(x, selectedExe, StringComparison.OrdinalIgnoreCase));
            BackupStore.SaveWindowsAppsMap(_appsMap);
        }
        RefreshAllData();
    }

    private void ConnectExtensionHost()
    {
        var extId = _txtExtensionId.Text.Trim();
        if (string.IsNullOrWhiteSpace(extId))
        {
            _lblSettingsFeedback.ForeColor = Color.FromArgb(185, 28, 28);
            _lblSettingsFeedback.Text = "Vui lòng nhập Extension ID trước khi kết nối.";
            return;
        }

        var shieldAppExe = ResolveShieldAppExePath();
        if (shieldAppExe == null)
        {
            _lblSettingsFeedback.ForeColor = Color.FromArgb(185, 28, 28);
            _lblSettingsFeedback.Text = "Không tìm thấy ShieldApp.exe.";
            return;
        }

        var manifestPath = Path.Combine(BackupStore.DataDir, $"{WindowsPolicyHelper.NativeHostName}.json");
        var saved = WindowsPolicyHelper.RegisterNativeMessagingHost(shieldAppExe, extId, manifestPath);
        _lblSettingsFeedback.ForeColor = UiTheme.TealDark;
        _lblSettingsFeedback.Text = $"Đã kết nối Native Messaging Host tại: {saved}";
        RefreshRealSystemStatus();
    }

    private void RefreshRealSystemStatus()
    {
        var (nativeConnected, _) = WindowsPolicyHelper.GetNativeMessagingStatus();
        var taskRegistered = IsScheduledTaskRegistered();
        var daemonRunning = Process.GetProcessesByName("ShieldApp").Length > 0;
        var dohDisabled = WindowsPolicyHelper.IsSecureDnsDisabled();
        var hostsCount = HostsBlocker.CountManagedHostsDomains();

        _lblRealStatus.Text =
            $"• Native Host: {(nativeConnected ? "Đã kết nối" : "Chưa kết nối")}   " +
            $"• Daemon: {(daemonRunning ? "Đang chạy nền" : taskRegistered ? "Đã đăng ký" : "Chưa bật")}\n" +
            $"• Secure DNS (DoH): {(dohDisabled ? "Đã tắt (an toàn)" : "Chưa tắt")}   " +
            $"• File hosts: đang chặn {hostsCount} tên miền";

        _btnToggleTask.Text = taskRegistered ? "Tắt & Gỡ Task Scheduler (--daemon)" : "Bật Task Scheduler chạy nền (--daemon)";
        _btnToggleTask.BackColor = taskRegistered ? Color.FromArgb(185, 28, 28) : UiTheme.TealDark;

        _btnToggleDoh.Text = dohDisabled ? "Khôi phục Secure DNS (DoH) mặc định" : "Tắt Secure DNS (DoH) trên Edge/Chrome";
        _btnToggleDoh.BackColor = Color.White;
        _btnToggleDoh.ForeColor = dohDisabled ? UiTheme.TealDark : Color.FromArgb(180, 83, 9);
        _btnToggleDoh.FlatAppearance.BorderColor = dohDisabled ? UiTheme.TealMid : Color.FromArgb(253, 186, 116);
    }

    private void ToggleScheduledTask()
    {
        if (!IsAdministrator())
        {
            MessageBox.Show(this, "Cần quyền Administrator để thay đổi Task Scheduler.", "Cần quyền Administrator", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return;
        }

        if (IsScheduledTaskRegistered())
        {
            RunPowerShell("Unregister-ScheduledTask -TaskName 'ColorOSShieldDaemon' -Confirm:$false");
            _lblSettingsFeedback.ForeColor = UiTheme.TealDark;
            _lblSettingsFeedback.Text = "Đã gỡ Task Scheduler 'ColorOSShieldDaemon'.";
        }
        else
        {
            var exe = ResolveShieldAppExePath();
            if (exe == null)
            {
                _lblSettingsFeedback.ForeColor = Color.FromArgb(185, 28, 28);
                _lblSettingsFeedback.Text = "Không tìm thấy ShieldApp.exe.";
                return;
            }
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
            RunPowerShell(script);
            _lblSettingsFeedback.ForeColor = UiTheme.TealDark;
            _lblSettingsFeedback.Text = "Đã đăng ký & khởi chạy Task Scheduler 'ColorOSShieldDaemon'.";
        }
        RefreshRealSystemStatus();
    }

    private void ToggleSecureDns()
    {
        if (!IsAdministrator())
        {
            MessageBox.Show(this, "Cần quyền Administrator để ghi HKLM Registry.", "Cần quyền Administrator", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return;
        }

        if (WindowsPolicyHelper.IsSecureDnsDisabled())
        {
            WindowsPolicyHelper.EnableSecureDnsDefault();
            _lblSettingsFeedback.ForeColor = UiTheme.TealDark;
            _lblSettingsFeedback.Text = "Đã khôi phục Secure DNS (DoH) mặc định.";
        }
        else
        {
            WindowsPolicyHelper.DisableSecureDnsBypass();
            _lblSettingsFeedback.ForeColor = UiTheme.TealDark;
            _lblSettingsFeedback.Text = "Đã tắt Secure DNS (DoH) cho Chrome, Edge và Brave.";
        }
        RefreshRealSystemStatus();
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
            shortcut.Description = "ColorOS Shield Windows Companion";
            if (File.Exists(icoPath)) shortcut.IconLocation = icoPath;
            shortcut.Save();
            Marshal.FinalReleaseComObject(shortcut);
            Marshal.FinalReleaseComObject(shell);

            _lblSettingsFeedback.ForeColor = UiTheme.TealDark;
            _lblSettingsFeedback.Text = $"Đã tạo shortcut ngoài Desktop: {lnkPath}";
        }
        catch (Exception ex)
        {
            _lblSettingsFeedback.ForeColor = Color.FromArgb(185, 28, 28);
            _lblSettingsFeedback.Text = $"Không tạo được shortcut: {ex.Message}";
        }
    }

    private static string FormatGroupStatus(AppGroup g, long nowMs)
    {
        if (ScheduleEngine.IsDetoxActiveNow(g, nowMs))
            return $"DETOX ({ScheduleEngine.FormatRemaining(g.DetoxUntilMs - nowMs)})";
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
        if (g.ContentRules.BlockZaloVideo) tags.Add("Zalo");
        if (g.ContentRules.BlockShopeeVideo) tags.Add("Shopee");
        if (g.ContentRules.BlockWebFacebook) tags.Add("Web FB");
        if (g.ContentRules.BlockWebInstagram) tags.Add("Web IG");
        if (g.ContentRules.BlockWebTiktok) tags.Add("TikTok");
        if (g.BlockedWebRules.Count > 0) tags.Add($"+{g.BlockedWebRules.Count} web");
        return tags.Count > 0 ? string.Join(", ", tags) : "Chỉ app";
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
        catch
        {
            return false;
        }
    }

    private static void RunPowerShell(string script)
    {
        var psi = new ProcessStartInfo("powershell.exe") { UseShellExecute = false, CreateNoWindow = true };
        psi.ArgumentList.Add("-NoProfile");
        psi.ArgumentList.Add("-ExecutionPolicy");
        psi.ArgumentList.Add("Bypass");
        psi.ArgumentList.Add("-Command");
        psi.ArgumentList.Add(script);
        using var p = Process.Start(psi);
        p?.WaitForExit(10000);
    }
}
