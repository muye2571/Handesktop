package com.han.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.han.launcher.data.AmapTrafficLightBus
import com.han.launcher.data.AppEntry
import com.han.launcher.data.AutoserviceBatteryProbe
import com.han.launcher.data.BydInstrumentDevice
import com.han.launcher.data.BydMultimediaDevice
import com.han.launcher.data.ClusterTestSession
import com.han.launcher.data.DebugPrefs
import com.han.launcher.data.DebugHudPrefs
import com.han.launcher.data.EngineDiagnostics
import com.han.launcher.data.GlobalBarsPrefs
import com.han.launcher.data.LightSdkManager
import com.han.launcher.data.NativeLightPrefs
import com.han.launcher.data.SteeringWheelPrefs
import com.han.launcher.data.UiPrefs
import com.han.launcher.data.WheelDiagnostics
import com.han.launcher.service.DebugHudService
import com.han.launcher.service.OverlayBarsService
import com.han.launcher.service.OverlayDesktopService
import com.han.launcher.ui.theme.Accent
import com.han.launcher.ui.theme.CardBg
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary
import com.han.launcher.ui.theme.Warning
import com.han.launcher.util.OverlayPrefs
import com.han.launcher.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ADB_COMMANDS = "adb shell pm grant com.han.launcher android.permission.READ_LOGS\n" +
    "adb shell cmd appops set com.han.launcher READ_LOGS allow\n" +
    "adb shell pm grant com.han.launcher android.permission.WRITE_SECURE_SETTINGS\n" +
    "adb shell appops set com.han.launcher GET_USAGE_STATS allow"

