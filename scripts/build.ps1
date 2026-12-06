param(
    [switch]$Release
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

function Ensure-Java {
    # 注意：Gradle 8.9 只支持 Java 17~22。
    # Android Studio 2026 自带的 JDK 25 不能直接用来跑 Gradle。
    $candidates = @()

    $localJdks = Get-ChildItem "D:\ai_work\tools" -Directory -Filter "jdk-*" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending
    foreach ($jdk in $localJdks) { $candidates += $jdk.FullName }

    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    $candidates += Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue |
        ForEach-Object { $_.FullName }

    foreach ($dir in $candidates) {
        if (Test-Path (Join-Path $dir "bin\java.exe")) {
            $env:JAVA_HOME = $dir
            Write-Host "使用 JDK: $dir"
            return
        }
    }

    $cmd = Get-Command java -ErrorAction SilentlyContinue
    if ($cmd) {
        Write-Host "使用 PATH 中的 Java: $($cmd.Source)"
        return
    }
    throw "未找到可用的 JDK 17/21。请安装 Temurin 21，或把 JDK 解压到 D:\ai_work\tools。"
}

Ensure-Java

Push-Location $root
try {
    if ($Release) {
        Write-Host "构建 release APK ..."
        & .\gradlew.bat :app:assembleRelease
        $variant = "release"
    } else {
        Write-Host "构建 debug APK ..."
        & .\gradlew.bat :app:assembleDebug
        $variant = "debug"
    }

    if ($LASTEXITCODE -ne 0) {
        throw "Gradle 构建失败，退出码 $LASTEXITCODE"
    }

    $apk = Join-Path $root "app\build\outputs\apk\$variant\app-$variant.apk"
    Write-Host ""
    Write-Host "APK: $apk"
} finally {
    Pop-Location
}
