using System.Diagnostics;
using System.Text;

namespace ColorOSShield.Core;

public static class HostsBlocker
{
    private const string BeginMarker = "# BEGIN ColorOS Shield";
    private const string EndMarker = "# END ColorOS Shield";

    public static string DefaultHostsPath => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.System),
        "drivers",
        "etc",
        "hosts"
    );

    public static bool SyncHostsFile(IEnumerable<string> domains, string? hostsPathOverride = null)
    {
        var path = hostsPathOverride ?? DefaultHostsPath;
        var existing = File.Exists(path) ? File.ReadAllText(path) : string.Empty;
        var updated = BuildUpdatedHostsContent(existing, domains);

        if (string.Equals(NormalizeNewlines(existing), NormalizeNewlines(updated), StringComparison.Ordinal))
        {
            return false;
        }

        File.WriteAllText(path, updated, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        TryFlushDns();
        return true;
    }

    public static int CountManagedHostsDomains(string? hostsPathOverride = null)
    {
        var path = hostsPathOverride ?? DefaultHostsPath;
        if (!File.Exists(path)) return 0;
        var count = 0;
        var inside = false;
        foreach (var rawLine in File.ReadLines(path))
        {
            var trimmed = rawLine.Trim();
            if (trimmed.Equals(BeginMarker, StringComparison.Ordinal)) { inside = true; continue; }
            if (trimmed.Equals(EndMarker, StringComparison.Ordinal)) { inside = false; continue; }
            if (inside && !string.IsNullOrWhiteSpace(trimmed) && !trimmed.StartsWith('#'))
            {
                count++;
            }
        }
        return count;
    }

    public static string BuildUpdatedHostsContent(string existingContent, IEnumerable<string> domains)
    {
        var cleanedLines = new List<string>();
        var insideManagedBlock = false;
        foreach (var rawLine in NormalizeNewlines(existingContent).Split('\n'))
        {
            var trimmed = rawLine.Trim();
            if (trimmed.Equals(BeginMarker, StringComparison.Ordinal))
            {
                insideManagedBlock = true;
                continue;
            }
            if (trimmed.Equals(EndMarker, StringComparison.Ordinal))
            {
                insideManagedBlock = false;
                continue;
            }
            if (!insideManagedBlock)
            {
                cleanedLines.Add(rawLine);
            }
        }

        while (cleanedLines.Count > 0 && string.IsNullOrWhiteSpace(cleanedLines[^1]))
        {
            cleanedLines.RemoveAt(cleanedLines.Count - 1);
        }

        var sortedDomains = domains
            .Where(d => !string.IsNullOrWhiteSpace(d))
            .Select(d => d.Trim().ToLowerInvariant())
            .Distinct()
            .OrderBy(d => d, StringComparer.Ordinal)
            .ToList();

        if (sortedDomains.Count > 0)
        {
            if (cleanedLines.Count > 0) cleanedLines.Add(string.Empty);
            cleanedLines.Add(BeginMarker);
            foreach (var domain in sortedDomains)
            {
                cleanedLines.Add($"0.0.0.0 {domain}");
                cleanedLines.Add($":: {domain}");
            }
            cleanedLines.Add(EndMarker);
        }

        return string.Join(Environment.NewLine, cleanedLines) + Environment.NewLine;
    }

    private static string NormalizeNewlines(string input) =>
        input.Replace("\r\n", "\n").Replace('\r', '\n');

    private static void TryFlushDns()
    {
        if (!OperatingSystem.IsWindows()) return;
        try
        {
            using var proc = Process.Start(new ProcessStartInfo
            {
                FileName = "ipconfig",
                Arguments = "/flushdns",
                CreateNoWindow = true,
                UseShellExecute = false
            });
            proc?.WaitForExit(3000);
        }
        catch
        {
            // Ignore flush failure if system permissions restrict it.
        }
    }
}
