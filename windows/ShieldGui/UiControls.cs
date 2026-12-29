using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Windows.Forms;

namespace ColorOSShield.Gui;

internal static class UiTheme
{
    // Obsidian Indigo & Cool Alabaster Palette (matches Android colors.xml)
    public static readonly Color PageBg = Color.FromArgb(244, 245, 250);       // #F4F5FA
    public static readonly Color CardBg = Color.White;                          // #FFFFFF
    public static readonly Color CardTinted = Color.FromArgb(238, 240, 255);    // #EEF0FF
    public static readonly Color DividerSoft = Color.FromArgb(228, 231, 242);   // #E4E7F2
    public static readonly Color DividerStrong = Color.FromArgb(199, 205, 224); // #C7CDE0

    public static readonly Color TextMain = Color.FromArgb(15, 23, 42);         // #0F172A
    public static readonly Color TextMuted = Color.FromArgb(91, 100, 122);      // #5B647A

    public static readonly Color Accent = Color.FromArgb(79, 70, 229);          // #4F46E5
    public static readonly Color AccentHover = Color.FromArgb(67, 56, 202);     // #4338CA
    public static readonly Color AccentDark = Color.FromArgb(55, 48, 163);      // #3730A3
    public static readonly Color AccentSoft = Color.FromArgb(232, 234, 255);    // #E8EAFF

    public static readonly Color HeroStart = Color.FromArgb(14, 21, 40);        // #0E1528
    public static readonly Color HeroCenter = Color.FromArgb(30, 27, 75);       // #1E1B4B
    public static readonly Color HeroEnd = Color.FromArgb(55, 48, 163);         // #3730A3

    public static readonly Color SidebarBg = Color.FromArgb(14, 21, 40);        // #0E1528
    public static readonly Color SidebarHover = Color.FromArgb(26, 34, 59);     // #1A223B
    public static readonly Color SidebarActive = Color.FromArgb(79, 70, 229);   // #4F46E5
    public static readonly Color SidebarText = Color.FromArgb(203, 213, 225);
    public static readonly Color SidebarMuted = Color.FromArgb(138, 150, 178);

    public static readonly Color Rose = Color.FromArgb(225, 29, 72);            // #E11D48
    public static readonly Color RoseSoft = Color.FromArgb(255, 241, 244);      // #FFF1F4
    public static readonly Color Amber = Color.FromArgb(194, 107, 6);           // #C26B06
    public static readonly Color AmberSoft = Color.FromArgb(254, 243, 199);     // #FEF3C7
    public static readonly Color Emerald = Color.FromArgb(5, 150, 105);         // #059669
    public static readonly Color EmeraldSoft = Color.FromArgb(236, 253, 245);   // #ECFDF5
    public static readonly Color SlateSoft = Color.FromArgb(235, 238, 246);

    public static Color GroupAccent(string? key) => (key ?? "teal").ToLowerInvariant() switch
    {
        "coral" => Color.FromArgb(225, 29, 72),
        "violet" or "purple" => Color.FromArgb(124, 58, 237),
        "amber" => Color.FromArgb(217, 119, 6),
        "blue" => Color.FromArgb(37, 99, 235),
        "emerald" => Color.FromArgb(5, 150, 105),
        _ => Color.FromArgb(2, 132, 199)
    };

    public static Font CreateFont(float size, FontStyle style = FontStyle.Regular)
    {
        try
        {
            var f = new Font("Segoe UI Variable Text", size, style);
            if (f.Name.StartsWith("Segoe UI", StringComparison.OrdinalIgnoreCase))
            {
                return f;
            }
            f.Dispose();
        }
        catch
        {
            // Fallback to Segoe UI
        }
        return new Font("Segoe UI", size, style);
    }

