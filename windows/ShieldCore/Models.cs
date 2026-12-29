using System.Text.Json.Serialization;

namespace ColorOSShield.Core;

public enum BlockMode
{
    Mindful,
    Strict
}

public enum WindowAction
{
    Allow = 0,
    Mindful = 1,
    Strict = 2
}

public sealed class ScreenZenRules
{
    [JsonPropertyName("mode")] public string Mode { get; set; } = "mindful";
    [JsonPropertyName("basePause")] public int BasePauseSeconds { get; set; } = 5;
    [JsonPropertyName("extraPause")] public int ExtraPausePerOpenSeconds { get; set; } = 3;
    [JsonPropertyName("maxSessionMin")] public int MaxSessionMinutes { get; set; } = 15;
    [JsonPropertyName("maxDailyOpens")] public int MaxDailyOpensPerApp { get; set; } = 5;
    [JsonPropertyName("maxDailyMinutes")] public int MaxDailyMinutesPerApp { get; set; } = 30;
    [JsonPropertyName("cooldownMin")] public int CooldownMinutes { get; set; } = 0;

    [JsonIgnore]
    public BlockMode ParsedMode => string.Equals(Mode, "strict", StringComparison.OrdinalIgnoreCase)
        ? BlockMode.Strict
        : BlockMode.Mindful;
}

public sealed class ScheduleWindow
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("startHour")] public int StartHour { get; set; } = 8;
    [JsonPropertyName("startMinute")] public int StartMinute { get; set; } = 0;
    [JsonPropertyName("endHour")] public int EndHour { get; set; } = 22;
    [JsonPropertyName("endMinute")] public int EndMinute { get; set; } = 0;
    [JsonPropertyName("strict")] public bool Strict { get; set; }
    [JsonPropertyName("action")] public string? Action { get; set; }
    [JsonPropertyName("enabled")] public bool Enabled { get; set; } = true;
    [JsonPropertyName("label")] public string Label { get; set; } = "";
    [JsonPropertyName("days")] public List<int> Days { get; set; } = new() { 2, 3, 4, 5, 6, 7, 1 };

    [JsonIgnore]
    public WindowAction EffectiveAction => Action?.ToLowerInvariant() switch
    {
        "strict" => WindowAction.Strict,
        "allow" => WindowAction.Allow,
        "mindful" => WindowAction.Mindful,
        _ => Strict ? WindowAction.Strict : WindowAction.Mindful
    };
}

public sealed class ScheduleConfig
{
    [JsonPropertyName("enabled")] public bool Enabled { get; set; }
    [JsonPropertyName("strict")] public bool Strict { get; set; }
    [JsonPropertyName("outsideAction")] public string OutsideAction { get; set; } = "allow";
    [JsonPropertyName("startHour")] public int StartHour { get; set; } = 8;
    [JsonPropertyName("startMinute")] public int StartMinute { get; set; } = 0;
    [JsonPropertyName("endHour")] public int EndHour { get; set; } = 22;
    [JsonPropertyName("endMinute")] public int EndMinute { get; set; } = 0;
    [JsonPropertyName("days")] public List<int> Days { get; set; } = new() { 2, 3, 4, 5, 6, 7, 1 };
    [JsonPropertyName("windows")] public List<ScheduleWindow> Windows { get; set; } = new();

    [JsonIgnore]
    public WindowAction ParsedOutsideAction => OutsideAction?.ToLowerInvariant() switch
    {
        "strict" => WindowAction.Strict,
        "mindful" => WindowAction.Mindful,
        _ => WindowAction.Allow
    };
}

public sealed class GroupFrictionConfig
{
    [JsonPropertyName("level")] public string Level { get; set; } = "medium";
    [JsonPropertyName("waitSec")] public int WaitSeconds { get; set; } = 15;
    [JsonPropertyName("math")] public bool RequireMath { get; set; }
    [JsonPropertyName("phrase")] public bool RequirePhrase { get; set; } = true;
    [JsonPropertyName("reason")] public bool RequireReason { get; set; } = true;
    [JsonPropertyName("minReasonLen")] public int MinReasonLength { get; set; } = 15;
    [JsonPropertyName("confirm")] public bool RequireFinalConfirm { get; set; } = true;
    [JsonPropertyName("confirmWaitSec")] public int FinalConfirmWaitSeconds { get; set; } = 5;
    [JsonPropertyName("lockStrict")] public bool LockDuringStrictSchedule { get; set; } = true;
}

public sealed class GroupContentRules
{
    [JsonPropertyName("blockYoutubeShorts")] public bool BlockYoutubeShorts { get; set; }
    [JsonPropertyName("blockFacebookReels")] public bool BlockFacebookReels { get; set; }
    [JsonPropertyName("blockInstagramReels")] public bool BlockInstagramReels { get; set; }
    [JsonPropertyName("blockZaloVideo")] public bool BlockZaloVideo { get; set; }
    [JsonPropertyName("blockShopeeVideo")] public bool BlockShopeeVideo { get; set; }
    [JsonPropertyName("blockWebFacebook")] public bool BlockWebFacebook { get; set; }
    [JsonPropertyName("blockWebInstagram")] public bool BlockWebInstagram { get; set; }
    [JsonPropertyName("blockWebTiktok")] public bool BlockWebTiktok { get; set; }
    [JsonPropertyName("blockWebYoutubeShorts")] public bool BlockWebYoutubeShorts { get; set; }
    [JsonPropertyName("action")] public string Action { get; set; } = "back";
}

public sealed class AppGroup
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    [JsonPropertyName("colorKey")] public string ColorKey { get; set; } = "teal";
    [JsonPropertyName("enabled")] public bool Enabled { get; set; } = true;
    [JsonPropertyName("packages")] public List<string> Packages { get; set; } = new();
    [JsonPropertyName("rules")] public ScreenZenRules Rules { get; set; } = new();
    [JsonPropertyName("schedule")] public ScheduleConfig Schedule { get; set; } = new();
    [JsonPropertyName("friction")] public GroupFrictionConfig Friction { get; set; } = new();
    [JsonPropertyName("pausedUntilMs")] public long PausedUntilMs { get; set; }
    [JsonPropertyName("detoxUntilMs")] public long DetoxUntilMs { get; set; }
    [JsonPropertyName("blockedWebRules")] public List<string> BlockedWebRules { get; set; } = new();
    [JsonPropertyName("contentRules")] public GroupContentRules ContentRules { get; set; } = new();
}

public sealed class ShieldState
{
    public bool BlockingEnabled { get; set; } = true;
    public List<AppGroup> Groups { get; set; } = new();
    public long ImportedAtMs { get; set; }
}
