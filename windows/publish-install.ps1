<#
.SYNOPSIS
    Đóng gói và cài đặt ColorOS Shield Windows Companion vào C:\Program Files\ColorOSShield\.
.DESCRIPTION
    - Tự động dò .NET 8 SDK (kể cả bản cài cục bộ tại %LocalAppData%\Microsoft\dotnet).
    - Tự động đóng tiến trình ShieldGui/ShieldApp cũ trước khi ghi đè file.
    - Publish bản Release cho ShieldApp và ShieldGui vào C:\Program Files\ColorOSShield\.
    - Cấp quyền đọc/ghi %ProgramData%\ColorOSShield cho User thường (để GUI chạy không cần khiên Admin).
    - Tạo shortcut ở Start Menu & Desktop kèm icon shield.ico và làm mới cache icon.
    - Đăng ký Task Scheduler ColorOSShieldDaemon chạy ShieldApp.exe --daemon quyền cao nhất.
#>
[CmdletBinding()]
param(
    [string]$InstallDir = "C:\Program Files\ColorOSShield",
    [string]$ExtensionId = ""
)

$ErrorActionPreference = "Stop"

$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = New-Object Security.Principal.WindowsPrincipal($identity)
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw "Vui lòng chạy PowerShell bằng quyền Administrator (Run as Administrator) để cài vào $InstallDir."
}

function Resolve-DotnetSdkExe {
    $candidates = New-Object System.Collections.Generic.List[string]
    $cmd = Get-Command dotnet -ErrorAction SilentlyContinue
    if ($cmd -and $cmd.Source) { $candidates.Add($cmd.Source) }
    $localSdk = Join-Path $env:LOCALAPPDATA "Microsoft\dotnet\dotnet.exe"
    if (Test-Path $localSdk) { $candidates.Add($localSdk) }

    # Kiểm tra thêm thư mục Users phòng khi PowerShell Admin dùng LOCALAPPDATA khác
    $userProfileSdk = Join-Path $env:USERPROFILE "AppData\Local\Microsoft\dotnet\dotnet.exe"
    if ((Test-Path $userProfileSdk) -and -not $candidates.Contains($userProfileSdk)) {
        $candidates.Add($userProfileSdk)
    }

    foreach ($exe in $candidates) {
        try {
            $sdks = & $exe --list-sdks 2>$null
            if ($LASTEXITCODE -eq 0 -and -not [string]::IsNullOrWhiteSpace(($sdks -join ""))) {
                return $exe
            }
        } catch {
            # Bỏ qua ứng viên lỗi
        }
    }
    return $null
}

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$dotnetExe = Resolve-DotnetSdkExe
if (-not $dotnetExe) {
    throw "Không tìm thấy .NET 8 SDK. Hãy kiểm tra %LocalAppData%\Microsoft\dotnet hoặc cài .NET 8 SDK."
}

$dotnetDir = Split-Path -Parent $dotnetExe
$env:DOTNET_ROOT = $dotnetDir
if ($env:Path -notlike "*$dotnetDir*") {
    $env:Path = "$dotnetDir;$env:Path"
}
Write-Host "Dùng .NET SDK tại: $dotnetExe" -ForegroundColor Gray

Write-Host "=== 0. Dừng tiến trình ColorOS Shield cũ (nếu đang chạy) ===" -ForegroundColor Cyan
Stop-ScheduledTask -TaskName "ColorOSShieldDaemon" -ErrorAction SilentlyContinue
Get-Process -Name "ShieldGui", "ShieldApp" -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
Start-Sleep -Milliseconds 400

Write-Host "=== 1. Publish Release ShieldApp & ShieldGui vào $InstallDir ===" -ForegroundColor Cyan
New-Item -ItemType Directory -Path $InstallDir -Force | Out-Null

& $dotnetExe publish (Join-Path $ScriptDir "ShieldApp\ShieldApp.csproj") -c Release -o $InstallDir
if ($LASTEXITCODE -ne 0) { throw "Publish ShieldApp thất bại." }

& $dotnetExe publish (Join-Path $ScriptDir "ShieldGui\ShieldGui.csproj") -c Release -o $InstallDir
if ($LASTEXITCODE -ne 0) { throw "Publish ShieldGui thất bại." }

