namespace ColorOSShield.Core;

public sealed record GroupChangeEvaluation(List<string> WeakeningReasons)
{
    public bool RequiresFriction => WeakeningReasons.Count > 0;
}

/// <summary>
/// Bộ đánh giá thay đổi thông minh (đồng bộ logic với Android ProtectionChangeEvaluator):
/// - Siết chặt hơn (thêm app .exe, thêm web, bật ẩn giao diện, bật Shorts/Reels, thêm khung giờ chặn,
///   đổi Nhắc nhở -> Chặn cứng, tăng giờ chờ, giảm phút/phiên, hoặc sửa nhóm đang tắt) -> MIỄN MA SÁT.
/// - Nới lỏng bảo vệ (tắt nhóm, gỡ app .exe/web, tắt mục chặn/ẩn giao diện, đổi Chặn cứng -> Nhắc nhở,
///   giảm giờ chờ, tăng phút/phiên, thu hẹp khung giờ chặn, giảm độ khó ma sát) -> BẮT QUA MA SÁT.
/// </summary>
public static class ProtectionChangeEvaluator
{
    private const int MinutesPerWeek = 7 * 24 * 60;

    public static GroupChangeEvaluation EvaluateGroupEdit(
        AppGroup oldGroup,
        AppGroup newGroup,
        IEnumerable<string>? oldExes = null,
        IEnumerable<string>? newExes = null)
    {
        var reasons = new List<string>();

        // Nhóm vốn đang tắt và vẫn để tắt -> chỉ cấu hình trước, không làm phiền bằng ma sát.
        if (!oldGroup.Enabled && !newGroup.Enabled)
        {
            return new GroupChangeEvaluation(reasons);
        }

        // 1. Tắt nhóm đang bật
        if (oldGroup.Enabled && !newGroup.Enabled)
        {
            reasons.Add("Tạm tắt bảo vệ cho nhóm");
        }

        // 2. Gỡ bớt ứng dụng .exe (thêm app mới luôn miễn ma sát!)
        var oldExeSet = NormalizeSet(oldExes);
        var newExeSet = NormalizeSet(newExes);
        var removedExes = oldExeSet.Except(newExeSet, StringComparer.OrdinalIgnoreCase).ToList();
        if (removedExes.Count > 0)
        {
            reasons.Add($"Gỡ {removedExes.Count} ứng dụng ({FormatPreview(removedExes)})");
        }

        // 3. Gỡ bớt trang web tự thêm (thêm web mới luôn miễn ma sát!)
        var oldWebSet = NormalizeSet(oldGroup.BlockedWebRules);
        var newWebSet = NormalizeSet(newGroup.BlockedWebRules);
        var removedWebs = oldWebSet.Except(newWebSet, StringComparer.OrdinalIgnoreCase).ToList();
        if (removedWebs.Count > 0)
        {
            reasons.Add($"Gỡ {removedWebs.Count} trang web ({FormatPreview(removedWebs)})");
        }

        // 4. Tắt các mục Shorts/Reels/Web dựng sẵn hoặc ẩn giao diện đang bật
        var disabledContent = CollectDisabledContentLabels(oldGroup.ContentRules, newGroup.ContentRules);
        if (disabledContent.Count > 0)
        {
            reasons.Add($"Tắt {disabledContent.Count} mục chặn/ẩn giao diện ({FormatPreview(disabledContent)})");
        }

        // 5. Chế độ xử lý (STRICT -> MINDFUL là nới lỏng; MINDFUL -> STRICT luôn miễn phí)
        var oldMode = oldGroup.Rules.ParsedMode;
        var newMode = newGroup.Rules.ParsedMode;
        if (oldMode == BlockMode.Strict && newMode == BlockMode.Mindful)
        {
            reasons.Add("Đổi từ Chặn cứng sang Nhắc nhở");
        }

        // 6. Quy tắc nhắc nhở (chỉ so sánh khi nhóm đang ở và tiếp tục ở Nhắc nhở)
        if (oldMode == BlockMode.Mindful && newMode == BlockMode.Mindful)
        {
            if (newGroup.Rules.BasePauseSeconds < oldGroup.Rules.BasePauseSeconds)
            {
                reasons.Add($"Giảm chờ đầu ({oldGroup.Rules.BasePauseSeconds}s → {newGroup.Rules.BasePauseSeconds}s)");
            }
            if (newGroup.Rules.MaxSessionMinutes > oldGroup.Rules.MaxSessionMinutes)
            {
                reasons.Add($"Tăng tối đa mỗi phiên ({oldGroup.Rules.MaxSessionMinutes}p → {newGroup.Rules.MaxSessionMinutes}p)");
            }
        }

        // 7. Lịch khung giờ (so sánh chính xác từng phút trong tuần theo mức độ nghiêm ngặt)
        var oldMap = ComputeWeeklyActionMap(oldGroup.Schedule, oldMode);
        var newMap = ComputeWeeklyActionMap(newGroup.Schedule, newMode);
        var loosenedMinutes = 0;
        var lostStrictMinutes = 0;
        for (var i = 0; i < MinutesPerWeek; i++)
        {
            if (newMap[i] < oldMap[i])
            {
                loosenedMinutes++;
                if (oldMap[i] >= (int)WindowAction.Strict) lostStrictMinutes++;
            }
        }
        if (lostStrictMinutes > 0)
        {
            reasons.Add("Giảm hoặc mở rộng giờ nghỉ trong khung khóa cứng");
        }
        else if (loosenedMinutes > 0)
        {
            reasons.Add(!oldGroup.Schedule.Enabled && newGroup.Schedule.Enabled
                ? "Chuyển sang lịch có giờ mở tự do (trước đó chặn cả ngày)"
                : "Thu hẹp thời gian chặn hoặc tăng giờ nghỉ");
        }

        // 8. Cài đặt Khóa ma sát
        if (newGroup.Friction.WaitSeconds < oldGroup.Friction.WaitSeconds)
        {
            reasons.Add($"Giảm thời gian chờ ma sát ({oldGroup.Friction.WaitSeconds}s → {newGroup.Friction.WaitSeconds}s)");
        }
        var oldWords = Math.Clamp(oldGroup.Friction.ChallengeWordCount > 0 ? oldGroup.Friction.ChallengeWordCount : 4, 3, 20);
        var newWords = Math.Clamp(newGroup.Friction.ChallengeWordCount > 0 ? newGroup.Friction.ChallengeWordCount : 4, 3, 20);
        if (newWords < oldWords)
        {
            reasons.Add($"Giảm số từ tiếng Anh xác nhận ma sát ({oldWords} → {newWords} từ)");
        }

        return new GroupChangeEvaluation(reasons);
    }

