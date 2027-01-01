namespace ColorOSShield.Core;

public static class ScheduleEngine
{
    private static readonly string[] FacebookAliases = { "facebook.com", "fb.com", "fb.watch" };

    public static int ToCalendarDay(DateTime localTime) => (int)localTime.DayOfWeek + 1;

    private static int PrevCalendarDay(int calDay) => calDay == 1 ? 7 : calDay - 1;

    public static List<ScheduleWindow> EffectiveWindows(ScheduleConfig config)
    {
        if (config.Windows.Count > 0) return config.Windows;
        return new List<ScheduleWindow>
        {
            new()
            {
                Id = "default",
                StartHour = config.StartHour,
                StartMinute = config.StartMinute,
                EndHour = config.EndHour,
                EndMinute = config.EndMinute,
                Strict = config.Strict,
                Action = config.Strict ? "strict" : "mindful",
                Enabled = true,
                Days = config.Days.Count > 0 ? config.Days : new List<int> { 2, 3, 4, 5, 6, 7, 1 }
            }
        };
    }

    public static int WindowDurationMinutes(ScheduleWindow win)
    {
        var start = Math.Clamp(win.StartHour, 0, 23) * 60 + Math.Clamp(win.StartMinute, 0, 59);
        var end = Math.Clamp(win.EndHour, 0, 23) * 60 + Math.Clamp(win.EndMinute, 0, 59);
        if (start == end) return 1440;
        return start < end ? end - start : (1440 - start) + end;
    }

    public static bool IsWithinWindow(ScheduleWindow win, DateTime localTime)
    {
        if (!win.Enabled || win.Days.Count == 0) return false;
        var nowMin = localTime.Hour * 60 + localTime.Minute;
        var start = Math.Clamp(win.StartHour, 0, 23) * 60 + Math.Clamp(win.StartMinute, 0, 59);
        var end = Math.Clamp(win.EndHour, 0, 23) * 60 + Math.Clamp(win.EndMinute, 0, 59);
        var today = ToCalendarDay(localTime);

        if (start == end) return win.Days.Contains(today);
        if (start < end) return win.Days.Contains(today) && nowMin >= start && nowMin < end;

        var yesterday = PrevCalendarDay(today);
        return (nowMin >= start && win.Days.Contains(today)) ||
               (nowMin < end && win.Days.Contains(yesterday));
    }

    public static WindowAction ResolveActionAt(AppGroup group, DateTime localTime)
    {
        if (!group.Schedule.Enabled)
        {
            return group.Rules.ParsedMode == BlockMode.Strict
                ? WindowAction.Strict
                : WindowAction.Mindful;
        }

        var matching = EffectiveWindows(group.Schedule)
            .Where(w => IsWithinWindow(w, localTime))
            .OrderBy(WindowDurationMinutes)
            .ThenByDescending(w => (int)w.EffectiveAction)
            .ToList();

        return matching.Count > 0 ? matching[0].EffectiveAction : group.Schedule.ParsedOutsideAction;
    }

    public static bool IsDetoxActiveNow(AppGroup group, long nowMs) => group.DetoxUntilMs > nowMs;

    public static bool IsPausedNow(AppGroup group, long nowMs) =>
        !IsDetoxActiveNow(group, nowMs) && group.PausedUntilMs > nowMs;

    public static int? GetActiveRank(AppGroup group, long nowMs)
    {
        if (IsDetoxActiveNow(group, nowMs)) return 3;
        if (!group.Enabled || IsPausedNow(group, nowMs)) return null;

        var local = DateTimeOffset.FromUnixTimeMilliseconds(nowMs).LocalDateTime;
        return ResolveActionAt(group, local) switch
        {
            WindowAction.Strict => 2,
            WindowAction.Mindful => 1,
            _ => null
        };
    }

    public static bool IsGroupStrictEnforcedNow(AppGroup group, long nowMs)
    {
        if (IsDetoxActiveNow(group, nowMs)) return true;
        if (!group.Enabled || IsPausedNow(group, nowMs)) return false;
        var local = DateTimeOffset.FromUnixTimeMilliseconds(nowMs).LocalDateTime;
        return ResolveActionAt(group, local) == WindowAction.Strict;
    }

    public static AppGroup? FindActiveStrictGroup(IEnumerable<AppGroup> groups, long nowMs) =>
        groups.FirstOrDefault(g => IsGroupStrictEnforcedNow(g, nowMs));

    public static string LocalDateKey(long nowMs) =>
        DateTimeOffset.FromUnixTimeMilliseconds(nowMs).LocalDateTime.ToString("yyyy-MM-dd");


    public static DailyFocusRecord GetOrCreateTodayRecord(FocusStats stats, long nowMs)
    {
        var today = LocalDateKey(nowMs);
        var existing = stats.DailyRecords.FirstOrDefault(r => string.Equals(r.Date, today, StringComparison.Ordinal));
        if (existing != null) return existing;
        var created = new DailyFocusRecord { Date = today };
        stats.DailyRecords.Add(created);
        return created;
    }

    public static void RecordCompletedFocusSession(FocusStats stats, int focusMinutes, long nowMs)
    {
        var safeMin = Math.Max(1, focusMinutes);
        var today = LocalDateKey(nowMs);
        var yesterday = DateTimeOffset.FromUnixTimeMilliseconds(nowMs).LocalDateTime.Date.AddDays(-1).ToString("yyyy-MM-dd");

        var rec = GetOrCreateTodayRecord(stats, nowMs);
        rec.FocusMinutes += safeMin;
        rec.Sessions++;

        stats.TotalFocusMinutes += safeMin;
        stats.TotalSessions++;

        if (!string.Equals(stats.LastFocusDate, today, StringComparison.Ordinal))
        {
            stats.CurrentStreakDays = string.Equals(stats.LastFocusDate, yesterday, StringComparison.Ordinal)
                ? stats.CurrentStreakDays + 1
                : 1;
            stats.LastFocusDate = today;
        }
        if (stats.CurrentStreakDays > stats.LongestStreakDays)
        {
            stats.LongestStreakDays = stats.CurrentStreakDays;
        }
        TrimDailyRecords(stats);
    }

