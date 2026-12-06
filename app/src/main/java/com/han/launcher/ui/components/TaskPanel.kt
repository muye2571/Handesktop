package com.han.launcher.ui.components

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.han.launcher.data.AppEntry
import com.han.launcher.data.BatteryHealth
import com.han.launcher.data.BatteryHealthReader
import com.han.launcher.data.BydPowerHold
import com.han.launcher.data.CpuInfo
import com.han.launcher.data.CpuUsage
import com.han.launcher.data.ProcessKiller
import com.han.launcher.data.QuickAppsPrefs
import com.han.launcher.data.RecentApps
import com.han.launcher.data.VehicleState
import com.han.launcher.service.LauncherAccessibilityService
import com.han.launcher.ui.theme.Accent
import com.han.launcher.ui.theme.AccentBlue
import com.han.launcher.ui.theme.CardBg
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary
import com.han.launcher.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 「软件管家」三区面板：
 *  左上：车辆/电池/内存/行程 关键信息
 *  左下：最近运行过的应用（长按管理）
 *  右侧：整车软件列表
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskPanel(
    apps: List<AppEntry>,
    quickSlots: List<String>,
    vehicle: VehicleState,
    modifier: Modifier = Modifier,
    onQuickSlotsChange: (List<String>) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var recent by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    var showQuickEditor by remember { mutableStateOf(false) }
    var battery by remember { mutableStateOf(BatteryHealth()) }
    var showBattery by remember { mutableStateOf(false) }
    var cpu by remember { mutableStateOf(CpuInfo()) }
    val scope = rememberCoroutineScope()

    // 保电控制
    val powerHold = remember { BydPowerHold(context) }
    var holdSwitch by remember { mutableStateOf<Int?>(null) }
    // 读不到车机目标时按车机默认下限 25% 显示
    var holdTarget by remember { mutableStateOf(25) }
    // 串行化保电写入，避免连点时两次 set 互相覆盖
    val holdMutex = remember { Mutex() }
    // 刚写过车机的时间：回读/后台轮询在这段时间内不覆盖乐观 UI
    var lastHoldWriteAt by remember { mutableStateOf(0L) }

    // 软件管家打开期间持续刷新「正在运行」，切换应用后 2.5 秒内跟上
    LaunchedEffect(apps) {
        while (true) {
            recent = withContext(Dispatchers.IO) { RecentApps.load(context, apps) }
            delay(2500)
        }
    }
    LaunchedEffect(Unit) {
        battery = withContext(Dispatchers.IO) { BatteryHealthReader.read(context) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            // 读 sysfs / 执行 logcat 都放到 IO 线程，避免卡主线程
            cpu = withContext(Dispatchers.IO) { CpuUsage.read() }
            kotlinx.coroutines.delay(2000)
        }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val sw = powerHold.saveSwitch()
            val tg = powerHold.target()
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                holdSwitch = sw
                tg?.let { holdTarget = it }
            }
        }
    }
    // 低频同步车机状态；刚写入后的 6 秒内跳过，避免旧值把乐观 UI 覆盖回去
    LaunchedEffect(Unit) {
        while (true) {
            delay(8000)
            if (System.currentTimeMillis() - lastHoldWriteAt < 6000) continue
            val sw = withContext(Dispatchers.IO) { powerHold.saveSwitch() }
            val tg = withContext(Dispatchers.IO) { powerHold.target() }
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                sw?.let { holdSwitch = it }
                tg?.let { holdTarget = it }
            }
        }
    }

    // 电池健康刷新：重新读一次 provider / BYD 接口
    val refreshBattery: () -> Unit = {
        scope.launch {
            val b = withContext(Dispatchers.IO) { BatteryHealthReader.read(context) }
            battery = b
        }
    }

    // 设置保电：forced = 强制保电，target = 新目标（null 表示只切模式）
    // 乐观 UI：先改本地显示，再写车机、延迟回读；车机回写慢也不会出现“要点两次”
    val applyHold: (Boolean, Int?) -> Unit = { forced, target ->
        lastHoldWriteAt = System.currentTimeMillis()
        holdSwitch = if (forced) BydPowerHold.SWITCH_ON else BydPowerHold.SWITCH_OFF
        target?.let { holdTarget = it }
        scope.launch {
            holdMutex.withLock {
                withContext(Dispatchers.IO) {
                    target?.let { powerHold.setTarget(it) }
                    powerHold.setSaveSwitch(forced)
                }
                val expectSwitch = if (forced) BydPowerHold.SWITCH_ON else BydPowerHold.SWITCH_OFF
                var confirmed = false
                // 车机回写有延迟，最多回读三次；读到期望值才更新 UI，
                // 读到旧值不覆盖，避免「强制 → 智能 → 强制」的回跳
                for (attempt in 0..2) {
                    delay(if (attempt == 0) 800L else 1200L)
                    val sw = withContext(Dispatchers.IO) { powerHold.saveSwitch() }
                    val tg = withContext(Dispatchers.IO) { powerHold.target() }
                    val swOk = sw == null || sw == expectSwitch
                    val tgOk = target == null || tg == null || tg == target
                    if (swOk && tgOk) {
                        confirmed = true
                        withContext(Dispatchers.Main) {
                            sw?.let { holdSwitch = it }
                            tg?.let { holdTarget = it }
                        }
                        break
                    }
                }
                // 三次都没读到期望值：BYD 偶尔第一次写不进去，重写一次再读
                if (!confirmed) {
                    withContext(Dispatchers.IO) {
                        target?.let { powerHold.setTarget(it) }
                        powerHold.setSaveSwitch(forced)
                    }
                    delay(1000)
                    val sw = withContext(Dispatchers.IO) { powerHold.saveSwitch() }
                    val tg = withContext(Dispatchers.IO) { powerHold.target() }
                    val swOk = sw == null || sw == expectSwitch
                    val tgOk = target == null || tg == null || tg == target
                    if (swOk && tgOk) {
                        confirmed = true
                        withContext(Dispatchers.Main) {
                            sw?.let { holdSwitch = it }
                            tg?.let { holdTarget = it }
                        }
                    }
                }
                // 重写后仍然不行，按车机真实值刷新
                if (!confirmed) {
                    val sw = withContext(Dispatchers.IO) { powerHold.saveSwitch() }
                    val tg = withContext(Dispatchers.IO) { powerHold.target() }
                    withContext(Dispatchers.Main) {
                        sw?.let { holdSwitch = it }
                        tg?.let { holdTarget = it }
                    }
                }
            }
        }
    }

    val shape = RoundedCornerShape(24.dp)
    val mem = remember { memoryText(context) }

    // 常用应用 = 首页三格；没设置过就和首页一样退回前三个应用。
    // 其余应用归到「其他应用」，避免同一图标出现两次。
    val quickApps = remember(apps, quickSlots) {
        val byPkg = apps.associateBy { it.packageName }
        val picked = quickSlots.mapNotNull { byPkg[it] }.distinctBy { it.packageName }
        picked.ifEmpty { apps.take(QuickAppsPrefs.HOME_SLOTS) }
    }
    val otherApps = remember(apps, quickApps) {
        val quickPkgs = quickApps.map { it.packageName }.toSet()
        apps.filterNot { it.packageName in quickPkgs }
    }

    Row(
        modifier = modifier
            .shadow(elevation = 18.dp, shape = shape, clip = false)
            .clip(shape)
            // 面板要够不透明，否则底下桌面透上来看不清
            .background(Color(0xE8101820))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .padding(horizontal = 22.dp, vertical = 18.dp)
    ) {
        // ---------- 左列 ----------
        Column(modifier = Modifier.width(340.dp).fillMaxHeight()) {
            // 车辆状态：电量圆环 + 续航/档位/车速/功率（第一版设计）
            VehicleStatusCard(vehicle, Modifier.fillMaxWidth())

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val avgCellTemp = remember(battery) {
                    val tMax = battery.tempMaxC
                    val tMin = battery.tempMinC
                    if (tMax != null && tMin != null) (tMax + tMin) / 2f else null
                }
                InfoTile(
                    label = "电池健康",
                    value = battery.sohPercent?.let { "$it%" } ?: "查看",
                    sub = when {
                        battery.cellDeltaMv != null && avgCellTemp != null ->
                            "压差 ${battery.cellDeltaMv}mV · 均温 %.1f℃".format(avgCellTemp)
                        battery.cellDeltaMv != null -> "压差 ${battery.cellDeltaMv}mV"
                        avgCellTemp != null -> "均温 %.1f℃".format(avgCellTemp)
                        else -> "SOH / 电芯数据"
                    },
                    modifier = Modifier.weight(1f),
                    onClick = { showBattery = true }
                )
                // 内存一定能读到，放主位；CPU 优先占用率，其次温度，最后频率
                InfoTile(
                    label = "内存 / CPU",
                    value = mem,
                    sub = cpu.usage?.let { "CPU $it%" }
                        ?: cpu.tempC?.let { "CPU ${it.roundToInt()}℃" }
                        ?: cpu.freqMhz?.let { "CPU %.1fG".format(it / 1000f) }
                        ?: "CPU 读不到",
                    modifier = Modifier.weight(1f),
                    onClick = { launchAccelerator(context) }
                )
            }

            // 保电控制：智能 / 强制 + 一键强制保电 50% + 进度条
            Spacer(Modifier.height(8.dp))
            PowerHoldCard(
                target = holdTarget,
                forced = holdSwitch == BydPowerHold.SWITCH_ON,
                // 智能 ↔ 强制：智能默认 25%，强制默认 50%
                onToggle = {
                    if (holdSwitch == BydPowerHold.SWITCH_ON) {
                        applyHold(false, 25)
                    } else {
                        applyHold(true, 50)
                    }
                },
                // 调整目标值（同时切到强制保电），每次 5%，25–75
                onMinus = { applyHold(true, (holdTarget - 5).coerceAtLeast(25)) },
                onPlus = { applyHold(true, (holdTarget + 5).coerceAtMost(75)) }
            )

            Spacer(Modifier.height(14.dp))
            // 点标题进入原车最近任务窗口
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        if (!LauncherAccessibilityService.openRecents()) {
                            Toast.makeText(context, "需要开启无障碍服务", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(vertical = 2.dp, horizontal = 2.dp)
            ) {
                Text("正在运行", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color.White.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "进入最近任务",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            // 只显示图标、横向排布；剩余高度都留给这一块
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.CenterStart
            ) {
                if (recent.isEmpty()) {
                    Text(
                        if (PermissionUtils.hasUsageStats(context)) "暂无运行中的应用"
                        else "需要「使用情况访问」权限才能列出运行中的应用",
                        fontSize = 10.sp,
                        color = TextSecondary
                    )
                } else {
                    // 一行 4 个，超出自动换行，把剩余高度用起来
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        maxItemsInEachRow = 4
                    ) {
                        recent.forEach { app ->
                            RunningAppIcon(
                                app,
                                onClick = { launchApp(context, app.packageName) },
                                onLongClick = { menuApp = app }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.width(20.dp))

        // ---------- 右侧：常用应用（上 1/4）+ 其他应用 ----------
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("常用应用", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                Spacer(Modifier.width(8.dp))
                Text("${quickApps.size} 个", fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showQuickEditor = true }) {
                    Text("编辑", fontSize = 12.sp, color = Accent)
                }
                TextButton(onClick = onClose) {
                    Text("关闭", fontSize = 12.sp, color = TextPrimary)
                }
            }
            Spacer(Modifier.height(8.dp))

            if (quickApps.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text("正在读取应用…", fontSize = 13.sp, color = TextSecondary)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    userScrollEnabled = false,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(quickApps, key = { it.packageName }) { app ->
                        GridAppItem(app, onLongClick = { openAppInfo(context, app.packageName) })
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("其他应用", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                Spacer(Modifier.width(8.dp))
                Text("${otherApps.size} 个", fontSize = 11.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(8.dp))

            if (otherApps.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().weight(3f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text("没有其他应用", fontSize = 11.sp, color = TextSecondary)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    modifier = Modifier.fillMaxWidth().weight(3f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(otherApps, key = { it.packageName }) { app ->
                        GridAppItem(app, onLongClick = { openAppInfo(context, app.packageName) })
                    }
                }
            }
        }
    }

    if (showBattery) {
        BatteryHealthDialog(battery, onRefresh = refreshBattery) { showBattery = false }
    }

    if (showQuickEditor) {
        QuickAppsEditorDialog(
            apps = apps,
            current = quickApps.map { it.packageName },
            onSave = {
                onQuickSlotsChange(it)
                showQuickEditor = false
            },
            onDismiss = { showQuickEditor = false }
        )
    }

    menuApp?.let { app ->
        RunningAppMenu(
            app = app,
            onOpen = {
                launchApp(context, app.packageName)
                menuApp = null
            },
            onStop = {
                val target = app
                menuApp = null
                recent = recent.filterNot { it.packageName == target.packageName }
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        ProcessKiller.kill(context, target.packageName, target.label)
                    }
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                    // 立即按真实状态再刷一次（被系统拦下时会重新出现）
                    recent = withContext(Dispatchers.IO) {
                        RecentApps.load(context, apps)
                    }
                }
            },
            onInfo = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${app.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                menuApp = null
            },
            onDismiss = { menuApp = null }
        )
    }
}

@Composable
private fun InfoTile(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(label, fontSize = 9.sp, color = TextSecondary)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
        Text(sub, fontSize = 9.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 正在运行：只显示图标，横向排布，长按出菜单 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RunningAppIcon(app: AppEntry, onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        AppIcon(app, size = 44.dp)
    }
}

/** 长按应用图标 → 系统「应用信息」，和原车机一致 */
private fun openAppInfo(context: Context, packageName: String) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(context, "打不开应用信息", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridAppItem(app: AppEntry, onLongClick: () -> Unit) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.045f))
            .combinedClickable(
                onClick = { launchApp(context, app.packageName) },
                onLongClick = onLongClick
            )
            .padding(vertical = 10.dp, horizontal = 4.dp)
    ) {
        AppIcon(app, size = 44.dp)
        Spacer(Modifier.height(6.dp))
        Text(
            app.label,
            fontSize = 10.sp,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RunningAppMenu(
    app: AppEntry,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.label, fontSize = 16.sp, color = TextPrimary) },
        text = {
            Column {
                MenuRow("打开应用", onOpen)
                MenuRow("结束运行", onStop)
                MenuRow("应用信息", onInfo)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun MenuRow(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 14.sp,
        color = TextPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp)
    )
}

/** 电池健康详情：压差 / SOH / 电芯电压 / 电芯温度 / 小电瓶电压 */
@Composable
private fun BatteryHealthDialog(
    battery: BatteryHealth,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("电池健康", fontSize = 16.sp, color = TextPrimary)
                Spacer(Modifier.weight(1f))
                // 右上角刷新：重新读一次参数
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onRefresh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "刷新",
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        },
        text = {
            Column {
                val topItems = listOf(
                    "电压压差" to (battery.cellDeltaMv?.let { "$it mV" } ?: "--"),
                    "电池寿命 SOH" to (battery.sohPercent?.let { "$it%" } ?: "--"),
                    "电芯最高电压" to (battery.cellMaxMv?.let { "%.2f V".format(it / 1000f) } ?: "--"),
                    "电芯最低电压" to (battery.cellMinMv?.let { "%.2f V".format(it / 1000f) } ?: "--"),
                    "最高温度" to (battery.tempMaxC?.let { "%.1f ℃".format(it) } ?: "--"),
                    "最低温度" to (battery.tempMinC?.let { "%.1f ℃".format(it) } ?: "--")
                )
                topItems.chunked(2).forEachIndexed { index, rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { (k, v) -> MetricTile(k, v, Modifier.weight(1f)) }
                        if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                    }
                    if (index < topItems.chunked(2).size - 1) Spacer(Modifier.height(8.dp))
                }

                // 小电瓶电压单独留出间距
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        "小电瓶电压",
                        battery.lowVoltBatteryV?.let { "%.1f V".format(it) } ?: "--",
                        Modifier.weight(1f)
                    )
                    Spacer(Modifier.weight(1f))
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "读不到的项显示 --：这台车机没有暴露对应接口时会一直为空",
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(label, fontSize = 10.sp, color = TextSecondary)
        Text(value, fontSize = 16.sp, color = TextPrimary)
    }
}

/** 车辆状态卡：电量/油量圆环 + 续航 / 功率 / 转速 */
@Composable
private fun VehicleStatusCard(vehicle: VehicleState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 电量圆环 + 油量圆环（都缩小到 84dp）
            SmallRing(percent = vehicle.socPercent, label = "电量", color = Accent)
            Spacer(Modifier.width(10.dp))
            SmallRing(
                percent = vehicle.fuelPercent ?: 0,
                label = "油量",
                color = AccentBlue,
                unknown = vehicle.fuelPercent == null
            )
            Spacer(Modifier.width(16.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val ev = vehicle.evRangeKm
                val fuel = vehicle.fuelRangeKm
                val total = if (ev != null && fuel != null) ev + fuel else null
                StatRow("纯电续航", ev?.let { "$it km" } ?: "--")
                StatRow("总续航", total?.let { "$it km" } ?: "--")
                StatRow("功率", "${vehicle.powerKw} kW")
                // 发动机没介入时显示 --
                StatRow("转速", vehicle.engineRpm?.let { "$it rpm" } ?: "--")
            }
        }
    }
}

@Composable
private fun SmallRing(
    percent: Int,
    label: String,
    color: Color,
    size: androidx.compose.ui.unit.Dp = 84.dp,
    unknown: Boolean = false
) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            val stroke = 8.dp.toPx()
            val diameter = this.size.minDimension - stroke
            val topLeft = Offset((this.size.width - diameter) / 2, (this.size.height - diameter) / 2)
            drawArc(
                color = Color.White.copy(alpha = 0.08f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = Size(diameter, diameter),
                style = Stroke(stroke, cap = StrokeCap.Round)
            )
            if (!unknown && percent > 0) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 360f * (percent.coerceIn(0, 100) / 100f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(diameter, diameter),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (unknown) "--" else "$percent%",
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = if (unknown) TextSecondary else TextPrimary
            )
            Text(label, fontSize = 9.sp, color = TextSecondary)
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = TextSecondary)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
    }
}

