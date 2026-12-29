using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Windows.Forms;

namespace ColorOSShield.Gui;

public sealed class AppPickerDialog : Form
{
    private sealed record RunningAppEntry(string ExeName, string DisplayTitle, bool HasWindow)
    {
        public override string ToString() =>
            string.IsNullOrWhiteSpace(DisplayTitle) ? ExeName : $"{ExeName}   —   {DisplayTitle}";
    }

    private static readonly HashSet<string> ExcludedProcesses = new(StringComparer.OrdinalIgnoreCase)
    {
        "explorer", "winlogon", "csrss", "smss", "services", "lsass", "svchost",
        "dwm", "taskmgr", "cmd", "powershell", "pwsh", "conhost", "system",
        "idle", "shieldapp", "shieldgui", "searchhost", "shellexperiencehost",
        "startmenuexperiencehost", "textinputhost", "applicationframehost", "sihost",
        "ctfmon", "fontdrvhost", "runtimebroker", "lockapp", "dllhost"
    };

    private readonly List<RunningAppEntry> _allEntries = new();
    private readonly HashSet<string> _selectedExes;
    private readonly TextBox _txtSearch = new();
    private readonly CheckBox _chkShowBackground = new();
    private readonly CheckedListBox _listApps = new();
    private readonly Label _lblCount = new();

    public List<string> SelectedExes => _selectedExes.OrderBy(x => x, StringComparer.OrdinalIgnoreCase).ToList();

    public AppPickerDialog(IEnumerable<string>? alreadySelected = null)
    {
        _selectedExes = new HashSet<string>(
            (alreadySelected ?? Enumerable.Empty<string>()).Where(s => !string.IsNullOrWhiteSpace(s)),
            StringComparer.OrdinalIgnoreCase
        );

        Text = "Chọn ứng dụng Windows cần chặn";
        Size = new Size(560, 580);
        MinimumSize = new Size(480, 460);
        StartPosition = FormStartPosition.CenterParent;
        Icon = UiTheme.LoadAppIcon();
        BackColor = UiTheme.PageBg;
        Font = UiTheme.CreateFont(9.4f);

        var shell = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 1,
            RowCount = 2,
            BackColor = UiTheme.PageBg,
            Margin = Padding.Empty,
            Padding = Padding.Empty
        };
        shell.RowStyles.Add(new RowStyle(SizeType.Percent, 100f));
        shell.RowStyles.Add(new RowStyle(SizeType.Absolute, 62f));

        var root = new Panel { Dock = DockStyle.Fill, Padding = new Padding(18, 18, 18, 10), BackColor = UiTheme.PageBg };
        var card = new RoundedCard
        {
            Dock = DockStyle.Fill,
            CornerRadius = 16,
            FillColor = Color.White,
            BorderColor = UiTheme.DividerSoft,
            Padding = new Padding(18)
        };

        var header = new Label
        {
            Text = "Chọn ứng dụng đang chạy hoặc duyệt file .exe",
            Font = UiTheme.CreateFont(11.6f, FontStyle.Bold),
            ForeColor = UiTheme.TextMain,
            Dock = DockStyle.Top,
            Height = 30
        };

