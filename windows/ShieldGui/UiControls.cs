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
    public static readonly Color ShadowSoft = Color.FromArgb(16, 15, 23, 42);   // subtle card elevation

    public static readonly Color TextMain = Color.FromArgb(15, 23, 42);         // #0F172A
    public static readonly Color TextMuted = Color.FromArgb(91, 100, 122);      // #5B647A

    public static readonly Color Accent = Color.FromArgb(79, 70, 229);          // #4F46E5
    public static readonly Color AccentHover = Color.FromArgb(67, 56, 202);     // #4338CA
    public static readonly Color AccentDark = Color.FromArgb(55, 48, 163);      // #3730A3
    public static readonly Color AccentSoft = Color.FromArgb(236, 238, 255);    // #ECEEFF

    public static readonly Color HeroStart = Color.FromArgb(14, 21, 40);        // #0E1528
    public static readonly Color HeroCenter = Color.FromArgb(30, 27, 75);       // #1E1B4B
    public static readonly Color HeroEnd = Color.FromArgb(55, 48, 163);         // #3730A3

    public static readonly Color SidebarBg = Color.FromArgb(12, 18, 34);        // #0C1222
    public static readonly Color SidebarBorder = Color.FromArgb(27, 36, 62);    // #1B243E
    public static readonly Color SidebarHover = Color.FromArgb(24, 33, 58);     // #18213A
    public static readonly Color SidebarActive = Color.FromArgb(79, 70, 229);   // #4F46E5
    public static readonly Color SidebarText = Color.FromArgb(203, 213, 225);
    public static readonly Color SidebarMuted = Color.FromArgb(138, 150, 178);
    public static readonly Color SidebarCardBg = Color.FromArgb(19, 27, 49);
    public static readonly Color SidebarCardBorder = Color.FromArgb(35, 47, 80);

    public static readonly Color Rose = Color.FromArgb(225, 29, 72);            // #E11D48
    public static readonly Color RoseSoft = Color.FromArgb(255, 241, 244);      // #FFF1F4
    public static readonly Color Amber = Color.FromArgb(194, 107, 6);           // #C26B06
    public static readonly Color AmberSoft = Color.FromArgb(254, 243, 199);     // #FEF3C7
    public static readonly Color Emerald = Color.FromArgb(5, 150, 105);         // #059669
    public static readonly Color EmeraldSoft = Color.FromArgb(236, 253, 245);   // #ECFDF5
    public static readonly Color SlateSoft = Color.FromArgb(239, 242, 248);     // #EFF2F8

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

    public static void StyleModernListBox(ListBox lb, bool monospace = false)
    {
        lb.DrawMode = DrawMode.OwnerDrawFixed;
        lb.ItemHeight = 32;
        lb.BorderStyle = BorderStyle.FixedSingle;
        lb.BackColor = Color.White;
        lb.ForeColor = TextMain;
        lb.IntegralHeight = false;
        lb.Font = monospace ? new Font("Consolas", 9.5f) : CreateFont(9.2f);
        lb.DrawItem += (_, e) =>
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            using var bgBrush = new SolidBrush(Color.White);
            e.Graphics.FillRectangle(bgBrush, e.Bounds);

            if (e.Index < 0 || e.Index >= lb.Items.Count) return;

            var text = lb.Items[e.Index]?.ToString() ?? string.Empty;
            var isSelected = (e.State & DrawItemState.Selected) == DrawItemState.Selected;

            var itemRect = new RectangleF(e.Bounds.X + 4, e.Bounds.Y + 2, Math.Max(10, e.Bounds.Width - 8), Math.Max(10, e.Bounds.Height - 4));
            if (isSelected)
            {
                using var path = CreateRoundedRect(itemRect, 7f);
                using var selBrush = new SolidBrush(CardTinted);
                e.Graphics.FillPath(selBrush, path);
                using var selBorder = new Pen(Color.FromArgb(199, 210, 254), 1f);
                e.Graphics.DrawPath(selBorder, path);
            }
            else if (e.Index < lb.Items.Count - 1)
            {
                using var linePen = new Pen(Color.FromArgb(241, 243, 249), 1f);
                e.Graphics.DrawLine(linePen, e.Bounds.Left + 10, e.Bounds.Bottom - 1, e.Bounds.Right - 10, e.Bounds.Bottom - 1);
            }

            var textRect = new Rectangle(e.Bounds.X + 12, e.Bounds.Y, Math.Max(10, e.Bounds.Width - 20), e.Bounds.Height);
            var textFont = isSelected ? (monospace ? new Font("Consolas", 9.5f, FontStyle.Bold) : CreateFont(9.2f, FontStyle.Bold)) : lb.Font;
            var disposeFont = isSelected;
            try
            {
                TextRenderer.DrawText(
                    e.Graphics,
                    text,
                    textFont,
                    textRect,
                    isSelected ? AccentDark : TextMain,
                    TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.SingleLine | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix
                );
            }
            finally
            {
                if (disposeFont) textFont.Dispose();
            }
        };
    }
}

internal enum VectorIconKind
{
    None,
    Home,
    Shield,
    Globe,
    Settings,
    Layers,
    Apps,
    Zap,
    Lock,
    Check,
    Clock,
    Chart
}

