param(
    [string]$CarIp = ""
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

$adb = Find-Adb
$root = Split-Path -Parent $PSScriptRoot
$logDir = Join-Path $root "logs"
New-Item -ItemType Directory -Force -Path $logDir | Out-Null

if ($CarIp) {
    & $adb connect "${CarIp}:5555"
}

Write-Host "=== 基本信息 ==="
& $adb devices | Tee-Object -FilePath (Join-Path $logDir "devices.txt")

$props = @(
    "ro.build.version.release",
    "ro.build.version.sdk",
    "ro.product.cpu.abi",
    "ro.product.model",
    "ro.product.manufacturer",
    "ro.build.display.id"
)
foreach ($prop in $props) {
    $value = (& $adb shell getprop $prop) -join ""
    Write-Host "$prop = $($value.Trim())"
}

Write-Host "=== 屏幕 ==="
& $adb shell wm size | Tee-Object -FilePath (Join-Path $logDir "wm-size.txt")
& $adb shell wm density | Tee-Object -FilePath (Join-Path $logDir "wm-density.txt")

Write-Host "=== 当前桌面 ==="
& $adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME

Write-Host "=== 导出系统信息到 logs\ ==="
& $adb shell dumpsys display | Out-File -Encoding utf8 (Join-Path $logDir "display.txt")
& $adb shell dumpsys window displays | Out-File -Encoding utf8 (Join-Path $logDir "window-displays.txt")
& $adb shell dumpsys activity activities | Out-File -Encoding utf8 (Join-Path $logDir "activities.txt")
& $adb shell pm list packages | Out-File -Encoding utf8 (Join-Path $logDir "packages.txt")
& $adb shell getprop | Out-File -Encoding utf8 (Join-Path $logDir "props.txt")

Write-Host ""
Write-Host "完成。日志目录: $logDir"
Write-Host "重点看 display.txt 里的 DisplayDeviceInfo / mDisplayId，以及是否有第二个副屏。"
