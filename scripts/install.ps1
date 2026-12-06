param(
    [string]$Apk = "",
    [string]$Device = ""
)

$ErrorActionPreference = "Stop"

function Find-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $candidates = @(
        (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"),
        "C:\Program Files\Android\Android Studio\platform-tools\adb.exe"
    )
    foreach ($candidate in $candidates) {
        if (Test-Path $candidate) { return $candidate }
    }
    throw "找不到 adb。请安装 Android Studio，或把 platform-tools 加入 PATH。"
}

$root = Split-Path -Parent $PSScriptRoot
if (-not $Apk) {
    $Apk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
}
if (-not (Test-Path $Apk)) {
    throw "找不到 APK: $Apk，请先运行 scripts\build.ps1"
}

$adb = Find-Adb
$adbArgs = @()
if ($Device) { $adbArgs = @("-s", $Device) }

Write-Host "安装 $Apk ..."
& $adb @adbArgs install -r $Apk
if ($LASTEXITCODE -ne 0) {
    throw "adb install 失败"
}

& $adb @adbArgs shell am force-stop com.han.launcher
& $adb @adbArgs shell am start -n com.han.launcher/.MainActivity
Write-Host "已安装并启动 汉桌面"