    public static GraphicsPath CreateRoundedRect(RectangleF rect, float radius)
    {
        var path = new GraphicsPath();
        if (rect.Width <= 0f || rect.Height <= 0f)
        {
            path.AddRectangle(new RectangleF(0, 0, 1, 1));
            return path;
        }
        var r = Math.Max(0f, Math.Min(radius, Math.Min(rect.Width, rect.Height) / 2f));
        if (r <= 0.1f)
        {
            path.AddRectangle(rect);
            return path;
        }
        var d = r * 2f;
        path.AddArc(rect.X, rect.Y, d, d, 180, 90);
        path.AddArc(rect.Right - d, rect.Y, d, d, 270, 90);
        path.AddArc(rect.Right - d, rect.Bottom - d, d, d, 0, 90);
        path.AddArc(rect.X, rect.Bottom - d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }

    public static Icon LoadAppIcon()
    {
        var icoPath = System.IO.Path.Combine(AppContext.BaseDirectory, "shield.ico");
        if (System.IO.File.Exists(icoPath))
        {
            try { return new Icon(icoPath); } catch { }
        }
        return Icon.ExtractAssociatedIcon(Application.ExecutablePath) ?? SystemIcons.Shield;
    }

    public static Image LoadBrandLogoBitmap()
    {
        var pngPath = System.IO.Path.Combine(AppContext.BaseDirectory, "shield.png");
        if (System.IO.File.Exists(pngPath))
        {
            try
            {
                using var fs = new System.IO.FileStream(pngPath, System.IO.FileMode.Open, System.IO.FileAccess.Read);
                using var img = Image.FromStream(fs);
                return new Bitmap(img);
            }
            catch { }
        }
        return LoadAppIcon().ToBitmap();
    }

    public static void EnableDoubleBuffer(Control control)
    {
        try
        {
            var prop = typeof(Control).GetProperty(
                "DoubleBuffered",
                System.Reflection.BindingFlags.Instance | System.Reflection.BindingFlags.NonPublic
            );
            prop?.SetValue(control, true);
        }
        catch
        {
            // Safe no-op
        }
    }
}

internal sealed class RoundedCard : Panel
{
    public int CornerRadius { get; set; } = 16;
    public Color FillColor { get; set; } = UiTheme.CardBg;
    public Color BorderColor { get; set; } = UiTheme.DividerSoft;
    public float BorderThickness { get; set; } = 1f;
    public Color? GradientStart { get; set; }
    public Color? GradientMid { get; set; }
    public Color? GradientEnd { get; set; }
    public Color? AccentStripeColor { get; set; }
    public int AccentStripeWidth { get; set; } = 5;

    public RoundedCard()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw |
            ControlStyles.SupportsTransparentBackColor,
            true
        );
        BackColor = Color.Transparent;
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        if (Width <= 2 || Height <= 2) return;

        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;

        var bounds = new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f);
        using var path = UiTheme.CreateRoundedRect(bounds, CornerRadius);

        if (GradientStart.HasValue && GradientEnd.HasValue)
        {
            using var brush = new LinearGradientBrush(bounds, GradientStart.Value, GradientEnd.Value, 15f);
            if (GradientMid.HasValue)
            {
                var blend = new ColorBlend(3)
                {
                    Colors = new[] { GradientStart.Value, GradientMid.Value, GradientEnd.Value },
                    Positions = new[] { 0f, 0.48f, 1f }
                };
                brush.InterpolationColors = blend;
            }
            g.FillPath(brush, path);
        }
        else
        {
            using var brush = new SolidBrush(FillColor);
            g.FillPath(brush, path);
        }

        if (AccentStripeColor.HasValue && AccentStripeWidth > 0)
        {
            var state = g.Save();
            g.SetClip(path, CombineMode.Intersect);
            using var stripeBrush = new SolidBrush(AccentStripeColor.Value);
            g.FillRectangle(stripeBrush, 0, 0, AccentStripeWidth + 1, Height);
            g.Restore(state);
        }

        if (BorderThickness > 0f && BorderColor.A > 0)
        {
            using var pen = new Pen(BorderColor, BorderThickness);
            g.DrawPath(pen, path);
        }
    }
}

internal sealed class PillButton : Button
{
    private bool _hovered;
    private bool _pressed;

    public int CornerRadius { get; set; } = 10;
    public Color NormalBack { get; set; } = UiTheme.Accent;
    public Color HoverBack { get; set; } = UiTheme.AccentHover;
    public Color PressedBack { get; set; } = UiTheme.AccentDark;
    public Color NormalFore { get; set; } = Color.White;
    public Color BorderColor { get; set; } = Color.Transparent;
    public float BorderThickness { get; set; } = 1f;
    public Color SurfaceBack { get; set; } = Color.White;
    private bool _useRoundedRegion;

