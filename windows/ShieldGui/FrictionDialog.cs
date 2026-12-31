using System;
using System.Drawing;
using System.Windows.Forms;
using ColorOSShield.Core;

namespace ColorOSShield.Gui;

public sealed class FrictionDialog : Form
{
    private static readonly string[] EnglishWords =
    {
        "amber", "anchor", "apple", "arrow", "atlas", "badge", "beach", "bloom",
        "breeze", "bridge", "cabin", "cactus", "candle", "canyon", "castle", "cedar",
        "cloud", "compass", "coral", "crane", "crystal", "desert", "dolphin", "ember",
        "falcon", "forest", "garden", "glacier", "harbor", "horizon", "island", "jungle",
        "lantern", "marble", "meadow", "mirror", "mountain", "nebula", "ocean", "olive",
        "orange", "orchid", "pebble", "planet", "quartz", "river", "rocket", "saddle",
        "shadow", "shield", "signal", "silver", "spruce", "stream", "summit", "sunset",
        "temple", "thunder", "timber", "valley", "velvet", "violet", "willow", "winter"
    };

    private readonly System.Windows.Forms.Timer _timer;
    private readonly Font _promptFont;
    private readonly Font _inputFont;
    private readonly Label _lblCountdown = new();
    private readonly Label _lblMatchStatus = new();
    private readonly TextBox _txtPhrase = new();
    private readonly PillButton _btnConfirm = new();
    private readonly string _targetPhrase;
    private readonly string[] _targetWords;
    private int _secondsLeft;

    private FrictionDialog(string actionTitle, string? detailText, int waitSeconds, int wordCount)
    {
        _secondsLeft = Math.Max(3, waitSeconds);
        _targetPhrase = GenerateWordSequence(wordCount);
        _targetWords = _targetPhrase.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        _promptFont = new Font("Consolas", 13f, FontStyle.Bold);
        _inputFont = new Font("Consolas", 11.2f, FontStyle.Regular);

        var promptHeight = _targetWords.Length <= 5
            ? 52
            : _targetWords.Length <= 10
                ? 76
                : _targetWords.Length <= 15
                    ? 100
                    : 124;
        var extraPromptH = promptHeight - 52;
        var hasDetails = !string.IsNullOrWhiteSpace(detailText);
        var extraH = (hasDetails ? 78 : 0) + extraPromptH;

        Text = "Xác nhận ma sát — ColorOS Shield";
        Size = new Size(510, 358 + extraH);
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
            Font = UiTheme.CreateFont(11.6f, FontStyle.Bold),
            ForeColor = UiTheme.Rose,
            Location = new Point(20, 16),
            Size = new Size(430, 40)
        };

        var y = 60;
        if (hasDetails)
        {
            var lblDetails = new Label
            {
                Text = detailText,
                UseMnemonic = false,
                Font = UiTheme.CreateFont(8.6f),
                ForeColor = UiTheme.TextMuted,
                BackColor = UiTheme.SlateSoft,
                Location = new Point(20, y),
                Size = new Size(430, 68),
                Padding = new Padding(10, 8, 10, 6)
            };
            card.Controls.Add(lblDetails);
            y += 78;
        }

        _lblCountdown.Location = new Point(20, y);
        _lblCountdown.Size = new Size(430, 22);
        _lblCountdown.ForeColor = UiTheme.AccentDark;
        _lblCountdown.Font = UiTheme.CreateFont(9.3f, FontStyle.Bold);
        y += 28;

        var lblPromptHint = new Label
        {
            Text = $"Gõ chính xác chuỗi {_targetWords.Length} từ tiếng Anh bên dưới (cách nhau bằng dấu cách):",
            Location = new Point(20, y),
            Size = new Size(430, 22),
            ForeColor = UiTheme.TextMain
        };
        y += 26;

        var lblPhrasePrompt = new Label
        {
            Text = _targetPhrase,
            UseMnemonic = false,
            Font = _promptFont,
            ForeColor = UiTheme.AccentDark,
            BackColor = UiTheme.AccentSoft,
            BorderStyle = BorderStyle.FixedSingle,
            TextAlign = ContentAlignment.MiddleCenter,
            Location = new Point(20, y),
            Size = new Size(430, promptHeight),
            Padding = new Padding(10, 6, 10, 6)
        };
        y += promptHeight + 10;

        _txtPhrase.Location = new Point(20, y);
        _txtPhrase.Size = new Size(430, 32);
        _txtPhrase.Font = _inputFont;
        _txtPhrase.BorderStyle = BorderStyle.FixedSingle;
        _txtPhrase.ShortcutsEnabled = false;
        _txtPhrase.PlaceholderText = "Gõ lại chuỗi từ tiếng Anh phía trên...";
        _txtPhrase.TextChanged += (_, _) => UpdateConfirmState();
        _txtPhrase.KeyDown += (_, e) =>
        {
            if (e.KeyCode == Keys.Enter && _btnConfirm.Enabled)
            {
                e.SuppressKeyPress = true;
                DialogResult = DialogResult.OK;
                Close();
            }
        };
        y += 38;

