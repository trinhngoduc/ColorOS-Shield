using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Windows.Forms;
using ColorOSShield.Core;

namespace ColorOSShield.Gui;

public sealed class GroupEditorDialog : Form
{
    private static readonly (int CalDay, string Label)[] CalendarDays =
    {
        (2, "T2"), (3, "T3"), (4, "T4"), (5, "T5"), (6, "T6"), (7, "T7"), (1, "CN")
    };

    private static readonly (string Label, int Hours)[] DetoxChoices =
    {
        ("Không thêm", 0),
        ("1 giờ", 1),
        ("4 giờ", 4),
        ("12 giờ", 12),
        ("1 ngày", 24),
        ("3 ngày", 72),
        ("7 ngày", 168)
    };

    private readonly AppGroup? _originalGroup;
    private readonly List<ScheduleWindow> _windows;
    private readonly List<string> _webRules;
    private readonly List<string> _exeList;
    private readonly GroupContentRules _contentRules;
    private readonly List<PillButton> _tabButtons = new();
    private readonly Panel[] _tabPanels = new Panel[4];

    // General controls
    private readonly RoundedTextBox _txtName = new();
    private readonly ColorSwatchPicker _colorPicker = new();
    private readonly ModernComboBox _cboMode = new();
    private readonly ToggleSwitch _swEnabled = new();
    private readonly StatusPill _pillDetox = new();
    private readonly Label _lblDetoxCurrent = new();
    private readonly List<PillButton> _detoxChips = new();
    private int _selectedDetoxHours;
    private readonly RoundedNumericBox _numBasePause = new();
    private readonly RoundedNumericBox _numMaxSessionMin = new();
    private readonly RoundedNumericBox _numFrictionWait = new();
    private readonly RoundedNumericBox _numMinReasonLen = new();

    // Schedule controls
    private readonly ToggleSwitch _swSchedEnabled = new();
    private readonly ModernComboBox _cboOutsideAction = new();
    private readonly ListBox _lbWindows = new();
    private readonly RoundedNumericBox _numStartH = new();
    private readonly RoundedNumericBox _numStartM = new();
    private readonly RoundedNumericBox _numEndH = new();
    private readonly RoundedNumericBox _numEndM = new();
    private readonly ModernComboBox _cboWinAction = new();
    private readonly RoundedTextBox _txtWinLabel = new();
    private readonly DayPillButton[] _dayPills = new DayPillButton[7];

    // Content & UI-hide controls
    private readonly Panel _contentTabScroll = new();
    private readonly FlowLayoutPanel _contentCardsFlow = new();
    private readonly RadioButton _rbActionBack = new() { Text = "Tự quay lại / về trang chủ (ưu tiên cả khi Detox)", AutoSize = true };
    private readonly RadioButton _rbActionOverlay = new() { Text = "Hiện màn che thông báo chặn", AutoSize = true };

    // Apps & custom domains controls
    private readonly RoundedTextBox _txtNewWeb = new();
    private readonly ListBox _lbWebRules = new();
    private readonly ListBox _lbExes = new();
    private readonly Label _lblFooterSummary = new();

    public AppGroup ResultGroup { get; private set; }
    public List<string> ResultExes => _exeList;

    public GroupEditorDialog(AppGroup? existingGroup, IEnumerable<string>? existingExes, bool isCopy = false)
    {
        _originalGroup = isCopy ? null : existingGroup;
        ResultGroup = existingGroup != null ? CloneGroup(existingGroup, isCopy) : CreateBlankGroup();
        _windows = ResultGroup.Schedule.Windows.Select(CloneWindow).ToList();
        _webRules = new List<string>(ResultGroup.BlockedWebRules);
        _exeList = new List<string>(existingExes ?? Enumerable.Empty<string>());
        _contentRules = ResultGroup.ContentRules;

        Text = existingGroup == null
            ? "Tạo nhóm bảo vệ mới"
            : isCopy ? $"Sao chép nhóm: {existingGroup.Name}" : $"Chỉnh sửa nhóm: {existingGroup.Name}";
        Size = new Size(880, 720);
        MinimumSize = new Size(780, 600);
        StartPosition = FormStartPosition.CenterParent;
        Icon = UiTheme.LoadAppIcon();
        BackColor = UiTheme.PageBg;
        Font = UiTheme.CreateFont(9.4f);
        DoubleBuffered = true;

        // 4-row TableLayoutPanel guarantees Header, Tabs, Body, Footer NEVER clip or overlap at any DPI
        var shell = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 1,
            RowCount = 4,
            Margin = Padding.Empty,
            Padding = Padding.Empty,
            BackColor = UiTheme.PageBg
        };
        shell.RowStyles.Add(new RowStyle(SizeType.Absolute, 74f));   // Header
        shell.RowStyles.Add(new RowStyle(SizeType.Absolute, 54f));   // Pill tabs
        shell.RowStyles.Add(new RowStyle(SizeType.Percent, 100f));   // Active page
        shell.RowStyles.Add(new RowStyle(SizeType.Absolute, 66f));   // Footer

        shell.Controls.Add(BuildHeader(existingGroup, isCopy), 0, 0);
        shell.Controls.Add(BuildTabStrip(), 0, 1);

        var viewport = new Panel { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, Padding = new Padding(22, 12, 22, 14) };
        _tabPanels[0] = BuildGeneralTab();
        _tabPanels[1] = BuildScheduleTab();
        _tabPanels[2] = BuildContentTab();
        _tabPanels[3] = BuildAppsAndWebTab();
        foreach (var p in _tabPanels)
        {
            p.Dock = DockStyle.Fill;
            viewport.Controls.Add(p);
        }
        shell.Controls.Add(viewport, 0, 2);
        shell.Controls.Add(BuildFooter(), 0, 3);

        Controls.Add(shell);