    public bool UseRoundedRegion
    {
        get => _useRoundedRegion;
        set
        {
            if (_useRoundedRegion == value) return;
            _useRoundedRegion = value;
            UpdateRoundedRegion();
        }
    }
    public bool AlignLeft { get; set; }
    public int LeftTextPadding { get; set; } = 14;

    public PillButton()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        FlatStyle = FlatStyle.Flat;
        FlatAppearance.BorderSize = 0;
        BackColor = Color.White;
        UseMnemonic = false;
        Cursor = Cursors.Hand;
        Font = UiTheme.CreateFont(9.2f, FontStyle.Bold);
        Size = new Size(132, 36);
    }

    private void UpdateRoundedRegion()
    {
        if (!_useRoundedRegion)
        {
            var prev = Region;
            Region = null;
            prev?.Dispose();
            return;
        }
        if (Width <= 2 || Height <= 2) return;
        using var rgnPath = UiTheme.CreateRoundedRect(new RectangleF(0, 0, Width, Height), CornerRadius);
        var old = Region;
        Region = new Region(rgnPath);
        old?.Dispose();
    }

    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        UpdateRoundedRegion();
    }

    protected override void OnSizeChanged(EventArgs e)
    {
        base.OnSizeChanged(e);
        UpdateRoundedRegion();
    }

    protected override void OnMouseEnter(EventArgs e)
    {
        _hovered = true;
        Invalidate();
        base.OnMouseEnter(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        _hovered = false;
        _pressed = false;
        Invalidate();
        base.OnMouseLeave(e);
    }

    protected override void OnMouseDown(MouseEventArgs mevent)
    {
        if (mevent.Button == MouseButtons.Left)
        {
            _pressed = true;
            Invalidate();
        }
        base.OnMouseDown(mevent);
    }

    protected override void OnMouseUp(MouseEventArgs mevent)
    {
        _pressed = false;
        Invalidate();
        base.OnMouseUp(mevent);
    }

    protected override void OnEnabledChanged(EventArgs e)
    {
        Cursor = Enabled ? Cursors.Hand : Cursors.Default;
        Invalidate();
        base.OnEnabledChanged(e);
    }

    protected override void OnPaintBackground(PaintEventArgs pevent)
    {
        // Painted cleanly inside OnPaint using SurfaceBack to prevent stale-pixel ghosting
    }

    protected override void OnPaint(PaintEventArgs pevent)
    {
        if (Width <= 2 || Height <= 2) return;

        var g = pevent.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;

        var bgToClear = SurfaceBack.A == 255 ? SurfaceBack : UiTheme.PageBg;
        g.Clear(bgToClear);

        var inset = UseRoundedRegion ? 0.5f : 0.75f;
        var bounds = new RectangleF(inset, inset, Width - inset * 2f - 0.5f, Height - inset * 2f - 0.5f);
        using var path = UiTheme.CreateRoundedRect(bounds, CornerRadius);

        var fill = !Enabled
            ? Color.FromArgb(226, 230, 240)
            : _pressed ? PressedBack : _hovered ? HoverBack : NormalBack;
        var opaqueFill = fill.A == 255 ? fill : Color.FromArgb(255, fill.R, fill.G, fill.B);
        var fore = !Enabled ? UiTheme.TextMuted : NormalFore;

        using (var brush = new SolidBrush(opaqueFill))
        {
            g.FillPath(brush, path);
        }

        if (BorderThickness > 0f && BorderColor.A > 0)
        {
            var bColor = !Enabled ? UiTheme.DividerSoft : BorderColor;
            using var pen = new Pen(bColor, BorderThickness);
            g.DrawPath(pen, path);
        }

        var textRect = AlignLeft
            ? new Rectangle(LeftTextPadding, 0, Math.Max(1, Width - LeftTextPadding - 8), Height)
            : new Rectangle(6, 0, Math.Max(1, Width - 12), Height);

        var flags = TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix |
                    (AlignLeft ? TextFormatFlags.Left : TextFormatFlags.HorizontalCenter);

        TextRenderer.DrawText(g, Text, Font, textRect, fore, flags);
    }
}

