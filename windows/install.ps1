<#
.SYNOPSIS
    ColorOS Shield Windows Companion Installer & Configurator.
.DESCRIPTION
    - Import file sao lưu JSON v2 từ Android (hoặc chọn file qua hộp thoại).
    - Khởi tạo & chỉnh sửa %ProgramData%\ColorOSShield\windows-apps.json (.exe theo groupId).
    - Đăng ký Windows Scheduled Task chạy "ShieldApp.exe --daemon" với quyền cao nhất (tự khởi động lại khi lỗi).
    - Tùy chọn tắt Secure DNS (DoH) và đăng ký Native Messaging Host (com.coloros.shield.host).
#>
[CmdletBinding()]
param(
    [string]$BackupJsonPath = "",
    [string]$ExtensionId = "",
    [switch]$RegisterTask,
    [switch]$DisableDoH,
    [switch]$EditWindowsApps,
    [switch]$NonInteractive
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Split-Path -Parent $ScriptDir
$ExePath = Join-Path $ScriptDir "ShieldApp\bin\Release\net8.0\ShieldApp.exe"
$DataDir = Join-Path $env:ProgramData "ColorOSShield"
$WindowsAppsPath = Join-Path $DataDir "windows-apps.json"
$SampleWindowsAppsPath = Join-Path $ScriptDir "windows-apps.sample.json"
$TaskName = "ColorOSShieldDaemon"

function Test-IsAdmin {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($identity)
    return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

function Select-JsonFileDialog([string]$InitialDir) {
    try {
        Add-Type -AssemblyName System.Windows.Forms | Out-Null
        $dialog = New-Object System.Windows.Forms.OpenFileDialog
        $dialog.Title = "Chọn file sao lưu JSON từ ColorOS Shield (Android)"
        $dialog.Filter = "JSON files (*.json)|*.json|All files (*.*)|*.*"
        if (Test-Path $InitialDir) { $dialog.InitialDirectory = $InitialDir }
        if ($dialog.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) {
            return $dialog.FileName
        }
    } catch {
        # Fallback to console input if GUI dialog is unavailable
    }
    return ""
}

function Ensure-ShieldExe {
    if (Test-Path $ExePath) { return }
    Write-Host "Chưa thấy ShieldApp.exe tại: $ExePath" -ForegroundColor Yellow
    $candidates = @()
    $cmd = Get-Command dotnet -ErrorAction SilentlyContinue
    if ($cmd -and $cmd.Source) { $candidates += $cmd.Source }
    $localSdk = "$env:LOCALAPPDATA\Microsoft\dotnet\dotnet.exe"
    if (Test-Path $localSdk) { $candidates += $localSdk }
    $dotnetExe = $null
    foreach ($exe in $candidates) {
        $sdks = & $exe --list-sdks 2>$null
        if ($LASTEXITCODE -eq 0 -and -not [string]::IsNullOrWhiteSpace(($sdks -join ""))) {
            $dotnetExe = $exe
            break
        }
    }
    if ($dotnetExe) {
        Write-Host "Đang build ShieldApp.csproj (Release)..." -ForegroundColor Cyan
        & $dotnetExe build (Join-Path $ScriptDir "ShieldApp\ShieldApp.csproj") -c Release
        if ($LASTEXITCODE -ne 0) { throw "Build ShieldApp thất bại." }
    } else {
        throw "Không tìm thấy ShieldApp.exe và chưa có .NET 8 SDK để build."
    }
}

function Import-Backup([string]$PathToImport) {
    if ([string]::IsNullOrWhiteSpace($PathToImport)) { return }
    if (-not (Test-Path $PathToImport)) {
        Write-Warning "Không tìm thấy file JSON: $PathToImport"
        return
    }
    Write-Host "Đang nhập cấu hình từ: $PathToImport" -ForegroundColor Cyan
    & $ExePath --import $PathToImport
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "Import không thành công (có thể đang trong giờ khóa cứng/Detox)."
    }
}

function Ensure-WindowsAppsFile {
    if (-not (Test-Path $DataDir)) {
        New-Item -ItemType Directory -Path $DataDir -Force | Out-Null
    }
    if (-not (Test-Path $WindowsAppsPath)) {
        if (Test-Path $SampleWindowsAppsPath) {
            Copy-Item $SampleWindowsAppsPath $WindowsAppsPath -Force
            Write-Host "Đã tạo $WindowsAppsPath từ file mẫu." -ForegroundColor Green
        } else {
            "{}" | Set-Content -Path $WindowsAppsPath -Encoding UTF8
        }
    }
}

function Register-DaemonScheduledTask {
    if (-not (Test-IsAdmin)) {
        Write-Warning "Đăng ký Task Scheduler với quyền cao nhất cần chạy PowerShell bằng Administrator."
        return
    }
    $action = New-ScheduledTaskAction -Execute $ExePath -Argument "--daemon" -WorkingDirectory (Split-Path -Parent $ExePath)
    $triggerLogon = New-ScheduledTaskTrigger -AtLogOn
    $triggerStartup = New-ScheduledTaskTrigger -AtStartup
    $principal = New-ScheduledTaskPrincipal -UserId "SYSTEM" -LogonType ServiceAccount -RunLevel Highest
    $settings = New-ScheduledTaskSettingsSet `
        -AllowStartIfOnBatteries `
        -DontStopIfGoingOnBatteries `
        -StartWhenAvailable `
        -RestartCount 999 `
        -RestartInterval (New-TimeSpan -Minutes 1) `
        -ExecutionTimeLimit ([TimeSpan]::Zero) `
        -MultipleInstances IgnoreNew

    Register-ScheduledTask `
        -TaskName $TaskName `
        -Action $action `
        -Trigger @($triggerLogon, $triggerStartup) `
        -Principal $principal `
        -Settings $settings `
        -Description "ColorOS Shield Windows Daemon (hosts blocker & process watcher)" `
        -Force | Out-Null

    Start-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    Write-Host "Đã đăng ký và khởi chạy Scheduled Task '$TaskName' (RunLevel Highest, tự khởi động lại khi lỗi)." -ForegroundColor Green
}

Write-Host "=== ColorOS Shield — Cài đặt & Cấu hình Windows ===" -ForegroundColor Cyan
Ensure-ShieldExe
Ensure-WindowsAppsFile

if ($NonInteractive) {
    if ($BackupJsonPath) { Import-Backup $BackupJsonPath }
    if ($EditWindowsApps) { Start-Process notepad.exe $WindowsAppsPath }
    if ($RegisterTask) { Register-DaemonScheduledTask }
    if ($DisableDoH) {
        if (-not (Test-IsAdmin)) {
            Write-Warning "Tắt Secure DNS (DoH) cần chạy PowerShell bằng Administrator."
        } else {
            & $ExePath --disable-doh
        }
    }
    if ($ExtensionId) { & $ExePath --register-native-host $ExtensionId }
    & $ExePath --status
    exit 0
}

# 1. Chọn & import file JSON từ Android
$ansImport = Read-Host "1. Nhập file sao lưu JSON từ Android ngay? [Y/n]"
if ($ansImport -notin @("n", "N")) {
    if ([string]::IsNullOrWhiteSpace($BackupJsonPath)) {
        $BackupJsonPath = Select-JsonFileDialog (Join-Path $RepoRoot "shared")
        if ([string]::IsNullOrWhiteSpace($BackupJsonPath)) {
            $defaultSample = Join-Path $RepoRoot "shared\sample-backup.json"
            $BackupJsonPath = Read-Host "Nhập đường dẫn file JSON (Enter để dùng $defaultSample)"
            if ([string]::IsNullOrWhiteSpace($BackupJsonPath)) { $BackupJsonPath = $defaultSample }
        }
    }
    Import-Backup $BackupJsonPath
}

# 2. Chỉnh sửa windows-apps.json (.exe theo groupId)
Write-Host "`nFile ánh xạ app Windows: $WindowsAppsPath" -ForegroundColor Gray
$ansApps = Read-Host "2. Mở file windows-apps.json để chỉnh danh sách .exe theo groupId? [y/N]"
if ($ansApps -in @("y", "Y")) {
    Start-Process notepad.exe $WindowsAppsPath -Wait
}

# 3. Đăng ký Task Scheduler --daemon
$ansTask = Read-Host "3. Đăng ký Task Scheduler chạy '$ExePath --daemon' với quyền cao nhất (auto-restart)? [Y/n]"
if ($ansTask -notin @("n", "N")) {
    Register-DaemonScheduledTask
}

# 4. Tùy chọn tắt Secure DNS (DoH)
$ansDoh = Read-Host "4. Tắt Secure DNS (DoH) trên Chrome/Edge/Brave để tránh vượt file hosts? [y/N]"
if ($ansDoh -in @("y", "Y")) {
    if (-not (Test-IsAdmin)) {
        Write-Warning "Tắt Secure DNS (DoH) cần chạy PowerShell bằng Administrator."
    } else {
        & $ExePath --disable-doh
    }
}

# 5. Đăng ký Native Messaging Host
$ansNative = Read-Host "5. Đăng ký Native Messaging Host (com.coloros.shield.host) cho Extension? [y/N]"
if ($ansNative -in @("y", "Y")) {
    if ([string]::IsNullOrWhiteSpace($ExtensionId)) {
        $ExtensionId = Read-Host "Dán Extension ID (lấy từ chrome://extensions hoặc edge://extensions)"
    }
    if (-not [string]::IsNullOrWhiteSpace($ExtensionId)) {
        & $ExePath --register-native-host $ExtensionId.Trim()
    } else {
        Write-Warning "Bỏ qua vì chưa nhập Extension ID."
    }
}

Write-Host "`n--- Trạng thái hiện tại ---" -ForegroundColor Cyan
& $ExePath --status
