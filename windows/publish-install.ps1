<#
.SYNOPSIS
    Đóng gói và cài đặt ColorOS Shield Windows Companion vào C:\Program Files\ColorOSShield\.
.DESCRIPTION
    - Publish bản Release cho ShieldApp và ShieldGui vào C:\Program Files\ColorOSShield\.
    - Tạo shortcut ở Start Menu và Desktop kèm icon shield.ico.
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

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$dotnet = Get-Command dotnet -ErrorAction SilentlyContinue
if (-not $dotnet -and (Test-Path "$env:LOCALAPPDATA\Microsoft\dotnet\dotnet.exe")) {
    $dotnet = Get-Item "$env:LOCALAPPDATA\Microsoft\dotnet\dotnet.exe"
}
if (-not $dotnet) {
    throw "Không tìm thấy .NET 8 SDK (dotnet.exe)."
}

Write-Host "=== 1. Publish Release ShieldApp & ShieldGui vào $InstallDir ===" -ForegroundColor Cyan
New-Item -ItemType Directory -Path $InstallDir -Force | Out-Null

& $dotnet.Source publish (Join-Path $ScriptDir "ShieldApp\ShieldApp.csproj") -c Release -o $InstallDir
if ($LASTEXITCODE -ne 0) { throw "Publish ShieldApp thất bại." }

& $dotnet.Source publish (Join-Path $ScriptDir "ShieldGui\ShieldGui.csproj") -c Release -o $InstallDir
if ($LASTEXITCODE -ne 0) { throw "Publish ShieldGui thất bại." }

$ShieldAppExe = Join-Path $InstallDir "ShieldApp.exe"
$ShieldGuiExe = Join-Path $InstallDir "ShieldGui.exe"
$IconPath = Join-Path $InstallDir "shield.ico"

# Đảm bảo windows-apps.json tồn tại
$DataDir = Join-Path $env:ProgramData "ColorOSShield"
New-Item -ItemType Directory -Path $DataDir -Force | Out-Null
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
    $sc = $wsh.CreateShortcut($lnk)
    $sc.TargetPath = $ShieldGuiExe
    $sc.WorkingDirectory = $InstallDir
    $sc.Description = "ColorOS Shield Windows Companion"
    if (Test-Path $IconPath) { $sc.IconLocation = $IconPath }
    $sc.Save()
    Write-Host "Đã tạo shortcut: $lnk" -ForegroundColor Green
}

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

Write-Host "`nHoàn tất cài đặt! Mở ColorOS Shield từ Start Menu hoặc Desktop." -ForegroundColor Green
