using System;
using System.Drawing;
using System.Windows.Forms;
using ColorOSShield.Core;

namespace ColorOSShield.Gui;

public sealed class FrictionDialog : Form
{
    private readonly System.Windows.Forms.Timer _timer;
    private readonly Label _lblCountdown = new();
    private readonly TextBox _txtReason = new();
    private readonly PillButton _btnConfirm = new();
    private int _secondsLeft;
    private readonly int _minReasonLen;

    private FrictionDialog(string actionTitle, int waitSeconds, int minReasonLen)
    {
        _secondsLeft = Math.Max(3, waitSeconds);
        _minReasonLen = Math.Max(5, minReasonLen);

        Text = "Xác nhận ma sát — ColorOS Shield";
        Size = new Size(470, 326);
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = false;
        StartPosition = FormStartPosition.CenterParent;
        Icon = UiTheme.LoadAppIcon();
        BackColor = UiTheme.PageBg;
        Font = UiTheme.CreateFont(9.5f);
        Padding = new Padding(18);

        var card = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Padding = new Padding(20)
        };

        var lblHeader = new Label
        {
            Text = actionTitle,
            UseMnemonic = false,
            Font = UiTheme.CreateFont(11.8f, FontStyle.Bold),
            ForeColor = UiTheme.Rose,
            Location = new Point(20, 18),
            Size = new Size(390, 44)
        };

        _lblCountdown.Location = new Point(20, 66);
        _lblCountdown.Size = new Size(390, 24);
        _lblCountdown.ForeColor = UiTheme.AccentDark;
        _lblCountdown.Font = UiTheme.CreateFont(9.4f, FontStyle.Bold);

        var lblReason = new Label
        {
            Text = $"Nhập lý do chính đáng (tối thiểu {_minReasonLen} ký tự):",
            Location = new Point(20, 98),
            AutoSize = true,
            ForeColor = UiTheme.TextMain
        };

        _txtReason.Location = new Point(20, 124);
        _txtReason.Size = new Size(390, 72);
        _txtReason.Multiline = true;
        _txtReason.BorderStyle = BorderStyle.FixedSingle;
        _txtReason.PlaceholderText = "Ví dụ: Cần kiểm tra công việc gấp trong 10 phút...";
        _txtReason.TextChanged += (_, _) => UpdateConfirmState();

        _btnConfirm.Text = "Xác nhận";
        _btnConfirm.Location = new Point(176, 212);
        _btnConfirm.Size = new Size(116, 36);
        _btnConfirm.CornerRadius = 10;
        _btnConfirm.SurfaceBack = Color.White;
        _btnConfirm.UseRoundedRegion = true;
        _btnConfirm.NormalBack = UiTheme.Rose;
        _btnConfirm.HoverBack = Color.FromArgb(190, 18, 60);
        _btnConfirm.PressedBack = Color.FromArgb(159, 18, 57);
        _btnConfirm.Enabled = false;
        _btnConfirm.Click += (_, _) =>
        {
            DialogResult = DialogResult.OK;
            Close();
        };

        var btnCancel = new PillButton
        {
            Text = "Giữ nguyên",
            Location = new Point(300, 212),
            Size = new Size(110, 36),
            CornerRadius = 10,
            SurfaceBack = Color.White,
            UseRoundedRegion = true,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            DialogResult = DialogResult.Cancel
        };

        card.Controls.AddRange(new Control[] { lblHeader, _lblCountdown, lblReason, _txtReason, _btnConfirm, btnCancel });
        Controls.Add(card);
        CancelButton = btnCancel;

        _timer = new System.Windows.Forms.Timer { Interval = 1000 };
        _timer.Tick += (_, _) =>
        {
            if (_secondsLeft > 0) _secondsLeft--;
            UpdateConfirmState();
        };
        _timer.Start();
        UpdateConfirmState();
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _timer.Dispose();
        base.Dispose(disposing);
    }

    private void UpdateConfirmState()
    {
        var len = _txtReason.Text.Trim().Length;
        _lblCountdown.Text = _secondsLeft > 0
            ? $"Chờ suy nghĩ thêm: {_secondsLeft} giây  •  {len}/{_minReasonLen} ký tự"
            : $"Đã hết thời gian chờ  •  {len}/{_minReasonLen} ký tự";
        _btnConfirm.Enabled = _secondsLeft == 0 && len >= _minReasonLen;
    }

    public static bool ConfirmSensitiveChange(IWin32Window owner, AppGroup? group, string actionTitle)
    {
        if (group == null) return true;
        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();

        if (ScheduleEngine.IsDetoxActiveNow(group, nowMs))
        {
            MessageBox.Show(
                owner,
                $"Nhóm “{group.Name}” đang Detox khóa cứng (còn {ScheduleEngine.FormatRemaining(group.DetoxUntilMs - nowMs)}).\nKhông thể tắt, xóa hoặc nới lỏng lúc này.",
                "Đang khóa Detox",
                MessageBoxButtons.OK,
                MessageBoxIcon.Warning
            );
            return false;
        }

        var isStrict = ScheduleEngine.IsGroupStrictEnforcedNow(group, nowMs);
        if (!group.Enabled && !isStrict)
        {
            return true;
        }

        var waitSec = isStrict
            ? Math.Max(15, group.Friction.WaitSeconds)
            : Math.Max(5, Math.Min(12, group.Friction.WaitSeconds));
        var minLen = Math.Max(10, group.Friction.MinReasonLength);

        using var dlg = new FrictionDialog(actionTitle, waitSec, minLen);
        return dlg.ShowDialog(owner) == DialogResult.OK;
    }
}