internal static class UiVectorIcons
{
    public static void Draw(Graphics g, VectorIconKind kind, RectangleF rect, Color color, float strokeWidth = 1.75f)
    {
        if (kind == VectorIconKind.None) return;
        var prev = g.SmoothingMode;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        using var pen = new Pen(color, strokeWidth)
        {
            StartCap = LineCap.Round,
            EndCap = LineCap.Round,
            LineJoin = LineJoin.Round
        };

        var x = rect.X;
        var y = rect.Y;
        var w = rect.Width;
        var h = rect.Height;
        var cx = x + w / 2f;
        var cy = y + h / 2f;

        switch (kind)
        {
            case VectorIconKind.Home:
                // Minimal 2x2 rounded grid (Dashboard)
                var cw = w * 0.36f;
                var ch = h * 0.36f;
                using (var p1 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.08f, y + h * 0.08f, cw, ch), 2.5f))
                using (var p2 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.56f, y + h * 0.08f, cw, ch), 2.5f))
                using (var p3 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.08f, y + h * 0.56f, cw, ch), 2.5f))
                using (var p4 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.56f, y + h * 0.56f, cw, ch), 2.5f))
                {
                    g.DrawPath(pen, p1);
                    g.DrawPath(pen, p2);
                    g.DrawPath(pen, p3);
                    g.DrawPath(pen, p4);
                }
                break;

            case VectorIconKind.Shield:
                using (var sp = new GraphicsPath())
                {
                    sp.AddLine(cx, y + h * 0.08f, x + w * 0.86f, y + h * 0.24f);
                    sp.AddLine(x + w * 0.86f, y + h * 0.24f, x + w * 0.86f, y + h * 0.50f);
                    sp.AddBezier(
                        x + w * 0.86f, y + h * 0.50f,
                        x + w * 0.86f, y + h * 0.72f,
                        x + w * 0.70f, y + h * 0.86f,
                        cx, y + h * 0.94f);
                    sp.AddBezier(
                        cx, y + h * 0.94f,
                        x + w * 0.30f, y + h * 0.86f,
                        x + w * 0.14f, y + h * 0.72f,
                        x + w * 0.14f, y + h * 0.50f);
                    sp.AddLine(x + w * 0.14f, y + h * 0.50f, x + w * 0.14f, y + h * 0.24f);
                    sp.CloseFigure();
                    g.DrawPath(pen, sp);
                }
                g.DrawLines(pen, new[]
                {
                    new PointF(x + w * 0.35f, y + h * 0.52f),
                    new PointF(x + w * 0.46f, y + h * 0.63f),
                    new PointF(x + w * 0.67f, y + h * 0.40f)
                });
                break;

            case VectorIconKind.Globe:
                g.DrawEllipse(pen, x + w * 0.10f, y + h * 0.10f, w * 0.80f, h * 0.80f);
                g.DrawEllipse(pen, x + w * 0.30f, y + h * 0.10f, w * 0.40f, h * 0.80f);
                g.DrawLine(pen, x + w * 0.12f, cy, x + w * 0.88f, cy);
                break;

            case VectorIconKind.Settings:
                g.DrawEllipse(pen, x + w * 0.32f, y + h * 0.32f, w * 0.36f, h * 0.36f);
                for (var i = 0; i < 8; i++)
                {
                    var a = i * MathF.PI / 4f;
                    var r1 = w * 0.32f;
                    var r2 = w * 0.45f;
                    g.DrawLine(pen,
                        cx + MathF.Cos(a) * r1, cy + MathF.Sin(a) * r1,
                        cx + MathF.Cos(a) * r2, cy + MathF.Sin(a) * r2);
                }
                break;

            case VectorIconKind.Layers:
                g.DrawPolygon(pen, new[]
                {
                    new PointF(cx, y + h * 0.14f),
                    new PointF(x + w * 0.88f, y + h * 0.36f),
                    new PointF(cx, y + h * 0.58f),
                    new PointF(x + w * 0.12f, y + h * 0.36f)
                });
                g.DrawLines(pen, new[]
                {
                    new PointF(x + w * 0.12f, y + h * 0.58f),
                    new PointF(cx, y + h * 0.78f),
                    new PointF(x + w * 0.88f, y + h * 0.58f)
                });
                break;

            case VectorIconKind.Apps:
                var aw = w * 0.34f;
                var ah = h * 0.34f;
                using (var b1 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.10f, y + h * 0.10f, aw, ah), 2f))
                using (var b2 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.56f, y + h * 0.10f, aw, ah), 2f))
                using (var b3 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.10f, y + h * 0.56f, aw, ah), 2f))
                {
                    g.DrawPath(pen, b1);
                    g.DrawPath(pen, b2);
                    g.DrawPath(pen, b3);
                }
                g.DrawEllipse(pen, x + w * 0.56f, y + h * 0.56f, aw, ah);
                break;

            case VectorIconKind.Zap:
                g.DrawPolygon(pen, new[]
                {
                    new PointF(x + w * 0.56f, y + h * 0.08f),
                    new PointF(x + w * 0.20f, y + h * 0.55f),
                    new PointF(x + w * 0.50f, y + h * 0.55f),
                    new PointF(x + w * 0.42f, y + h * 0.92f),
                    new PointF(x + w * 0.80f, y + h * 0.44f),
                    new PointF(x + w * 0.50f, y + h * 0.44f)
                });
                break;

            case VectorIconKind.Lock:
                using (var lp = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.20f, y + h * 0.45f, w * 0.60f, h * 0.44f), 3f))
                    g.DrawPath(pen, lp);
                g.DrawArc(pen, x + w * 0.30f, y + h * 0.14f, w * 0.40f, h * 0.50f, 180, 180);
                break;

            case VectorIconKind.Check:
                g.DrawLines(pen, new[]
                {
                    new PointF(x + w * 0.20f, y + h * 0.52f),
                    new PointF(x + w * 0.42f, y + h * 0.74f),
                    new PointF(x + w * 0.82f, y + h * 0.28f)
                });
                break;

            case VectorIconKind.Clock:
                g.DrawEllipse(pen, x + w * 0.10f, y + h * 0.10f, w * 0.80f, h * 0.80f);
                g.DrawLine(pen, cx, cy, cx, y + h * 0.28f);
                g.DrawLine(pen, cx, cy, x + w * 0.68f, cy + h * 0.08f);
                break;

            case VectorIconKind.Chart:
                g.DrawLine(pen, x + w * 0.12f, y + h * 0.86f, x + w * 0.88f, y + h * 0.86f);
                using (var b1 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.18f, y + h * 0.50f, w * 0.16f, h * 0.36f), 2f))
                using (var b2 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.42f, y + h * 0.24f, w * 0.16f, h * 0.62f), 2f))
                using (var b3 = UiTheme.CreateRoundedRect(new RectangleF(x + w * 0.66f, y + h * 0.38f, w * 0.16f, h * 0.48f), 2f))
                {
                    g.DrawPath(pen, b1);
                    g.DrawPath(pen, b2);
                    g.DrawPath(pen, b3);
                }
                break;
        }
        g.SmoothingMode = prev;
    }
}