/** 保电控制：状态按钮（智能/强制，单击切换）+ 目标值 -/+ 每次 5% */
@Composable
private fun PowerHoldCard(
    target: Int,
    forced: Boolean,
    onToggle: () -> Unit,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // 当前保电状态，整行按钮，单击切换（和下排 -/+ 同宽对齐）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Accent.copy(alpha = 0.16f))
                .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                .clickable(onClick = onToggle)
                .padding(vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (forced) "强制保电" else "智能保电",
                fontSize = 13.sp,
                color = Accent
            )
        }
        Spacer(Modifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StepButton("−", onMinus)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "$target%",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary
                )
                Text("保电目标", fontSize = 9.sp, color = TextSecondary)
            }
            StepButton("+", onPlus)
        }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Accent.copy(alpha = 0.16f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 18.sp, color = Accent)
    }
}

/** 车机自带的系统加速/清理应用 */
private fun launchAccelerator(context: Context) {
    val candidates = listOf("com.byd.perfmonitor", "com.byd.rapidmode", "com.byd.trafficmonitor")
    for (pkg in candidates) {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: continue
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        if (ok) return
    }
    Toast.makeText(context, "没有找到车机自带的加速应用", Toast.LENGTH_SHORT).show()
}

private fun memoryText(context: Context): String {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        ?: return "--"
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    val total = info.totalMem / (1024.0 * 1024.0 * 1024.0)
    val avail = info.availMem / (1024.0 * 1024.0 * 1024.0)
    return "%.1f/%.0fG".format(total - avail, total)
}