@Composable
fun SettingsDialog(apps: List<AppEntry>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val refresh = remember { mutableIntStateOf(0) }
    var showAutomation by remember { mutableStateOf(false) }
    var wheelEnabled by remember { mutableStateOf(SteeringWheelPrefs.isEnabled(context)) }
    var globalBars by remember { mutableStateOf(GlobalBarsPrefs.isEnabled(context)) }
    var nativeLight by remember { mutableStateOf(NativeLightPrefs.isEnabled(context)) }
    var debugHud by remember { mutableStateOf(DebugHudPrefs.isEnabled(context)) }
    var batteryProbeText by remember { mutableStateOf("点「刷新」读取电池探针") }

    val isHome = remember(refresh.intValue) { PermissionUtils.isDefaultLauncher(context) }
    val overlay = remember(refresh.intValue) { PermissionUtils.canDrawOverlays(context) }
    val usage = remember(refresh.intValue) { PermissionUtils.hasUsageStats(context) }
    val accessibility = remember(refresh.intValue) {
        PermissionUtils.isAccessibilityEnabled(context)
    }

    // 隐藏的仪表文字测试：长按「设置」标题显示，只用于上车验证 setPlayMediaInfo
    var showDebug by remember { mutableStateOf(false) }
    var mediaLine by remember { mutableStateOf("") }
    var savedMedia by remember { mutableStateOf<BydMultimediaDevice.Snapshot?>(null) }
    val mediaDevice = remember { BydMultimediaDevice(context) }
    val clusterSession = remember { ClusterTestSession(context) }
    val instrument = remember {
        BydInstrumentDevice(context).also { it.logConstants() }
    }
    var amapCluster by remember { mutableStateOf(DebugPrefs.amapClusterEnabled(context)) }
    var clockRight by remember { mutableStateOf(UiPrefs.clockRight.value) }
    val trafficLight by AmapTrafficLightBus.state.collectAsState()
    val scope = rememberCoroutineScope()
    // 每秒重算一次诊断摘要（这些值在普通对象里，不是 Compose State）
    val diagTick by produceState(0) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            value += 1
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .width(760.dp)
                .clip(RoundedCornerShape(24.dp))
                // 面板用深色不透明底，避免透出壁纸看不清
                .background(Color(0xE8101820))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                .padding(28.dp)
        ) {
            // ---------- 标题 ----------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.pointerInput(Unit) {
                        detectTapGestures(onLongPress = {
                            showDebug = !showDebug
                            Toast.makeText(
                                context,
                                if (showDebug) "已显示仪表测试项" else "已隐藏仪表测试项",
                                Toast.LENGTH_SHORT
                            ).show()
                        })
                    }
                ) {
                    Text("设置", fontSize = 20.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                    Text("权限与调试", fontSize = 11.sp, color = TextSecondary)
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable {
                            refresh.intValue++
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .height(480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionTitle("权限")
                PermissionCard(
                    title = "默认桌面",
                    desc = "设置后按 Home 键回到汉桌面",
                    granted = isHome
                ) { PermissionUtils.openHomeSettings(context) }

                PermissionCard(
                    title = "悬浮窗",
                    desc = "仅在使用悬浮桌面模式时需要",
                    granted = overlay,
                    extra = {
                        TextButtonSmall(if (OverlayPrefs.isEnabled(context)) "停止悬浮桌面" else "启动悬浮桌面") {
                            val enable = !OverlayPrefs.isEnabled(context)
                            OverlayPrefs.setEnabled(context, enable)
                            if (enable) {
                                context.startService(Intent(context, OverlayDesktopService::class.java))
                            } else {
                                context.stopService(Intent(context, OverlayDesktopService::class.java))
                            }
                            refresh.intValue++
                        }
                    }
                ) { PermissionUtils.openOverlaySettings(context) }

                PermissionCard(
                    title = "使用情况访问",
                    desc = "软件管家里列出正在运行的应用",
                    granted = usage
                ) { PermissionUtils.openUsageSettings(context) }

                PermissionCard(
                    title = "无障碍服务",
                    desc = "返回键、读取媒体信息需要",
                    granted = accessibility
                ) { PermissionUtils.openAccessibilitySettings(context) }

                Spacer(Modifier.height(10.dp))
                SectionTitle("外观")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("时钟位置", fontSize = 13.sp, color = TextPrimary)
                            Text("桌面上大时钟靠左还是靠右", fontSize = 10.sp, color = TextSecondary)
                        }
                        TextButtonSmall(
                            "靠左",
                            color = if (!clockRight) TextPrimary else TextSecondary
                        ) {
                            clockRight = false
                            UiPrefs.setClockRight(context, false)
                        }
                        TextButtonSmall(
                            "靠右",
                            color = if (clockRight) TextPrimary else TextSecondary
                        ) {
                            clockRight = true
                            UiPrefs.setClockRight(context, true)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                SectionTitle("功能")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .clickable { showAutomation = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("自动化", fontSize = 14.sp, color = TextPrimary)
                        Text(
                            "条件触发：启动应用 / 打开空调，参考 BYDMate",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                    Text("›", fontSize = 18.sp, color = TextSecondary)
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("方向盘控制（实验）", fontSize = 14.sp, color = TextPrimary)
                        Text(
                            "360 打开时滚轮切前后视角、上一曲/下一曲切左右；" +
                                "其余场景把静音键改成播放/暂停。需要无障碍服务",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = wheelEnabled,
                        onCheckedChange = {
                            wheelEnabled = it
                            SteeringWheelPrefs.setEnabled(context, it)
                        }
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("全局顶栏 / 底栏", fontSize = 14.sp, color = TextPrimary)
                        Text(
                            "在其他应用上接管原车顶栏底栏；原车桌面和汉桌面本身不显示。" +
                                "需要悬浮窗权限",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = globalBars,
                        onCheckedChange = {
                            globalBars = it
                            GlobalBarsPrefs.setEnabled(context, it)
                            if (it) {
                                if (!PermissionUtils.canDrawOverlays(context)) {
                                    PermissionUtils.openOverlaySettings(context)
                                } else {
                                    OverlayBarsService.ensureStarted(context)
                                }
                            } else {
                                OverlayBarsService.stop(context)
                            }
                            refresh.intValue++
                        }
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("原生红绿灯 → 仪表（实验）", fontSize = 14.sp, color = TextPrimary)
                        Text(
                            "liblight.so + GPS，不依赖车机高德广播；" +
                                "需要位置权限和网络，AK 来自参考桌面",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = nativeLight,
                        onCheckedChange = {
                            nativeLight = it
                            NativeLightPrefs.setEnabled(context, it)
                            if (it) LightSdkManager.start(context)
                            else LightSdkManager.stop()
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))
                SectionTitle("测试工具（明天上车用）")
                if (diagTick >= 0) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .padding(14.dp)
                ) {
                    Text(
                        "发动机转速",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Text(
                        EngineDiagnostics.summary(),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("方向盘 / 360", fontSize = 11.sp, color = TextSecondary)
                    Text(
                        WheelDiagnostics.summary(),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("红绿灯广播", fontSize = 11.sp, color = TextSecondary)
                    Text(
                        trafficLight?.let { "收到：${it.label()}  status=${it.status}" }
                            ?: "还没收到高德 KEY_TYPE=60073 广播",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("原生红绿灯 SDK", fontSize = 11.sp, color = TextSecondary)
                    Text(
                        LightSdkManager.summary(),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("电池探针", fontSize = 11.sp, color = TextSecondary)
                    Text(
                        batteryProbeText,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButtonSmall("模拟红灯 32s") {
                            sendFakeTrafficLight(context, status = 1, seconds = 32)
                        }
                        TextButtonSmall("模拟绿灯 12s") {
                            sendFakeTrafficLight(context, status = 4, seconds = 12)
                        }
                        TextButtonSmall("清除红绿灯") {
                            AmapTrafficLightBus.clear()
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButtonSmall("刷新电池探针") {
                            scope.launch {
                                val p = withContext(Dispatchers.IO) {
                                    AutoserviceBatteryProbe.read()
                                }
                                batteryProbeText = buildString {
                                    append("电芯 ")
                                    append(p.cellMinMv?.let { "$it" } ?: "--")
                                    append("/")
                                    append(p.cellMaxMv?.let { "$it" } ?: "--")
                                    append(" mV  SOH ")
                                    append(p.sohPercent?.toString() ?: "--")
                                    append("%  温度 ")
                                    append(p.tempMinC?.toString() ?: "--")
                                    append("/")
                                    append(p.tempMaxC?.toString() ?: "--")
                                    append("℃  12V ")
                                    append(p.voltage12v?.toString() ?: "--")
                                }
                            }
                        }
                        TextButtonSmall(if (debugHud) "关闭测试悬浮窗" else "打开测试悬浮窗") {
                            debugHud = !debugHud
                            DebugHudPrefs.setEnabled(context, debugHud)
                            if (debugHud) {
                                context.startService(
                                    Intent(context, DebugHudService::class.java)
                                )
                            } else {
                                context.stopService(
                                    Intent(context, DebugHudService::class.java)
                                )
                            }
                        }
                    }
                }
                }

                Spacer(Modifier.height(10.dp))
                SectionTitle("调试")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .padding(14.dp)
                ) {
                    Text(
                        "ADB 一次性授权（电脑执行）",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = ADB_COMMANDS,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButtonSmall("复制命令") {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("adb commands", ADB_COMMANDS))
                        Toast.makeText(context, "已复制 ADB 命令", Toast.LENGTH_SHORT).show()
                    }
                }

                if (showDebug) {
                    Spacer(Modifier.height(10.dp))
                    SectionTitle("仪表文字测试（隐藏）")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .padding(14.dp)
                    ) {
                        Text(
                            "验证能不能占用仪表顶部的歌名位（系统媒体信息）",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            mediaLine.ifBlank { "先播放一首歌，再点「读取」" },
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButtonSmall("读取") {
                                scope.launch {
                                    val s = withContext(Dispatchers.IO) { mediaDevice.snapshot() }
                                    savedMedia = s
                                    mediaLine = s?.line()
                                        ?: if (mediaDevice.available) "读不到（云听等第三方媒体不走这个接口）"
                                        else "本机没有 BYD MediaInfo"
                                }
                            }
                            TextButtonSmall("写入红灯 32s") {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        mediaDevice.write("红灯 32s", "前方路口")
                                    }
                                    Toast.makeText(
                                        context,
                                        if (ok) "已写入，看仪表反应" else "写入失败，看 logcat HanMultimedia",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    mediaLine = withContext(Dispatchers.IO) {
                                        mediaDevice.snapshot()?.line()
                                    } ?: mediaLine
                                }
                            }
                            TextButtonSmall("恢复原值") {
                                val s = savedMedia
                                if (s == null) {
                                    Toast.makeText(context, "先点一次「读取」保存原值", Toast.LENGTH_SHORT).show()
                                } else {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { mediaDevice.restore(s) }
                                        mediaLine = withContext(Dispatchers.IO) {
                                            mediaDevice.snapshot()?.line()
                                        } ?: mediaLine
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "MediaSession 测试（仪表歌名走的是这条通道，云听就是例子）",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButtonSmall("Session 测试") {
                                val ok = clusterSession.start("红灯 32s", "前方路口")
                                Toast.makeText(
                                    context,
                                    if (ok) "已注册 Session，看仪表" else "创建失败，看 logcat",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            TextButtonSmall("Session+静音") {
                                val ok = clusterSession.start("红灯 32s", "前方路口", withSilence = true)
                                Toast.makeText(
                                    context,
                                    if (ok) "已注册 Session 并播放静音" else "创建失败，看 logcat",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            TextButtonSmall("关闭 Session") {
                                clusterSession.stop()
                                Toast.makeText(context, "已关闭测试 Session", Toast.LENGTH_SHORT).show()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "仪表原生接口 sendMusicName（真正的仪表歌名通道）",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButtonSmall("只发名字") {
                                val ok = instrument.sendMusicName("红灯 32s") != null
                                Toast.makeText(
                                    context,
                                    if (ok) "已发送名字，看仪表" else "失败，看 logcat HanInstrument",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            TextButtonSmall("名字+播放") {
                                val ok = instrument.sendTestPlaying("红灯 32s")
                                Toast.makeText(
                                    context,
                                    if (ok) "已发送（名字+播放）" else "失败，看 logcat HanInstrument",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            TextButtonSmall("仪表停止") {
                                instrument.stopMusic()
                                Toast.makeText(context, "已发送停止", Toast.LENGTH_SHORT).show()
                            }
                        }

                        // 高德红绿灯广播 → 仪表文字
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "高德红绿灯 → 仪表（实验）",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButtonSmall(if (amapCluster) "关闭推送" else "开启推送") {
                                amapCluster = !amapCluster
                                DebugPrefs.setAmapClusterEnabled(context, amapCluster)
                                Toast.makeText(
                                    context,
                                    if (amapCluster) "已开启，收到高德红绿灯就推到仪表" else "已关闭推送",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                trafficLight?.let { "最近：${it.label()}  status=${it.status}" }
                                    ?: "还没收到高德广播（KEY_TYPE=60073）",
                                fontSize = 10.sp,
                                color = if (amapCluster) Accent else TextSecondary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "写入会改系统媒体信息，仪表和媒体卡都会变；测试完点「恢复原值」，Session 测试完点「关闭 Session」。",
                            fontSize = 10.sp,
                            color = Warning
                        )
                    }
                }

                Text(
                    "自启动、极速模式白名单需要到车机自带的应用管理里手动放行。",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }

    if (showAutomation) {
        AutomationDialog(apps = apps, onDismiss = { showAutomation = false })
    }
}

/** 测试工具：本地模拟高德红绿灯广播，验证接收/Instrument 推送链路 */
private fun sendFakeTrafficLight(context: Context, status: Int, seconds: Int) {
    val intent = Intent(AmapTrafficLightBus.ACTION_SEND).apply {
        putExtra("KEY_TYPE", 60073)
        putExtra("trafficLightStatus", status)
        putExtra("redLightCountDownSeconds", seconds)
    }
    context.sendBroadcast(intent)
    Toast.makeText(context, "已发送模拟红绿灯广播", Toast.LENGTH_SHORT).show()
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = TextSecondary,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun PermissionCard(
    title: String,
    desc: String,
    granted: Boolean,
    extra: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = TextPrimary)
            Text(desc, fontSize = 10.sp, color = TextSecondary)
        }
        extra?.invoke()
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (granted) "已开启" else "未开启",
            fontSize = 11.sp,
            color = if (granted) Accent else Warning,
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(
                    if (granted) Accent.copy(alpha = 0.12f) else Warning.copy(alpha = 0.12f)
                )
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun TextButtonSmall(text: String, color: Color = Accent, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 11.sp,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}
