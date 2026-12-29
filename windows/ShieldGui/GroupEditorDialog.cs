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
    private static readonly (string Key, string Label)[] ColorChoices =
    {
        ("teal", "Teal (Mặc định)"),
        ("coral", "San hô (Coral)"),
        ("blue", "Xanh dương"),
        ("amber", "Hổ phách"),
        ("purple", "Tím"),
        ("emerald", "Ngọc lục bảo")
    };

    private static readonly (int CalDay, string Label)[] CalendarDays =
    {
        (2, "T2"), (3, "T3"), (4, "T4"), (5, "T5"), (6, "T6"), (7, "T7"), (1, "CN")
    };

    private readonly AppGroup? _originalGroup;
    private readonly List<ScheduleWindow> _windows;
    private readonly List<string> _webRules;
    private readonly List<string> _exeList;

    private readonly TextBox _txtName = new();
    private readonly ComboBox _cboColor = new();
    private readonly ComboBox _cboMode = new();
    private readonly CheckBox _chkEnabled = new();

    // Schedule
    private readonly CheckBox _chkSchedEnabled = new();
    private readonly ComboBox _cboOutsideAction = new();
    private readonly ListBox _lbWindows = new();
    private readonly NumericUpDown _numStartH = new();
    private readonly NumericUpDown _numStartM = new();
    private readonly NumericUpDown _numEndH = new();
    private readonly NumericUpDown _numEndM = new();
    private readonly ComboBox _cboWinAction = new();
    private readonly TextBox _txtWinLabel = new();
    private readonly CheckBox[] _chkDays = new CheckBox[7];

    // Detox
    private readonly Label _lblDetoxCurrent = new();
    private readonly ComboBox _cboDetoxAdd = new();

    // Content rules (9 switches + action)
    private readonly CheckBox _chkYtShorts = new() { Text = "YouTube Shorts" };
    private readonly CheckBox _chkFbReels = new() { Text = "Facebook Reels" };
    private readonly CheckBox _chkIgReels = new() { Text = "Instagram Reels" };
    private readonly CheckBox _chkZaloVideo = new() { Text = "Zalo Video" };
    private readonly CheckBox _chkShopeeVideo = new() { Text = "Shopee Video" };
    private readonly CheckBox _chkWebFb = new() { Text = "Web Facebook (fb.com, fb.watch)" };
    private readonly CheckBox _chkWebIg = new() { Text = "Web Instagram" };
    private readonly CheckBox _chkWebTiktok = new() { Text = "Web TikTok" };
    private readonly CheckBox _chkWebYtShorts = new() { Text = "Web YouTube Shorts (/shorts)" };
    private readonly RadioButton _rbActionBack = new() { Text = "Tự bấm Back / về trang chủ (ưu tiên cả khi Detox)" };
    private readonly RadioButton _rbActionOverlay = new() { Text = "Hiện màn che thông báo chặn" };

    // Web rules & Windows .exe
    private readonly TextBox _txtNewWeb = new();
    private readonly ListBox _lbWebRules = new();
    private readonly ListBox _lbExes = new();

    public AppGroup ResultGroup { get; private set; }
    public List<string> ResultExes => _exeList;

    public GroupEditorDialog(AppGroup? existingGroup, IEnumerable<string>? existingExes, bool isCopy = false)
    {
        _originalGroup = isCopy ? null : existingGroup;
        ResultGroup = existingGroup != null ? CloneGroup(existingGroup, isCopy) : CreateBlankGroup();
        _windows = ResultGroup.Schedule.Windows.Select(CloneWindow).ToList();
        _webRules = new List<string>(ResultGroup.BlockedWebRules);
        _exeList = new List<string>(existingExes ?? Enumerable.Empty<string>());

        Text = existingGroup == null
            ? "Tạo nhóm chặn mới"
            : isCopy ? $"Sao chép nhóm: {existingGroup.Name}" : $"Chỉnh sửa nhóm: {existingGroup.Name}";
        Size = new Size(820, 680);
        MinimumSize = new Size(780, 620);
        StartPosition = FormStartPosition.CenterParent;
        BackColor = UiTheme.PageBg;
        Font = UiTheme.CreateFont(9.2f);

        var tabs = new TabControl { Dock = DockStyle.Fill, Padding = new Point(10, 6) };
        var tpGeneral = new TabPage("Chung & Detox") { BackColor = Color.White, Padding = new Padding(16) };
        var tpSchedule = new TabPage("Lịch giờ (T2-CN)") { BackColor = Color.White, Padding = new Padding(16) };
        var tpContent = new TabPage("Shorts / Reels / Web") { BackColor = Color.White, Padding = new Padding(16), AutoScroll = true };
        var tpApps = new TabPage("Web tự thêm & App .exe") { BackColor = Color.White, Padding = new Padding(16) };

        BuildGeneralTab(tpGeneral);
        BuildScheduleTab(tpSchedule);
        BuildContentTab(tpContent);
        BuildAppsTab(tpApps);
        tabs.TabPages.AddRange(new[] { tpGeneral, tpSchedule, tpContent, tpApps });

        var footer = new Panel { Dock = DockStyle.Bottom, Height = 60, BackColor = UiTheme.PageBg, Padding = new Padding(16, 12, 16, 12) };
        var btnSave = new PillButton
        {
            Text = "Lưu nhóm",
            Size = new Size(132, 36),
            Location = new Point(542, 12),
            Anchor = AnchorStyles.Top | AnchorStyles.Right,
            CornerRadius = 10,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(9.5f, FontStyle.Bold)
        };
        btnSave.Click += (_, _) => OnSaveClicked();

        var btnCancel = new PillButton
        {
            Text = "Hủy",
            Size = new Size(100, 36),
            Location = new Point(684, 12),
            Anchor = AnchorStyles.Top | AnchorStyles.Right,
            CornerRadius = 10,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            DialogResult = DialogResult.Cancel
        };

        footer.Controls.AddRange(new Control[] { btnSave, btnCancel });
        Controls.Add(tabs);
        Controls.Add(footer);
        CancelButton = btnCancel;

        LoadFieldsFromGroup();
    }

    private void BuildGeneralTab(TabPage page)
    {
        var lblName = new Label { Text = "Tên nhóm:", Location = new Point(16, 18), AutoSize = true, Font = UiTheme.CreateFont(9.5f, FontStyle.Bold) };
        _txtName.Location = new Point(16, 42);
        _txtName.Size = new Size(360, 28);

        var lblColor = new Label { Text = "Màu nhận diện:", Location = new Point(400, 18), AutoSize = true, Font = UiTheme.CreateFont(9.5f, FontStyle.Bold) };
        _cboColor.Location = new Point(400, 42);
        _cboColor.Size = new Size(220, 28);
        _cboColor.DropDownStyle = ComboBoxStyle.DropDownList;
        foreach (var (_, label) in ColorChoices) _cboColor.Items.Add(label);

        var lblMode = new Label { Text = "Chế độ mặc định (khi tắt lịch):", Location = new Point(16, 88), AutoSize = true, Font = UiTheme.CreateFont(9.5f, FontStyle.Bold) };
        _cboMode.Location = new Point(16, 112);
        _cboMode.Size = new Size(260, 28);
        _cboMode.DropDownStyle = ComboBoxStyle.DropDownList;
        _cboMode.Items.AddRange(new object[] { "Nhắc nhở (mindful)", "Chặn cứng (strict)" });

        _chkEnabled.Text = "Bật nhóm này";
        _chkEnabled.Location = new Point(310, 114);
        _chkEnabled.AutoSize = true;
        _chkEnabled.Font = UiTheme.CreateFont(9.5f, FontStyle.Bold);

        var detoxBox = new GroupBox
        {
            Text = "Detox khóa cứng (không thể tắt/xóa cho tới khi hết giờ)",
            Location = new Point(16, 165),
            Size = new Size(730, 130),
            Font = UiTheme.CreateFont(9.5f, FontStyle.Bold)
        };
        _lblDetoxCurrent.Location = new Point(16, 30);
        _lblDetoxCurrent.Size = new Size(690, 24);
        _lblDetoxCurrent.Font = UiTheme.CreateFont(9.2f);
        _lblDetoxCurrent.ForeColor = UiTheme.AccentDark;

        var lblAddDetox = new Label { Text = "Kích hoạt / gia hạn Detox:", Location = new Point(16, 68), AutoSize = true, Font = UiTheme.CreateFont(9.2f) };
        _cboDetoxAdd.Location = new Point(200, 64);
        _cboDetoxAdd.Size = new Size(240, 28);
        _cboDetoxAdd.DropDownStyle = ComboBoxStyle.DropDownList;
        _cboDetoxAdd.Font = UiTheme.CreateFont(9.2f);
        _cboDetoxAdd.Items.AddRange(new object[]
        {
            "Không thay đổi",
            "Bật Detox 1 giờ",
            "Bật Detox 4 giờ",
            "Bật Detox 12 giờ",
            "Bật Detox 1 ngày (24h)",
            "Bật Detox 3 ngày",
            "Bật Detox 7 ngày"
        });
        _cboDetoxAdd.SelectedIndex = 0;

        detoxBox.Controls.AddRange(new Control[] { _lblDetoxCurrent, lblAddDetox, _cboDetoxAdd });
        page.Controls.AddRange(new Control[] { lblName, _txtName, lblColor, _cboColor, lblMode, _cboMode, _chkEnabled, detoxBox });
    }

    private void BuildScheduleTab(TabPage page)
    {
        _chkSchedEnabled.Text = "Bật lịch theo khung giờ";
        _chkSchedEnabled.Location = new Point(16, 14);
        _chkSchedEnabled.AutoSize = true;
        _chkSchedEnabled.Font = UiTheme.CreateFont(9.5f, FontStyle.Bold);

        var lblOutside = new Label { Text = "Ngoài khung giờ:", Location = new Point(250, 16), AutoSize = true };
        _cboOutsideAction.Location = new Point(360, 12);
        _cboOutsideAction.Size = new Size(200, 28);
        _cboOutsideAction.DropDownStyle = ComboBoxStyle.DropDownList;
        _cboOutsideAction.Items.AddRange(new object[] { "Mở tự do (allow)", "Nhắc nhở (mindful)", "Chặn cứng (strict)" });

        _lbWindows.Location = new Point(16, 52);
        _lbWindows.Size = new Size(320, 420);
        _lbWindows.SelectedIndexChanged += (_, _) => OnWindowSelected();

        var editorBox = new GroupBox
        {
            Text = "Chi tiết khung giờ (hỗ trợ qua đêm, vd 22:00 → 07:00)",
            Location = new Point(352, 52),
            Size = new Size(400, 340)
        };

        var lblStart = new Label { Text = "Bắt đầu:", Location = new Point(16, 34), AutoSize = true };
        ConfigureHourMin(_numStartH, 23, 95, 30);
        ConfigureHourMin(_numStartM, 59, 155, 30);

        var lblEnd = new Label { Text = "Kết thúc:", Location = new Point(16, 72), AutoSize = true };
        ConfigureHourMin(_numEndH, 23, 95, 68);
        ConfigureHourMin(_numEndM, 59, 155, 68);

        var lblAct = new Label { Text = "Mức chặn:", Location = new Point(16, 112), AutoSize = true };
        _cboWinAction.Location = new Point(95, 108);
        _cboWinAction.Size = new Size(210, 28);
        _cboWinAction.DropDownStyle = ComboBoxStyle.DropDownList;
        _cboWinAction.Items.AddRange(new object[] { "Mở tự do (allow)", "Nhắc nhở (mindful)", "Chặn cứng (strict)" });

        var lblWinLabel = new Label { Text = "Nhãn:", Location = new Point(16, 150), AutoSize = true };
        _txtWinLabel.Location = new Point(95, 146);
        _txtWinLabel.Size = new Size(210, 26);

        var lblDays = new Label { Text = "Ngày áp dụng trong tuần:", Location = new Point(16, 188), AutoSize = true };
        for (var i = 0; i < CalendarDays.Length; i++)
        {
            _chkDays[i] = new CheckBox
            {
                Text = CalendarDays[i].Label,
                Tag = CalendarDays[i].CalDay,
                Location = new Point(16 + (i * 52), 214),
                AutoSize = true
            };
            editorBox.Controls.Add(_chkDays[i]);
        }

        var btnApplyWin = new PillButton
        {
            Text = "Cập nhật khung",
            Location = new Point(16, 260),
            Size = new Size(128, 34),
            CornerRadius = 9,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnApplyWin.Click += (_, _) => ApplyWindowEdits();

        var btnAddWin = new PillButton
        {
            Text = "+ Thêm khung",
            Location = new Point(150, 260),
            Size = new Size(116, 34),
            CornerRadius = 9,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnAddWin.Click += (_, _) => AddNewWindow();

        var btnDelWin = new PillButton
        {
            Text = "Xóa khung",
            Location = new Point(272, 260),
            Size = new Size(104, 34),
            CornerRadius = 9,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnDelWin.Click += (_, _) => DeleteSelectedWindow();

        editorBox.Controls.AddRange(new Control[]
        {
            lblStart, _numStartH, _numStartM, lblEnd, _numEndH, _numEndM,
            lblAct, _cboWinAction, lblWinLabel, _txtWinLabel, lblDays,
            btnApplyWin, btnAddWin, btnDelWin
        });

        page.Controls.AddRange(new Control[] { _chkSchedEnabled, lblOutside, _cboOutsideAction, _lbWindows, editorBox });
    }

    private void BuildContentTab(TabPage page)
    {
        var lbl1 = new Label { Text = "1. Chặn Video ngắn & Nền tảng web (mặc định tắt hết khi tạo nhóm mới):", Location = new Point(16, 14), AutoSize = true, Font = UiTheme.CreateFont(9.8f, FontStyle.Bold) };
        var checks = new[]
        {
            _chkYtShorts, _chkFbReels, _chkIgReels, _chkZaloVideo, _chkShopeeVideo,
            _chkWebFb, _chkWebIg, _chkWebTiktok, _chkWebYtShorts
        };
        for (var i = 0; i < checks.Length; i++)
        {
            checks[i].Location = new Point(24 + (i % 2) * 350, 48 + (i / 2) * 34);
            checks[i].AutoSize = true;
            page.Controls.Add(checks[i]);
        }

        var actionBox = new GroupBox
        {
            Text = "2. Hành động khi chạm Shorts / Reels / Web bị chặn",
            Location = new Point(16, 236),
            Size = new Size(720, 106),
            Font = UiTheme.CreateFont(9.5f, FontStyle.Bold)
        };
        _rbActionBack.Location = new Point(18, 32);
        _rbActionBack.AutoSize = true;
        _rbActionBack.Font = UiTheme.CreateFont(9.2f);
        _rbActionOverlay.Location = new Point(18, 64);
        _rbActionOverlay.AutoSize = true;
        _rbActionOverlay.Font = UiTheme.CreateFont(9.2f);
        actionBox.Controls.AddRange(new Control[] { _rbActionBack, _rbActionOverlay });

        page.Controls.Add(lbl1);
        page.Controls.Add(actionBox);
    }

    private void BuildAppsTab(TabPage page)
    {
        // Left: Web rules
        var lblWeb = new Label { Text = "Tên miền / đường dẫn web tự thêm (vd: reddit.com, youtube.com/shorts):", Location = new Point(16, 14), AutoSize = true, Font = UiTheme.CreateFont(9.3f, FontStyle.Bold) };
        _txtNewWeb.Location = new Point(16, 40);
        _txtNewWeb.Size = new Size(250, 28);
        _txtNewWeb.PlaceholderText = "Ví dụ: reddit.com";

        var btnAddWeb = new PillButton
        {
            Text = "+ Thêm",
            Location = new Point(272, 38),
            Size = new Size(78, 30),
            CornerRadius = 8,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnAddWeb.Click += (_, _) => AddWebRule();

        _lbWebRules.Location = new Point(16, 76);
        _lbWebRules.Size = new Size(334, 340);

        var btnDelWeb = new PillButton
        {
            Text = "Xóa web đã chọn",
            Location = new Point(16, 424),
            Size = new Size(156, 32),
            CornerRadius = 8,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnDelWeb.Click += (_, _) => RemoveWebRule();

        // Right: Windows .exe
        var lblExe = new Label { Text = "Ứng dụng Windows bị chặn (.exe):", Location = new Point(380, 14), AutoSize = true, Font = UiTheme.CreateFont(9.3f, FontStyle.Bold) };
        _lbExes.Location = new Point(380, 76);
        _lbExes.Size = new Size(360, 340);

        var btnPickRunning = new PillButton
        {
            Text = "+ Chọn app đang chạy...",
            Location = new Point(380, 38),
            Size = new Size(184, 30),
            CornerRadius = 8,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            Font = UiTheme.CreateFont(8.6f, FontStyle.Bold)
        };
        btnPickRunning.Click += (_, _) => PickRunningApps();

        var btnBrowseExe = new PillButton
        {
            Text = "Duyệt .exe...",
            Location = new Point(572, 38),
            Size = new Size(116, 30),
            CornerRadius = 8,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.6f, FontStyle.Bold)
        };
        btnBrowseExe.Click += (_, _) => AddExe();

        var btnDelExe = new PillButton
        {
            Text = "Xóa .exe đã chọn",
            Location = new Point(380, 424),
            Size = new Size(156, 32),
            CornerRadius = 8,
            NormalBack = UiTheme.RoseSoft,
            HoverBack = Color.FromArgb(254, 226, 226),
            PressedBack = Color.FromArgb(254, 202, 202),
            NormalFore = UiTheme.Rose,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnDelExe.Click += (_, _) => RemoveExe();

        page.Controls.AddRange(new Control[]
        {
            lblWeb, _txtNewWeb, btnAddWeb, _lbWebRules, btnDelWeb,
            lblExe, btnPickRunning, btnBrowseExe, _lbExes, btnDelExe
        });
    }

    private static void ConfigureHourMin(NumericUpDown num, int max, int x, int y)
    {
        num.Minimum = 0;
        num.Maximum = max;
        num.Location = new Point(x, y);
        num.Size = new Size(54, 26);
    }

    private void LoadFieldsFromGroup()
    {
        _txtName.Text = ResultGroup.Name;
        var colorIdx = Array.FindIndex(ColorChoices, c => string.Equals(c.Key, ResultGroup.ColorKey, StringComparison.OrdinalIgnoreCase));
        _cboColor.SelectedIndex = colorIdx >= 0 ? colorIdx : 0;
        _cboMode.SelectedIndex = ResultGroup.Rules.ParsedMode == BlockMode.Strict ? 1 : 0;
        _chkEnabled.Checked = ResultGroup.Enabled;

        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        _lblDetoxCurrent.Text = ScheduleEngine.IsDetoxActiveNow(ResultGroup, nowMs)
            ? $"Đang Detox khóa cứng (còn {ScheduleEngine.FormatRemaining(ResultGroup.DetoxUntilMs - nowMs)})"
            : "Hiện không bật Detox.";

        _chkSchedEnabled.Checked = ResultGroup.Schedule.Enabled;
        _cboOutsideAction.SelectedIndex = ResultGroup.Schedule.ParsedOutsideAction switch
        {
            WindowAction.Mindful => 1,
            WindowAction.Strict => 2,
            _ => 0
        };
        RefreshWindowsList();

        var cr = ResultGroup.ContentRules;
        _chkYtShorts.Checked = cr.BlockYoutubeShorts;
        _chkFbReels.Checked = cr.BlockFacebookReels;
        _chkIgReels.Checked = cr.BlockInstagramReels;
        _chkZaloVideo.Checked = cr.BlockZaloVideo;
        _chkShopeeVideo.Checked = cr.BlockShopeeVideo;
        _chkWebFb.Checked = cr.BlockWebFacebook;
        _chkWebIg.Checked = cr.BlockWebInstagram;
        _chkWebTiktok.Checked = cr.BlockWebTiktok;
        _chkWebYtShorts.Checked = cr.BlockWebYoutubeShorts;
        if (string.Equals(cr.Action, "overlay", StringComparison.OrdinalIgnoreCase)) _rbActionOverlay.Checked = true;
        else _rbActionBack.Checked = true;

        RefreshWebAndExeLists();
    }

    private void RefreshWindowsList()
    {
        var idx = _lbWindows.SelectedIndex;
        _lbWindows.Items.Clear();
        foreach (var w in _windows)
        {
            var act = w.EffectiveAction switch { WindowAction.Strict => "Chặn cứng", WindowAction.Allow => "Mở tự do", _ => "Nhắc nhở" };
            _lbWindows.Items.Add($"{w.StartHour:00}:{w.StartMinute:00} → {w.EndHour:00}:{w.EndMinute:00} [{act}] {w.Label}".Trim());
        }
        if (_lbWindows.Items.Count > 0)
        {
            _lbWindows.SelectedIndex = Math.Clamp(idx, 0, _lbWindows.Items.Count - 1);
        }
    }

    private void OnWindowSelected()
    {
        if (_lbWindows.SelectedIndex < 0 || _lbWindows.SelectedIndex >= _windows.Count) return;
        var w = _windows[_lbWindows.SelectedIndex];
        _numStartH.Value = Math.Clamp(w.StartHour, 0, 23);
        _numStartM.Value = Math.Clamp(w.StartMinute, 0, 59);
        _numEndH.Value = Math.Clamp(w.EndHour, 0, 23);
        _numEndM.Value = Math.Clamp(w.EndMinute, 0, 59);
        _cboWinAction.SelectedIndex = w.EffectiveAction switch
        {
            WindowAction.Allow => 0,
            WindowAction.Strict => 2,
            _ => 1
        };
        _txtWinLabel.Text = w.Label;
        foreach (var chk in _chkDays)
        {
            var day = (int)chk.Tag!;
            chk.Checked = w.Days.Contains(day);
        }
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
        w.Days = _chkDays.Where(c => c.Checked).Select(c => (int)c.Tag!).ToList();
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
    }

    private void AddWebRule()
    {
        var norm = NormalizeWebRule(_txtNewWeb.Text);
        if (norm == null)
        {
            MessageBox.Show(this, "Tên miền hoặc đường dẫn không hợp lệ (vd: reddit.com hoặc youtube.com/shorts).", "Web tự thêm", MessageBoxButtons.OK, MessageBoxIcon.Warning);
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
            MessageBox.Show(this, "Vui lòng nhập tên nhóm.", "Thiếu thông tin", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return;
        }

        // Apply edits into candidate group
        ResultGroup.Name = name;
        ResultGroup.ColorKey = ColorChoices[Math.Max(0, _cboColor.SelectedIndex)].Key;
        ResultGroup.Rules.Mode = _cboMode.SelectedIndex == 1 ? "strict" : "mindful";
        ResultGroup.Enabled = _chkEnabled.Checked;

        ResultGroup.Schedule.Enabled = _chkSchedEnabled.Checked;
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

        var addDetoxMs = _cboDetoxAdd.SelectedIndex switch
        {
            1 => 1L * 3600_000L,
            2 => 4L * 3600_000L,
            3 => 12L * 3600_000L,
            4 => 24L * 3600_000L,
            5 => 72L * 3600_000L,
            6 => 168L * 3600_000L,
            _ => 0L
        };
        if (addDetoxMs > 0)
        {
            var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            var baseMs = Math.Max(nowMs, ResultGroup.DetoxUntilMs);
            ResultGroup.DetoxUntilMs = baseMs + addDetoxMs;
        }

        ResultGroup.ContentRules.BlockYoutubeShorts = _chkYtShorts.Checked;
        ResultGroup.ContentRules.BlockFacebookReels = _chkFbReels.Checked;
        ResultGroup.ContentRules.BlockInstagramReels = _chkIgReels.Checked;
        ResultGroup.ContentRules.BlockZaloVideo = _chkZaloVideo.Checked;
        ResultGroup.ContentRules.BlockShopeeVideo = _chkShopeeVideo.Checked;
        ResultGroup.ContentRules.BlockWebFacebook = _chkWebFb.Checked;
        ResultGroup.ContentRules.BlockWebInstagram = _chkWebIg.Checked;
        ResultGroup.ContentRules.BlockWebTiktok = _chkWebTiktok.Checked;
        ResultGroup.ContentRules.BlockWebYoutubeShorts = _chkWebYtShorts.Checked;
        ResultGroup.ContentRules.Action = _rbActionOverlay.Checked ? "overlay" : "back";

        ResultGroup.BlockedWebRules = new List<string>(_webRules);

        // Friction check when relaxing an existing active/strict/Detox group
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

    private bool IsRelaxingOriginal(AppGroup oldG, AppGroup newG)
    {
        if (oldG.Enabled && !newG.Enabled) return true;
        if (oldG.Rules.ParsedMode == BlockMode.Strict && newG.Rules.ParsedMode != BlockMode.Strict) return true;
        if (oldG.Schedule.Enabled && !newG.Schedule.Enabled && newG.Rules.ParsedMode != BlockMode.Strict) return true;
        if (oldG.ContentRules.BlockYoutubeShorts && !newG.ContentRules.BlockYoutubeShorts) return true;
        if (oldG.ContentRules.BlockFacebookReels && !newG.ContentRules.BlockFacebookReels) return true;
        if (oldG.ContentRules.BlockInstagramReels && !newG.ContentRules.BlockInstagramReels) return true;
        if (oldG.ContentRules.BlockWebFacebook && !newG.ContentRules.BlockWebFacebook) return true;
        if (oldG.ContentRules.BlockWebInstagram && !newG.ContentRules.BlockWebInstagram) return true;
        if (oldG.ContentRules.BlockWebTiktok && !newG.ContentRules.BlockWebTiktok) return true;
        if (oldG.ContentRules.BlockWebYoutubeShorts && !newG.ContentRules.BlockWebYoutubeShorts) return true;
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
        ContentRules = new GroupContentRules { Action = "back" }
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
            Action = src.ContentRules.Action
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
