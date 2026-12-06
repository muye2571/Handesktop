#!/usr/bin/env bash
# 诊断「打开仪表时弹出打开方式」：把当前的 chooser Intent、候选应用、
# 以及高德相关包的组件清单抓下来。
#
# 用法（车里，adb 已连上）：
#   bash scripts/diagnose-instrument-chooser.sh 10.129.100.77
#
# 复现步骤：先让仪表弹出「打开方式」，再运行本脚本。

set -uo pipefail

LOG_ROOT="${LOG_ROOT:-/d/ai_work/log}"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="$LOG_ROOT/instrument-chooser-$STAMP"
ADB="${ADB:-/c/Users/Shadow/AppData/Local/Android/Sdk/platform-tools/adb.exe}"

if [ ! -x "$ADB" ]; then
    command -v adb >/dev/null 2>&1 && ADB="$(command -v adb)" || {
        echo "找不到 adb" >&2; exit 1; }
fi

if [ $# -ge 1 ]; then
    "$ADB" connect "$1:5555" || true
fi
if [ -z "$("$ADB" devices | sed '1d' | grep -w device)" ]; then
    echo "没有已连接的设备" >&2; exit 1
fi

mkdir -p "$OUT"
echo "输出目录: $OUT"

# 1. 当前焦点/栈里的 ResolverActivity（打开方式弹窗）和它的 Intent
"$ADB" shell dumpsys activity activities > "$OUT/activities.txt" 2>&1
grep -n -i -B5 -A40 -E "ResolverActivity|ChooserActivity" "$OUT/activities.txt" \
    > "$OUT/resolver.txt" 2>&1 || true

# 2. 谁声明了 HOME / APP_MAPS / 地图相关类别
for cat in HOME APP_MAPS; do
    "$ADB" shell cmd package query-activities --brief \
        -a android.intent.action.MAIN -c android.intent.category.$cat \
        > "$OUT/activities-$cat.txt" 2>&1 || true
done

# 3. 高德/地图相关包清单和组件
"$ADB" shell pm list packages -f 2>/dev/null | tr -d '\r' \
    | grep -iE "amap|automap|navi|map|gaode|autonavi" > "$OUT/map-packages.txt" || true

for pkg in com.byd.automap com.autonavi.amapauto; do
    "$ADB" shell dumpsys package "$pkg" > "$OUT/pkg-$pkg.txt" 2>&1 || true
done

echo
echo "==== resolver.txt ===="
cat "$OUT/resolver.txt"
echo
echo "==== map-packages.txt ===="
cat "$OUT/map-packages.txt"
echo
echo "把 $OUT 整个目录带回来分析。"
