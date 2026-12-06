#!/usr/bin/env bash
# 拉取「仪表 / 红绿灯 / 投屏」相关的 APK，回到电脑上离线拆包。
#
# 用法：
#   bash scripts/pull-cluster-apks.sh            # 用已连接的设备
#   bash scripts/pull-cluster-apks.sh 10.129.100.77
#
# 输出：D:\ai_work\log\cluster-apks-<时间戳>\
#   apk/<包名>-<版本>.apk     每个包的所有 split
#   versions.txt              版本号 / 安装时间
#   package-<包名>.txt        dumpsys package（组件、权限、Intent filter）
#   media-session.txt         当前媒体会话（看仪表歌名是谁在推）
#   audio.txt                 dumpsys audio（媒体焦点/播放状态）
#
# 重点拆包目标：
#   com.dy.carlauncher      迪友桌面，v2.3.0 有「强制投屏仪表」
#   com.byd.automap         车机自带高德定制版，仪表的 MeterActivity 在它里面
#   com.byd.clusterdebug    仪表的调试工具，可能能直接往仪表推内容
#   com.byd.mediacenter     媒体中心，看它怎么把歌名送到仪表
#   com.byd.musicwidget / com.byd.widget.mediacenter  媒体挂件
#   com.byd.smarttravel     自带出行应用，红绿灯感知可能在这里

set -uo pipefail

LOG_ROOT="${LOG_ROOT:-/d/ai_work/log}"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="$LOG_ROOT/cluster-apks-$STAMP"
ADB="${ADB:-/c/Users/Shadow/AppData/Local/Android/Sdk/platform-tools/adb.exe}"

if [ ! -x "$ADB" ]; then
    if command -v adb >/dev/null 2>&1; then
        ADB="$(command -v adb)"
    else
        echo "找不到 adb，请先把 platform-tools 加进 PATH 或设置 ADB 变量" >&2
        exit 1
    fi
fi

if [ $# -ge 1 ]; then
    echo "== adb connect $1:5555"
    "$ADB" connect "$1:5555" || true
fi

if [ -z "$("$ADB" devices | sed '1d' | grep -w device)" ]; then
    echo "没有已连接的设备，先在车里连上 adb" >&2
    exit 1
fi

PKGS=(
    com.dy.carlauncher
    com.byd.automap
    com.byd.clusterdebug
    com.byd.mediacenter
    com.byd.musicwidget
    com.byd.widget.mediacenter
    com.byd.smarttravel
    com.byd.customserver
)

mkdir -p "$OUT/apk"
echo "输出目录: $OUT"
echo

: > "$OUT/versions.txt"

for pkg in "${PKGS[@]}"; do
    echo "== $pkg"
    version="$("$ADB" shell dumpsys package "$pkg" 2>/dev/null | grep -m1 -E "versionName=" | tr -d '\r' | sed 's/.*versionName=//')"
    code="$("$ADB" shell dumpsys package "$pkg" 2>/dev/null | grep -m1 -E "versionCode=" | tr -d '\r' | sed 's/.*versionCode=//')"
    echo "$pkg versionName=$version versionCode=$code" >> "$OUT/versions.txt"

    "$ADB" shell dumpsys package "$pkg" > "$OUT/package-$pkg.txt" 2>&1 || true

    paths="$("$ADB" shell pm path "$pkg" 2>/dev/null | tr -d '\r' | sed 's/^package://')"
    if [ -z "$paths" ]; then
        echo "   未安装，跳过"
        continue
    fi
    for remote in $paths; do
        name="$(basename "$remote")"
        dest="$OUT/apk/$pkg-$name"
        echo "   拉取 $remote"
        # 远端 /system/... 不能被 Git Bash 转成 Windows 路径；本地目标也不能是 /d/ 形式
        MSYS_NO_PATHCONV=1 "$ADB" pull "$remote" "$(cygpath -w "$dest")" >/dev/null 2>&1 \
            && echo "        -> $dest" \
            || echo "        !! 拉取失败"
    done
done

echo
echo "== 媒体/音频状态"
"$ADB" shell dumpsys media_session > "$OUT/media-session.txt" 2>&1 || true
"$ADB" shell dumpsys audio > "$OUT/audio.txt" 2>&1 || true

echo "完成。把整个目录拷回来分析：$OUT"
