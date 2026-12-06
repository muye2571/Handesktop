#!/usr/bin/env bash
# 从车机拉取「状态栏」相关 App 的 APK，并列出可用图标资源，
# 用来把顶栏的行车记录/WiFi/蓝牙/信号图标换成原车样式。
#
# 用法（车里，adb 已连上）：
#   bash scripts/pull-status-icons.sh            # 用已连接设备
#   bash scripts/pull-status-icons.sh 10.129.100.77
#
# 输出：D:\ai_work\log\statusicons-<时间戳>\
#   apk/<包名>.apk          拉下来的 APK（SystemUI / 状态栏应用）
#   windows.txt             当前窗口列表，确认状态栏由哪个包提供
#   packages.txt            可能相关的包
#   icons-<包名>.txt        每个 APK 里像状态图标的所有资源路径

set -uo pipefail

LOG_ROOT="${LOG_ROOT:-/d/ai_work/log}"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="$LOG_ROOT/statusicons-$STAMP"
ADB="${ADB:-/c/Users/Shadow/AppData/Local/Android/Sdk/platform-tools/adb.exe}"

if [ ! -x "$ADB" ]; then
    if command -v adb >/dev/null 2>&1; then
        ADB="$(command -v adb)"
    else
        echo "找不到 adb" >&2
        exit 1
    fi
fi

if [ $# -ge 1 ]; then
    echo "== adb connect $1:5555"
    "$ADB" connect "$1:5555" || true
fi

if [ -z "$("$ADB" devices | sed '1d' | grep -w device)" ]; then
    echo "没有已连接的设备" >&2
    exit 1
fi

mkdir -p "$OUT/apk"
echo "输出目录: $OUT"

# 1. 谁在画状态栏
"$ADB" shell dumpsys window windows 2>/dev/null | grep -iE "status|systemui" | head -200 > "$OUT/windows.txt"
# 2. 候选包
"$ADB" shell pm list packages 2>/dev/null | sed 's/package://' \
    | grep -iE "systemui|statusbar|status|byd.*ui|ui.*byd|launcher" > "$OUT/packages.txt"

echo "== 候选包："
cat "$OUT/packages.txt"

# 3. 拉 APK（只拉前几个候选，避免太大）
pulled=()
while read -r pkg; do
    [ -z "$pkg" ] && continue
    path="$("$ADB" shell pm path "$pkg" 2>/dev/null | head -1 | sed 's/package://' | tr -d '\r')"
    [ -z "$path" ] && continue
    safe="$(echo "$pkg" | tr '/' '_')"
    echo "   pull $pkg -> apk/$safe.apk"
    if MSYS_NO_PATHCONV=1 "$ADB" pull "$path" "$OUT/apk/$safe.apk" >/dev/null 2>&1; then
        pulled+=("$OUT/apk/$safe.apk")
    fi
done < "$OUT/packages.txt"

# 4. 列出可能的状态图标资源名
for apk in "${pulled[@]:-}"; do
    [ -f "$apk" ] || continue
    name="$(basename "$apk" .apk)"
    unzip -l "$apk" 2>/dev/null \
        | grep -iE "\.(png|webp)$" \
        | grep -iE "stat|status|dvr|record|camera|video|wifi|bluetooth|bt_|signal|5g|4g|gps|slope|altitude|temp|pm2|indoor|outdoor" \
        > "$OUT/icons-$name.txt"
    echo "   $name: $(wc -l < "$OUT/icons-$name.txt") 个候选图标"
done

echo
echo "完成。把 $OUT 整个目录发我，我来抠图标。"