internal sealed class StatusPill : Control
{
    public Color PillBack { get; set; } = UiTheme.AccentSoft;
    public Color PillFore { get; set; } = UiTheme.AccentDark;
    public Color PillBorder { get; set; } = Color.Transparent;
    public Color SurfaceBack { get; set; } = Color.White;
    private bool _useRoundedRegion;

    public bool UseRoundedRegion
    {
        get => _useRoundedRegion;
        set
        {
            if (_useRoundedRegion == value) return;
            _useRoundedRegion = value;
            UpdateRoundedRegion();
        }
    }

    public StatusPill()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        BackColor = Color.White;
        Font = UiTheme.CreateFont(8.4f, FontStyle.Bold);
        Padding = new Padding(10, 4, 10, 4);
        Height = 26;
    }

    private void UpdateRoundedRegion()
    {
        if (!_useRoundedRegion)
        {
            var prev = Region;
            Region = null;
            prev?.Dispose();
            return;
        }
        if (Width <= 2 || Height <= 2) return;
        using var rgnPath = UiTheme.CreateRoundedRect(new RectangleF(0, 0, Width, Height), Height / 2f);
        var old = Region;
        Region = new Region(rgnPath);
        old?.Dispose();
    }

    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        UpdateRoundedRegion();
    }

    protected override void OnSizeChanged(EventArgs e)
    {
        base.OnSizeChanged(e);
        UpdateRoundedRegion();
    }

    public void SetBadge(string text, Color back, Color fore, Color? border = null)
    {
        Text = text;
        PillBack = back.A == 255 ? back : Color.FromArgb(255, back.R, back.G, back.B);
        PillFore = fore;
        PillBorder = border ?? Color.Transparent;
        var measured = TextRenderer.MeasureText(
            text,
            Font,
            new Size(int.MaxValue, int.MaxValue),
            TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
        );
        Width = Math.Max(54, measured.Width + Padding.Horizontal + 6);
        Height = Math.Max(24, measured.Height + Padding.Vertical);
        UpdateRoundedRegion();
        Invalidate();
    }

    protected override void OnPaintBackground(PaintEventArgs pevent)
    {
        // Painted cleanly inside OnPaint
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (Width <= 2 || Height <= 2) return;
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.Clear(SurfaceBack.A == 255 ? SurfaceBack : PillBack);

        var bounds = new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f);
        using var path = UiTheme.CreateRoundedRect(bounds, Height / 2f);
        using var brush = new SolidBrush(PillBack);
        g.FillPath(brush, path);
        if (PillBorder.A > 0)
        {
            using var pen = new Pen(PillBorder, 1f);
            g.DrawPath(pen, path);
        }
        TextRenderer.DrawText(
            g,
            Text,
            Font,
            new Rectangle(0, 0, Width, Height),
            PillFore,
            TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
        );
    }
}

internal sealed class ToggleSwitch : Control
{
    private bool _checked;
    private bool _hovered;

    public event EventHandler? CheckedChanged;

