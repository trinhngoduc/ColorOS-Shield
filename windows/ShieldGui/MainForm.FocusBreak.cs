using System;
using System.Collections.Generic;
using System.Drawing;
using System.Linq;
using System.Media;
using System.Windows.Forms;
using ColorOSShield.Core;

namespace ColorOSShield.Gui;

public sealed partial class MainForm
{
    // Focus (Pomodoro + Stats + Streak) tab
    private readonly Panel _tabFocus = new() { Dock = DockStyle.Fill, BackColor = UiTheme.PageBg, AutoScroll = true, Padding = new Padding(26, 22, 26, 26) };
    private readonly RoundedCard _pomoCard = new();
    private readonly StatusPill _pillPomoMode = new();
    private readonly Label _lblPomoTimer = new();
    private readonly Label _lblPomoHint = new();
    private readonly ModernComboBox _cboPomoWorkMin = new();
    private readonly ModernComboBox _cboPomoDetoxGroup = new();
    private readonly CheckBox _chkPomoDetox = new();
    private readonly PillButton _btnPomoStartPause = new();
    private readonly PillButton _btnPomoReset = new();
    private readonly PillButton _btnPomoCompleteNow = new();

    private readonly Panel _focusStatsRow = new();
    private readonly Label _lblFocusTodayMin = new();
    private readonly Label _lblFocusTodaySessions = new();
    private readonly Label _lblFocusStreak = new();
    private readonly Label _lblFocusBlockedToday = new();
    private readonly RoundedCard _focusChartCard = new();
    private readonly FocusBarChart _focusBarChart = new();

    private readonly System.Windows.Forms.Timer _clockTimer = new() { Interval = 1000 };
    private bool _pomoRunning;
    private bool _pomoPaused;
    private int _pomoPlannedMinutes = 25;
    private int _pomoRemainingSeconds = 25 * 60;

    private void InitializeFocusSupport()
    {
        _clockTimer.Tick += (_, _) => OnSecondTick();
        _clockTimer.Start();
    }

    private void DisposeFocusSupport()
    {
        _clockTimer.Stop();
        _clockTimer.Dispose();
    }

    private static void LayoutEqualColumns(Panel container, int gap)
    {
        var count = container.Controls.Count;
        if (count == 0 || container.Width <= 10) return;
        var totalGap = gap * (count - 1);
        var cardW = Math.Max(120, (container.Width - totalGap) / count);
        var x = 0;
        for (var i = 0; i < count; i++)
        {
            var isLast = i == count - 1;
            var w = isLast ? Math.Max(120, container.Width - x) : cardW;
            container.Controls[i].SetBounds(x, 0, w, container.Height);
            x += w + gap;
        }
    }