    public static void RecordBlockedAttempts(FocusStats stats, int count, long nowMs)
    {
        if (count <= 0) return;
        var rec = GetOrCreateTodayRecord(stats, nowMs);
        rec.BlockedCount += count;
        stats.TotalBlockedCount += count;
        TrimDailyRecords(stats);
    }

    public static int GetEffectiveStreakDays(FocusStats stats, long nowMs)
    {
        if (stats.CurrentStreakDays <= 0 || string.IsNullOrWhiteSpace(stats.LastFocusDate)) return 0;
        var localDate = DateTimeOffset.FromUnixTimeMilliseconds(nowMs).LocalDateTime.Date;
        var today = localDate.ToString("yyyy-MM-dd");
        var yesterday = localDate.AddDays(-1).ToString("yyyy-MM-dd");
        return string.Equals(stats.LastFocusDate, today, StringComparison.Ordinal) ||
               string.Equals(stats.LastFocusDate, yesterday, StringComparison.Ordinal)
            ? stats.CurrentStreakDays
            : 0;
    }

    private static void TrimDailyRecords(FocusStats stats)
    {
        if (stats.DailyRecords.Count <= 30) return;
        stats.DailyRecords = stats.DailyRecords
            .OrderByDescending(r => r.Date, StringComparer.Ordinal)
            .Take(30)
            .OrderBy(r => r.Date, StringComparer.Ordinal)
            .ToList();
    }

    /// <summary>
    /// Thu thập danh sách tên miền CẤP ĐỘ HOST để chặn trong file hosts Windows.
    /// Chỉ áp dụng cho nhóm ở chế độ CHẶN CỨNG (strict) hoặc DETOX; nhóm NHẮC NHỞ (mindful)
    /// để Extension xử lý (đếm ngược suy nghĩ + cho phép mở tạm X phút).
    /// KHÔNG thêm rule có đường dẫn con (như youtube.com/shorts) vào file hosts.
    /// </summary>
    public static HashSet<string> CollectHostsFileDomains(ShieldState state, long nowMs)
    {
        var domains = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var hasAnyDetox = state.Groups.Any(g => IsDetoxActiveNow(g, nowMs));
        if (!state.BlockingEnabled && !hasAnyDetox) return domains;

        foreach (var group in state.Groups)
        {
            var isDetox = IsDetoxActiveNow(group, nowMs);
            if (!state.BlockingEnabled && !isDetox) continue;
            if (!IsGroupStrictEnforcedNow(group, nowMs)) continue;

            if (group.ContentRules.BlockWebFacebook)
            {
                AddWithWwwAndMobile(domains, FacebookAliases);
            }
            if (group.ContentRules.BlockWebInstagram)
            {
                AddWithWwwAndMobile(domains, new[] { "instagram.com" });
            }
            if (group.ContentRules.BlockWebTiktok)
            {
                AddWithWwwAndMobile(domains, new[] { "tiktok.com" });
            }

            foreach (var rawRule in group.BlockedWebRules)
            {
                var norm = NormalizeDomainOnlyRule(rawRule);
                if (norm == null) continue;
                if (norm == "facebook.com")
                {
                    AddWithWwwAndMobile(domains, FacebookAliases);
                }
                else
                {
                    AddWithWwwAndMobile(domains, new[] { norm });
                }
            }
        }

        return domains;
    }

    public static string? NormalizeDomainOnlyRule(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return null;
        var s = raw.Trim().ToLowerInvariant();
        if (s.StartsWith("https://")) s = s[8..];
        if (s.StartsWith("http://")) s = s[7..];
        s = s.Split('#')[0].Split('?')[0].TrimEnd('/');
        if (s.Contains('/')) return null; // Có đường dẫn con -> để Extension xử lý
        if (s.StartsWith("www.")) s = s[4..];
        if (s.Length < 4 || !s.Contains('.') || s.StartsWith('.') || s.EndsWith('.') || s.Contains(' '))
        {
            return null;
        }
        return s;
    }

    private static void AddWithWwwAndMobile(HashSet<string> target, IEnumerable<string> baseHosts)
    {
        foreach (var h in baseHosts)
        {
            target.Add(h);
            target.Add("www." + h);
            target.Add("m." + h);
        }
    }

    public static string FormatRemaining(long remainingMs)
    {
        if (remainingMs <= 0) return "0p";
        var totalMinutes = (remainingMs + 59_999L) / 60_000L;
        var days = totalMinutes / 1440L;
        var hours = (totalMinutes % 1440L) / 60L;
        var mins = totalMinutes % 60L;
        if (days > 0 && hours > 0) return $"{days}n {hours}g";
        if (days > 0) return $"{days}n";
        if (hours > 0 && mins > 0) return $"{hours}g {mins}p";
        if (hours > 0) return $"{hours}g";
        return $"{mins}p";
    }

    public static string FormatRemainingSeconds(long remainingMs)
    {
        if (remainingMs <= 0) return "00:00";
        var totalSec = (remainingMs + 999L) / 1000L;
        var hours = totalSec / 3600L;
        var mins = (totalSec % 3600L) / 60L;
        var secs = totalSec % 60L;
        return hours > 0 ? $"{hours:00}:{mins:00}:{secs:00}" : $"{mins:00}:{secs:00}";
    }
}

