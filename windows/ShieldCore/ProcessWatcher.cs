using System.Diagnostics;

namespace ColorOSShield.Core;

public static class ProcessWatcher
{
    private static readonly HashSet<string> ProtectedSystemProcesses = new(StringComparer.OrdinalIgnoreCase)
    {
        "explorer", "winlogon", "csrss", "smss", "services", "lsass", "svchost",
        "dwm", "taskmgr", "cmd", "powershell", "pwsh", "conhost", "system",
        "idle", "shieldapp", "shieldgui"
    };

    public static HashSet<string> CollectBlockedProcessNames(
        ShieldState state,
        Dictionary<string, List<string>> windowsAppsByGroupId,
        long nowMs
    )
    {
        var blocked = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var hasAnyDetox = state.Groups.Any(g => ScheduleEngine.IsDetoxActiveNow(g, nowMs));
        if (!state.BlockingEnabled && !hasAnyDetox) return blocked;

        foreach (var group in state.Groups)
        {
            var isDetox = ScheduleEngine.IsDetoxActiveNow(group, nowMs);
            if (!state.BlockingEnabled && !isDetox) continue;
            // Chỉ tự động đóng cứng file .exe khi nhóm đang ở chế độ Chặn cứng (strict) hoặc Detox
            if (!ScheduleEngine.IsGroupStrictEnforcedNow(group, nowMs)) continue;
            if (!windowsAppsByGroupId.TryGetValue(group.Id, out var exes)) continue;

            foreach (var rawExe in exes)
            {
                var name = NormalizeExeName(rawExe);
                if (name != null && !ProtectedSystemProcesses.Contains(name))
                {
                    blocked.Add(name);
                }
            }
        }
        return blocked;
    }

    public static List<string> EnforceBlockedProcesses(HashSet<string> blockedProcessNames)
    {
        var closed = new List<string>();
        if (blockedProcessNames.Count == 0) return closed;

        foreach (var procName in blockedProcessNames)
        {
            Process[] matches;
            try
            {
                matches = Process.GetProcessesByName(procName);
            }
            catch
            {
                continue;
            }

            foreach (var proc in matches)
            {
                using (proc)
                {
                    try
                    {
                        if (!proc.CloseMainWindow())
                        {
                            proc.Kill(entireProcessTree: true);
                        }
                        else if (!proc.WaitForExit(1200))
                        {
                            proc.Kill(entireProcessTree: true);
                        }
                        closed.Add(procName);
                    }
                    catch
                    {
                        // Ignore processes that exited or require higher elevation.
                    }
                }
            }
        }
        return closed;
    }

    public static string? NormalizeExeName(string? raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return null;
        var name = Path.GetFileNameWithoutExtension(raw.Trim());
        return string.IsNullOrWhiteSpace(name) ? null : name.ToLowerInvariant();
    }
}
