using ColorOSShield.Core;

var passed = 0;
var failed = 0;

void RunTest(string name, Action test)
{
    try
    {
        test();
        Console.WriteLine($"[PASS] {name}");
        passed++;
    }
    catch (Exception ex)
    {
        Console.Error.WriteLine($"[FAIL] {name}: {ex.Message}");
        failed++;
    }
}

void AssertTrue(bool condition, string message)
{
    if (!condition) throw new Exception(message);
}

void AssertEqual<T>(T expected, T actual, string message)
{
    if (!EqualityComparer<T>.Default.Equals(expected, actual))
    {
        throw new Exception($"{message} (expected={expected}, actual={actual})");
    }
}

// 1. Calendar day mapping (1=Sun .. 7=Sat)
RunTest("ToCalendarDay maps Sunday=1..Saturday=7", () =>
{
    // 2026-12-27 is Sunday, 2026-12-28 is Monday, 2026-12-26 is Saturday
    AssertEqual(1, ScheduleEngine.ToCalendarDay(new DateTime(2026, 12, 27, 10, 0, 0)), "Sunday");
    AssertEqual(2, ScheduleEngine.ToCalendarDay(new DateTime(2026, 12, 28, 10, 0, 0)), "Monday");
    AssertEqual(7, ScheduleEngine.ToCalendarDay(new DateTime(2026, 12, 26, 10, 0, 0)), "Saturday");
});

// 2. Overnight window (22:00 -> 07:00)
RunTest("Overnight window checks today for evening and yesterday for early morning", () =>
{
    var win = new ScheduleWindow
    {
        StartHour = 22,
        StartMinute = 0,
        EndHour = 7,
        EndMinute = 0,
        Days = new List<int> { 2 }, // Monday only
        Action = "strict",
        Enabled = true
    };

    // Monday 23:30 -> active
    AssertTrue(ScheduleEngine.IsWithinWindow(win, new DateTime(2026, 12, 28, 23, 30, 0)), "Mon 23:30 should be in window");
    // Tuesday 06:30 -> active because yesterday (Monday) is in Days
    AssertTrue(ScheduleEngine.IsWithinWindow(win, new DateTime(2026, 12, 29, 6, 30, 0)), "Tue 06:30 should be in Mon overnight window");
    // Tuesday 07:00 -> inactive (end exclusive)
    AssertTrue(!ScheduleEngine.IsWithinWindow(win, new DateTime(2026, 12, 29, 7, 0, 0)), "Tue 07:00 should be outside window");
    // Monday 06:30 -> inactive because yesterday (Sunday=1) is NOT in Days
    AssertTrue(!ScheduleEngine.IsWithinWindow(win, new DateTime(2026, 12, 28, 6, 30, 0)), "Mon 06:30 should be outside when Sunday not in Days");
});

// 3. Overlapping windows: shorter duration wins, tie breaks by stricter action
RunTest("Overlapping windows prefer shorter duration then stricter action", () =>
{
    var group = new AppGroup
    {
        Id = "work",
        Enabled = true,
        Schedule = new ScheduleConfig
        {
            Enabled = true,
            OutsideAction = "allow",
            Windows = new List<ScheduleWindow>
            {
                new() { Id = "all_day", StartHour = 8, StartMinute = 0, EndHour = 17, EndMinute = 0, Action = "strict", Days = new List<int> { 2 } },
                new() { Id = "lunch", StartHour = 12, StartMinute = 0, EndHour = 13, EndMinute = 0, Action = "mindful", Days = new List<int> { 2 } }
            }
        }
    };

    AssertEqual(WindowAction.Mindful, ScheduleEngine.ResolveActionAt(group, new DateTime(2026, 12, 28, 12, 30, 0)), "Shorter lunch window should win");
    AssertEqual(WindowAction.Strict, ScheduleEngine.ResolveActionAt(group, new DateTime(2026, 12, 28, 10, 0, 0)), "Outer strict window should apply outside lunch");
    AssertEqual(WindowAction.Allow, ScheduleEngine.ResolveActionAt(group, new DateTime(2026, 12, 28, 19, 0, 0)), "OutsideAction should apply");
});

// 4. Priority order: Detox (3) > strict (2) > mindful (1) > allow (null)
RunTest("Priority order Detox > strict > mindful > allow", () =>
{
    var local = new DateTime(2026, 12, 28, 10, 0, 0, DateTimeKind.Local);
    var nowMs = new DateTimeOffset(local).ToUnixTimeMilliseconds();

    var detoxGroup = new AppGroup
    {
        Id = "detox",
        Enabled = false, // Even when disabled or paused, Detox wins!
        PausedUntilMs = nowMs + 600_000,
        DetoxUntilMs = nowMs + 600_000,
        Schedule = new ScheduleConfig { Enabled = true, OutsideAction = "allow", Windows = new() }
    };

    var strictGroup = new AppGroup
    {
        Id = "strict",
        Enabled = true,
        Schedule = new ScheduleConfig { Enabled = false },
        Rules = new ScreenZenRules { Mode = "strict" }
    };

    var mindfulGroup = new AppGroup
    {
        Id = "mindful",
        Enabled = true,
        Schedule = new ScheduleConfig { Enabled = false },
        Rules = new ScreenZenRules { Mode = "mindful" }
    };

    var allowGroup = new AppGroup
    {
        Id = "allow",
        Enabled = true,
        Schedule = new ScheduleConfig
        {
            Enabled = true,
            OutsideAction = "allow",
            Windows = new List<ScheduleWindow>
            {
                new() { Id = "night", StartHour = 22, StartMinute = 0, EndHour = 23, EndMinute = 0, Action = "strict", Days = new List<int> { 2 } }
            }
        }
    };

    AssertEqual(3, ScheduleEngine.GetActiveRank(detoxGroup, nowMs), "Detox rank");
    AssertEqual(2, ScheduleEngine.GetActiveRank(strictGroup, nowMs), "Strict rank");
    AssertEqual(1, ScheduleEngine.GetActiveRank(mindfulGroup, nowMs), "Mindful rank");
    AssertEqual((int?)null, ScheduleEngine.GetActiveRank(allowGroup, nowMs), "Allow rank");
});

