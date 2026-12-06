param(
    [Parameter(Mandatory = $true)]
    [string]$CarIp,
    [int]$Port = 5555
)

$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
$problems = 0

function Find-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $candidates = @(
        (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"),
        "C:\Program Files\Android\Android Studio\platform-tools\adb.exe",
        "D:\Program Files\Android_Studio\platform-tools\adb.exe"
    )
    foreach ($candidate in $candidates) {
        if (Test-Path $candidate) { return $candidate }
    }
    throw "找不到 adb"
}

Write-Host "==== 汉桌面 连接前自检 ===="

Write-Host ""
Write-Host "[1/4] APK"
$apk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
if (Test-Path $apk) {
    $info = Get-Item $apk
    Write-Host ("  OK  {0}  ({1:N1} MB, {2})" -f $apk, ($info.Length / 1MB), $info.LastWriteTime)
} else {
    Write-Host "  失败：APK 不存在，请先运行 scripts\build.ps1"
    $problems++
}

Write-Host ""
Write-Host "[2/4] adb"
$adb = $null
try {
    $adb = Find-Adb
    $ver = (& $adb version 2>&1 | Select-Object -First 1)
    Write-Host "  OK  $adb"
    Write-Host "      $ver"
} catch {
    Write-Host "  失败：找不到 adb，请确认 Android SDK platform-tools 已安装"
    $problems++
}

Write-Host ""
Write-Host "[3/4] 网络连通性  $CarIp"
if (Test-Connection -ComputerName $CarIp -Count 2 -Quiet) {
    Write-Host "  OK  ping 通"
} else {
    Write-Host "  警告：ping 不通。检查是否同一 WiFi、IP 是否正确、路由器是否开了 AP 隔离"
    $problems++
}

$tcpOk = $false
try {
    $tcpOk = Test-NetConnection -ComputerName $CarIp -Port $Port -InformationLevel Quiet -WarningAction SilentlyContinue
} catch { }
if ($tcpOk) {
    Write-Host "  OK  $Port 端口可连接"
} else {
    Write-Host "  警告：$Port 端口连不上。车机可能还没开 ADB，或需要先 USB 执行 adb tcpip 5555"
    $problems++
}

Write-Host ""
Write-Host "[4/4] 当前 adb 设备"
if ($adb) { & $adb devices }

Write-Host ""
if ($problems -eq 0) {
    Write-Host "自检通过，可以执行 scripts\connect.ps1"
} else {
    Write-Host "有 $problems 项需要处理，处理后再连接。"
}