    private void BuildFocusTab()
    {
        var stack = new FlowLayoutPanel
        {
            Name = "focusStack",
            Dock = DockStyle.Top,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoSize = true,
            BackColor = UiTheme.PageBg
        };

        var title = new Label
        {
            Text = "Tập trung & Thống kê",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(17.5f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            AutoSize = true,
            Margin = new Padding(2, 0, 0, 2)
        };
        var sub = new Label
        {
            Text = "Phiên tập trung Pomodoro kết hợp khóa Detox, chuỗi ngày streak và biểu đồ 7 ngày gần nhất",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(9.0f),
            ForeColor = UiTheme.TextMuted,
            AutoSize = true,
            Margin = new Padding(3, 0, 0, 14)
        };

        // Pomodoro card
        _pomoCard.Height = 224;
        _pomoCard.CornerRadius = 18;
        _pomoCard.GradientStart = UiTheme.HeroStart;
        _pomoCard.GradientMid = UiTheme.HeroCenter;
        _pomoCard.GradientEnd = UiTheme.HeroEnd;
        _pomoCard.ShowShadow = false;
        _pomoCard.ShowHeroDecor = true;
        _pomoCard.BorderColor = Color.FromArgb(65, 75, 130);
        _pomoCard.Margin = new Padding(0, 0, 0, 16);

        _pillPomoMode.Location = new Point(26, 20);
        _pillPomoMode.UseParentGradient = true;
        _pillPomoMode.UseRoundedRegion = false;
        _pillPomoMode.SetBadge("POMODORO SẴN SÀNG", Color.FromArgb(46, 42, 114), Color.FromArgb(224, 231, 255), Color.FromArgb(129, 140, 248), Color.FromArgb(165, 180, 252));

        _lblPomoTimer.Text = "25:00";
        _lblPomoTimer.Location = new Point(24, 52);
        _lblPomoTimer.AutoSize = true;
        _lblPomoTimer.ForeColor = Color.White;
        _lblPomoTimer.BackColor = Color.Transparent;
        _lblPomoTimer.Font = UiTheme.CreateFont(34f, FontStyle.Bold);

        _lblPomoHint.Text = "Chọn thời lượng và bấm Bắt đầu để đếm giờ tập trung thật.";
        _lblPomoHint.Location = new Point(28, 120);
        _lblPomoHint.AutoSize = true;
        _lblPomoHint.ForeColor = Color.FromArgb(199, 210, 254);
        _lblPomoHint.BackColor = Color.Transparent;
        _lblPomoHint.Font = UiTheme.CreateFont(8.8f);

        _btnPomoStartPause.Text = "Bắt đầu";
        _btnPomoStartPause.Location = new Point(26, 158);
        _btnPomoStartPause.Size = new Size(134, 38);
        _btnPomoStartPause.CornerRadius = 10;
        _btnPomoStartPause.UseParentGradient = true;
        _btnPomoStartPause.UseRoundedRegion = false;
        _btnPomoStartPause.NormalBack = Color.White;
        _btnPomoStartPause.HoverBack = Color.FromArgb(238, 242, 255);
        _btnPomoStartPause.PressedBack = Color.FromArgb(224, 231, 255);
        _btnPomoStartPause.NormalFore = UiTheme.HeroCenter;
        _btnPomoStartPause.Click += (_, _) => TogglePomodoroStartPause();

        _btnPomoReset.Text = "Đặt lại";
        _btnPomoReset.Location = new Point(170, 158);
        _btnPomoReset.Size = new Size(102, 38);
        _btnPomoReset.CornerRadius = 10;
        _btnPomoReset.UseParentGradient = true;
        _btnPomoReset.UseRoundedRegion = false;
        _btnPomoReset.NormalBack = Color.FromArgb(46, 42, 114);
        _btnPomoReset.HoverBack = Color.FromArgb(67, 56, 202);
        _btnPomoReset.PressedBack = Color.FromArgb(30, 27, 75);
        _btnPomoReset.NormalFore = Color.White;
        _btnPomoReset.BorderColor = Color.FromArgb(105, 118, 214);
        _btnPomoReset.Click += (_, _) => ResetPomodoro();

        _btnPomoCompleteNow.Text = "Ghi nhận xong";
        _btnPomoCompleteNow.Location = new Point(282, 158);
        _btnPomoCompleteNow.Size = new Size(134, 38);
        _btnPomoCompleteNow.CornerRadius = 10;
        _btnPomoCompleteNow.UseParentGradient = true;
        _btnPomoCompleteNow.UseRoundedRegion = false;
        _btnPomoCompleteNow.NormalBack = UiTheme.Emerald;
        _btnPomoCompleteNow.HoverBack = Color.FromArgb(4, 120, 87);
        _btnPomoCompleteNow.PressedBack = Color.FromArgb(6, 95, 70);
        _btnPomoCompleteNow.NormalFore = Color.White;
        _btnPomoCompleteNow.Visible = false;
        _btnPomoCompleteNow.Click += (_, _) => CompletePomodoroEarly();

        // Right config panel inside Pomodoro card
        var pomoConfig = new Panel
        {
            Size = new Size(340, 152),
            BackColor = Color.FromArgb(24, 24, 66)
        };
        var lblWork = new Label { Text = "Thời lượng phiên tập trung:", ForeColor = Color.FromArgb(199, 210, 254), BackColor = Color.FromArgb(24, 24, 66), Font = UiTheme.CreateFont(8.4f, FontStyle.Bold), Location = new Point(16, 16), AutoSize = true };
        _cboPomoWorkMin.Location = new Point(16, 38);
        _cboPomoWorkMin.Size = new Size(306, 34);
        _cboPomoWorkMin.SurfaceBack = Color.FromArgb(24, 24, 66);
        _cboPomoWorkMin.AddItems(new object[] { "15 phút", "25 phút", "45 phút", "50 phút", "60 phút", "90 phút" });
        _cboPomoWorkMin.SelectedIndex = 1;
        _cboPomoWorkMin.SelectedIndexChanged += (_, _) =>
        {
            if (_pomoRunning) return;
            _pomoPlannedMinutes = GetSelectedPomoWorkMinutes();
            _pomoRemainingSeconds = _pomoPlannedMinutes * 60;
            UpdatePomodoroUi();
        };

        _chkPomoDetox.Text = "Khóa Detox nhóm khi chạy:";
        _chkPomoDetox.ForeColor = Color.White;
        _chkPomoDetox.BackColor = Color.FromArgb(24, 24, 66);
        _chkPomoDetox.Font = UiTheme.CreateFont(8.4f);
        _chkPomoDetox.Location = new Point(16, 84);
        _chkPomoDetox.AutoSize = true;

        _cboPomoDetoxGroup.Location = new Point(16, 108);
        _cboPomoDetoxGroup.Size = new Size(306, 32);
        _cboPomoDetoxGroup.SurfaceBack = Color.FromArgb(24, 24, 66);

        pomoConfig.Controls.AddRange(new Control[] { lblWork, _cboPomoWorkMin, _chkPomoDetox, _cboPomoDetoxGroup });

        _pomoCard.Controls.AddRange(new Control[] { _pillPomoMode, _lblPomoTimer, _lblPomoHint, _btnPomoStartPause, _btnPomoReset, _btnPomoCompleteNow, pomoConfig });
        _pomoCard.SizeChanged += (_, _) =>
        {
            var compact = _pomoCard.Width < 790;
            if (compact)
            {
                _pomoCard.Height = 408;
                pomoConfig.Location = new Point(26, 212);
                pomoConfig.Width = Math.Max(300, _pomoCard.Width - 52);
            }
            else
            {
                _pomoCard.Height = 224;
                pomoConfig.Width = 340;
                pomoConfig.Location = new Point(_pomoCard.Width - pomoConfig.Width - 24, 36);
            }
        };

        // 4 real stat cards row
        _focusStatsRow.Height = 104;
        _focusStatsRow.Margin = new Padding(0, 0, 0, 16);
        _focusStatsRow.BackColor = UiTheme.PageBg;
        _focusStatsRow.SizeChanged += (_, _) => LayoutEqualColumns(_focusStatsRow, 12);

        _focusStatsRow.Controls.AddRange(new Control[]
        {
            CreateStatCardDirect("Hôm nay (phút)", _lblFocusTodayMin, new Label { Text = "từ phiên Pomodoro" }, VectorIconKind.Clock, UiTheme.Accent, UiTheme.AccentSoft),
            CreateStatCardDirect("Phiên hoàn thành", _lblFocusTodaySessions, new Label { Text = "trong hôm nay" }, VectorIconKind.Check, UiTheme.Emerald, UiTheme.EmeraldSoft),
            CreateStatCardDirect("Chuỗi ngày (Streak)", _lblFocusStreak, new Label { Text = "ngày tập trung liên tiếp" }, VectorIconKind.Zap, UiTheme.Amber, UiTheme.AmberSoft),
            CreateStatCardDirect("Lần chặn app", _lblFocusBlockedToday, new Label { Text = "đã đóng hôm nay" }, VectorIconKind.Shield, UiTheme.Rose, UiTheme.RoseSoft)
        });

        // 7-day native chart card
        _focusChartCard.Height = 256;
        _focusChartCard.CornerRadius = 16;
        _focusChartCard.FillColor = Color.White;
        _focusChartCard.BorderColor = UiTheme.DividerSoft;
        _focusChartCard.Margin = new Padding(0, 0, 0, 16);

        var lblChartTitle = new Label
        {
            Text = "Thống kê 7 ngày gần nhất",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(10.8f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            BackColor = Color.White,
            Location = new Point(20, 16),
            AutoSize = true
        };
        var lblChartLegend = new Label
        {
            Text = "● Tím: Phút tập trung    ● Đỏ: Số lần chặn app (.exe)",
            UseMnemonic = false,
            Font = UiTheme.CreateFont(8.3f, FontStyle.Bold),
            ForeColor = UiTheme.TextMuted,
            BackColor = Color.White,
            Location = new Point(20, 40),
            AutoSize = true
        };
        _focusBarChart.Location = new Point(16, 66);
        _focusBarChart.Size = new Size(640, 174);
        _focusChartCard.Controls.AddRange(new Control[] { lblChartTitle, lblChartLegend, _focusBarChart });
        _focusChartCard.SizeChanged += (_, _) => _focusBarChart.Width = Math.Max(260, _focusChartCard.Width - 32);

        stack.Controls.AddRange(new Control[] { title, sub, _pomoCard, _focusStatsRow, _focusChartCard });
        _tabFocus.Controls.Add(stack);
    }

    private int GetSelectedPomoWorkMinutes() => _cboPomoWorkMin.SelectedIndex switch
    {
        0 => 15,
        1 => 25,
        2 => 45,
        3 => 50,
        4 => 60,
        5 => 90,
        _ => 25
    };

    private void TogglePomodoroStartPause()
    {
        if (!_pomoRunning)
        {
            _pomoPlannedMinutes = GetSelectedPomoWorkMinutes();
            _pomoRemainingSeconds = _pomoPlannedMinutes * 60;
            _pomoRunning = true;
            _pomoPaused = false;

            if (_chkPomoDetox.Checked && _cboPomoDetoxGroup.SelectedItem is GroupChoice choice)
            {
                var grp = _state.Groups.FirstOrDefault(g => g.Id == choice.Id);
                if (grp != null)
                {
                    var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
                    grp.Enabled = true;
                    grp.DetoxUntilMs = Math.Max(nowMs, grp.DetoxUntilMs) + (_pomoPlannedMinutes * 60_000L);
                    SaveAllAndRefresh();
                }
            }
        }
        else
        {
            _pomoPaused = !_pomoPaused;
        }
        UpdatePomodoroUi();
    }

    private void ResetPomodoro()
    {
        _pomoRunning = false;
        _pomoPaused = false;
        _pomoPlannedMinutes = GetSelectedPomoWorkMinutes();
        _pomoRemainingSeconds = _pomoPlannedMinutes * 60;
        UpdatePomodoroUi();
    }

    private void CompletePomodoroEarly()
    {
        if (!_pomoRunning) return;
        var elapsedMin = Math.Max(1, (_pomoPlannedMinutes * 60 - _pomoRemainingSeconds) / 60);
        FinishPomodoroSession(elapsedMin);
    }

    private void FinishPomodoroSession(int creditedMinutes)
    {
        _pomoRunning = false;
        _pomoPaused = false;
        _pomoPlannedMinutes = GetSelectedPomoWorkMinutes();
        _pomoRemainingSeconds = _pomoPlannedMinutes * 60;

        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        ScheduleEngine.RecordCompletedFocusSession(_state.FocusStats, creditedMinutes, nowMs);

        SaveAllAndRefresh();
        try { SystemSounds.Asterisk.Play(); } catch { }
        _trayIcon.ShowBalloonTip(4000, "ColorOS Shield — Hoàn thành phiên tập trung!", $"Đã ghi nhận +{creditedMinutes} phút tập trung. Chuỗi hiện tại: {ScheduleEngine.GetEffectiveStreakDays(_state.FocusStats, nowMs)} ngày.", ToolTipIcon.Info);
        UpdatePomodoroUi();
        RefreshFocusStatsUi(nowMs);
    }

    private void UpdatePomodoroUi()
    {
        var mins = Math.Max(0, _pomoRemainingSeconds) / 60;
        var secs = Math.Max(0, _pomoRemainingSeconds) % 60;
        _lblPomoTimer.Text = $"{mins:00}:{secs:00}";

        if (!_pomoRunning)
        {
            _pillPomoMode.SetBadge("POMODORO SẴN SÀNG", Color.FromArgb(46, 42, 114), Color.FromArgb(224, 231, 255), Color.FromArgb(129, 140, 248), Color.FromArgb(165, 180, 252));
            _lblPomoHint.Text = "Chọn thời lượng và bấm Bắt đầu để đếm giờ tập trung thật.";
            _btnPomoStartPause.Text = "Bắt đầu";
            _btnPomoCompleteNow.Visible = false;
            _cboPomoWorkMin.Enabled = true;
        }
        else if (_pomoPaused)
        {
            _pillPomoMode.SetBadge("ĐANG TẠM DỪNG", UiTheme.AmberSoft, UiTheme.Amber, null, UiTheme.Amber);
            _lblPomoHint.Text = $"Phiên {_pomoPlannedMinutes} phút đang tạm dừng — bấm Tiếp tục để chạy tiếp.";
            _btnPomoStartPause.Text = "Tiếp tục";
            _btnPomoCompleteNow.Visible = true;
            _cboPomoWorkMin.Enabled = false;
        }
        else
        {
            _pillPomoMode.SetBadge("ĐANG TẬP TRUNG", Color.FromArgb(6, 78, 59), Color.FromArgb(209, 250, 229), Color.FromArgb(52, 211, 153), Color.FromArgb(52, 211, 153));
            _lblPomoHint.Text = $"Đang chạy phiên {_pomoPlannedMinutes} phút — hết giờ sẽ tự cộng Streak & thống kê.";
            _btnPomoStartPause.Text = "Tạm dừng";
            _btnPomoCompleteNow.Visible = true;
            _cboPomoWorkMin.Enabled = false;
        }
        _btnPomoStartPause.Invalidate();
    }

    private void RefreshFocusStatsUi(long nowMs)
    {
        var stats = _state.FocusStats;
        var today = ScheduleEngine.GetOrCreateTodayRecord(stats, nowMs);
        var streak = ScheduleEngine.GetEffectiveStreakDays(stats, nowMs);

        _lblFocusTodayMin.Text = today.FocusMinutes.ToString();
        _lblFocusTodaySessions.Text = today.Sessions.ToString();
        _lblFocusStreak.Text = $"{streak}n";
        _lblFocusBlockedToday.Text = today.BlockedCount.ToString();

        var localToday = DateTimeOffset.FromUnixTimeMilliseconds(nowMs).LocalDateTime.Date;
        var pts = new List<FocusBarChart.ChartPoint>();
        for (var d = 6; d >= 0; d--)
        {
            var day = localToday.AddDays(-d);
            var key = day.ToString("yyyy-MM-dd");
            var rec = stats.DailyRecords.FirstOrDefault(r => string.Equals(r.Date, key, StringComparison.Ordinal));
            var lbl = d == 0 ? "Nay" : day.DayOfWeek switch
            {
                DayOfWeek.Monday => "T2",
                DayOfWeek.Tuesday => "T3",
                DayOfWeek.Wednesday => "T4",
                DayOfWeek.Thursday => "T5",
                DayOfWeek.Friday => "T6",
                DayOfWeek.Saturday => "T7",
                _ => "CN"
            };
            pts.Add(new FocusBarChart.ChartPoint(lbl, rec?.FocusMinutes ?? 0, rec?.BlockedCount ?? 0));
        }
        _focusBarChart.SetPoints(pts);
    }

    private void OnSecondTick()
    {
        // Live Pomodoro tick
        if (_pomoRunning && !_pomoPaused)
        {
            _pomoRemainingSeconds--;
            if (_pomoRemainingSeconds <= 0)
            {
                FinishPomodoroSession(_pomoPlannedMinutes);
            }
            else
            {
                UpdatePomodoroUi();
            }
        }
    }

    private void ShowGroupTemplatesMenu(Control anchor)
    {
        var menu = new ContextMenuStrip();
        void AddTemplate(string title, Func<AppGroup> factory)
        {
            menu.Items.Add(title, null, (_, _) =>
            {
                var tpl = factory();
                using var dlg = new GroupEditorDialog(tpl, null, isCopy: true);
                if (dlg.ShowDialog(this) != DialogResult.OK) return;
                _state.Groups.Add(dlg.ResultGroup);
                if (dlg.ResultExes.Count > 0) _appsMap[dlg.ResultGroup.Id] = dlg.ResultExes;
                _selectedWebGroupId = dlg.ResultGroup.Id;
                SaveAllAndRefresh();
            });
        }

        AddTemplate("Học tập / Deep Work (MXH + Shorts + ẩn Feed)", () => new AppGroup
        {
            Id = "tpl_deepwork_" + Guid.NewGuid().ToString("N")[..6],
            Name = "Deep Work",
            ColorKey = "blue",
            Enabled = true,
            Rules = new ScreenZenRules { Mode = "strict" },
            Schedule = new ScheduleConfig { Enabled = false },
            ContentRules = new GroupContentRules
            {
                BlockYoutubeShorts = true,
                BlockFacebookReels = true,
                BlockInstagramReels = true,
                BlockWebTiktok = true,
                Action = "back",
                UiHide = new UiHideRules
                {
                    YtHideHomeFeed = true,
                    YtHideRecommended = true,
                    YtHideComments = true,
                    FbHideNewsFeed = true,
                    FbHideStories = true,
                    FbHideWatch = true,
                    IgHideFeed = true,
                    IgHideExplore = true
                }
            }
        });

        AddTemplate("Chống lướt đêm (22:30–06:30, chặn cứng)", () => new AppGroup
        {
            Id = "tpl_sleep_" + Guid.NewGuid().ToString("N")[..6],
            Name = "Ngủ ngon",
            ColorKey = "violet",
            Enabled = true,
            Rules = new ScreenZenRules { Mode = "strict" },
            Schedule = new ScheduleConfig
            {
                Enabled = true,
                OutsideAction = "allow",
                Windows = new List<ScheduleWindow>
                {
                    new()
                    {
                        Id = "night",
                        StartHour = 22,
                        StartMinute = 30,
                        EndHour = 6,
                        EndMinute = 30,
                        Action = "strict",
                        Enabled = true,
                        Days = new List<int> { 2, 3, 4, 5, 6, 7, 1 }
                    }
                }
            },
            ContentRules = new GroupContentRules
            {
                BlockYoutubeShorts = true,
                BlockFacebookReels = true,
                BlockInstagramReels = true,
                BlockWebFacebook = true,
                BlockWebInstagram = true,
                BlockWebTiktok = true,
                Action = "back"
            }
        });

        AddTemplate("Tối giản MXH (chỉ ẩn Reels/Feed, giữ nhắn tin)", () => new AppGroup
        {
            Id = "tpl_minimal_" + Guid.NewGuid().ToString("N")[..6],
            Name = "MXH tối giản",
            ColorKey = "emerald",
            Enabled = true,
            Rules = new ScreenZenRules { Mode = "mindful", BasePauseSeconds = 8 },
            Schedule = new ScheduleConfig { Enabled = false },
            ContentRules = new GroupContentRules
            {
                BlockYoutubeShorts = true,
                BlockFacebookReels = true,
                BlockInstagramReels = true,
                Action = "back",
                UiHide = new UiHideRules
                {
                    YtHideHomeFeed = true,
                    YtHideMixes = true,
                    FbHideNewsFeed = true,
                    FbHideWatch = true,
                    FbHideMarketplace = true,
                    FbHideSuggested = true,
                    IgHideFeed = true,
                    IgHideExplore = true,
                    IgHideSuggested = true,
                    TtHideForYou = true,
                    TtHideLive = true
                }
            }
        });

        menu.Show(anchor, new Point(0, anchor.Height + 4));
    }
}