    public bool Checked
    {
        get => _checked;
        set
        {
            if (_checked == value) return;
            _checked = value;
            Invalidate();
            CheckedChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    public Color OnBackColor { get; set; } = UiTheme.Accent;
    public Color OffBackColor { get; set; } = Color.FromArgb(203, 213, 225);
    public Color ThumbColor { get; set; } = Color.White;
    public Color SurfaceBack { get; set; } = Color.White;

    public ToggleSwitch()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        BackColor = Color.White;
        Size = new Size(46, 26);
        Cursor = Cursors.Hand;
    }

    public void SetCheckedSilent(bool value)
    {
        if (_checked == value) return;
        _checked = value;
        Invalidate();
    }

    protected override void OnClick(EventArgs e)
    {
        base.OnClick(e);
        if (!Enabled) return;
        Checked = !Checked;
    }

    protected override void OnMouseEnter(EventArgs e)
    {
        _hovered = true;
        Invalidate();
        base.OnMouseEnter(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        _hovered = false;
        Invalidate();
        base.OnMouseLeave(e);
    }

    protected override void OnPaintBackground(PaintEventArgs pevent)
    {
        // Painted inside OnPaint
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (Width <= 4 || Height <= 4) return;
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.Clear(SurfaceBack.A == 255 ? SurfaceBack : Color.White);

        var trackRect = new RectangleF(1f, 1f, Width - 2f, Height - 2f);
        using var trackPath = UiTheme.CreateRoundedRect(trackRect, trackRect.Height / 2f);

        Color fill;
        if (!Enabled)
        {
            fill = Color.FromArgb(226, 232, 240);
        }
        else if (_checked)
        {
            fill = _hovered ? UiTheme.AccentHover : OnBackColor;
        }
        else
        {
            fill = _hovered ? Color.FromArgb(182, 194, 211) : OffBackColor;
        }

        using (var brush = new SolidBrush(fill))
        {
            g.FillPath(brush, trackPath);
        }

        var thumbSize = trackRect.Height - 6f;
        var thumbX = _checked ? (trackRect.Right - thumbSize - 3f) : (trackRect.Left + 3f);
        var thumbY = trackRect.Top + 3f;
        using var thumbBrush = new SolidBrush(ThumbColor);
        g.FillEllipse(thumbBrush, thumbX, thumbY, thumbSize, thumbSize);
    }
}

internal sealed class ToggleRow : Panel
{
    public ToggleSwitch Switch { get; } = new();
    private readonly Label _lblTitle = new();
    private readonly Label _lblDesc = new();
    private readonly bool _indent;

    public ToggleRow(string title, string description, bool initialChecked, Action<bool>? onChanged = null, bool indent = false)
    {
        _indent = indent;
        var leftOffset = indent ? 28 : 2;
        Height = string.IsNullOrWhiteSpace(description) ? 44 : 56;
        BackColor = Color.White;
        Padding = new Padding(0, 4, 0, 4);
        Cursor = Cursors.Hand;

        _lblTitle.Text = title;
        _lblTitle.UseMnemonic = false;
        _lblTitle.Font = UiTheme.CreateFont(indent ? 9.1f : 9.4f, FontStyle.Bold);
        _lblTitle.ForeColor = indent ? Color.FromArgb(51, 65, 85) : UiTheme.TextMain;
        _lblTitle.AutoSize = true;
        _lblTitle.BackColor = Color.White;
        _lblTitle.Location = new Point(leftOffset, string.IsNullOrWhiteSpace(description) ? 12 : 6);
        _lblTitle.Cursor = Cursors.Hand;

        _lblDesc.Text = description;
        _lblDesc.UseMnemonic = false;
        _lblDesc.Font = UiTheme.CreateFont(8.3f);
        _lblDesc.ForeColor = UiTheme.TextMuted;
        _lblDesc.AutoSize = true;
        _lblDesc.BackColor = Color.White;
        _lblDesc.Location = new Point(leftOffset, 28);
        _lblDesc.Visible = !string.IsNullOrWhiteSpace(description);
        _lblDesc.Cursor = Cursors.Hand;

        Switch.SurfaceBack = Color.White;
        Switch.SetCheckedSilent(initialChecked);
        Switch.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        Switch.CheckedChanged += (_, _) => onChanged?.Invoke(Switch.Checked);

        EventHandler toggleFromLabel = (_, _) => { if (Switch.Enabled) Switch.Checked = !Switch.Checked; };
        Click += toggleFromLabel;
        _lblTitle.Click += toggleFromLabel;
        _lblDesc.Click += toggleFromLabel;

        Controls.AddRange(new Control[] { _lblTitle, _lblDesc, Switch });
        SizeChanged += (_, _) => Switch.Location = new Point(Math.Max(0, Width - Switch.Width - 2), (Height - Switch.Height) / 2);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        if (!_indent) return;
        using var pen = new Pen(UiTheme.DividerStrong, 2f);
        e.Graphics.DrawLine(pen, 12, 0, 12, Height);
    }
}

internal sealed class ColorSwatchPicker : FlowLayoutPanel
{
    public static readonly (string Key, string Label)[] Swatches =
    {
        ("teal", "Xanh ngọc"),
        ("coral", "San hô"),
        ("blue", "Xanh dương"),
        ("amber", "Hổ phách"),
        ("purple", "Tím"),
        ("emerald", "Lục bảo")
    };

    private string _selectedKey = "teal";
    private readonly List<Button> _buttons = new();
    public event EventHandler? SelectionChanged;

    public string SelectedKey
    {
        get => _selectedKey;
        set
        {
            _selectedKey = string.IsNullOrWhiteSpace(value) ? "teal" : value;
            foreach (var b in _buttons) b.Invalidate();
        }
    }

    public ColorSwatchPicker()
    {
        AutoSize = true;
        WrapContents = false;
        BackColor = Color.White;
        Margin = Padding.Empty;
        Padding = new Padding(0, 2, 0, 2);

        foreach (var (key, label) in Swatches)
        {
            var localKey = key;
            var color = UiTheme.GroupAccent(key);
            var btn = new Button
            {
                Size = new Size(34, 34),
                Margin = new Padding(0, 0, 8, 0),
                FlatStyle = FlatStyle.Flat,
                Cursor = Cursors.Hand,
                BackColor = Color.White,
                Tag = localKey,
                AccessibleName = label
            };
            btn.FlatAppearance.BorderSize = 0;
            btn.Paint += (_, e) =>
            {
                var g = e.Graphics;
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.Clear(Color.White);
                var isSelected = string.Equals(_selectedKey, localKey, StringComparison.OrdinalIgnoreCase);
                if (isSelected)
                {
                    using var ring = new Pen(color, 2.5f);
                    g.DrawEllipse(ring, 2, 2, 29, 29);
                    using var brush = new SolidBrush(color);
                    g.FillEllipse(brush, 6, 6, 21, 21);
                    using var checkPen = new Pen(Color.White, 2.2f);
                    g.DrawLines(checkPen, new[] { new PointF(11.5f, 16.5f), new PointF(15f, 20f), new PointF(21.5f, 13f) });
                }
                else
                {
                    using var brush = new SolidBrush(color);
                    g.FillEllipse(brush, 5, 5, 23, 23);
                }
            };
            btn.Click += (_, _) =>
            {
                SelectedKey = localKey;
                SelectionChanged?.Invoke(this, EventArgs.Empty);
            };
            _buttons.Add(btn);
            Controls.Add(btn);
        }
    }
}

internal sealed class DayPillButton : Control
{
    private bool _selected;
    public int CalendarDay { get; }
    public event EventHandler? SelectedChanged;

    public bool Selected
    {
        get => _selected;
        set
        {
            if (_selected == value) return;
            _selected = value;
            Invalidate();
            SelectedChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    public DayPillButton(int calendarDay, string label)
    {
        CalendarDay = calendarDay;
        Text = label;
        Size = new Size(42, 34);
        Cursor = Cursors.Hand;
        Font = UiTheme.CreateFont(8.6f, FontStyle.Bold);
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
    }

    protected override void OnSizeChanged(EventArgs e)
    {
        base.OnSizeChanged(e);
        if (Width > 2 && Height > 2)
        {
            using var p = UiTheme.CreateRoundedRect(new RectangleF(0, 0, Width, Height), 9);
            var old = Region;
            Region = new Region(p);
            old?.Dispose();
        }
    }

    protected override void OnClick(EventArgs e)
    {
        Selected = !Selected;
        base.OnClick(e);
    }

    protected override void OnPaintBackground(PaintEventArgs pevent) { }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.Clear(Color.White);
        var rect = new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f);
        using var path = UiTheme.CreateRoundedRect(rect, 9);
        var fill = _selected ? UiTheme.Accent : UiTheme.SlateSoft;
        var fore = _selected ? Color.White : UiTheme.TextMuted;
        using var brush = new SolidBrush(fill);
        g.FillPath(brush, path);
        TextRenderer.DrawText(
            g,
            Text,
            Font,
            new Rectangle(0, 0, Width, Height),
            fore,
            TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
        );
    }
}


