#!/usr/bin/env bash
# 汉桌面 / BYD 车机探测脚本（Git Bash 下运行）
#
# 用途：一次把「空调 + 车辆数据 + 仪表盘」相关的系统信息全部抓下来，
# 回到电脑上再离线分析，避免在车里反复敲命令。
#
# 用法：
#   bash scripts/car-probe.sh            # 不自动连接，用已连接的设备
#   bash scripts/car-probe.sh 10.101.9.77  # 先 adb connect 再抓
#
# 输出：D:\ai_work\log\probe-<时间戳>\
#   props-byd.txt          BYD 相关系统属性
#   services.txt           全部 binder 服务（找 hvac / climate / can 服务）
#   packages-byd.txt       BYD 应用包名 + APK 路径
#   carsettings.xml        com.byd.carsettings 的组件/权限清单
#   automap.xml            com.byd.automap 的组件/权限清单
#   activity-services.txt  正在运行的服务
#   providers.txt          content provider（可能有车辆数据 provider）
#   commands.txt           车机支持的所有 cmd 子命令
#   logcat-byd.txt         抓取 60 秒的 BYD 相关日志
#   apk/                   拉取的关键 APK（carsettings / automap）

set -uo pipefail

LOG_ROOT="${LOG_ROOT:-/d/ai_work/log}"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="$LOG_ROOT/probe-$STAMP"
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

mkdir -p "$OUT/apk"

dump() {
    local name="$1"; shift
    echo "   -> $name"
    "$ADB" shell "$@" > "$OUT/$name" 2>&1 || echo "(命令失败: $*)" >> "$OUT/$name"
}

echo "输出目录: $OUT"
echo

echo "== 1. 系统属性"
"$ADB" shell getprop > "$OUT/props-all.txt" 2>&1 || true
grep -i -E 'byd|di_?link|dilink' "$OUT/props-all.txt" > "$OUT/props-byd.txt" || true

echo "== 2. binder 服务"
dump services.txt service list

echo "== 3. BYD 应用"
"$ADB" shell pm list packages -f > "$OUT/packages-all.txt" 2>&1 || true
grep -i -E 'byd|di_?link|dilink' "$OUT/packages-all.txt" > "$OUT/packages-byd.txt" || true

echo "== 4. 关键 APK 清单"
for pkg in com.byd.carsettings com.byd.automap; do
    "$ADB" shell dumpsys package "$pkg" > "$OUT/${pkg##*.}.xml" 2>&1 || true
done

echo "== 5. 运行中的服务"
dump activity-services.txt dumpsys activity services
grep -i -E 'byd|climate|hvac|can' "$OUT/activity-services.txt" > "$OUT/activity-services-byd.txt" || true

echo "== 6. content provider"
dump providers.txt dumpsys activity providers

echo "== 7. 支持的 cmd 子命令"
dump commands.txt cmd -l

echo "== 8. 已有 dumpsys 服务列表"
dump dumpsys-list.txt dumpsys -l

echo "== 9. 拉 APK（能拉到就拉到，拉不到跳过）"
for pkg in com.byd.carsettings com.byd.automap; do
    path=$("$ADB" shell pm path "$pkg" 2>/dev/null | sed 's/^package://' | tr -d '\r' | head -n1)
    if [ -n "$path" ]; then
        echo "   pull $pkg"
        "$ADB" pull "$path" "$OUT/apk/${pkg}.apk" >/dev/null 2>&1 || true
    fi
done

echo "== 10. 抓 60 秒 logcat（现在去车机上点几下空调：开关 A/C、调风量、调温度、切换内外循环）"
echo "     ！！60 秒内请上车机操作空调 ！！"
"$ADB" logcat -c >/dev/null 2>&1 || true
timeout 60 "$ADB" logcat > "$OUT/logcat-full.txt" 2>&1 || true
grep -i -E 'byd|climate|hvac|air|fan|temp|can' "$OUT/logcat-full.txt" > "$OUT/logcat-byd.txt" || true

echo
echo "完成。目录：$OUT"
echo "回来把整个目录交给 Claude，就能分析车机空调/车辆数据的调用方式。"