internal sealed class IconBadge : Control
{
    public VectorIconKind IconKind { get; set; } = VectorIconKind.Shield;
    public Color BadgeBack { get; set; } = UiTheme.AccentSoft;
    public Color IconColor { get; set; } = UiTheme.Accent;
    public Color SurfaceBack { get; set; } = Color.White;
    public int CornerRadius { get; set; } = 11;

    public IconBadge()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        Size = new Size(40, 40);
        BackColor = Color.White;
    }

    protected override void OnPaintBackground(PaintEventArgs pevent) { }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (Width <= 2 || Height <= 2) return;
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.Clear(SurfaceBack.A == 255 ? SurfaceBack : Color.White);

        var rect = new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f);
        using var path = UiTheme.CreateRoundedRect(rect, CornerRadius);
        using var brush = new SolidBrush(BadgeBack);
        g.FillPath(brush, path);

        var pad = Math.Min(Width, Height) * 0.24f;
        var iconRect = new RectangleF(pad, pad, Width - pad * 2f, Height - pad * 2f);
        UiVectorIcons.Draw(g, IconKind, iconRect, IconColor, 1.85f);
    }
}

internal sealed class RoundedCard : Panel
{
    private Color _fillColor = UiTheme.CardBg;
    private bool _hovered;

    public int CornerRadius { get; set; } = 16;
    public Color FillColor
    {
        get => _fillColor;
        set
        {
            _fillColor = value;
            var opaque = value.A == 255 ? value : Color.FromArgb(255, value.R, value.G, value.B);
            if (!GradientStart.HasValue && BackColor != opaque)
            {
                BackColor = opaque;
            }
            Invalidate();
        }
    }
    public Color SurfaceBack { get; set; } = UiTheme.PageBg;
    public Color BorderColor { get; set; } = UiTheme.DividerSoft;
    public Color? HoverBorderColor { get; set; }
    public float BorderThickness { get; set; } = 1f;
    public bool ShowShadow { get; set; } = true;
    public bool ShowHeroDecor { get; set; }
    public Color? GradientStart { get; set; }
    public Color? GradientMid { get; set; }
    public Color? GradientEnd { get; set; }
    public Color? AccentStripeColor { get; set; }
    public int AccentStripeWidth { get; set; } = 4;

    public RoundedCard()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        // Critical: BackColor matches FillColor so child Labels/RadioButtons NEVER inherit PageBg (#F4F5FA) boxes!
        BackColor = UiTheme.CardBg;
    }

    public void SetCardHovered(bool hovered)
    {
        if (_hovered == hovered) return;
        _hovered = hovered;
        Invalidate();
    }

    protected override void OnMouseEnter(EventArgs e)
    {
        if (HoverBorderColor.HasValue) SetCardHovered(true);
        base.OnMouseEnter(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        if (HoverBorderColor.HasValue && !ClientRectangle.Contains(PointToClient(Cursor.Position)))
            SetCardHovered(false);
        base.OnMouseLeave(e);
    }

    public bool PaintBackgroundAt(Graphics g, Control child)
    {
        if (!GradientStart.HasValue || !GradientEnd.HasValue || Width <= 3 || Height <= 3) return false;

        var state = g.Save();
        g.TranslateTransform(-child.Left, -child.Top);
        var bounds = new RectangleF(1f, 1f, Width - 2.5f, Height - (ShowShadow ? 4f : 2.5f));
        using var brush = CreateGradientBrush(bounds);
        g.FillRectangle(brush, new RectangleF(child.Left - 1f, child.Top - 1f, child.Width + 2f, child.Height + 2f));
        if (ShowHeroDecor)
        {
            DrawHeroDecor(g, bounds);
        }
        g.Restore(state);
        return true;
    }

    private LinearGradientBrush CreateGradientBrush(RectangleF bounds)
    {
        var brush = new LinearGradientBrush(bounds, GradientStart!.Value, GradientEnd!.Value, 15f);
        if (GradientMid.HasValue)
        {
            brush.InterpolationColors = new ColorBlend(3)
            {
                Colors = new[] { GradientStart.Value, GradientMid.Value, GradientEnd.Value },
                Positions = new[] { 0f, 0.48f, 1f }
            };
        }
        return brush;
    }

    private static void DrawHeroDecor(Graphics g, RectangleF bounds)
    {
        var cx = bounds.Right - 110f;
        var cy = bounds.Top + bounds.Height * 0.48f;
        using var ring1 = new Pen(Color.FromArgb(20, 165, 180, 252), 1.5f);
        using var ring2 = new Pen(Color.FromArgb(14, 165, 180, 252), 1.5f);
        using var ring3 = new Pen(Color.FromArgb(24, 129, 140, 248), 1.5f);
        using var glow = new SolidBrush(Color.FromArgb(22, 99, 102, 241));
        g.FillEllipse(glow, cx - 120f, cy - 120f, 240f, 240f);
        g.DrawEllipse(ring3, cx - 54f, cy - 54f, 108f, 108f);
        g.DrawEllipse(ring1, cx - 94f, cy - 94f, 188f, 188f);
        g.DrawEllipse(ring2, cx - 138f, cy - 138f, 276f, 276f);

        // Minimal translucent shield emblem inside rings
        var sr = new RectangleF(cx - 26f, cy - 26f, 52f, 52f);
        UiVectorIcons.Draw(g, VectorIconKind.Shield, sr, Color.FromArgb(95, 199, 210, 254), 2.4f);
    }

    protected override void OnPaintBackground(PaintEventArgs e)
    {
        // Painted opaquely inside OnPaint using SurfaceBack to eliminate DPI lines and ghosting
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (Width <= 3 || Height <= 3) return;

        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;

        var outerBack = SurfaceBack.A == 255 ? SurfaceBack : UiTheme.PageBg;
        g.Clear(outerBack);

        var bottomReserve = ShowShadow && !GradientStart.HasValue ? 3.5f : 2.5f;
        var bounds = new RectangleF(1f, 1f, Width - 2.5f, Height - bottomReserve);

        // Subtle soft shadow underneath white cards for crisp layered depth
        if (ShowShadow && !GradientStart.HasValue)
        {
            var shadowRect = new RectangleF(bounds.X + 0.5f, bounds.Y + 2f, bounds.Width - 1f, bounds.Height);
            using var shadowPath = UiTheme.CreateRoundedRect(shadowRect, CornerRadius);
            using var shadowBrush = new SolidBrush(UiTheme.ShadowSoft);
            g.FillPath(shadowBrush, shadowPath);
        }

        using var path = UiTheme.CreateRoundedRect(bounds, CornerRadius);

        if (GradientStart.HasValue && GradientEnd.HasValue)
        {
            var state = g.Save();
            g.SetClip(path, CombineMode.Intersect);
            using var brush = CreateGradientBrush(bounds);
            g.FillPath(brush, path);
            if (ShowHeroDecor)
            {
                DrawHeroDecor(g, bounds);
            }
            g.Restore(state);
        }
        else
        {
            var opaqueFill = _fillColor.A == 255 ? _fillColor : Color.FromArgb(255, _fillColor.R, _fillColor.G, _fillColor.B);
            using var brush = new SolidBrush(opaqueFill);
            g.FillPath(brush, path);
        }

        // Clean inset rounded accent bar (never clips awkwardly into card corners!)
        if (AccentStripeColor.HasValue && AccentStripeWidth > 0)
        {
            var barH = Math.Max(16f, bounds.Height - 28f);
            var barRect = new RectangleF(bounds.X + 10f, bounds.Y + (bounds.Height - barH) / 2f, AccentStripeWidth, barH);
            using var barPath = UiTheme.CreateRoundedRect(barRect, AccentStripeWidth / 2f);
            using var stripeBrush = new SolidBrush(AccentStripeColor.Value);
            g.FillPath(stripeBrush, barPath);
        }

        var activeBorder = (_hovered && HoverBorderColor.HasValue) ? HoverBorderColor.Value : BorderColor;
        if (BorderThickness > 0f && activeBorder.A > 0)
        {
            using var pen = new Pen(activeBorder, BorderThickness) { Alignment = PenAlignment.Center };
            g.DrawPath(pen, path);
        }
    }
}

