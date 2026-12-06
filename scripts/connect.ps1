param(
    [Parameter(Mandatory = $true)]
    [string]$CarIp,
    [int]$Port = 5555,
    [switch]$NoScrcpy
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
$target = "${CarIp}:${Port}"

Write-Host "连接 $target ..."
& $adb connect $target
& $adb devices

if (-not $NoScrcpy) {
    $scrcpyPath = $null
    $scrcpyCmd = Get-Command scrcpy -ErrorAction SilentlyContinue
    if ($scrcpyCmd) {
        $scrcpyPath = $scrcpyCmd.Source
    } else {
        $scrcpyCandidates = @()
        # 优先用 D:\Program Files 下已解压的 scrcpy
        $scrcpyCandidates += Get-ChildItem "D:\Program Files" -Directory -Filter "scrcpy*" -ErrorAction SilentlyContinue |
            ForEach-Object { Join-Path $_.FullName "scrcpy.exe" }
        $scrcpyCandidates += @(
            "D:\ai_work\tools\scrcpy\scrcpy.exe",
            (Join-Path $env:LOCALAPPDATA "Microsoft\WinGet\Links\scrcpy.exe")
        )
        foreach ($candidate in $scrcpyCandidates) {
            if (Test-Path $candidate) { $scrcpyPath = $candidate; break }
        }
    }

    if ($scrcpyPath) {
        Write-Host "启动 scrcpy 投屏..."
        # 让 scrcpy 复用 SDK 里的 adb，避免两个 adb 版本打架
        $env:ADB = $adb
        & $scrcpyPath "--tcpip=$target" "--no-audio"
    } else {
        Write-Host "未找到 scrcpy，跳过投屏。"
        Write-Host "下载地址: https://github.com/Genymobile/scrcpy/releases"
    }
}
