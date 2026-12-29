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

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true,
        WriteIndented = true
    };

    public static ShieldState ParseAndroidBackupJson(string rawJson)
    {
        using var doc = JsonDocument.Parse(rawJson);
        var root = doc.RootElement;
        var blockingEnabled = true;
        List<AppGroup>? groups = null;

        if (root.ValueKind == JsonValueKind.Array)
        {
            groups = JsonSerializer.Deserialize<List<AppGroup>>(rawJson, JsonOptions);
        }
        else if (root.ValueKind == JsonValueKind.Object)
        {
            if (root.TryGetProperty("blockingEnabled", out var beProp) &&
                (beProp.ValueKind == JsonValueKind.True || beProp.ValueKind == JsonValueKind.False))
            {
                blockingEnabled = beProp.GetBoolean();
            }

            if (root.TryGetProperty("appGroupsJson", out var nestedProp) &&
                nestedProp.ValueKind == JsonValueKind.String)
            {
                var nestedRaw = nestedProp.GetString();
                if (!string.IsNullOrWhiteSpace(nestedRaw))
                {
                    groups = JsonSerializer.Deserialize<List<AppGroup>>(nestedRaw, JsonOptions);
                }
            }
            else if (root.TryGetProperty("groups", out var groupsProp) &&
                     groupsProp.ValueKind == JsonValueKind.Array)
            {
                groups = JsonSerializer.Deserialize<List<AppGroup>>(groupsProp.GetRawText(), JsonOptions);
            }
            else if (root.TryGetProperty("appGroups", out var agProp) &&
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
        var raw = File.ReadAllText(StateFilePath);
        return JsonSerializer.Deserialize<ShieldState>(raw, JsonOptions) ?? new ShieldState();
    }

    public static void SaveState(ShieldState state)
    {
        Directory.CreateDirectory(DataDir);
        File.WriteAllText(StateFilePath, JsonSerializer.Serialize(state, JsonOptions));
    }

    public static Dictionary<string, List<string>> LoadWindowsAppsMap()
    {
        if (!File.Exists(WindowsAppsFilePath))
        {
            return new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase);
        }
        var raw = File.ReadAllText(WindowsAppsFilePath);
        return JsonSerializer.Deserialize<Dictionary<string, List<string>>>(raw, JsonOptions)
            ?? new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase);
    }

    public static void SaveWindowsAppsMap(Dictionary<string, List<string>> map)
    {
        Directory.CreateDirectory(DataDir);
        File.WriteAllText(WindowsAppsFilePath, JsonSerializer.Serialize(map, JsonOptions));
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

        var imported = ParseAndroidBackupJson(File.ReadAllText(jsonPath));
        SaveState(imported);
        return (true, $"Đã nhập thành công {imported.Groups.Count} nhóm từ {jsonPath}.");
    }
}
