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
    private readonly Button _btnConfirm = new();
    private int _secondsLeft;
    private readonly int _minReasonLen;

    private FrictionDialog(string actionTitle, int waitSeconds, int minReasonLen)
    {
        _secondsLeft = Math.Max(3, waitSeconds);
        _minReasonLen = Math.Max(5, minReasonLen);

        Text = "Xác nhận ma sát — ColorOS Shield";
        Size = new Size(460, 310);
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = false;
        StartPosition = FormStartPosition.CenterParent;
        BackColor = Color.White;
        Font = UiTheme.CreateFont(9.5f);

        var lblHeader = new Label
        {
            Text = actionTitle,
            Font = UiTheme.CreateFont(11.5f, FontStyle.Bold),
            ForeColor = Color.FromArgb(180, 83, 9),
            Location = new Point(20, 18),
            Size = new Size(405, 44)
        };

        _lblCountdown.Location = new Point(20, 66);
        _lblCountdown.Size = new Size(405, 24);
        _lblCountdown.ForeColor = UiTheme.TealDark;
        _lblCountdown.Font = UiTheme.CreateFont(9.5f, FontStyle.Bold);

        var lblReason = new Label
        {
            Text = $"Nhập lý do chính đáng (tối thiểu {_minReasonLen} ký tự):",
            Location = new Point(20, 98),
            AutoSize = true,
            ForeColor = UiTheme.TextMain
        };

        _txtReason.Location = new Point(20, 124);
        _txtReason.Size = new Size(404, 72);
        _txtReason.Multiline = true;
        _txtReason.PlaceholderText = "Ví dụ: Cần kiểm tra công việc gấp trong 10 phút...";
        _txtReason.TextChanged += (_, _) => UpdateConfirmState();

        _btnConfirm.Text = "Xác nhận";
        _btnConfirm.Location = new Point(214, 214);
        _btnConfirm.Size = new Size(110, 36);
        _btnConfirm.FlatStyle = FlatStyle.Flat;
        _btnConfirm.FlatAppearance.BorderSize = 0;
        _btnConfirm.BackColor = Color.FromArgb(185, 28, 28);
        _btnConfirm.ForeColor = Color.White;
        _btnConfirm.Font = UiTheme.CreateFont(9.5f, FontStyle.Bold);
        _btnConfirm.Enabled = false;
        _btnConfirm.Click += (_, _) =>
        {
            DialogResult = DialogResult.OK;
            Close();
        };

        var btnCancel = new Button
        {
            Text = "Hủy (Giữ nguyên)",
            Location = new Point(330, 214),
            Size = new Size(94, 36),
            FlatStyle = FlatStyle.Flat,
            BackColor = Color.White,
            ForeColor = UiTheme.TextMain,
            DialogResult = DialogResult.Cancel
        };
        btnCancel.FlatAppearance.BorderColor = UiTheme.CardBorder;

        Controls.AddRange(new Control[] { lblHeader, _lblCountdown, lblReason, _txtReason, _btnConfirm, btnCancel });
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
            ? $"Chờ suy nghĩ thêm: {_secondsLeft} giây  •  Đã nhập {len}/{_minReasonLen} ký tự"
            : $"Đã hết thời gian chờ  •  Đã nhập {len}/{_minReasonLen} ký tự";
        _btnConfirm.Enabled = _secondsLeft == 0 && len >= _minReasonLen;
    }

    /// <summary>
    /// Kiểm tra khóa Detox / khóa cứng và yêu cầu ma sát nếu nhóm đang bật hoặc đang khóa cứng.
    /// Trả về true nếu được phép tiếp tục.
    /// </summary>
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

internal static class UiTheme
{
    public static readonly Color TealDark = Color.FromArgb(15, 118, 110);
    public static readonly Color TealMid = Color.FromArgb(20, 184, 166);
    public static readonly Color TealSoft = Color.FromArgb(204, 251, 241);
    public static readonly Color SidebarBg = Color.FromArgb(15, 23, 42);
    public static readonly Color SidebarHover = Color.FromArgb(30, 41, 59);
    public static readonly Color PageBg = Color.FromArgb(248, 250, 252);
    public static readonly Color CardBorder = Color.FromArgb(226, 232, 240);
    public static readonly Color TextMain = Color.FromArgb(15, 23, 42);
    public static readonly Color TextMuted = Color.FromArgb(100, 116, 139);

    public static Font CreateFont(float size, FontStyle style = FontStyle.Regular)
    {
        try
        {
            var f = new Font("Segoe UI Variable Text", size, style);
            if (f.Name.StartsWith("Segoe UI", StringComparison.OrdinalIgnoreCase)) return f;
            f.Dispose();
        }
        catch
        {
            // Fallback to Segoe UI
        }
        return new Font("Segoe UI", size, style);
    }
}