    private static List<string> CollectDisabledContentLabels(GroupContentRules oldC, GroupContentRules newC)
    {
        var labels = new List<string>();
        if ((oldC.BlockYoutubeShorts || oldC.BlockWebYoutubeShorts) && !(newC.BlockYoutubeShorts || newC.BlockWebYoutubeShorts))
            labels.Add("YouTube Shorts");
        if (oldC.BlockFacebookReels && !newC.BlockFacebookReels) labels.Add("Facebook Reels");
        if (oldC.BlockInstagramReels && !newC.BlockInstagramReels) labels.Add("Instagram Reels");
        if (oldC.BlockWebFacebook && !newC.BlockWebFacebook) labels.Add("Web Facebook");
        if (oldC.BlockWebInstagram && !newC.BlockWebInstagram) labels.Add("Web Instagram");
        if (oldC.BlockWebTiktok && !newC.BlockWebTiktok) labels.Add("Web TikTok");

        labels.AddRange((newC.UiHide ?? new UiHideRules()).GetDisabledLabelsComparedTo(oldC.UiHide ?? new UiHideRules()));
        return labels;
    }

    private static int[] ComputeWeeklyActionMap(ScheduleConfig schedule, BlockMode baseMode)
    {
        var map = new int[MinutesPerWeek];
        if (!schedule.Enabled)
        {
            var fill = baseMode == BlockMode.Strict ? (int)WindowAction.Strict : (int)WindowAction.Mindful;
            Array.Fill(map, fill);
            return map;
        }

        var outside = (int)schedule.ParsedOutsideAction;
        Array.Fill(map, outside);

        var windows = schedule.Windows ?? new List<ScheduleWindow>();
        var hasCovered = new bool[MinutesPerWeek];
        foreach (var w in windows)
        {
            if (!w.Enabled || w.Days == null || w.Days.Count == 0) continue;
            var severity = (int)w.EffectiveAction;
            var startMin = Math.Clamp(w.StartHour, 0, 23) * 60 + Math.Clamp(w.StartMinute, 0, 59);
            var endMin = Math.Clamp(w.EndHour, 0, 23) * 60 + Math.Clamp(w.EndMinute, 0, 59);

            foreach (var day in w.Days)
            {
                if (day < 1 || day > 7) continue;
                var dayOffset = (day - 1) * 1440;
                if (startMin == endMin)
                {
                    MarkRange(map, hasCovered, dayOffset, 1440, severity);
                }
                else if (startMin < endMin)
                {
                    MarkRange(map, hasCovered, dayOffset + startMin, endMin - startMin, severity);
                }
                else
                {
                    MarkRange(map, hasCovered, dayOffset + startMin, 1440 - startMin, severity);
                    var nextDay = (day % 7); // 1->1, 7->0
                    MarkRange(map, hasCovered, nextDay * 1440, endMin, severity);
                }
            }
        }
        return map;
    }

    private static void MarkRange(int[] map, bool[] covered, int startIndex, int length, int severity)
    {
        for (var i = 0; i < length; i++)
        {
            var idx = (startIndex + i) % MinutesPerWeek;
            if (!covered[idx] || severity > map[idx])
            {
                map[idx] = severity;
                covered[idx] = true;
            }
        }
    }

    private static HashSet<string> NormalizeSet(IEnumerable<string>? items)
    {
        var set = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        if (items == null) return set;
        foreach (var item in items)
        {
            if (!string.IsNullOrWhiteSpace(item))
            {
                set.Add(item.Trim());
            }
        }
        return set;
    }

    private static string FormatPreview(List<string> items)
    {
        var head = string.Join(", ", items.Take(3));
        return items.Count > 3 ? $"{head} +{items.Count - 3}" : head;
    }
}
