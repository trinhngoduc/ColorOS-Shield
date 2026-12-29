<#
.SYNOPSIS
    Gỡ cài đặt ColorOS Shield Windows Companion.
.DESCRIPTION
    - Dừng & gỡ Task Scheduler ColorOSShieldDaemon.
    - Xóa shortcut ở Start Menu và Desktop.
    - Khôi phục sạch khối "# BEGIN ColorOS Shield" trong file hosts.
#>
[CmdletBinding()]
param(
    [string]$InstallDir = "C:\Program Files\ColorOSShield"
)

$ErrorActionPreference = "Stop"

$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$principal = New-Object Security.Principal.WindowsPrincipal($identity)
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw "Vui lòng chạy PowerShell bằng quyền Administrator để gỡ cài đặt và dọn file hosts."
}

Write-Host "=== 1. Dừng & gỡ Task Scheduler ColorOSShieldDaemon ===" -ForegroundColor Cyan
Stop-ScheduledTask -TaskName "ColorOSShieldDaemon" -ErrorAction SilentlyContinue
Unregister-ScheduledTask -TaskName "ColorOSShieldDaemon" -Confirm:$false -ErrorAction SilentlyContinue
Get-Process -Name "ShieldApp", "ShieldGui" -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue

Write-Host "=== 2. Xóa shortcut Start Menu & Desktop ===" -ForegroundColor Cyan
$shortcutPaths = @(
    (Join-Path ([Environment]::GetFolderPath("CommonStartMenu")) "Programs\ColorOS Shield.lnk"),
    (Join-Path ([Environment]::GetFolderPath("DesktopDirectory")) "ColorOS Shield.lnk"),
    (Join-Path ([Environment]::GetFolderPath("CommonDesktopDirectory")) "ColorOS Shield.lnk")
)
foreach ($lnk in $shortcutPaths) {
    if (Test-Path $lnk) {
        Remove-Item $lnk -Force
        Write-Host "Đã xóa: $lnk" -ForegroundColor Green
    }
}

Write-Host "=== 3. Khôi phục file hosts ===" -ForegroundColor Cyan
$hostsPath = Join-Path $env:SystemRoot "System32\drivers\etc\hosts"
if (Test-Path $hostsPath) {
    $lines = Get-Content -Path $hostsPath -Encoding UTF8
    $cleaned = New-Object System.Collections.Generic.List[string]
    $inside = $false
    foreach ($line in $lines) {
        $trim = $line.Trim()
        if ($trim -eq "# BEGIN ColorOS Shield") { $inside = $true; continue }
        if ($trim -eq "# END ColorOS Shield") { $inside = $false; continue }
        if (-not $inside) { $cleaned.Add($line) }
    }
    [System.IO.File]::WriteAllLines($hostsPath, $cleaned, (New-Object System.Text.UTF8Encoding($false)))
    ipconfig /flushdns | Out-Null
    Write-Host "Đã dọn sạch khối ColorOS Shield trong file hosts." -ForegroundColor Green
}

if (Test-Path $InstallDir) {
    Remove-Item $InstallDir -Recurse -Force -ErrorAction SilentlyContinue
    Write-Host "Đã xóa thư mục cài đặt: $InstallDir" -ForegroundColor Green
}

Write-Host "`nĐã gỡ cài đặt ColorOS Shield Windows Companion." -ForegroundColor Green