internal sealed class PillButton : Button
{
    private bool _hovered;
    private bool _pressed;
    private bool _useRoundedRegion;

    public int CornerRadius { get; set; } = 10;
    public Color NormalBack { get; set; } = UiTheme.Accent;
    public Color HoverBack { get; set; } = UiTheme.AccentHover;
    public Color PressedBack { get; set; } = UiTheme.AccentDark;
    public Color NormalFore { get; set; } = Color.White;
    public Color BorderColor { get; set; } = Color.Transparent;
    public float BorderThickness { get; set; } = 1f;
    public Color SurfaceBack { get; set; } = Color.White;
    public bool UseParentGradient { get; set; }
    public VectorIconKind IconKind { get; set; } = VectorIconKind.None;
    public Color? ActiveIndicatorColor { get; set; }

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
        // Painted cleanly inside OnPaint using SurfaceBack or parent gradient slice
    }

    protected override void OnPaint(PaintEventArgs pevent)
    {
        if (Width <= 2 || Height <= 2) return;

        var g = pevent.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;

        var paintedParent = false;
        if (UseParentGradient && Parent is RoundedCard rc)
        {
            paintedParent = rc.PaintBackgroundAt(g, this);
        }
        if (!paintedParent)
        {
            var bgToClear = SurfaceBack.A == 255 ? SurfaceBack : UiTheme.PageBg;
            g.Clear(bgToClear);
        }

        var inset = UseRoundedRegion ? 0.5f : 0.75f;
        var bounds = new RectangleF(inset, inset, Width - inset * 2f - 0.5f, Height - inset * 2f - 0.5f);
        using var path = UiTheme.CreateRoundedRect(bounds, CornerRadius);

        var fill = !Enabled
            ? Color.FromArgb(226, 230, 240)
            : _pressed ? PressedBack : _hovered ? HoverBack : NormalBack;
        var fore = !Enabled ? UiTheme.TextMuted : NormalFore;

        using (var brush = new SolidBrush(fill))
        {
            g.FillPath(brush, path);
        }

        if (ActiveIndicatorColor.HasValue)
        {
            var indRect = new RectangleF(bounds.X + 4f, bounds.Y + 9f, 3.5f, Math.Max(8f, bounds.Height - 18f));
            using var indPath = UiTheme.CreateRoundedRect(indRect, 2f);
            using var indBrush = new SolidBrush(ActiveIndicatorColor.Value);
            g.FillPath(indBrush, indPath);
        }

        if (BorderThickness > 0f && BorderColor.A > 0)
        {
            var bColor = !Enabled ? UiTheme.DividerSoft : BorderColor;
            using var pen = new Pen(bColor, BorderThickness);
            g.DrawPath(pen, path);
        }

        var textLeft = LeftTextPadding;
        if (IconKind != VectorIconKind.None)
        {
            var iconSize = 17f;
            var iconX = AlignLeft ? LeftTextPadding : 12f;
            var iconY = (Height - iconSize) / 2f;
            UiVectorIcons.Draw(g, IconKind, new RectangleF(iconX, iconY, iconSize, iconSize), fore, 1.75f);
            textLeft = (int)(iconX + iconSize + 10f);
        }

        var textRect = AlignLeft
            ? new Rectangle(textLeft, 0, Math.Max(1, Width - textLeft - 8), Height)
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
    public Color? DotColor { get; set; }
    public bool UseParentGradient { get; set; }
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
        Font = UiTheme.CreateFont(8.2f, FontStyle.Bold);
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

    public void SetBadge(string text, Color back, Color fore, Color? border = null, Color? dotColor = null)
    {
        Text = text;
        PillBack = back;
        PillFore = fore;
        PillBorder = border ?? Color.Transparent;
        DotColor = dotColor;
        var measured = TextRenderer.MeasureText(
            text,
            Font,
            new Size(int.MaxValue, int.MaxValue),
            TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
        );
        var dotExtra = dotColor.HasValue ? 14 : 0;
        Width = Math.Max(58, measured.Width + Padding.Horizontal + 6 + dotExtra);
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
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;

        var paintedParent = false;
        if (UseParentGradient && Parent is RoundedCard rc)
        {
            paintedParent = rc.PaintBackgroundAt(g, this);
        }
        if (!paintedParent)
        {
            g.Clear(SurfaceBack.A == 255 ? SurfaceBack : Color.White);
        }

        var bounds = new RectangleF(0.75f, 0.75f, Width - 1.75f, Height - 1.75f);
        using var path = UiTheme.CreateRoundedRect(bounds, bounds.Height / 2f);
        using var brush = new SolidBrush(PillBack);
        g.FillPath(brush, path);
        if (PillBorder.A > 0)
        {
            using var pen = new Pen(PillBorder, 1f);
            g.DrawPath(pen, path);
        }

        if (DotColor.HasValue)
        {
            var dotSize = 7f;
            var dotX = 11f;
            var dotY = (Height - dotSize) / 2f;
            using var dotBrush = new SolidBrush(DotColor.Value);
            g.FillEllipse(dotBrush, dotX, dotY, dotSize, dotSize);

            TextRenderer.DrawText(
                g,
                Text,
                Font,
                new Rectangle(20, 0, Math.Max(1, Width - 26), Height),
                PillFore,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
            );
        }
        else
        {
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
}

internal sealed class ModernComboBox : Control
{
    private readonly List<object> _items = new();
    private int _selectedIndex = -1;
    private bool _hovered;
    private bool _open;
    private readonly ContextMenuStrip _menu = new();

    public event EventHandler? SelectedIndexChanged;

    public Color SurfaceBack { get; set; } = Color.White;
    public int CornerRadius { get; set; } = 9;

    public List<object> Items => _items;

    public int SelectedIndex
    {
        get => _selectedIndex;
        set
        {
            var next = (value >= 0 && value < _items.Count) ? value : -1;
            if (_selectedIndex == next)
            {
                Invalidate();
                return;
            }
            _selectedIndex = next;
            Text = _selectedIndex >= 0 ? (_items[_selectedIndex]?.ToString() ?? string.Empty) : string.Empty;
            Invalidate();
            SelectedIndexChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    public object? SelectedItem => (_selectedIndex >= 0 && _selectedIndex < _items.Count) ? _items[_selectedIndex] : null;

    public ModernComboBox()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        Size = new Size(176, 36);
        Font = UiTheme.CreateFont(9.0f, FontStyle.Regular);
        BackColor = Color.White;
        ForeColor = UiTheme.TextMain;
        Cursor = Cursors.Hand;

        _menu.ShowImageMargin = false;
        _menu.RenderMode = ToolStripRenderMode.Professional;
        _menu.Renderer = new ModernMenuRenderer();
        _menu.Font = Font;
        _menu.Closed += (_, _) =>
        {
            _open = false;
            Invalidate();
        };
    }

    public void ClearItems()
    {
        _items.Clear();
        _selectedIndex = -1;
        Text = string.Empty;
        Invalidate();
    }

    public void AddItems(IEnumerable<object> items)
    {
        _items.AddRange(items);
        Invalidate();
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

    protected override void OnEnabledChanged(EventArgs e)
    {
        Cursor = Enabled ? Cursors.Hand : Cursors.Default;
        Invalidate();
        base.OnEnabledChanged(e);
    }

    protected override void OnClick(EventArgs e)
    {
        base.OnClick(e);
        if (!Enabled || _items.Count == 0) return;
        OpenMenu();
    }

    private void OpenMenu()
    {
        _menu.Items.Clear();
        _menu.Font = Font;
        for (var i = 0; i < _items.Count; i++)
        {
            var idx = i;
            var label = _items[i]?.ToString() ?? string.Empty;
            var item = new ToolStripMenuItem(label)
            {
                Checked = idx == _selectedIndex,
                AutoSize = false,
                Width = Math.Max(Width - 4, 140),
                Height = 32
            };
            item.Click += (_, _) => SelectedIndex = idx;
            _menu.Items.Add(item);
        }
        _open = true;
        Invalidate();
        _menu.Show(this, new Point(0, Height + 3));
    }

    protected override void OnPaintBackground(PaintEventArgs pevent) { }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (Width <= 4 || Height <= 4) return;
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.Clear(SurfaceBack.A == 255 ? SurfaceBack : Color.White);

        var rect = new RectangleF(0.75f, 0.75f, Width - 1.75f, Height - 1.75f);
        using var path = UiTheme.CreateRoundedRect(rect, CornerRadius);

        var fill = !Enabled ? Color.FromArgb(244, 246, 250) : _open ? Color.White : _hovered ? Color.FromArgb(250, 251, 255) : Color.White;
        var border = !Enabled ? UiTheme.DividerSoft : (_open ? UiTheme.Accent : (_hovered ? UiTheme.DividerStrong : UiTheme.DividerSoft));

        using (var bgBrush = new SolidBrush(fill))
            g.FillPath(bgBrush, path);
        using (var pen = new Pen(border, _open ? 1.4f : 1f))
            g.DrawPath(pen, path);

        var display = _selectedIndex >= 0 ? (_items[_selectedIndex]?.ToString() ?? string.Empty) : "Chọn...";
        var fore = !Enabled ? UiTheme.TextMuted : (_selectedIndex >= 0 ? UiTheme.TextMain : UiTheme.TextMuted);
        var textRect = new Rectangle(12, 0, Math.Max(1, Width - 36), Height);
        TextRenderer.DrawText(
            g,
            display,
            Font,
            textRect,
            fore,
            TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.SingleLine | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix
        );

        // Minimalist chevron down
        var cx = Width - 16f;
        var cy = Height / 2f;
        using var chevPen = new Pen(Enabled ? UiTheme.TextMuted : UiTheme.DividerStrong, 1.7f)
        {
            StartCap = LineCap.Round,
            EndCap = LineCap.Round,
            LineJoin = LineJoin.Round
        };
        g.DrawLines(chevPen, new[]
        {
            new PointF(cx - 4.2f, cy - 2f),
            new PointF(cx, cy + 2.4f),
            new PointF(cx + 4.2f, cy - 2f)
        });
    }

    private sealed class ModernMenuRenderer : ToolStripProfessionalRenderer
    {
        protected override void OnRenderToolStripBackground(ToolStripRenderEventArgs e)
        {
            e.Graphics.Clear(Color.White);
        }

        protected override void OnRenderToolStripBorder(ToolStripRenderEventArgs e)
        {
            using var pen = new Pen(UiTheme.DividerSoft, 1f);
            e.Graphics.DrawRectangle(pen, 0, 0, e.AffectedBounds.Width - 1, e.AffectedBounds.Height - 1);
        }

        protected override void OnRenderMenuItemBackground(ToolStripItemRenderEventArgs e)
        {
            var g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            var rect = new RectangleF(4, 2, e.Item.Width - 8, e.Item.Height - 4);
            var isChecked = e.Item is ToolStripMenuItem mi && mi.Checked;
            if (e.Item.Selected)
            {
                using var path = UiTheme.CreateRoundedRect(rect, 7f);
                using var brush = new SolidBrush(UiTheme.AccentSoft);
                g.FillPath(brush, path);
            }
            else if (isChecked)
            {
                using var path = UiTheme.CreateRoundedRect(rect, 7f);
                using var brush = new SolidBrush(UiTheme.SlateSoft);
                g.FillPath(brush, path);
            }
        }

        protected override void OnRenderItemText(ToolStripItemTextRenderEventArgs e)
        {
            var isChecked = e.Item is ToolStripMenuItem mi && mi.Checked;
            e.TextColor = (e.Item.Selected || isChecked) ? UiTheme.AccentDark : UiTheme.TextMain;
            e.TextFont = isChecked ? UiTheme.CreateFont(e.Item.Font.Size, FontStyle.Bold) : e.Item.Font;
            var rect = new Rectangle(12, 0, e.Item.Width - 20, e.Item.Height);
            TextRenderer.DrawText(
                e.Graphics,
                e.Text,
                e.TextFont,
                rect,
                e.TextColor,
                TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.SingleLine | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix
            );
        }
    }
}

internal sealed class TagChip : Control
{
    public Color ChipBack { get; set; } = UiTheme.AccentSoft;
    public Color ChipFore { get; set; } = UiTheme.AccentDark;
    public Color SurfaceBack { get; set; } = Color.White;

    public TagChip(string text, Color? back = null, Color? fore = null)
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        Text = text;
        ChipBack = back ?? UiTheme.AccentSoft;
        ChipFore = fore ?? UiTheme.AccentDark;
        Font = UiTheme.CreateFont(7.9f, FontStyle.Bold);
        var measured = TextRenderer.MeasureText(text, Font, new Size(int.MaxValue, int.MaxValue), TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
        Size = new Size(Math.Max(36, measured.Width + 14), 22);
        Margin = new Padding(0, 0, 6, 0);
        BackColor = Color.White;
    }

    protected override void OnPaintBackground(PaintEventArgs pevent) { }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.Clear(SurfaceBack.A == 255 ? SurfaceBack : Color.White);

        var rect = new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f);
        using var path = UiTheme.CreateRoundedRect(rect, 6f);
        using var brush = new SolidBrush(ChipBack);
        g.FillPath(brush, path);
        TextRenderer.DrawText(
            g,
            Text,
            Font,
            new Rectangle(0, 0, Width, Height),
            ChipFore,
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
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.Clear(Color.White);
        var rect = new RectangleF(0.75f, 0.75f, Width - 1.75f, Height - 1.75f);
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

internal sealed class RoundedTextBox : Control
{
    private readonly TextBox _inner = new();
    private bool _hovered;
    private bool _focused;

    public Color SurfaceBack { get; set; } = Color.White;
    public int CornerRadius { get; set; } = 9;
    public event KeyEventHandler? InputKeyDown;

    public override string Text
    {
        get => _inner.Text;
        set => _inner.Text = value;
    }

    public string PlaceholderText
    {
        get => _inner.PlaceholderText;
        set => _inner.PlaceholderText = value;
    }

    public override Font Font
    {
        get => base.Font;
        set
        {
            base.Font = value;
            if (_inner != null) _inner.Font = value;
            LayoutInner();
        }
    }

    public RoundedTextBox()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        Size = new Size(220, 36);
        BackColor = Color.White;
        Cursor = Cursors.IBeam;

        _inner.BorderStyle = BorderStyle.None;
        _inner.BackColor = Color.White;
        _inner.ForeColor = UiTheme.TextMain;
        _inner.Font = UiTheme.CreateFont(9.5f);
        _inner.GotFocus += (_, _) => { _focused = true; Invalidate(); };
        _inner.LostFocus += (_, _) => { _focused = false; Invalidate(); };
        _inner.MouseEnter += (_, _) => { _hovered = true; Invalidate(); };
        _inner.MouseLeave += (_, _) => { _hovered = false; Invalidate(); };
        _inner.KeyDown += (s, e) => InputKeyDown?.Invoke(s, e);

        Controls.Add(_inner);
        LayoutInner();
    }

    public void Clear() => _inner.Clear();

    private void LayoutInner()
    {
        if (_inner == null) return;
        const int padX = 12;
        var innerH = Math.Max(16, _inner.PreferredHeight);
        _inner.SetBounds(padX, Math.Max(2, (Height - innerH) / 2), Math.Max(10, Width - padX * 2), innerH);
    }

    protected override void OnSizeChanged(EventArgs e)
    {
        base.OnSizeChanged(e);
        LayoutInner();
    }

    protected override void OnClick(EventArgs e)
    {
        base.OnClick(e);
        _inner.Focus();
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

    protected override void OnEnabledChanged(EventArgs e)
    {
        _inner.Enabled = Enabled;
        _inner.BackColor = Enabled ? Color.White : Color.FromArgb(244, 246, 250);
        Cursor = Enabled ? Cursors.IBeam : Cursors.Default;
        Invalidate();
        base.OnEnabledChanged(e);
    }

    protected override void OnPaintBackground(PaintEventArgs pevent) { }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (Width <= 4 || Height <= 4) return;
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.Clear(SurfaceBack.A == 255 ? SurfaceBack : Color.White);

        var rect = new RectangleF(0.75f, 0.75f, Width - 1.75f, Height - 1.75f);
        using var path = UiTheme.CreateRoundedRect(rect, CornerRadius);
        var fill = Enabled ? Color.White : Color.FromArgb(244, 246, 250);
        var border = !Enabled ? UiTheme.DividerSoft : (_focused ? UiTheme.Accent : (_hovered ? UiTheme.DividerStrong : UiTheme.DividerSoft));

        using (var bg = new SolidBrush(fill))
            g.FillPath(bg, path);
        using (var pen = new Pen(border, _focused ? 1.5f : 1f))
            g.DrawPath(pen, path);
    }
}

internal sealed class RoundedNumericBox : Control
{
    private readonly TextBox _inner = new();
    private decimal _minimum = 0;
    private decimal _maximum = 100;
    private decimal _value = 0;
    private bool _hovered;
    private bool _focused;
    private int _hoverBtn; // -1 = minus, 1 = plus, 0 = none

    public Color SurfaceBack { get; set; } = Color.White;
    public int CornerRadius { get; set; } = 9;
    public bool ShowButtons { get; set; } = true;
    public event EventHandler? ValueChanged;

    public decimal Minimum
    {
        get => _minimum;
        set { _minimum = value; Value = Math.Clamp(_value, _minimum, Math.Max(_minimum, _maximum)); }
    }

    public decimal Maximum
    {
        get => _maximum;
        set { _maximum = value; Value = Math.Clamp(_value, _minimum, Math.Max(_minimum, _maximum)); }
    }

    public decimal Value
    {
        get => _value;
        set
        {
            var clamped = Math.Clamp(value, _minimum, Math.Max(_minimum, _maximum));
            var changed = clamped != _value;
            _value = clamped;
            if (_inner != null && _inner.Text != ((int)_value).ToString())
            {
                _inner.Text = ((int)_value).ToString();
            }
            Invalidate();
            if (changed) ValueChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    public override Font Font
    {
        get => base.Font;
        set
        {
            base.Font = value;
            if (_inner != null) _inner.Font = value;
            LayoutInner();
        }
    }

    public RoundedNumericBox()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        Size = new Size(120, 36);
        BackColor = Color.White;

        _inner.BorderStyle = BorderStyle.None;
        _inner.BackColor = Color.White;
        _inner.ForeColor = UiTheme.TextMain;
        _inner.Font = UiTheme.CreateFont(9.6f, FontStyle.Bold);
        _inner.TextAlign = HorizontalAlignment.Center;
        _inner.Text = "0";
        _inner.GotFocus += (_, _) => { _focused = true; Invalidate(); };
        _inner.LostFocus += (_, _) =>
        {
            _focused = false;
            CommitText();
            Invalidate();
        };
        _inner.KeyDown += (_, e) =>
        {
            if (e.KeyCode == Keys.Up) { e.SuppressKeyPress = true; Value += 1; }
            else if (e.KeyCode == Keys.Down) { e.SuppressKeyPress = true; Value -= 1; }
            else if (e.KeyCode == Keys.Enter) { CommitText(); }
        };
        _inner.TextChanged += (_, _) =>
        {
            if (decimal.TryParse(_inner.Text.Trim(), out var parsed))
            {
                var clamped = Math.Clamp(parsed, _minimum, Math.Max(_minimum, _maximum));
                if (clamped != _value)
                {
                    _value = clamped;
                    ValueChanged?.Invoke(this, EventArgs.Empty);
                }
            }
        };

        Controls.Add(_inner);
        LayoutInner();
    }

    private void CommitText()
    {
        if (decimal.TryParse(_inner.Text.Trim(), out var parsed))
            Value = parsed;
        else
            _inner.Text = ((int)_value).ToString();
    }

    private int BtnWidth => ShowButtons ? Math.Min(34, Math.Max(22, Height - 4)) : 0;

    private void LayoutInner()
    {
        if (_inner == null) return;
        var bw = BtnWidth;
        var innerH = Math.Max(16, _inner.PreferredHeight);
        var x = bw + 2;
        var w = Math.Max(14, Width - bw * 2 - 4);
        _inner.SetBounds(x, Math.Max(2, (Height - innerH) / 2), w, innerH);
    }

    protected override void OnSizeChanged(EventArgs e)
    {
        base.OnSizeChanged(e);
        LayoutInner();
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        _hovered = true;
        var bw = BtnWidth;
        var next = !ShowButtons ? 0 : (e.X < bw ? -1 : (e.X > Width - bw ? 1 : 0));
        if (next != _hoverBtn)
        {
            _hoverBtn = next;
            Cursor = next != 0 ? Cursors.Hand : Cursors.IBeam;
            Invalidate();
        }
        base.OnMouseMove(e);
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        _hovered = false;
        _hoverBtn = 0;
        Cursor = Cursors.Default;
        Invalidate();
        base.OnMouseLeave(e);
    }

    protected override void OnMouseDown(MouseEventArgs e)
    {
        if (e.Button == MouseButtons.Left && Enabled)
        {
            var bw = BtnWidth;
            if (ShowButtons && e.X < bw)
            {
                Value -= 1;
                return;
            }
            if (ShowButtons && e.X > Width - bw)
            {
                Value += 1;
                return;
            }
            _inner.Focus();
        }
        base.OnMouseDown(e);
    }

    protected override void OnPaintBackground(PaintEventArgs pevent) { }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (Width <= 6 || Height <= 6) return;
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.Clear(SurfaceBack.A == 255 ? SurfaceBack : Color.White);

        var rect = new RectangleF(0.75f, 0.75f, Width - 1.75f, Height - 1.75f);
        using var path = UiTheme.CreateRoundedRect(rect, CornerRadius);
        var border = !Enabled ? UiTheme.DividerSoft : (_focused ? UiTheme.Accent : (_hovered ? UiTheme.DividerStrong : UiTheme.DividerSoft));

        using (var bg = new SolidBrush(Enabled ? Color.White : Color.FromArgb(244, 246, 250)))
            g.FillPath(bg, path);

        if (ShowButtons)
        {
            var bw = BtnWidth;
            var state = g.Save();
            g.SetClip(path, CombineMode.Intersect);
            if (_hoverBtn == -1 && Enabled)
            {
                using var hb = new SolidBrush(UiTheme.SlateSoft);
                g.FillRectangle(hb, 0, 0, bw, Height);
            }
            if (_hoverBtn == 1 && Enabled)
            {
                using var hb = new SolidBrush(UiTheme.SlateSoft);
                g.FillRectangle(hb, Width - bw, 0, bw, Height);
            }
            using var sepPen = new Pen(UiTheme.DividerSoft, 1f);
            g.DrawLine(sepPen, bw, 6, bw, Height - 6);
            g.DrawLine(sepPen, Width - bw, 6, Width - bw, Height - 6);
            g.Restore(state);

            // Minus & Plus icons
            var cy = Height / 2f;
            var minusColor = (!Enabled || _value <= _minimum) ? UiTheme.DividerStrong : (_hoverBtn == -1 ? UiTheme.AccentDark : UiTheme.TextMuted);
            var plusColor = (!Enabled || _value >= _maximum) ? UiTheme.DividerStrong : (_hoverBtn == 1 ? UiTheme.AccentDark : UiTheme.TextMuted);
            using var mPen = new Pen(minusColor, 1.8f) { StartCap = LineCap.Round, EndCap = LineCap.Round };
            using var pPen = new Pen(plusColor, 1.8f) { StartCap = LineCap.Round, EndCap = LineCap.Round };
            var lcx = bw / 2f;
            var rcx = Width - bw / 2f;
            g.DrawLine(mPen, lcx - 4.5f, cy, lcx + 4.5f, cy);
            g.DrawLine(pPen, rcx - 4.5f, cy, rcx + 4.5f, cy);
            g.DrawLine(pPen, rcx, cy - 4.5f, rcx, cy + 4.5f);
        }

        using var borderPen = new Pen(border, _focused ? 1.5f : 1f);
        g.DrawPath(borderPen, path);
    }
}

internal sealed class FocusBarChart : Control
{
    public sealed record ChartPoint(string Label, int PrimaryValue, int SecondaryValue);

    private List<ChartPoint> _points = new();

    public Color PrimaryColor { get; set; } = UiTheme.Accent;
    public Color SecondaryColor { get; set; } = UiTheme.Rose;
    public string PrimaryUnit { get; set; } = "p";
    public string EmptyText { get; set; } = "Chưa có dữ liệu phiên tập trung trong 7 ngày gần đây.";

    public FocusBarChart()
    {
        SetStyle(
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true
        );
        BackColor = Color.White;
        Font = UiTheme.CreateFont(8.2f);
        Size = new Size(560, 176);
    }

    public void SetPoints(List<ChartPoint> points)
    {
        _points = points;
        Invalidate();
    }

    protected override void OnPaintBackground(PaintEventArgs pevent) { }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.Clear(Color.White);

        if (_points.Count == 0)
        {
            TextRenderer.DrawText(
                g,
                EmptyText,
                Font,
                ClientRectangle,
                UiTheme.TextMuted,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix
            );
            return;
        }

        const float padLeft = 14f;
        const float padRight = 14f;
        const float padTop = 26f;
        const float padBottom = 30f;

        var plotW = Math.Max(40f, Width - padLeft - padRight);
        var plotH = Math.Max(40f, Height - padTop - padBottom);
        var maxVal = Math.Max(1, _points.Max(p => Math.Max(p.PrimaryValue, p.SecondaryValue)));

        // Subtle horizontal baseline & gridlines
        using var gridPen = new Pen(Color.FromArgb(236, 240, 248), 1f);
        using var basePen = new Pen(UiTheme.DividerSoft, 1.2f);
        g.DrawLine(gridPen, padLeft, padTop, padLeft + plotW, padTop);
        g.DrawLine(gridPen, padLeft, padTop + plotH * 0.5f, padLeft + plotW, padTop + plotH * 0.5f);
        g.DrawLine(basePen, padLeft, padTop + plotH, padLeft + plotW, padTop + plotH);

        var slotW = plotW / _points.Count;
        var barW = Math.Min(22f, Math.Max(8f, slotW * 0.28f));
        const float pairGap = 4f;

        using var primaryBrush = new SolidBrush(PrimaryColor);
        using var secondaryBrush = new SolidBrush(SecondaryColor);
        using var trackBrush = new SolidBrush(Color.FromArgb(244, 246, 251));
        using var valueFont = UiTheme.CreateFont(7.6f, FontStyle.Bold);

        for (var i = 0; i < _points.Count; i++)
        {
            var pt = _points[i];
            var centerX = padLeft + slotW * i + slotW / 2f;
            var left1 = centerX - barW - pairGap / 2f;
            var left2 = centerX + pairGap / 2f;

            // Background ghost slots
            using (var t1 = UiTheme.CreateRoundedRect(new RectangleF(left1, padTop, barW, plotH), 5f))
            using (var t2 = UiTheme.CreateRoundedRect(new RectangleF(left2, padTop, barW, plotH), 5f))
            {
                g.FillPath(trackBrush, t1);
                g.FillPath(trackBrush, t2);
            }

            if (pt.PrimaryValue > 0)
            {
                var h1 = Math.Max(6f, (pt.PrimaryValue / (float)maxVal) * plotH);
                var y1 = padTop + plotH - h1;
                using var b1 = UiTheme.CreateRoundedRect(new RectangleF(left1, y1, barW, h1), 5f);
                g.FillPath(primaryBrush, b1);
                TextRenderer.DrawText(
                    g,
                    $"{pt.PrimaryValue}{PrimaryUnit}",
                    valueFont,
                    new Rectangle((int)(left1 - 10), (int)(y1 - 17), (int)(barW + 20), 16),
                    UiTheme.AccentDark,
                    TextFormatFlags.HorizontalCenter | TextFormatFlags.Bottom | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
                );
            }

            if (pt.SecondaryValue > 0)
            {
                var h2 = Math.Max(6f, (pt.SecondaryValue / (float)maxVal) * plotH);
                var y2 = padTop + plotH - h2;
                using var b2 = UiTheme.CreateRoundedRect(new RectangleF(left2, y2, barW, h2), 5f);
                g.FillPath(secondaryBrush, b2);
                TextRenderer.DrawText(
                    g,
                    pt.SecondaryValue.ToString(),
                    valueFont,
                    new Rectangle((int)(left2 - 10), (int)(y2 - 17), (int)(barW + 20), 16),
                    UiTheme.Rose,
                    TextFormatFlags.HorizontalCenter | TextFormatFlags.Bottom | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
                );
            }

            var isLast = i == _points.Count - 1;
            using var lblFont = isLast ? UiTheme.CreateFont(8.2f, FontStyle.Bold) : Font;
            TextRenderer.DrawText(
                g,
                pt.Label,
                lblFont,
                new Rectangle((int)(centerX - slotW / 2f), (int)(padTop + plotH + 6f), (int)slotW, 20),
                isLast ? UiTheme.TextMain : UiTheme.TextMuted,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.Top | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix
            );
        }
    }
}