// 5. Hosts file domain filtering skips sub-paths like youtube.com/shorts
RunTest("CollectHostsFileDomains skips sub-paths and expands aliases", () =>
{
    var nowMs = new DateTimeOffset(new DateTime(2026, 12, 28, 10, 0, 0, DateTimeKind.Local)).ToUnixTimeMilliseconds();

    AssertEqual((string?)null, ScheduleEngine.NormalizeDomainOnlyRule("youtube.com/shorts"), "Path rule must be skipped");
    AssertEqual((string?)null, ScheduleEngine.NormalizeDomainOnlyRule("https://www.youtube.com/shorts/"), "URL path rule must be skipped");
    AssertEqual("reddit.com", ScheduleEngine.NormalizeDomainOnlyRule("https://www.reddit.com/"), "Domain-only URL should normalize");

    var state = new ShieldState
    {
        BlockingEnabled = true,
        Groups = new List<AppGroup>
        {
            new()
            {
                Id = "social",
                Enabled = true,
                Schedule = new ScheduleConfig { Enabled = false },
                Rules = new ScreenZenRules { Mode = "strict" },
                BlockedWebRules = new List<string> { "youtube.com/shorts", "reddit.com", "facebook.com" },
                ContentRules = new GroupContentRules { BlockWebTiktok = true }
            }
        }
    };

    var domains = ScheduleEngine.CollectHostsFileDomains(state, nowMs);
    AssertTrue(!domains.Contains("youtube.com"), "youtube.com must NOT be added from youtube.com/shorts");
    AssertTrue(domains.Contains("reddit.com") && domains.Contains("www.reddit.com"), "reddit.com should be blocked");
    AssertTrue(domains.Contains("tiktok.com") && domains.Contains("www.tiktok.com"), "tiktok.com should be blocked");
    AssertTrue(domains.Contains("fb.com") && domains.Contains("fb.watch") && domains.Contains("m.facebook.com"), "facebook aliases should be expanded");
});

// 6. ParseAndroidBackupJson handles stringified appGroupsJson from sample-backup.json
RunTest("BackupStore parses Android v2 stringified appGroupsJson", () =>
{
    var samplePath = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, "..", "..", "..", "..", "..", "shared", "sample-backup.json"));
    AssertTrue(File.Exists(samplePath), $"Sample backup not found at {samplePath}");
    var state = BackupStore.ParseAndroidBackupJson(File.ReadAllText(samplePath));
    AssertTrue(state.BlockingEnabled, "BlockingEnabled should be true");
    AssertEqual(2, state.Groups.Count, "Sample backup should have 2 groups");
    AssertEqual("back", state.Groups[0].ContentRules.Action, "Action should be 'back'");
});

// 7. Round-trip ExportAndroidBackupJson -> ParseAndroidBackupJson
RunTest("BackupStore round-trip Export -> Import preserves Android v2 schema", () =>
{
    var original = new ShieldState
    {
        BlockingEnabled = true,
        Groups = new List<AppGroup>
        {
            new()
            {
                Id = "study",
                Name = "Học tập",
                ColorKey = "teal",
                Enabled = true,
                Packages = new List<string> { "com.zhiliaoapp.musically" },
                Rules = new ScreenZenRules { Mode = "strict" },
                Schedule = new ScheduleConfig
                {
                    Enabled = true,
                    OutsideAction = "mindful",
                    Windows = new List<ScheduleWindow>
                    {
                        new() { Id = "w1", StartHour = 22, StartMinute = 0, EndHour = 7, EndMinute = 0, Action = "strict", Days = new List<int> { 2, 3, 4, 5, 6, 7, 1 } }
                    }
                },
                BlockedWebRules = new List<string> { "youtube.com/shorts", "tiktok.com" },
                ContentRules = new GroupContentRules { BlockYoutubeShorts = true, BlockWebTiktok = true, Action = "back" }
            }
        }
    };

    var exportedJson = BackupStore.ExportAndroidBackupJson(original);
    using (var doc = System.Text.Json.JsonDocument.Parse(exportedJson))
    {
        AssertEqual(2, doc.RootElement.GetProperty("backupVersion").GetInt32(), "backupVersion");
        AssertEqual(System.Text.Json.JsonValueKind.String, doc.RootElement.GetProperty("appGroupsJson").ValueKind, "appGroupsJson must be stringified");
    }

    var reimported = BackupStore.ParseAndroidBackupJson(exportedJson);
    AssertEqual(1, reimported.Groups.Count, "Reimported group count");
    AssertEqual("study", reimported.Groups[0].Id, "Group Id");
    AssertEqual("com.zhiliaoapp.musically", reimported.Groups[0].Packages[0], "Android packages preserved");
    AssertEqual("back", reimported.Groups[0].ContentRules.Action, "Action preserved");
    AssertEqual(22, reimported.Groups[0].Schedule.Windows[0].StartHour, "Overnight StartHour preserved");
});

Console.WriteLine($"\nKết quả: {passed} passed, {failed} failed.");
return failed == 0 ? 0 : 1;
