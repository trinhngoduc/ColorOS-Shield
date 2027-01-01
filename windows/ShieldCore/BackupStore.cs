using System.Text;
using System.Text.Json;

namespace ColorOSShield.Core;

public static class BackupStore
{
    public static readonly string DataDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData),
        "ColorOSShield"
    );

    public static readonly string StateFilePath = Path.Combine(DataDir, "state.json");
    public static readonly string WindowsAppsFilePath = Path.Combine(DataDir, "windows-apps.json");

    private static readonly UTF8Encoding Utf8NoBom = new(encoderShouldEmitUTF8Identifier: false);

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true,
        WriteIndented = true
    };

    private static bool TryGetPropertyIgnoreCase(JsonElement obj, string name, out JsonElement value)
    {
        if (obj.TryGetProperty(name, out value)) return true;
        foreach (var prop in obj.EnumerateObject())
        {
            if (string.Equals(prop.Name, name, StringComparison.OrdinalIgnoreCase))
            {
                value = prop.Value;
                return true;
            }
        }
        value = default;
        return false;
    }

    private static string StripBom(string text)
    {
        return text.TrimStart('\uFEFF').Trim();
    }

    public static ShieldState ParseAndroidBackupJson(string rawJson)
    {
        var cleaned = StripBom(rawJson);
        using var doc = JsonDocument.Parse(cleaned);
        var root = doc.RootElement;
        var blockingEnabled = true;
        List<AppGroup>? groups = null;

        if (root.ValueKind == JsonValueKind.Array)
        {
            groups = JsonSerializer.Deserialize<List<AppGroup>>(cleaned, JsonOptions);
        }
        else if (root.ValueKind == JsonValueKind.Object)
        {
            if (TryGetPropertyIgnoreCase(root, "blockingEnabled", out var beProp) &&
                (beProp.ValueKind == JsonValueKind.True || beProp.ValueKind == JsonValueKind.False))
            {
                blockingEnabled = beProp.GetBoolean();
            }

            if (TryGetPropertyIgnoreCase(root, "appGroupsJson", out var nestedProp) &&
                nestedProp.ValueKind == JsonValueKind.String)
            {
                var nestedRaw = nestedProp.GetString();
                if (!string.IsNullOrWhiteSpace(nestedRaw))
                {
                    groups = JsonSerializer.Deserialize<List<AppGroup>>(StripBom(nestedRaw), JsonOptions);
                }
            }
            else if (TryGetPropertyIgnoreCase(root, "groups", out var groupsProp) &&
                     groupsProp.ValueKind == JsonValueKind.Array)
            {
                groups = JsonSerializer.Deserialize<List<AppGroup>>(groupsProp.GetRawText(), JsonOptions);
            }
            else if (TryGetPropertyIgnoreCase(root, "appGroups", out var agProp) &&
                     agProp.ValueKind == JsonValueKind.Array)
            {
                groups = JsonSerializer.Deserialize<List<AppGroup>>(agProp.GetRawText(), JsonOptions);
            }
        }

        if (groups == null || groups.Count == 0)
        {
            throw new InvalidDataException("File JSON không chứa danh sách nhóm hợp lệ.");
        }

        return new ShieldState
        {
            BlockingEnabled = blockingEnabled,
            Groups = groups,
            ImportedAtMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()
        };
    }

    public static ShieldState LoadState()
    {
        if (!File.Exists(StateFilePath))
        {
            return new ShieldState();
        }
        var raw = StripBom(File.ReadAllText(StateFilePath, Encoding.UTF8));
        if (string.IsNullOrWhiteSpace(raw)) return new ShieldState();
        var loaded = JsonSerializer.Deserialize<ShieldState>(raw, JsonOptions) ?? new ShieldState();
        loaded.FocusStats ??= new FocusStats();
        loaded.FocusStats.DailyRecords ??= new List<DailyFocusRecord>();
        loaded.Groups ??= new List<AppGroup>();
        return loaded;
    }

    public static void SaveState(ShieldState state)
    {
        Directory.CreateDirectory(DataDir);
        var json = JsonSerializer.Serialize(state, JsonOptions);
        var tmpPath = StateFilePath + ".tmp";
        File.WriteAllText(tmpPath, json, Utf8NoBom);
        File.Move(tmpPath, StateFilePath, overwrite: true);
    }

    public static Dictionary<string, List<string>> LoadWindowsAppsMap()
    {
        if (!File.Exists(WindowsAppsFilePath))
        {
            return new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase);
        }
        var raw = StripBom(File.ReadAllText(WindowsAppsFilePath, Encoding.UTF8));
        if (string.IsNullOrWhiteSpace(raw)) return new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase);
        return JsonSerializer.Deserialize<Dictionary<string, List<string>>>(raw, JsonOptions)
            ?? new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase);
    }

    public static void SaveWindowsAppsMap(Dictionary<string, List<string>> map)
    {
        Directory.CreateDirectory(DataDir);
        var json = JsonSerializer.Serialize(map, JsonOptions);
        var tmpPath = WindowsAppsFilePath + ".tmp";
        File.WriteAllText(tmpPath, json, Utf8NoBom);
        File.Move(tmpPath, WindowsAppsFilePath, overwrite: true);
    }

    public static string ExportAndroidBackupJson(ShieldState state)
    {
        var groupsJson = JsonSerializer.Serialize(state.Groups, new JsonSerializerOptions
        {
            WriteIndented = false
        });
        var payload = new
        {
            app = "ColorOS Shield",
            backupVersion = 2,
            exportedAtMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
            blockingEnabled = state.BlockingEnabled,
            appGroupsJson = groupsJson
        };
        return JsonSerializer.Serialize(payload, JsonOptions);
    }

    public static (bool Ok, string Message) ImportBackupSafely(string jsonPath)
    {
        try
        {
            if (!File.Exists(jsonPath))
            {
                return (false, $"Không tìm thấy file: {jsonPath}");
            }

            var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            var current = LoadState();
            var locked = ScheduleEngine.FindActiveStrictGroup(current.Groups, nowMs);
            if (locked != null)
            {
                return ScheduleEngine.IsDetoxActiveNow(locked, nowMs)
                    ? (false, $"Nhóm “{locked.Name}” đang Detox khóa cứng (còn {ScheduleEngine.FormatRemaining(locked.DetoxUntilMs - nowMs)}), không thể ghi đè lúc này.")
                    : (false, $"Nhóm “{locked.Name}” đang trong giờ khóa cứng, không thể ghi đè lúc này.");
            }

            var imported = ParseAndroidBackupJson(File.ReadAllText(jsonPath, Encoding.UTF8));
            SaveState(imported);
            return (true, $"Đã nhập thành công {imported.Groups.Count} nhóm từ {jsonPath}.");
        }
        catch (Exception ex)
        {
            return (false, $"Không thể nhập file JSON: {ex.Message}");
        }
    }
}
