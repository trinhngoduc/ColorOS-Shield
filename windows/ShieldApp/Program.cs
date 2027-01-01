using ColorOSShield.Core;

if (args.Length == 0 || args[0] is "--help" or "-h")
{
    PrintHelp();
    return 0;
}

// Chrome / Edge / Brave / Cốc Cốc gọi trực tiếp executable trong manifest kèm tham số
// dạng: "chrome-extension://<extensionId>/" --parent-window=0 (không truyền --native-host).
var isBrowserNativeLaunch = args.Any(a =>
    a.StartsWith("chrome-extension://", StringComparison.OrdinalIgnoreCase) ||
    a.StartsWith("moz-extension://", StringComparison.OrdinalIgnoreCase) ||
    a.StartsWith("--parent-window", StringComparison.OrdinalIgnoreCase)
);
if (isBrowserNativeLaunch)
{
    NativeMessagingHost.RunStdioLoop();
    return 0;
}

switch (args[0].ToLowerInvariant())
{
    case "--native-host":
        NativeMessagingHost.RunStdioLoop();
        return 0;

    case "--import":
        if (args.Length < 2)
        {
            Console.Error.WriteLine("Thiếu đường dẫn file JSON. Ví dụ: ShieldApp.exe --import backup.json");
            return 1;
        }
        var (ok, message) = BackupStore.ImportBackupSafely(args[1]);
        Console.WriteLine(message);
        return ok ? 0 : 1;

    case "--sync-hosts":
        return RunSyncHostsOnce();

    case "--status":
        PrintStatus();
        return 0;

    case "--register-native-host":
        if (args.Length < 2)
        {
            Console.Error.WriteLine("Thiếu Extension ID. Ví dụ: ShieldApp.exe --register-native-host abcdefghijklmnop");
            return 1;
        }
        if (!OperatingSystem.IsWindows())
        {
            Console.Error.WriteLine("Lệnh đăng ký Native Messaging chỉ chạy trên Windows.");
            return 1;
        }
        var exePath = Environment.ProcessPath ?? Path.Combine(AppContext.BaseDirectory, "ShieldApp.exe");
        var manifestPath = Path.Combine(BackupStore.DataDir, $"{WindowsPolicyHelper.NativeHostName}.json");
        var saved = WindowsPolicyHelper.RegisterNativeMessagingHost(exePath, args[1], manifestPath);
        Console.WriteLine($"Đã đăng ký Native Messaging Host tại: {saved}");
        return 0;

    case "--disable-doh":
        if (!OperatingSystem.IsWindows())
        {
            Console.Error.WriteLine("Lệnh này chỉ chạy trên Windows (cần quyền Administrator).");
            return 1;
        }
        WindowsPolicyHelper.DisableSecureDnsBypass();
        Console.WriteLine("Đã tắt Secure DNS (DoH) cho Chrome/Edge/Brave để tránh vượt file hosts.");
        return 0;

    case "--enable-doh":
        if (!OperatingSystem.IsWindows())
        {
            Console.Error.WriteLine("Lệnh này chỉ chạy trên Windows (cần quyền Administrator).");
            return 1;
        }
        WindowsPolicyHelper.EnableSecureDnsDefault();
        Console.WriteLine("Đã khôi phục Secure DNS (DoH) mặc định cho Chrome/Edge/Brave.");
        return 0;

    case "--daemon":
        return await RunDaemonLoopAsync();

    default:
        PrintHelp();
        return 1;
}

static int RunSyncHostsOnce()
{
    var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    var state = BackupStore.LoadState();
    var domains = ScheduleEngine.CollectHostsFileDomains(state, nowMs);
    var changed = HostsBlocker.SyncHostsFile(domains);
    Console.WriteLine($"Đã đồng bộ file hosts ({domains.Count} tên miền, thay đổi: {changed}).");
    return 0;
}

static void PrintStatus()
{
    var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    var state = BackupStore.LoadState();
    var appsMap = BackupStore.LoadWindowsAppsMap();
    Console.WriteLine($"Dữ liệu: {BackupStore.StateFilePath}");
    Console.WriteLine($"Trạng thái chung: {(state.BlockingEnabled ? "Đang bật" : "Đang tắt")}");
    Console.WriteLine($"Số nhóm: {state.Groups.Count}");
    foreach (var g in state.Groups)
    {
        var rank = ScheduleEngine.GetActiveRank(g, nowMs);
        var status = ScheduleEngine.IsDetoxActiveNow(g, nowMs)
            ? $"DETOX ({ScheduleEngine.FormatRemaining(g.DetoxUntilMs - nowMs)})"
            : rank == 2 ? "CHẶN CỨNG"
            : rank == 1 ? "NHẮC NHỞ"
            : !g.Enabled ? "TẮT" : "NGOÀI GIỜ";
        var exeCount = appsMap.TryGetValue(g.Id, out var list) ? list.Count : 0;
        Console.WriteLine($" - {g.Name} [{status}] | {exeCount} app .exe | {g.BlockedWebRules.Count} web tự thêm");
    }
}

static async Task<int> RunDaemonLoopAsync()
{
    Console.WriteLine("ColorOS Shield Windows Daemon đang chạy. Nhấn Ctrl+C để dừng.");
    using var cts = new CancellationTokenSource();
    Console.CancelKeyPress += (_, e) =>
    {
        e.Cancel = true;
        cts.Cancel();
    };

    while (!cts.IsCancellationRequested)
    {
        try
        {
            var nowMs = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            var state = BackupStore.LoadState();
            var appsMap = BackupStore.LoadWindowsAppsMap();
            var dirty = false;

            var domains = ScheduleEngine.CollectHostsFileDomains(state, nowMs);
            HostsBlocker.SyncHostsFile(domains);

            var blockedExes = ProcessWatcher.CollectBlockedProcessNames(state, appsMap, nowMs);
            var closed = ProcessWatcher.EnforceBlockedProcesses(blockedExes);
            if (closed.Count > 0)
            {
                ScheduleEngine.RecordBlockedAttempts(state.FocusStats, closed.Count, nowMs);
                dirty = true;
            }
            if (dirty)
            {
                BackupStore.SaveState(state);
            }
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine($"[Lỗi vòng quét] {ex.Message}");
        }

        try
        {
            await Task.Delay(TimeSpan.FromSeconds(5), cts.Token);
        }
        catch (OperationCanceledException)
        {
            break;
        }
    }
    return 0;
}

static void PrintHelp()
{
    Console.WriteLine("""
    ColorOS Shield Windows Companion
    Lệnh hỗ trợ:
      --import <file.json>              Nhập file sao lưu JSON từ Android (chặn ghi đè khi Detox/Khóa cứng)
      --status                          Xem các nhóm, lịch giờ và app .exe đang áp dụng
      --sync-hosts                      Đồng bộ ngay tên miền bị chặn vào file hosts (cần Admin)
      --daemon                          Chạy vòng nền canh file hosts & đóng app .exe mỗi 5 giây (cần Admin)
      --register-native-host <extId>    Đăng ký Native Messaging cho extension Chrome/Edge/Brave
      --disable-doh                     Khóa tắt Secure DNS/DoH trên Chrome/Edge/Brave (cần Admin)
      --enable-doh                      Khôi phục Secure DNS/DoH mặc định trên Chrome/Edge/Brave (cần Admin)
      --native-host                     Chạy ở chế độ stdio cho trình duyệt gọi
    """);
}