        LoadFieldsFromGroup();
        SwitchTab(0);
        UpdateFooterSummary();
        SizeChanged += (_, _) => LayoutContentCards();
        Shown += (_, _) => LayoutContentCards();
    }

    private Control BuildHeader(AppGroup? existingGroup, bool isCopy)
    {
        var header = new Panel
        {
            Dock = DockStyle.Fill,
            BackColor = UiTheme.HeroStart
        };
        header.Paint += (_, e) =>
        {
            var rect = new RectangleF(0, 0, header.Width, header.Height);
            if (rect.Width <= 1 || rect.Height <= 1) return;
            using var brush = new System.Drawing.Drawing2D.LinearGradientBrush(rect, UiTheme.HeroStart, UiTheme.HeroEnd, 12f);
            brush.InterpolationColors = new System.Drawing.Drawing2D.ColorBlend(3)
            {
                Colors = new[] { UiTheme.HeroStart, UiTheme.HeroCenter, UiTheme.HeroEnd },
                Positions = new[] { 0f, 0.55f, 1f }
            };
            e.Graphics.FillRectangle(brush, rect);
        };

        var pic = new PictureBox
        {
            Size = new Size(40, 40),
            Location = new Point(22, 17),
            SizeMode = PictureBoxSizeMode.Zoom,
            Image = UiTheme.LoadBrandLogoBitmap(),
            BackColor = Color.Transparent
        };

        var lblTitle = new Label
        {
            Text = existingGroup == null
                ? "Tạo nhóm bảo vệ mới"
                : isCopy ? $"Sao chép: {existingGroup.Name}" : existingGroup.Name,
            UseMnemonic = false,
            Font = UiTheme.CreateFont(13.6f, FontStyle.Bold),
            ForeColor = Color.White,
            BackColor = Color.Transparent,
            AutoSize = true,
            Location = new Point(74, 15)
        };

        var lblSub = new Label
        {
            Text = "Cấu hình lịch giờ, ẩn giao diện YouTube / Facebook / Instagram / TikTok, ứng dụng và tên miền riêng.",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.6f),
            ForeColor = Color.FromArgb(199, 210, 254),
            BackColor = Color.Transparent,
            AutoSize = true,
            Location = new Point(75, 42)
        };

        header.Controls.AddRange(new Control[] { pic, lblTitle, lblSub });
        return header;
    }

    private Control BuildTabStrip()
    {
        var bar = new Panel
        {
            Dock = DockStyle.Fill,
            BackColor = Color.White,
            Padding = new Padding(22, 9, 22, 9)
        };
        bar.Paint += (_, e) =>
        {
            using var pen = new Pen(UiTheme.DividerSoft, 1f);
            e.Graphics.DrawLine(pen, 0, bar.Height - 1, bar.Width, bar.Height - 1);
        };

        var flow = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            FlowDirection = FlowDirection.LeftToRight,
            WrapContents = false,
            BackColor = Color.White
        };

        var titles = new[] { "Chung & Detox", "Lịch giờ (T2–CN)", "Giao diện & Shorts", "App & Web tự thêm" };
        for (var i = 0; i < titles.Length; i++)
        {
            var idx = i;
            var btn = new PillButton
            {
                Text = titles[i],
                Size = new Size(i == 2 ? 156 : (i == 3 ? 152 : 138), 34),
                Margin = new Padding(0, 0, 8, 0),
                CornerRadius = 9,
                SurfaceBack = Color.White,
                UseRoundedRegion = false,
                Font = UiTheme.CreateFont(9.0f, FontStyle.Bold)
            };
            btn.Click += (_, _) => SwitchTab(idx);
            _tabButtons.Add(btn);
            flow.Controls.Add(btn);
        }

        bar.Controls.Add(flow);
        return bar;
    }

    private void SwitchTab(int index)
    {
        for (var i = 0; i < _tabPanels.Length; i++)
        {
            _tabPanels[i].Visible = i == index;
            var active = i == index;
            _tabButtons[i].NormalBack = active ? UiTheme.Accent : UiTheme.SlateSoft;
            _tabButtons[i].HoverBack = active ? UiTheme.AccentHover : UiTheme.DividerSoft;
            _tabButtons[i].PressedBack = active ? UiTheme.AccentDark : UiTheme.DividerStrong;
            _tabButtons[i].NormalFore = active ? Color.White : UiTheme.TextMuted;
            _tabButtons[i].Invalidate();
        }
        if (index == 2) LayoutContentCards();
    }

    private Panel BuildGeneralTab()
    {
        var page = new Panel { BackColor = UiTheme.PageBg, AutoScroll = true };
        var stack = new FlowLayoutPanel
        {
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            BackColor = UiTheme.PageBg
        };

        // Card 1: Basic Info
        var cardInfo = new RoundedCard
        {
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Height = 250,
            Margin = new Padding(0, 4, 0, 14)
        };

        var lblCardTitle = new Label
        {
            Text = "Thông tin nhóm",
            Font = UiTheme.CreateFont(11.0f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(22, 18),
            AutoSize = true,
            BackColor = Color.White
        };

        var grid = new TableLayoutPanel
        {
            Location = new Point(22, 52),
            Size = new Size(760, 130),
            ColumnCount = 2,
            RowCount = 2,
            BackColor = Color.White,
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right
        };
        grid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 58f));
        grid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 42f));
        grid.RowStyles.Add(new RowStyle(SizeType.Absolute, 70f));
        grid.RowStyles.Add(new RowStyle(SizeType.Absolute, 66f));

        // Row 0, Col 0: Name
        var nameBox = new Panel { Dock = DockStyle.Fill, Padding = new Padding(0, 0, 20, 0), BackColor = Color.White };
        var lblName = new Label { Text = "Tên nhóm", Font = UiTheme.CreateFont(8.8f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, Dock = DockStyle.Top, Height = 22 };
        _txtName.Dock = DockStyle.Top;
        _txtName.Height = 36;
        _txtName.SurfaceBack = Color.White;
        _txtName.Font = UiTheme.CreateFont(9.8f);
        _txtName.PlaceholderText = "Ví dụ: Làm việc sâu, Mạng xã hội...";
        nameBox.Controls.Add(_txtName);
        nameBox.Controls.Add(lblName);

        // Row 0, Col 1: Color swatches
        var colorBox = new Panel { Dock = DockStyle.Fill, BackColor = Color.White };
        var lblColor = new Label { Text = "Màu nhận diện", Font = UiTheme.CreateFont(8.8f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, Dock = DockStyle.Top, Height = 22 };
        _colorPicker.Dock = DockStyle.Top;
        colorBox.Controls.Add(_colorPicker);
        colorBox.Controls.Add(lblColor);

        // Row 1, Col 0: Default mode
        var modeBox = new Panel { Dock = DockStyle.Fill, Padding = new Padding(0, 0, 20, 0), BackColor = Color.White };
        var lblMode = new Label { Text = "Chế độ mặc định (khi tắt lịch giờ)", Font = UiTheme.CreateFont(8.8f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, Dock = DockStyle.Top, Height = 22 };
        _cboMode.Dock = DockStyle.Top;
        _cboMode.Height = 36;
        _cboMode.SurfaceBack = Color.White;
        _cboMode.Font = UiTheme.CreateFont(9.4f);
        _cboMode.AddItems(new object[] { "Nhắc nhở (mindful)", "Chặn cứng (strict)" });
        modeBox.Controls.Add(_cboMode);
        modeBox.Controls.Add(lblMode);

        grid.Controls.Add(nameBox, 0, 0);
        grid.Controls.Add(colorBox, 1, 0);
        grid.Controls.Add(modeBox, 0, 1);

        var enableDivider = new Panel { Height = 1, BackColor = UiTheme.DividerSoft, Location = new Point(22, 186), Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right, Width = 760 };
        var lblEnableTitle = new Label { Text = "Bật nhóm bảo vệ này", Font = UiTheme.CreateFont(9.6f, FontStyle.Bold), ForeColor = UiTheme.TextMain, Location = new Point(22, 198), AutoSize = true, BackColor = Color.White };
        var lblEnableSub = new Label { Text = "Tạm tắt sẽ dừng toàn bộ quy tắc chặn app và giao diện web thuộc nhóm.", Font = UiTheme.CreateFont(8.3f), ForeColor = UiTheme.TextMuted, Location = new Point(22, 220), AutoSize = true, BackColor = Color.White };
        _swEnabled.SurfaceBack = Color.White;
        _swEnabled.Location = new Point(734, 204);
        _swEnabled.Anchor = AnchorStyles.Top | AnchorStyles.Right;

        cardInfo.Controls.AddRange(new Control[] { lblCardTitle, grid, enableDivider, lblEnableTitle, lblEnableSub, _swEnabled });

        // Card 2: Detox Hard-Lock
        var cardDetox = new RoundedCard
        {
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Height = 168,
            Margin = new Padding(0, 0, 0, 12)
        };

        var lblDetoxTitle = new Label
        {
            Text = "Khóa cứng Detox",
            Font = UiTheme.CreateFont(11.0f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(22, 18),
            AutoSize = true,
            BackColor = Color.White
        };

        _pillDetox.Location = new Point(164, 17);
        _pillDetox.SurfaceBack = Color.White;
        _pillDetox.UseRoundedRegion = false;

        _lblDetoxCurrent.Location = new Point(22, 48);
        _lblDetoxCurrent.AutoSize = true;
        _lblDetoxCurrent.ForeColor = UiTheme.TextMuted;
        _lblDetoxCurrent.Font = UiTheme.CreateFont(8.9f);
        _lblDetoxCurrent.BackColor = Color.White;

        var lblAdd = new Label
        {
            Text = "Kích hoạt hoặc gia hạn thêm:",
            Location = new Point(22, 82),
            AutoSize = true,
            ForeColor = UiTheme.TextMain,
            Font = UiTheme.CreateFont(9.0f, FontStyle.Bold),
            BackColor = Color.White
        };

        var chipsFlow = new FlowLayoutPanel
        {
            Location = new Point(20, 108),
            Height = 40,
            Width = 760,
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right,
            WrapContents = true,
            BackColor = Color.White
        };

        foreach (var (label, hours) in DetoxChoices)
        {
            var localHours = hours;
            var chip = new PillButton
            {
                Text = label,
                Size = new Size(hours == 0 ? 104 : 78, 34),
                Margin = new Padding(0, 0, 8, 6),
                CornerRadius = 10,
                SurfaceBack = Color.White,
                UseRoundedRegion = false,
                Font = UiTheme.CreateFont(8.8f, FontStyle.Bold),
                Tag = localHours
            };
            chip.Click += (_, _) =>
            {
                _selectedDetoxHours = localHours;
                RefreshDetoxChips();
            };
            _detoxChips.Add(chip);
            chipsFlow.Controls.Add(chip);
        }

        cardDetox.Controls.AddRange(new Control[] { lblDetoxTitle, _pillDetox, _lblDetoxCurrent, lblAdd, chipsFlow });

        // Card 3: Mindful pause & Friction customization
        var cardRules = new RoundedCard
        {
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Height = 220,
            Margin = new Padding(0, 0, 0, 12)
        };
        var lblRulesTitle = new Label
        {
            Text = "Tùy chỉnh Nhắc nhở & Ma sát",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(11.0f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(22, 16),
            AutoSize = true,
            BackColor = Color.White
        };
        var lblRulesDesc = new Label
        {
            Text = "Nhắc nhở: chờ đếm ngược trên trình duyệt rồi cho mở tạm (không khóa hosts / không kill .exe). Chặn cứng: khóa ngay, không có nút mở tạm.",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.2f),
            ForeColor = UiTheme.TextMuted,
            Location = new Point(22, 40),
            AutoSize = false,
            Size = new Size(760, 30),
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right,
            BackColor = Color.White
        };

        var rulesGrid = new TableLayoutPanel
        {
            Location = new Point(22, 74),
            Size = new Size(760, 128),
            ColumnCount = 2,
            RowCount = 2,
            BackColor = Color.White,
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right
        };
        rulesGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50f));
        rulesGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50f));
        rulesGrid.RowStyles.Add(new RowStyle(SizeType.Absolute, 64f));
        rulesGrid.RowStyles.Add(new RowStyle(SizeType.Absolute, 64f));

        Panel MakeNumField(string label, RoundedNumericBox num, int min, int max)
        {
            var box = new Panel { Dock = DockStyle.Fill, Padding = new Padding(0, 0, 18, 0), BackColor = Color.White };
            var lbl = new Label { Text = label, UseMnemonic = false, Font = UiTheme.CreateFont(8.5f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, Dock = DockStyle.Top, Height = 21, BackColor = Color.White };
            num.Minimum = min;
            num.Maximum = max;
            num.Height = 36;
            num.SurfaceBack = Color.White;
            num.Font = UiTheme.CreateFont(9.6f, FontStyle.Bold);
            num.Dock = DockStyle.Top;
            box.Controls.Add(num);
            box.Controls.Add(lbl);
            return box;
        }

        rulesGrid.Controls.Add(MakeNumField("Nhắc nhở: Chờ suy nghĩ (giây)", _numBasePause, 0, 60), 0, 0);
        rulesGrid.Controls.Add(MakeNumField("Nhắc nhở: Mở tạm mỗi lần (phút)", _numMaxSessionMin, 1, 120), 1, 0);
        rulesGrid.Controls.Add(MakeNumField("Ma sát: Chờ khi tắt/nới nhóm (giây)", _numFrictionWait, 3, 120), 0, 1);
        rulesGrid.Controls.Add(MakeNumField("Ma sát: Lý do tối thiểu (ký tự)", _numMinReasonLen, 5, 100), 1, 1);

        cardRules.Controls.AddRange(new Control[] { lblRulesTitle, lblRulesDesc, rulesGrid });

        stack.Controls.Add(cardInfo);
        stack.Controls.Add(cardRules);
        stack.Controls.Add(cardDetox);
        page.Controls.Add(stack);

        page.SizeChanged += (_, _) =>
        {
            var w = Math.Max(420, page.ClientSize.Width - 4);
            stack.Width = w;
            cardInfo.Width = w;
            cardRules.Width = w;
            cardDetox.Width = w;
            grid.Width = Math.Max(300, w - 44);
            lblRulesDesc.Width = Math.Max(300, w - 44);
            rulesGrid.Width = Math.Max(300, w - 44);
            enableDivider.Width = Math.Max(300, w - 44);
            _swEnabled.Location = new Point(Math.Max(260, w - _swEnabled.Width - 22), 204);
            chipsFlow.Width = Math.Max(300, w - 40);
        };
        return page;
    }

    private void RefreshDetoxChips()
    {
        foreach (var chip in _detoxChips)
        {
            var hrs = (int)chip.Tag!;
            var selected = hrs == _selectedDetoxHours;
            chip.NormalBack = selected ? (hrs > 0 ? UiTheme.Rose : UiTheme.Accent) : UiTheme.SlateSoft;
            chip.HoverBack = selected ? (hrs > 0 ? Color.FromArgb(190, 18, 60) : UiTheme.AccentHover) : UiTheme.DividerSoft;
            chip.PressedBack = selected ? (hrs > 0 ? Color.FromArgb(159, 18, 57) : UiTheme.AccentDark) : UiTheme.DividerStrong;
            chip.NormalFore = selected ? Color.White : UiTheme.TextMain;
            chip.Invalidate();
        }
    }

    private Panel BuildScheduleTab()
    {
        var page = new Panel { BackColor = UiTheme.PageBg };
        var layout = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 1,
            RowCount = 2,
            BackColor = UiTheme.PageBg,
            Margin = Padding.Empty
        };
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 76f));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100f));

        // Top schedule toggle card
        var topCard = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(0, 4, 0, 12),
            Padding = new Padding(20, 12, 20, 12)
        };
        _swSchedEnabled.SurfaceBack = Color.White;
        _swSchedEnabled.Location = new Point(20, 18);
        var lblSched = new Label { Text = "Bật lịch theo khung giờ", Font = UiTheme.CreateFont(9.8f, FontStyle.Bold), ForeColor = UiTheme.TextMain, Location = new Point(74, 12), AutoSize = true, BackColor = Color.White };
        var lblSchedSub = new Label { Text = "Hỗ trợ khung giờ qua đêm (ví dụ 22:00 → 07:00 sáng hôm sau).", Font = UiTheme.CreateFont(8.2f), ForeColor = UiTheme.TextMuted, Location = new Point(74, 34), AutoSize = true, BackColor = Color.White };

        var lblOutside = new Label { Text = "Ngoài khung giờ:", Font = UiTheme.CreateFont(8.8f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, AutoSize = true, BackColor = Color.White };
        _cboOutsideAction.Size = new Size(192, 34);
        _cboOutsideAction.SurfaceBack = Color.White;
        _cboOutsideAction.Font = UiTheme.CreateFont(9.0f);
        _cboOutsideAction.AddItems(new object[] { "Mở tự do (allow)", "Nhắc nhở (mindful)", "Chặn cứng (strict)" });

        topCard.Controls.AddRange(new Control[] { _swSchedEnabled, lblSched, lblSchedSub, lblOutside, _cboOutsideAction });
        topCard.SizeChanged += (_, _) =>
        {
            _cboOutsideAction.Location = new Point(Math.Max(360, topCard.Width - _cboOutsideAction.Width - 20), 18);
            lblOutside.Location = new Point(_cboOutsideAction.Left - lblOutside.Width - 10, 22);
        };

        // Split: window list (left) + editor (right)
        var split = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 2,
            RowCount = 1,
            BackColor = UiTheme.PageBg,
            Margin = Padding.Empty
        };
        split.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 43f));
        split.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 57f));

        // Left card
        var listCard = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(0, 0, 8, 0),
            Padding = new Padding(18, 16, 18, 16)
        };
        var lblListTitle = new Label { Text = "Các khung giờ đã tạo", Font = UiTheme.CreateFont(10.2f, FontStyle.Bold), ForeColor = UiTheme.TextMain, Dock = DockStyle.Top, Height = 28, BackColor = Color.White };
        _lbWindows.Dock = DockStyle.Fill;
        UiTheme.StyleModernListBox(_lbWindows);
        _lbWindows.SelectedIndexChanged += (_, _) => OnWindowSelected();

        var listBtns = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 44, Padding = new Padding(0, 10, 0, 0), BackColor = Color.White };
        var btnAddWin = new PillButton
        {
            Text = "+ Thêm khung",
            Size = new Size(124, 34),
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold),
            Margin = new Padding(0, 0, 8, 0)
        };
        btnAddWin.Click += (_, _) => AddNewWindow();

        var btnDelWin = new PillButton
        {
            Text = "Xóa khung",
            Size = new Size(102, 34),
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold),
            Margin = Padding.Empty
        };
        btnDelWin.Click += (_, _) => DeleteSelectedWindow();
        listBtns.Controls.AddRange(new Control[] { btnAddWin, btnDelWin });

        listCard.Controls.Add(_lbWindows);
        listCard.Controls.Add(listBtns);
        listCard.Controls.Add(lblListTitle);

        // Right editor card
        var editCard = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(8, 0, 0, 0),
            Padding = new Padding(22, 16, 22, 16)
        };

        var lblEditTitle = new Label { Text = "Chi tiết khung giờ", Font = UiTheme.CreateFont(10.2f, FontStyle.Bold), ForeColor = UiTheme.TextMain, Location = new Point(22, 16), AutoSize = true, BackColor = Color.White };

        var lblStart = new Label { Text = "Bắt đầu (Giờ : Phút)", Location = new Point(22, 54), AutoSize = true, Font = UiTheme.CreateFont(8.6f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, BackColor = Color.White };
        ConfigureHourMin(_numStartH, 23, 22, 76);
        var lblColon1 = new Label { Text = ":", Location = new Point(88, 79), AutoSize = true, Font = UiTheme.CreateFont(10.5f, FontStyle.Bold), BackColor = Color.White };
        ConfigureHourMin(_numStartM, 59, 102, 76);

        var lblEnd = new Label { Text = "Kết thúc (Giờ : Phút)", Location = new Point(210, 54), AutoSize = true, Font = UiTheme.CreateFont(8.6f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, BackColor = Color.White };
        ConfigureHourMin(_numEndH, 23, 210, 76);
        var lblColon2 = new Label { Text = ":", Location = new Point(276, 79), AutoSize = true, Font = UiTheme.CreateFont(10.5f, FontStyle.Bold), BackColor = Color.White };
        ConfigureHourMin(_numEndM, 59, 290, 76);

        var lblAct = new Label { Text = "Mức chặn", Location = new Point(22, 118), AutoSize = true, Font = UiTheme.CreateFont(8.6f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, BackColor = Color.White };
        _cboWinAction.Location = new Point(22, 140);
        _cboWinAction.Size = new Size(330, 34);
        _cboWinAction.SurfaceBack = Color.White;
        _cboWinAction.Font = UiTheme.CreateFont(9.2f);
        _cboWinAction.AddItems(new object[] { "Mở tự do (allow)", "Nhắc nhở (mindful)", "Chặn cứng (strict)" });

        var lblWinLabel = new Label { Text = "Tên gọi khung giờ (tuỳ chọn)", Location = new Point(22, 184), AutoSize = true, Font = UiTheme.CreateFont(8.6f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, BackColor = Color.White };
        _txtWinLabel.Location = new Point(22, 206);
        _txtWinLabel.Size = new Size(330, 34);
        _txtWinLabel.SurfaceBack = Color.White;
        _txtWinLabel.PlaceholderText = "Ví dụ: Giờ học, Giờ ngủ đêm...";

        var lblDays = new Label { Text = "Ngày áp dụng trong tuần", Location = new Point(22, 248), AutoSize = true, Font = UiTheme.CreateFont(8.6f, FontStyle.Bold), ForeColor = UiTheme.TextMuted, BackColor = Color.White };
        var daysFlow = new FlowLayoutPanel { Location = new Point(22, 272), Size = new Size(370, 42), WrapContents = false, BackColor = Color.White };
        for (var i = 0; i < CalendarDays.Length; i++)
        {
            _dayPills[i] = new DayPillButton(CalendarDays[i].CalDay, CalendarDays[i].Label)
            {
                Margin = new Padding(0, 0, 6, 0)
            };
            daysFlow.Controls.Add(_dayPills[i]);
        }

        var btnApplyWin = new PillButton
        {
            Text = "Cập nhật khung giờ",
            Location = new Point(22, 330),
            Size = new Size(168, 36),
            CornerRadius = 10,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(9.0f, FontStyle.Bold)
        };
        btnApplyWin.Click += (_, _) => ApplyWindowEdits();

        editCard.Controls.AddRange(new Control[]
        {
            lblEditTitle, lblStart, _numStartH, lblColon1, _numStartM,
            lblEnd, _numEndH, lblColon2, _numEndM,
            lblAct, _cboWinAction, lblWinLabel, _txtWinLabel, lblDays, daysFlow, btnApplyWin
        });

        split.Controls.Add(listCard, 0, 0);
        split.Controls.Add(editCard, 1, 0);
        layout.Controls.Add(topCard, 0, 0);
        layout.Controls.Add(split, 0, 1);
        page.Controls.Add(layout);
        return page;
    }

    private Panel BuildContentTab()
    {
        _contentTabScroll.BackColor = UiTheme.PageBg;
        _contentTabScroll.AutoScroll = true;

        _contentCardsFlow.FlowDirection = FlowDirection.TopDown;
        _contentCardsFlow.WrapContents = false;
        _contentCardsFlow.AutoSize = true;
        _contentCardsFlow.Location = new Point(0, 2);
        _contentCardsFlow.BackColor = UiTheme.PageBg;

        // Action mode card
        var actionCard = new RoundedCard
        {
            Name = "actionCard",
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Height = 96,
            Margin = new Padding(0, 2, 0, 14)
        };
        var lblAct = new Label
        {
            Text = "Hành động khi truy cập Shorts / Reels / trang web bị chặn",
            Font = UiTheme.CreateFont(10.0f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Location = new Point(20, 14),
            AutoSize = true,
            BackColor = Color.White
        };
        _rbActionBack.Location = new Point(22, 46);
        _rbActionBack.BackColor = Color.White;
        _rbActionBack.Font = UiTheme.CreateFont(9.0f);
        _rbActionOverlay.Location = new Point(390, 46);
        _rbActionOverlay.BackColor = Color.White;
        _rbActionOverlay.Font = UiTheme.CreateFont(9.0f);
        actionCard.Controls.AddRange(new Control[] { lblAct, _rbActionBack, _rbActionOverlay });

        _contentCardsFlow.Controls.Add(actionCard);
        _contentTabScroll.Controls.Add(_contentCardsFlow);
        _contentTabScroll.SizeChanged += (_, _) => LayoutContentCards();
        return _contentTabScroll;
    }

    private void RebuildContentCards()
    {
        var actionCard = _contentCardsFlow.Controls["actionCard"];
        _contentCardsFlow.SuspendLayout();
        _contentCardsFlow.Controls.Clear();
        if (actionCard != null) _contentCardsFlow.Controls.Add(actionCard);

        var cardW = Math.Max(600, _contentTabScroll.ClientSize.Width - SystemInformation.VerticalScrollBarWidth - 6);
        foreach (var section in UiHideCatalog.BuildSections())
        {
            var card = UiHideCatalog.BuildPlatformCard(
                section,
                _contentRules,
                cardW,
                isInsideGroupEditor: true,
                onBeforeToggle: null,
                onAfterToggle: (_, _) => UpdateFooterSummary(),
                onBulkToggle: null
            );
            _contentCardsFlow.Controls.Add(card);
        }
        _contentCardsFlow.ResumeLayout();
        LayoutContentCards();
    }

    private void LayoutContentCards()
    {
        if (!_contentTabScroll.IsHandleCreated) return;
        var w = Math.Max(520, _contentTabScroll.ClientSize.Width - 22);
        _contentCardsFlow.Width = w;
        foreach (Control c in _contentCardsFlow.Controls)
        {
            c.Width = w;
        }
    }

    private Panel BuildAppsAndWebTab()
    {
        var page = new Panel { BackColor = UiTheme.PageBg };
        var split = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 2,
            RowCount = 1,
            BackColor = UiTheme.PageBg,
            Margin = new Padding(0, 4, 0, 0)
        };
        split.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50f));
        split.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 50f));

        // Left: Windows apps (.exe)
        var exeCard = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(0, 4, 8, 0),
            Padding = new Padding(18, 16, 18, 16)
        };
        var lblExeTitle = new Label { Text = "Ứng dụng Windows (.exe)", Font = UiTheme.CreateFont(10.6f, FontStyle.Bold), ForeColor = UiTheme.TextMain, Dock = DockStyle.Top, Height = 26, BackColor = Color.White };
        var lblExeSub = new Label { Text = "Chọn phần mềm cài trên máy cần khóa theo nhóm này.", Font = UiTheme.CreateFont(8.3f), ForeColor = UiTheme.TextMuted, Dock = DockStyle.Top, Height = 24, BackColor = Color.White };
        var exeTopBtns = new FlowLayoutPanel { Dock = DockStyle.Top, Height = 44, BackColor = Color.White, Padding = new Padding(0, 4, 0, 6) };
        var btnPickRunning = new PillButton
        {
            Text = "+ Chọn app đang chạy...",
            Size = new Size(176, 32),
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(8.6f, FontStyle.Bold),
            Margin = new Padding(0, 0, 8, 0)
        };
        btnPickRunning.Click += (_, _) => PickRunningApps();

        var btnBrowseExe = new PillButton
        {
            Text = "Duyệt .exe...",
            Size = new Size(112, 32),
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.6f, FontStyle.Bold),
            Margin = Padding.Empty
        };
        btnBrowseExe.Click += (_, _) => AddExe();
        exeTopBtns.Controls.AddRange(new Control[] { btnPickRunning, btnBrowseExe });

        _lbExes.Dock = DockStyle.Fill;
        UiTheme.StyleModernListBox(_lbExes, monospace: true);

        var exeFoot = new Panel { Dock = DockStyle.Bottom, Height = 44, BackColor = Color.White, Padding = new Padding(0, 10, 0, 0) };
        var btnDelExe = new PillButton
        {
            Text = "Xóa .exe đã chọn",
            Size = new Size(148, 32),
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.7f, FontStyle.Bold)
        };
        btnDelExe.Click += (_, _) => RemoveExe();
        exeFoot.Controls.Add(btnDelExe);

        exeCard.Controls.Add(_lbExes);
        exeCard.Controls.Add(exeFoot);
        exeCard.Controls.Add(exeTopBtns);
        exeCard.Controls.Add(lblExeSub);
        exeCard.Controls.Add(lblExeTitle);

        // Right: Custom websites (empty by default, zero random presets!)
        var webCard = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Margin = new Padding(8, 4, 0, 0),
            Padding = new Padding(18, 16, 18, 16)
        };
        var lblWebTitle = new Label { Text = "Trang web tự thêm", Font = UiTheme.CreateFont(10.6f, FontStyle.Bold), ForeColor = UiTheme.TextMain, Dock = DockStyle.Top, Height = 26, BackColor = Color.White };
        var lblWebSub = new Label { Text = "Chỉ chặn những tên miền hoặc đường dẫn do chính bạn thêm vào.", Font = UiTheme.CreateFont(8.3f), ForeColor = UiTheme.TextMuted, Dock = DockStyle.Top, Height = 24, BackColor = Color.White };

        var webInputRow = new TableLayoutPanel { Dock = DockStyle.Top, Height = 44, ColumnCount = 2, RowCount = 1, BackColor = Color.White, Padding = new Padding(0, 4, 0, 6) };
        webInputRow.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100f));
        webInputRow.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 92f));
        _txtNewWeb.Dock = DockStyle.Fill;
        _txtNewWeb.Font = UiTheme.CreateFont(9.4f);
        _txtNewWeb.SurfaceBack = Color.White;
        _txtNewWeb.Margin = new Padding(0, 1, 8, 1);
        _txtNewWeb.PlaceholderText = "Nhập tên miền (vd: example.com)";
        _txtNewWeb.InputKeyDown += (_, e) =>
        {
            if (e.KeyCode == Keys.Enter)
            {
                e.SuppressKeyPress = true;
                AddWebRule();
            }
        };

        var btnAddWeb = new PillButton
        {
            Text = "+ Thêm",
            Dock = DockStyle.Fill,
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnAddWeb.Click += (_, _) => AddWebRule();
        webInputRow.Controls.Add(_txtNewWeb, 0, 0);
        webInputRow.Controls.Add(btnAddWeb, 1, 0);

        _lbWebRules.Dock = DockStyle.Fill;
        UiTheme.StyleModernListBox(_lbWebRules, monospace: true);

        var webFoot = new Panel { Dock = DockStyle.Bottom, Height = 44, BackColor = Color.White, Padding = new Padding(0, 10, 0, 0) };
        var btnDelWeb = new PillButton
        {
            Text = "Xóa web đã chọn",
            Size = new Size(148, 32),
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.7f, FontStyle.Bold)
        };
        btnDelWeb.Click += (_, _) => RemoveWebRule();
        webFoot.Controls.Add(btnDelWeb);

        webCard.Controls.Add(_lbWebRules);
        webCard.Controls.Add(webFoot);
        webCard.Controls.Add(webInputRow);
        webCard.Controls.Add(lblWebSub);
        webCard.Controls.Add(lblWebTitle);

        split.Controls.Add(exeCard, 0, 0);
        split.Controls.Add(webCard, 1, 0);
        page.Controls.Add(split);
        return page;
    }

    private Control BuildFooter()
    {
        var footer = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 3,
            RowCount = 1,
            BackColor = Color.White,
            Padding = new Padding(22, 13, 22, 13)
        };
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100f));
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 108f));
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 144f));
        footer.Paint += (_, e) =>
        {
            using var pen = new Pen(UiTheme.DividerSoft, 1f);
            e.Graphics.DrawLine(pen, 0, 0, footer.Width, 0);
        };

        _lblFooterSummary.Dock = DockStyle.Fill;
        _lblFooterSummary.TextAlign = ContentAlignment.MiddleLeft;
        _lblFooterSummary.ForeColor = UiTheme.TextMuted;
        _lblFooterSummary.Font = UiTheme.CreateFont(8.9f, FontStyle.Bold);
        _lblFooterSummary.UseMnemonic = false;

        var btnCancel = new PillButton
        {
            Text = "Hủy",
            Dock = DockStyle.Fill,
            Margin = new Padding(0, 0, 10, 0),
            CornerRadius = 10,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            DialogResult = DialogResult.Cancel
        };

        var btnSave = new PillButton
        {
            Text = "Lưu nhóm",
            Dock = DockStyle.Fill,
            CornerRadius = 10,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(9.5f, FontStyle.Bold)
        };
        btnSave.Click += (_, _) => OnSaveClicked();

        footer.Controls.Add(_lblFooterSummary, 0, 0);
        footer.Controls.Add(btnCancel, 1, 0);
        footer.Controls.Add(btnSave, 2, 0);
        CancelButton = btnCancel;
        return footer;
    }

    private static void ConfigureHourMin(RoundedNumericBox num, int max, int x, int y)
    {
        num.Minimum = 0;
        num.Maximum = max;
        num.Location = new Point(x, y);
        num.Size = new Size(64, 34);
        num.ShowButtons = false;
        num.SurfaceBack = Color.White;
        num.Font = UiTheme.CreateFont(9.8f, FontStyle.Bold);
    }

    private void LoadFieldsFromGroup()
    {
        _txtName.Text = ResultGroup.Name;
        _colorPicker.SelectedKey = ResultGroup.ColorKey;
        _cboMode.SelectedIndex = ResultGroup.Rules.ParsedMode == BlockMode.Strict ? 1 : 0;
        _swEnabled.SetCheckedSilent(ResultGroup.Enabled);
        _numBasePause.Value = Math.Clamp(ResultGroup.Rules.BasePauseSeconds, 0, 60);
        _numMaxSessionMin.Value = Math.Clamp(ResultGroup.Rules.MaxSessionMinutes, 1, 120);
        _numFrictionWait.Value = Math.Clamp(ResultGroup.Friction.WaitSeconds, 3, 120);
        _numMinReasonLen.Value = Math.Clamp(ResultGroup.Friction.MinReasonLength, 5, 100);

        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        if (ScheduleEngine.IsDetoxActiveNow(ResultGroup, nowMs))
        {
            _pillDetox.SetBadge("ĐANG KHÓA CỨNG", UiTheme.RoseSoft, UiTheme.Rose);
            _lblDetoxCurrent.Text = $"Không thể tắt, xóa hoặc nới lỏng — còn {ScheduleEngine.FormatRemaining(ResultGroup.DetoxUntilMs - nowMs)}.";
        }
        else
        {
            _pillDetox.SetBadge("ĐANG TẮT", UiTheme.SlateSoft, UiTheme.TextMuted);
            _lblDetoxCurrent.Text = "Khi bật Detox, nhóm sẽ bị khóa cứng không thể gỡ bỏ cho tới khi hết thời gian.";
        }
        _selectedDetoxHours = 0;
        RefreshDetoxChips();

        _swSchedEnabled.SetCheckedSilent(ResultGroup.Schedule.Enabled);
        _cboOutsideAction.SelectedIndex = ResultGroup.Schedule.ParsedOutsideAction switch
        {
            WindowAction.Mindful => 1,
            WindowAction.Strict => 2,
            _ => 0
        };
        RefreshWindowsList();

        if (string.Equals(_contentRules.Action, "overlay", StringComparison.OrdinalIgnoreCase)) _rbActionOverlay.Checked = true;
        else _rbActionBack.Checked = true;
        RebuildContentCards();

        RefreshWebAndExeLists();
    }

    private void UpdateFooterSummary()
    {
        var uiCount = _contentRules.UiHide.CountActive();
        var shorts = (_contentRules.BlockYoutubeShorts || _contentRules.BlockWebYoutubeShorts ? 1 : 0)
                   + (_contentRules.BlockFacebookReels ? 1 : 0)
                   + (_contentRules.BlockInstagramReels ? 1 : 0);
        _lblFooterSummary.Text = $"{_exeList.Count} app .exe  •  {_webRules.Count} web tự thêm  •  {shorts} Shorts/Reels  •  Ẩn {uiCount} mục giao diện";
    }

    private void RefreshWindowsList()
    {
        var idx = _lbWindows.SelectedIndex;
        _lbWindows.Items.Clear();
        foreach (var w in _windows)
        {
            var act = w.EffectiveAction switch { WindowAction.Strict => "Chặn cứng", WindowAction.Allow => "Mở tự do", _ => "Nhắc nhở" };
            _lbWindows.Items.Add($"{w.StartHour:00}:{w.StartMinute:00} → {w.EndHour:00}:{w.EndMinute:00}  •  {act}  {w.Label}".Trim());
        }
        if (_lbWindows.Items.Count > 0) _lbWindows.SelectedIndex = Math.Clamp(idx, 0, _lbWindows.Items.Count - 1);
    }

    private void OnWindowSelected()
    {
        if (_lbWindows.SelectedIndex < 0 || _lbWindows.SelectedIndex >= _windows.Count) return;
        var w = _windows[_lbWindows.SelectedIndex];
        _numStartH.Value = Math.Clamp(w.StartHour, 0, 23);
        _numStartM.Value = Math.Clamp(w.StartMinute, 0, 59);
        _numEndH.Value = Math.Clamp(w.EndHour, 0, 23);
        _numEndM.Value = Math.Clamp(w.EndMinute, 0, 59);
        _cboWinAction.SelectedIndex = w.EffectiveAction switch { WindowAction.Allow => 0, WindowAction.Strict => 2, _ => 1 };
        _txtWinLabel.Text = w.Label;
        foreach (var pill in _dayPills) pill.Selected = w.Days.Contains(pill.CalendarDay);
    }

    private void ApplyWindowEdits()
    {
        if (_lbWindows.SelectedIndex < 0 || _lbWindows.SelectedIndex >= _windows.Count) return;
        var w = _windows[_lbWindows.SelectedIndex];
        w.StartHour = (int)_numStartH.Value;
        w.StartMinute = (int)_numStartM.Value;
        w.EndHour = (int)_numEndH.Value;
        w.EndMinute = (int)_numEndM.Value;
        w.Action = _cboWinAction.SelectedIndex switch { 0 => "allow", 2 => "strict", _ => "mindful" };
        w.Strict = w.Action == "strict";
        w.Label = _txtWinLabel.Text.Trim();
        w.Days = _dayPills.Where(p => p.Selected).Select(p => p.CalendarDay).ToList();
        if (w.Days.Count == 0) w.Days = new List<int> { 2, 3, 4, 5, 6, 7, 1 };
        RefreshWindowsList();
    }

    private void AddNewWindow()
    {
        _windows.Add(new ScheduleWindow
        {
            Id = $"win_{Guid.NewGuid().ToString("N")[..6]}",
            StartHour = 8,
            StartMinute = 0,
            EndHour = 17,
            EndMinute = 0,
            Action = "mindful",
            Enabled = true,
            Days = new List<int> { 2, 3, 4, 5, 6, 7, 1 }
        });
        RefreshWindowsList();
        _lbWindows.SelectedIndex = _windows.Count - 1;
    }

    private void DeleteSelectedWindow()
    {
        if (_lbWindows.SelectedIndex < 0 || _lbWindows.SelectedIndex >= _windows.Count) return;
        _windows.RemoveAt(_lbWindows.SelectedIndex);
        RefreshWindowsList();
    }

    private void RefreshWebAndExeLists()
    {
        _lbWebRules.Items.Clear();
        foreach (var r in _webRules) _lbWebRules.Items.Add(r);

        _lbExes.Items.Clear();
        foreach (var e in _exeList) _lbExes.Items.Add(e);
        UpdateFooterSummary();
    }

    private void AddWebRule()
    {
        var norm = NormalizeWebRule(_txtNewWeb.Text);
        if (norm == null)
        {
            MessageBox.Show(this, "Tên miền hoặc đường dẫn không hợp lệ (ví dụ: tenmien.com hoặc youtube.com/shorts).", "Web tự thêm", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return;
        }
        if (!_webRules.Contains(norm, StringComparer.OrdinalIgnoreCase))
        {
            _webRules.Add(norm);
            RefreshWebAndExeLists();
        }
        _txtNewWeb.Clear();
    }

    private void RemoveWebRule()
    {
        if (_lbWebRules.SelectedItem is not string item) return;
        _webRules.Remove(item);
        RefreshWebAndExeLists();
    }

    private void PickRunningApps()
    {
        using var picker = new AppPickerDialog(_exeList);
        if (picker.ShowDialog(this) != DialogResult.OK) return;
        _exeList.Clear();
        _exeList.AddRange(picker.SelectedExes);
        RefreshWebAndExeLists();
    }

    private void AddExe()
    {
        using var dlg = new OpenFileDialog { Title = "Chọn file .exe cần chặn", Filter = "Ứng dụng (*.exe)|*.exe" };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;
        var name = Path.GetFileName(dlg.FileName);
        if (!string.IsNullOrWhiteSpace(name) && !_exeList.Any(x => string.Equals(x, name, StringComparison.OrdinalIgnoreCase)))
        {
            _exeList.Add(name);
            RefreshWebAndExeLists();
        }
    }

    private void RemoveExe()
    {
        if (_lbExes.SelectedItem is not string item) return;
        _exeList.Remove(item);
        RefreshWebAndExeLists();
    }

    private void OnSaveClicked()
    {
        var name = _txtName.Text.Trim();
        if (string.IsNullOrWhiteSpace(name))
        {
            SwitchTab(0);
            MessageBox.Show(this, "Vui lòng nhập tên nhóm.", "Thiếu thông tin", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            _txtName.Focus();
            return;
        }

        ResultGroup.Name = name;
        ResultGroup.ColorKey = _colorPicker.SelectedKey;
        ResultGroup.Rules.Mode = _cboMode.SelectedIndex == 1 ? "strict" : "mindful";
        ResultGroup.Rules.BasePauseSeconds = (int)_numBasePause.Value;
        ResultGroup.Rules.MaxSessionMinutes = (int)_numMaxSessionMin.Value;
        ResultGroup.Friction.WaitSeconds = (int)_numFrictionWait.Value;
        ResultGroup.Friction.MinReasonLength = (int)_numMinReasonLen.Value;
        ResultGroup.Enabled = _swEnabled.Checked;

        ResultGroup.Schedule.Enabled = _swSchedEnabled.Checked;
        ResultGroup.Schedule.OutsideAction = _cboOutsideAction.SelectedIndex switch { 1 => "mindful", 2 => "strict", _ => "allow" };
        ResultGroup.Schedule.Windows = _windows;
        if (_windows.Count > 0)
        {
            ResultGroup.Schedule.StartHour = _windows[0].StartHour;
            ResultGroup.Schedule.StartMinute = _windows[0].StartMinute;
            ResultGroup.Schedule.EndHour = _windows[0].EndHour;
            ResultGroup.Schedule.EndMinute = _windows[0].EndMinute;
            ResultGroup.Schedule.Days = new List<int>(_windows[0].Days);
            ResultGroup.Schedule.Strict = _windows[0].EffectiveAction == WindowAction.Strict;
        }

        if (_selectedDetoxHours > 0)
        {
            var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            ResultGroup.DetoxUntilMs = Math.Max(nowMs, ResultGroup.DetoxUntilMs) + (_selectedDetoxHours * 3600_000L);
        }

        _contentRules.Action = _rbActionOverlay.Checked ? "overlay" : "back";
        ResultGroup.ContentRules = _contentRules;
        ResultGroup.BlockedWebRules = new List<string>(_webRules);

        if (_originalGroup != null && IsRelaxingOriginal(_originalGroup, ResultGroup))
        {
            if (!FrictionDialog.ConfirmSensitiveChange(this, _originalGroup, $"Nới lỏng quy tắc nhóm “{_originalGroup.Name}”"))
            {
                return;
            }
        }

        DialogResult = DialogResult.OK;
        Close();
    }

    private static bool IsRelaxingOriginal(AppGroup oldG, AppGroup newG)
    {
        if (oldG.Enabled && !newG.Enabled) return true;
        if (oldG.Rules.ParsedMode == BlockMode.Strict && newG.Rules.ParsedMode != BlockMode.Strict) return true;
        if (newG.Rules.BasePauseSeconds < oldG.Rules.BasePauseSeconds) return true;
        if (newG.Rules.MaxSessionMinutes > oldG.Rules.MaxSessionMinutes) return true;
        if (newG.Friction.WaitSeconds < oldG.Friction.WaitSeconds) return true;
        if (newG.Friction.MinReasonLength < oldG.Friction.MinReasonLength) return true;
        if (oldG.Schedule.Enabled && !newG.Schedule.Enabled && newG.Rules.ParsedMode != BlockMode.Strict) return true;
        if (oldG.ContentRules.BlockYoutubeShorts && !newG.ContentRules.BlockYoutubeShorts) return true;
        if (oldG.ContentRules.BlockFacebookReels && !newG.ContentRules.BlockFacebookReels) return true;
        if (oldG.ContentRules.BlockInstagramReels && !newG.ContentRules.BlockInstagramReels) return true;
        if (oldG.ContentRules.BlockWebFacebook && !newG.ContentRules.BlockWebFacebook) return true;
        if (oldG.ContentRules.BlockWebInstagram && !newG.ContentRules.BlockWebInstagram) return true;
        if (oldG.ContentRules.BlockWebTiktok && !newG.ContentRules.BlockWebTiktok) return true;
        if (oldG.ContentRules.BlockWebYoutubeShorts && !newG.ContentRules.BlockWebYoutubeShorts) return true;
        if (newG.ContentRules.UiHide.AnyRelaxedComparedTo(oldG.ContentRules.UiHide)) return true;
        if (oldG.BlockedWebRules.Any(r => !newG.BlockedWebRules.Contains(r, StringComparer.OrdinalIgnoreCase))) return true;
        return false;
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
        {
            return null;
        }
        return s;
    }

    private static AppGroup CreateBlankGroup() => new()
    {
        Id = $"grp_{Guid.NewGuid().ToString("N")[..8]}",
        Name = "Nhóm mới",
        ColorKey = "teal",
        Enabled = true,
        Rules = new ScreenZenRules { Mode = "mindful" },
        Schedule = new ScheduleConfig
        {
            Enabled = true,
            OutsideAction = "allow",
            Windows = new List<ScheduleWindow>
            {
                new() { Id = "win_0", StartHour = 8, StartMinute = 0, EndHour = 22, EndMinute = 0, Action = "mindful", Enabled = true }
            }
        },
        ContentRules = new GroupContentRules { Action = "back", UiHide = new UiHideRules() }
    };

    private static AppGroup CloneGroup(AppGroup src, bool newId) => new()
    {
        Id = newId ? $"grp_{Guid.NewGuid().ToString("N")[..8]}" : src.Id,
        Name = newId ? $"{src.Name} (Bản sao)" : src.Name,
        ColorKey = src.ColorKey,
        Enabled = src.Enabled,
        Packages = new List<string>(src.Packages),
        Rules = new ScreenZenRules
        {
            Mode = src.Rules.Mode,
            BasePauseSeconds = src.Rules.BasePauseSeconds,
            ExtraPausePerOpenSeconds = src.Rules.ExtraPausePerOpenSeconds,
            MaxSessionMinutes = src.Rules.MaxSessionMinutes,
            MaxDailyOpensPerApp = src.Rules.MaxDailyOpensPerApp,
            MaxDailyMinutesPerApp = src.Rules.MaxDailyMinutesPerApp,
            CooldownMinutes = src.Rules.CooldownMinutes
        },
        Schedule = new ScheduleConfig
        {
            Enabled = src.Schedule.Enabled,
            Strict = src.Schedule.Strict,
            OutsideAction = src.Schedule.OutsideAction,
            StartHour = src.Schedule.StartHour,
            StartMinute = src.Schedule.StartMinute,
            EndHour = src.Schedule.EndHour,
            EndMinute = src.Schedule.EndMinute,
            Days = new List<int>(src.Schedule.Days),
            Windows = src.Schedule.Windows.Select(CloneWindow).ToList()
        },
        Friction = new GroupFrictionConfig
        {
            Level = src.Friction.Level,
            WaitSeconds = src.Friction.WaitSeconds,
            RequireMath = src.Friction.RequireMath,
            RequirePhrase = src.Friction.RequirePhrase,
            RequireReason = src.Friction.RequireReason,
            MinReasonLength = src.Friction.MinReasonLength,
            RequireFinalConfirm = src.Friction.RequireFinalConfirm,
            FinalConfirmWaitSeconds = src.Friction.FinalConfirmWaitSeconds,
            LockDuringStrictSchedule = src.Friction.LockDuringStrictSchedule
        },
        PausedUntilMs = src.PausedUntilMs,
        DetoxUntilMs = newId ? 0 : src.DetoxUntilMs,
        BlockedWebRules = new List<string>(src.BlockedWebRules),
        ContentRules = new GroupContentRules
        {
            BlockYoutubeShorts = src.ContentRules.BlockYoutubeShorts,
            BlockFacebookReels = src.ContentRules.BlockFacebookReels,
            BlockInstagramReels = src.ContentRules.BlockInstagramReels,
            BlockZaloVideo = src.ContentRules.BlockZaloVideo,
            BlockShopeeVideo = src.ContentRules.BlockShopeeVideo,
            BlockWebFacebook = src.ContentRules.BlockWebFacebook,
            BlockWebInstagram = src.ContentRules.BlockWebInstagram,
            BlockWebTiktok = src.ContentRules.BlockWebTiktok,
            BlockWebYoutubeShorts = src.ContentRules.BlockWebYoutubeShorts,
            Action = src.ContentRules.Action,
            UiHide = (src.ContentRules.UiHide ?? new UiHideRules()).Clone()
        }
    };

    private static ScheduleWindow CloneWindow(ScheduleWindow w) => new()
    {
        Id = w.Id,
        StartHour = w.StartHour,
        StartMinute = w.StartMinute,
        EndHour = w.EndHour,
        EndMinute = w.EndMinute,
        Strict = w.Strict,
        Action = w.Action,
        Enabled = w.Enabled,
        Label = w.Label,
        Days = new List<int>(w.Days)
    };
}