$ShieldAppExe = Join-Path $InstallDir "ShieldApp.exe"
$ShieldGuiExe = Join-Path $InstallDir "ShieldGui.exe"
$IconPath = Join-Path $InstallDir "shield.ico"

# Đảm bảo thư mục dữ liệu tồn tại và cho phép User thường đọc/ghi (để GUI chạy không cần UAC)
$DataDir = Join-Path $env:ProgramData "ColorOSShield"
New-Item -ItemType Directory -Path $DataDir -Force | Out-Null
& icacls.exe $DataDir /grant "*S-1-5-32-545:(OI)(CI)M" /T /C /Q | Out-Null

$WinAppsTarget = Join-Path $DataDir "windows-apps.json"
$WinAppsSample = Join-Path $ScriptDir "windows-apps.sample.json"
if (-not (Test-Path $WinAppsTarget) -and (Test-Path $WinAppsSample)) {
    Copy-Item $WinAppsSample $WinAppsTarget -Force
}

Write-Host "=== 2. Tạo shortcut ở Start Menu và Desktop ===" -ForegroundColor Cyan
$wsh = New-Object -ComObject WScript.Shell
$shortcutPaths = @(
    (Join-Path ([Environment]::GetFolderPath("CommonStartMenu")) "Programs\ColorOS Shield.lnk"),
    (Join-Path ([Environment]::GetFolderPath("DesktopDirectory")) "ColorOS Shield.lnk")
)
foreach ($lnk in $shortcutPaths) {
    if (Test-Path $lnk) { Remove-Item $lnk -Force -ErrorAction SilentlyContinue }
    $sc = $wsh.CreateShortcut($lnk)
    $sc.TargetPath = $ShieldGuiExe
    $sc.WorkingDirectory = $InstallDir
    $sc.Description = "ColorOS Shield Windows Companion"
    if (Test-Path $IconPath) { $sc.IconLocation = "$IconPath,0" }
    $sc.Save()
    Write-Host "Đã tạo shortcut: $lnk" -ForegroundColor Green
}

# Làm mới cache icon Windows để gỡ ngay dấu khiên vàng-xanh cũ nếu còn
Start-Process "ie4uinit.exe" -ArgumentList "-show" -WindowStyle Hidden -ErrorAction SilentlyContinue

Write-Host "=== 3. Đăng ký Task Scheduler ColorOSShieldDaemon ===" -ForegroundColor Cyan
$action = New-ScheduledTaskAction -Execute $ShieldAppExe -Argument "--daemon" -WorkingDirectory $InstallDir
$tLogon = New-ScheduledTaskTrigger -AtLogOn
$tStartup = New-ScheduledTaskTrigger -AtStartup
$taskPrincipal = New-ScheduledTaskPrincipal -UserId "SYSTEM" -LogonType ServiceAccount -RunLevel Highest
$settings = New-ScheduledTaskSettingsSet `
    -AllowStartIfOnBatteries `
    -DontStopIfGoingOnBatteries `
    -StartWhenAvailable `
    -RestartCount 999 `
    -RestartInterval (New-TimeSpan -Minutes 1) `
    -ExecutionTimeLimit ([TimeSpan]::Zero) `
    -MultipleInstances IgnoreNew

Register-ScheduledTask `
    -TaskName "ColorOSShieldDaemon" `
    -Action $action `
    -Trigger @($tLogon, $tStartup) `
    -Principal $taskPrincipal `
    -Settings $settings `
    -Description "ColorOS Shield Windows Daemon (hosts & process blocker)" `
    -Force | Out-Null

Start-ScheduledTask -TaskName "ColorOSShieldDaemon" -ErrorAction SilentlyContinue

if (-not [string]::IsNullOrWhiteSpace($ExtensionId)) {
    & $ShieldAppExe --register-native-host $ExtensionId.Trim()
}

Write-Host "`nHoàn tất cài đặt! Đang mở ColorOS Shield ở chế độ User thường..." -ForegroundColor Green
# Mở qua explorer.exe để app KHÔNG kế thừa quyền Administrator từ cửa sổ PowerShell cài đặt
Start-Process "explorer.exe" -ArgumentList "`"$ShieldGuiExe`""