        _lblMatchStatus.Location = new Point(20, y);
        _lblMatchStatus.Size = new Size(430, 20);
        _lblMatchStatus.Font = UiTheme.CreateFont(8.8f, FontStyle.Bold);
        y += 28;

        _btnConfirm.Text = "Xác nhận";
        _btnConfirm.Location = new Point(216, y);
        _btnConfirm.Size = new Size(116, 36);
        _btnConfirm.CornerRadius = 10;
        _btnConfirm.SurfaceBack = Color.White;
        _btnConfirm.UseRoundedRegion = false;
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
            Location = new Point(340, y),
            Size = new Size(110, 36),
            CornerRadius = 10,
            SurfaceBack = Color.White,
            UseRoundedRegion = false,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            DialogResult = DialogResult.Cancel
        };

        card.Controls.AddRange(new Control[]
        {
            lblHeader, _lblCountdown, lblPromptHint, lblPhrasePrompt,
            _txtPhrase, _lblMatchStatus, _btnConfirm, btnCancel
        });
        Controls.Add(card);
        CancelButton = btnCancel;
        ActiveControl = _txtPhrase;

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
        if (disposing)
        {
            _timer.Dispose();
            _promptFont.Dispose();
            _inputFont.Dispose();
        }
        base.Dispose(disposing);
    }

    private static string GenerateWordSequence(int wordCount)
    {
        var count = Math.Clamp(wordCount, 3, Math.Min(20, EnglishWords.Length));
        var pool = (string[])EnglishWords.Clone();
        for (var i = 0; i < count; i++)
        {
            var swapIdx = Random.Shared.Next(i, pool.Length);
            (pool[i], pool[swapIdx]) = (pool[swapIdx], pool[i]);
        }
        return string.Join(' ', pool.Take(count));
    }

    private static string NormalizePhrase(string raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return string.Empty;
        var parts = raw.Trim().ToLowerInvariant()
            .Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
        return string.Join(' ', parts);
    }

    private void UpdateConfirmState()
    {
        var normalizedInput = NormalizePhrase(_txtPhrase.Text);
        var inputWords = normalizedInput.Length == 0
            ? Array.Empty<string>()
            : normalizedInput.Split(' ', StringSplitOptions.RemoveEmptyEntries);

        var matched = 0;
        var limit = Math.Min(inputWords.Length, _targetWords.Length);
        for (var i = 0; i < limit; i++)
        {
            if (inputWords[i] == _targetWords[i]) matched++;
            else break;
        }
        var isExact = normalizedInput == _targetPhrase;

        _lblCountdown.Text = _secondsLeft > 0
            ? $"Chờ suy nghĩ thêm: {_secondsLeft} giây"
            : "Đã hết thời gian chờ — gõ đúng chuỗi từ để xác nhận";

        if (isExact)
        {
            _lblMatchStatus.Text = $"✓ Khớp chính xác ({_targetWords.Length}/{_targetWords.Length} từ)";
            _lblMatchStatus.ForeColor = UiTheme.Emerald;
        }
        else if (inputWords.Length > 0 && matched < inputWords.Length)
        {
            _lblMatchStatus.Text = $"Chưa khớp ở từ thứ {matched + 1} ({matched}/{_targetWords.Length} từ đúng)";
            _lblMatchStatus.ForeColor = UiTheme.Rose;
        }
        else
        {
            _lblMatchStatus.Text = $"Đã khớp: {matched}/{_targetWords.Length} từ";
            _lblMatchStatus.ForeColor = UiTheme.TextMuted;
        }

        _btnConfirm.Enabled = _secondsLeft == 0 && isExact;
    }

    public static bool ConfirmSensitiveChange(
        IWin32Window owner,
        AppGroup? group,
        string actionTitle,
        IReadOnlyList<string>? weakeningReasons = null)
    {
        if (group == null) return true;
        var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        var bulletList = weakeningReasons != null && weakeningReasons.Count > 0
            ? string.Join("\n", weakeningReasons.Select(r => $"• {r}"))
            : null;

        if (ScheduleEngine.IsDetoxActiveNow(group, nowMs))
        {
            var reasonBlock = bulletList != null ? $"\n\nCác mục bị chặn thay đổi:\n{bulletList}" : "";
            MessageBox.Show(
                owner,
                $"Nhóm “{group.Name}” đang Detox khóa cứng (còn {ScheduleEngine.FormatRemaining(group.DetoxUntilMs - nowMs)}).\nBạn vẫn có thể thêm ứng dụng, thêm web hoặc siết chặt hơn, nhưng chưa thể nới lỏng lúc này.{reasonBlock}",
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
        var wordCount = Math.Clamp(
            group.Friction.ChallengeWordCount > 0 ? group.Friction.ChallengeWordCount : 4,
            3,
            20
        );

        using var dlg = new FrictionDialog(actionTitle, bulletList, waitSec, wordCount);
        return dlg.ShowDialog(owner) == DialogResult.OK;
    }
}