        var searchRow = new TableLayoutPanel
        {
            Dock = DockStyle.Top,
            Height = 38,
            ColumnCount = 2,
            RowCount = 1,
            BackColor = Color.White,
            Margin = new Padding(0, 6, 0, 6)
        };
        searchRow.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100f));
        searchRow.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 148f));

        _txtSearch.Dock = DockStyle.Fill;
        _txtSearch.Font = UiTheme.CreateFont(9.6f);
        _txtSearch.BorderStyle = BorderStyle.FixedSingle;
        _txtSearch.Margin = new Padding(0, 4, 10, 4);
        _txtSearch.PlaceholderText = "Tìm tên ứng dụng hoặc file .exe...";
        _txtSearch.TextChanged += (_, _) => PopulateList();

        var btnBrowse = new PillButton
        {
            Text = "Duyệt file .exe...",
            Dock = DockStyle.Fill,
            CornerRadius = 9,
            SurfaceBack = Color.White,
            UseRoundedRegion = true,
            NormalBack = UiTheme.AccentSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.AccentDark,
            Font = UiTheme.CreateFont(8.8f, FontStyle.Bold)
        };
        btnBrowse.Click += (_, _) => BrowseExeFile();
        searchRow.Controls.Add(_txtSearch, 0, 0);
        searchRow.Controls.Add(btnBrowse, 1, 0);

        _chkShowBackground.Text = "Hiện cả tiến trình chạy nền (không có cửa sổ)";
        _chkShowBackground.Dock = DockStyle.Top;
        _chkShowBackground.Height = 30;
        _chkShowBackground.ForeColor = UiTheme.TextMuted;
        _chkShowBackground.CheckedChanged += (_, _) => PopulateList();

        _listApps.Dock = DockStyle.Fill;
        _listApps.BorderStyle = BorderStyle.FixedSingle;
        _listApps.CheckOnClick = true;
        _listApps.Font = UiTheme.CreateFont(9.4f);
        _listApps.ItemCheck += OnItemCheck;

        var footer = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            ColumnCount = 3,
            RowCount = 1,
            BackColor = Color.White,
            Padding = new Padding(18, 12, 18, 12)
        };
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100f));
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 102f));
        footer.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 114f));
        footer.Paint += (_, e) =>
        {
            using var pen = new Pen(UiTheme.DividerSoft, 1f);
            e.Graphics.DrawLine(pen, 0, 0, footer.Width, 0);
        };

        _lblCount.Dock = DockStyle.Fill;
        _lblCount.TextAlign = ContentAlignment.MiddleLeft;
        _lblCount.ForeColor = UiTheme.TextMuted;
        _lblCount.Font = UiTheme.CreateFont(9.0f, FontStyle.Bold);

        var btnCancel = new PillButton
        {
            Text = "Hủy",
            Dock = DockStyle.Fill,
            Margin = new Padding(0, 0, 10, 0),
            CornerRadius = 10,
            SurfaceBack = Color.White,
            UseRoundedRegion = true,
            NormalBack = UiTheme.SlateSoft,
            HoverBack = UiTheme.DividerSoft,
            PressedBack = UiTheme.DividerStrong,
            NormalFore = UiTheme.TextMain,
            DialogResult = DialogResult.Cancel
        };

        var btnDone = new PillButton
        {
            Text = "Xong",
            Dock = DockStyle.Fill,
            CornerRadius = 10,
            SurfaceBack = Color.White,
            UseRoundedRegion = true,
            NormalBack = UiTheme.Accent,
            HoverBack = UiTheme.AccentHover,
            PressedBack = UiTheme.AccentDark,
            NormalFore = Color.White,
            DialogResult = DialogResult.OK
        };

        footer.Controls.Add(_lblCount, 0, 0);
        footer.Controls.Add(btnCancel, 1, 0);
        footer.Controls.Add(btnDone, 2, 0);

        card.Controls.Add(_listApps);
        card.Controls.Add(_chkShowBackground);
        card.Controls.Add(searchRow);
        card.Controls.Add(header);
        root.Controls.Add(card);

        shell.Controls.Add(root, 0, 0);
        shell.Controls.Add(footer, 0, 1);
        Controls.Add(shell);
        CancelButton = btnCancel;
        AcceptButton = btnDone;

        LoadRunningProcesses();
        PopulateList();
        UpdateCount();
    }

    private void LoadRunningProcesses()
    {
        _allEntries.Clear();
        var map = new Dictionary<string, RunningAppEntry>(StringComparer.OrdinalIgnoreCase);

        foreach (var proc in Process.GetProcesses())
        {
            using (proc)
            {
                try
                {
                    var name = proc.ProcessName;
                    if (string.IsNullOrWhiteSpace(name) || ExcludedProcesses.Contains(name)) continue;

                    var exeName = $"{name}.exe";
                    var title = proc.MainWindowTitle?.Trim() ?? string.Empty;
                    var hasWin = !string.IsNullOrEmpty(title);

                    if (!map.TryGetValue(exeName, out var existing) || (!existing.HasWindow && hasWin))
                    {
                        map[exeName] = new RunningAppEntry(exeName, title, hasWin);
                    }
                }
                catch
                {
                    // Skip inaccessible system processes
                }
            }
        }

        // Include any already selected .exe that isn't currently running
        foreach (var exe in _selectedExes)
        {
            if (!map.ContainsKey(exe))
            {
                map[exe] = new RunningAppEntry(exe, "(Đã chọn — hiện chưa mở)", true);
            }
        }

        _allEntries.AddRange(
            map.Values
               .OrderByDescending(x => _selectedExes.Contains(x.ExeName))
               .ThenByDescending(x => x.HasWindow)
               .ThenBy(x => x.ExeName, StringComparer.OrdinalIgnoreCase)
        );
    }

    private void PopulateList()
    {
        var query = _txtSearch.Text.Trim();
        var showBg = _chkShowBackground.Checked;

        _listApps.ItemCheck -= OnItemCheck;
        _listApps.BeginUpdate();
        _listApps.Items.Clear();

        foreach (var item in _allEntries)
        {
            var isSelected = _selectedExes.Contains(item.ExeName);
            if (!showBg && !item.HasWindow && !isSelected) continue;

            if (!string.IsNullOrEmpty(query) &&
                !item.ExeName.Contains(query, StringComparison.OrdinalIgnoreCase) &&
                !item.DisplayTitle.Contains(query, StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }

            _listApps.Items.Add(item, isSelected);
        }

        _listApps.EndUpdate();
        _listApps.ItemCheck += OnItemCheck;
    }

    private void OnItemCheck(object? sender, ItemCheckEventArgs e)
    {
        if (_listApps.Items[e.Index] is not RunningAppEntry entry) return;
        if (e.NewValue == CheckState.Checked) _selectedExes.Add(entry.ExeName);
        else _selectedExes.Remove(entry.ExeName);
        BeginInvoke(UpdateCount);
    }

    private void BrowseExeFile()
    {
        using var dlg = new OpenFileDialog
        {
            Title = "Chọn file .exe từ máy tính",
            Filter = "Ứng dụng (*.exe)|*.exe"
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;

        var exeName = Path.GetFileName(dlg.FileName);
        if (string.IsNullOrWhiteSpace(exeName)) return;

        _selectedExes.Add(exeName);
        if (!_allEntries.Any(x => string.Equals(x.ExeName, exeName, StringComparison.OrdinalIgnoreCase)))
        {
            _allEntries.Insert(0, new RunningAppEntry(exeName, "(Vừa chọn từ máy)", true));
        }
        PopulateList();
        UpdateCount();
    }

    private void UpdateCount()
    {
        _lblCount.Text = $"Đã chọn {_selectedExes.Count} ứng dụng";
    }
}
