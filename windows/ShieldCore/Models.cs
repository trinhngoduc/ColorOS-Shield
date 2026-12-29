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

public sealed class UiHideRules
{
    // YouTube (Unhook-style distraction hiding — zero ad-blocking)
    [JsonPropertyName("ytHideHomeFeed")] public bool YtHideHomeFeed { get; set; }
    [JsonPropertyName("ytHideSidebar")] public bool YtHideSidebar { get; set; }
    [JsonPropertyName("ytHideRecommended")] public bool YtHideRecommended { get; set; }
    [JsonPropertyName("ytHideLiveChat")] public bool YtHideLiveChat { get; set; }
    [JsonPropertyName("ytHidePlaylists")] public bool YtHidePlaylists { get; set; }
    [JsonPropertyName("ytHideEndScreenFeed")] public bool YtHideEndScreenFeed { get; set; }
    [JsonPropertyName("ytHideEndScreenCards")] public bool YtHideEndScreenCards { get; set; }
    [JsonPropertyName("ytHideComments")] public bool YtHideComments { get; set; }
    [JsonPropertyName("ytHideMixes")] public bool YtHideMixes { get; set; }
    [JsonPropertyName("ytHideExplore")] public bool YtHideExplore { get; set; }
    [JsonPropertyName("ytHideSubscriptions")] public bool YtHideSubscriptions { get; set; }

    // Facebook
    [JsonPropertyName("fbHideNewsFeed")] public bool FbHideNewsFeed { get; set; }
    [JsonPropertyName("fbHideStories")] public bool FbHideStories { get; set; }
    [JsonPropertyName("fbHideWatch")] public bool FbHideWatch { get; set; }
    [JsonPropertyName("fbHideMarketplace")] public bool FbHideMarketplace { get; set; }
    [JsonPropertyName("fbHideRightSidebar")] public bool FbHideRightSidebar { get; set; }
    [JsonPropertyName("fbHideSuggested")] public bool FbHideSuggested { get; set; }

    // Instagram
    [JsonPropertyName("igHideFeed")] public bool IgHideFeed { get; set; }
    [JsonPropertyName("igHideStories")] public bool IgHideStories { get; set; }
    [JsonPropertyName("igHideExplore")] public bool IgHideExplore { get; set; }
    [JsonPropertyName("igHideSuggested")] public bool IgHideSuggested { get; set; }

    // TikTok
    [JsonPropertyName("ttHideForYou")] public bool TtHideForYou { get; set; }
    [JsonPropertyName("ttHideSidebar")] public bool TtHideSidebar { get; set; }
    [JsonPropertyName("ttHideComments")] public bool TtHideComments { get; set; }
    [JsonPropertyName("ttHideLive")] public bool TtHideLive { get; set; }

    public int CountActive()
    {
        var count = 0;
        if (YtHideHomeFeed) count++;
        if (YtHideSidebar) count++;
        if (YtHideRecommended) count++;
        if (YtHideLiveChat) count++;
        if (YtHidePlaylists) count++;
        if (YtHideEndScreenFeed) count++;
        if (YtHideEndScreenCards) count++;
        if (YtHideComments) count++;
        if (YtHideMixes) count++;
        if (YtHideExplore) count++;
        if (YtHideSubscriptions) count++;
        if (FbHideNewsFeed) count++;
        if (FbHideStories) count++;
        if (FbHideWatch) count++;
        if (FbHideMarketplace) count++;
        if (FbHideRightSidebar) count++;
        if (FbHideSuggested) count++;
        if (IgHideFeed) count++;
        if (IgHideStories) count++;
        if (IgHideExplore) count++;
        if (IgHideSuggested) count++;
        if (TtHideForYou) count++;
        if (TtHideSidebar) count++;
        if (TtHideComments) count++;
        if (TtHideLive) count++;
        return count;
    }

    public UiHideRules Clone() => new()
    {
        YtHideHomeFeed = YtHideHomeFeed,
        YtHideSidebar = YtHideSidebar,
        YtHideRecommended = YtHideRecommended,
        YtHideLiveChat = YtHideLiveChat,
        YtHidePlaylists = YtHidePlaylists,
        YtHideEndScreenFeed = YtHideEndScreenFeed,
        YtHideEndScreenCards = YtHideEndScreenCards,
        YtHideComments = YtHideComments,
        YtHideMixes = YtHideMixes,
        YtHideExplore = YtHideExplore,
        YtHideSubscriptions = YtHideSubscriptions,
        FbHideNewsFeed = FbHideNewsFeed,
        FbHideStories = FbHideStories,
        FbHideWatch = FbHideWatch,
        FbHideMarketplace = FbHideMarketplace,
        FbHideRightSidebar = FbHideRightSidebar,
        FbHideSuggested = FbHideSuggested,
        IgHideFeed = IgHideFeed,
        IgHideStories = IgHideStories,
        IgHideExplore = IgHideExplore,
        IgHideSuggested = IgHideSuggested,
        TtHideForYou = TtHideForYou,
        TtHideSidebar = TtHideSidebar,
        TtHideComments = TtHideComments,
        TtHideLive = TtHideLive
    };

    public bool AnyRelaxedComparedTo(UiHideRules other) =>
        (other.YtHideHomeFeed && !YtHideHomeFeed) ||
        (other.YtHideSidebar && !YtHideSidebar) ||
        (other.YtHideRecommended && !YtHideRecommended) ||
        (other.YtHideLiveChat && !YtHideLiveChat) ||
        (other.YtHidePlaylists && !YtHidePlaylists) ||
        (other.YtHideEndScreenFeed && !YtHideEndScreenFeed) ||
        (other.YtHideEndScreenCards && !YtHideEndScreenCards) ||
        (other.YtHideComments && !YtHideComments) ||
        (other.YtHideMixes && !YtHideMixes) ||
        (other.YtHideExplore && !YtHideExplore) ||
        (other.YtHideSubscriptions && !YtHideSubscriptions) ||
        (other.FbHideNewsFeed && !FbHideNewsFeed) ||
        (other.FbHideStories && !FbHideStories) ||
        (other.FbHideWatch && !FbHideWatch) ||
        (other.FbHideMarketplace && !FbHideMarketplace) ||
        (other.FbHideRightSidebar && !FbHideRightSidebar) ||
        (other.FbHideSuggested && !FbHideSuggested) ||
        (other.IgHideFeed && !IgHideFeed) ||
        (other.IgHideStories && !IgHideStories) ||
        (other.IgHideExplore && !IgHideExplore) ||
        (other.IgHideSuggested && !IgHideSuggested) ||
        (other.TtHideForYou && !TtHideForYou) ||
        (other.TtHideSidebar && !TtHideSidebar) ||
        (other.TtHideComments && !TtHideComments) ||
        (other.TtHideLive && !TtHideLive);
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
    [JsonPropertyName("uiHide")] public UiHideRules UiHide { get; set; } = new();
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
    [JsonPropertyName("blockingEnabled")] public bool BlockingEnabled { get; set; } = true;
    [JsonPropertyName("groups")] public List<AppGroup> Groups { get; set; } = new();
    [JsonPropertyName("importedAtMs")] public long ImportedAtMs { get; set; }
}
