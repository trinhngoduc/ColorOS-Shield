using System.Runtime.Versioning;
using System.Text;
using System.Text.Json;
using Microsoft.Win32;

namespace ColorOSShield.Core;

public static class WindowsPolicyHelper
{
    public const string NativeHostName = "com.coloros.shield.host";

    private static readonly string[] BrowserPolicyRoots =
    {
        @"SOFTWARE\Policies\Google\Chrome",
        @"SOFTWARE\Policies\Microsoft\Edge",
        @"SOFTWARE\Policies\BraveSoftware\Brave"
    };

    private static readonly string[] NativeMessagingRegistryRoots =
    {
        $@"SOFTWARE\Google\Chrome\NativeMessagingHosts\{NativeHostName}",
        $@"SOFTWARE\Microsoft\Edge\NativeMessagingHosts\{NativeHostName}",
        $@"SOFTWARE\BraveSoftware\Brave\NativeMessagingHosts\{NativeHostName}",
        $@"SOFTWARE\CocCoc\Browser\NativeMessagingHosts\{NativeHostName}"
    };

    [SupportedOSPlatform("windows")]
    public static string RegisterNativeMessagingHost(string executablePath, string extensionId, string manifestOutputPath)
    {
        var cleanId = extensionId.Trim().Trim('/').ToLowerInvariant();
        if (cleanId.StartsWith("chrome-extension://", StringComparison.OrdinalIgnoreCase))
        {
            cleanId = cleanId["chrome-extension://".Length..].TrimEnd('/');
        }

        var manifest = new
        {
            name = NativeHostName,
            description = "ColorOS Shield Windows Companion Native Messaging Host",
            path = Path.GetFullPath(executablePath),
            type = "stdio",
            allowed_origins = new[] { $"chrome-extension://{cleanId}/" }
        };

        Directory.CreateDirectory(Path.GetDirectoryName(manifestOutputPath) ?? BackupStore.DataDir);
        File.WriteAllText(
            manifestOutputPath,
            JsonSerializer.Serialize(manifest, new JsonSerializerOptions { WriteIndented = true }),
            new UTF8Encoding(encoderShouldEmitUTF8Identifier: false)
        );

        foreach (var regPath in NativeMessagingRegistryRoots)
        {
            using var key = Registry.CurrentUser.CreateSubKey(regPath);
            key.SetValue("", manifestOutputPath, RegistryValueKind.String);
        }

        return manifestOutputPath;
    }

    [SupportedOSPlatform("windows")]
    public static void DisableSecureDnsBypass()
    {
        foreach (var root in BrowserPolicyRoots)
        {
            using var key = Registry.LocalMachine.CreateSubKey(root);
            key.SetValue("DnsOverHttpsMode", "off", RegistryValueKind.String);
        }
    }

    [SupportedOSPlatform("windows")]
    public static void EnableSecureDnsDefault()
    {
        foreach (var root in BrowserPolicyRoots)
        {
            using var key = Registry.LocalMachine.OpenSubKey(root, writable: true);
            key?.DeleteValue("DnsOverHttpsMode", throwOnMissingValue: false);
        }
    }

    [SupportedOSPlatform("windows")]
    public static bool IsSecureDnsDisabled()
    {
        foreach (var root in BrowserPolicyRoots)
        {
            using var key = Registry.LocalMachine.OpenSubKey(root, writable: false);
            var val = key?.GetValue("DnsOverHttpsMode") as string;
            if (string.Equals(val, "off", StringComparison.OrdinalIgnoreCase))
            {
                return true;
            }
        }
        return false;
    }

    [SupportedOSPlatform("windows")]
    public static (bool Connected, string? ManifestPath) GetNativeMessagingStatus()
    {
        foreach (var regPath in NativeMessagingRegistryRoots)
        {
            using var key = Registry.CurrentUser.OpenSubKey(regPath, writable: false);
            var val = key?.GetValue("") as string;
            if (!string.IsNullOrWhiteSpace(val) && File.Exists(val))
            {
                return (true, val);
            }
        }
        return (false, null);
    }

    [SupportedOSPlatform("windows")]
    public static void ForceInstallExtensionPolicy(string extensionId, string updateUrl)
    {
        var value = $"{extensionId.Trim()};{updateUrl.Trim()}";
        foreach (var root in BrowserPolicyRoots)
        {
            using var key = Registry.LocalMachine.CreateSubKey($@"{root}\ExtensionInstallForcelist");
            key.SetValue("1", value, RegistryValueKind.String);
        }
    }
}
