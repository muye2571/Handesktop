package com.han.launcher.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.han.launcher.data.AppEntry
import com.han.launcher.data.AppRepository
import com.han.launcher.data.ClimateDataSource
import com.han.launcher.data.InstrumentTitlePusher
import com.han.launcher.data.NotificationCenter
import com.han.launcher.data.NowPlayingRepository
import com.han.launcher.data.PanelBus
import com.han.launcher.data.QuickAppsPrefs
import com.han.launcher.data.SystemStatus
import com.han.launcher.data.SystemStatusRepository
import com.han.launcher.data.UiPrefs
import com.han.launcher.data.VehicleDataSource
import com.han.launcher.data.VehicleState
import com.han.launcher.R
import com.han.launcher.ui.components.CarSettingsButton
import com.han.launcher.ui.components.ClockWidget
import com.han.launcher.ui.components.MediaMiniCard
import com.han.launcher.ui.components.NavCard
import com.han.launcher.ui.components.QuickAppsMiniCard
import com.han.launcher.ui.components.TaskBar
import com.han.launcher.ui.components.TaskPanel
import com.han.launcher.ui.components.TireMiniCard
import com.han.launcher.ui.components.launchSystemSettings
import com.han.launcher.ui.theme.Accent
import com.han.launcher.ui.theme.AccentBlue
import com.han.launcher.ui.theme.BgBottom
import com.han.launcher.ui.theme.BgTop
import com.han.launcher.ui.theme.CardBg
import com.han.launcher.ui.theme.Danger
import com.han.launcher.ui.theme.Success
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary
import com.han.launcher.ui.theme.Warning
import com.han.launcher.service.LauncherAccessibilityService
import com.han.launcher.service.MediaListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    vehicleSource: VehicleDataSource,
    climateSource: ClimateDataSource,
    systemStatus: SystemStatusRepository
) {
    val context = LocalContext.current
    val vehicle by vehicleSource.state.collectAsStateWithLifecycle()
    val status by systemStatus.state.collectAsStateWithLifecycle()
    val repository = remember(context) { AppRepository(context) }
    val nowPlayingRepo = remember(context) { NowPlayingRepository(context) }
    val nowPlaying by nowPlayingRepo.state.collectAsState()
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var showSettings by remember { mutableStateOf(false) }
    var showApps by remember { mutableStateOf(false) }
    // 常用应用三格：长按自定义
    var quickSlots by remember { mutableStateOf(QuickAppsPrefs.load(context)) }
    var pickerSlot by remember { mutableStateOf<Int?>(null) }
    val clockRight by UiPrefs.clockRight.collectAsState()

    // 桌面上的返回键只关面板/弹窗，不退出到原车桌面
    BackHandler(enabled = showApps || showSettings) {
        when {
            showApps -> showApps = false
            showSettings -> showSettings = false
        }
    }

    // 全局悬浮栏点「应用/设置」时，MainActivity 通过 PanelBus 请求打开面板
    val panelRequest by PanelBus.panel.collectAsState()
    LaunchedEffect(panelRequest) {
        when (panelRequest) {
            PanelBus.APPS -> showApps = true
            PanelBus.SETTINGS -> showSettings = true
        }
        if (panelRequest != null) PanelBus.consume()
    }

    LaunchedEffect(repository) {
        apps = repository.loadLaunchableApps()
    }

    LaunchedEffect(nowPlayingRepo) {
        nowPlayingRepo.start()
    }

    // 媒体卡歌名一变，立刻推一次仪表（开关：设置 → 功能 → 投歌名到仪表）。
    // 看门狗还会再连推 3 次兜底，这里负责「看到变化就马上打上去」。
    LaunchedEffect(nowPlaying.title) {
        val title = nowPlaying.title
        if (title.isBlank()) return@LaunchedEffect
        withContext(Dispatchers.Default) {
            InstrumentTitlePusher.pushOnce(context, title, reason = "媒体卡即时")
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LauncherBackground()

        Column(modifier = Modifier.fillMaxSize()) {
            TopBar(vehicle = vehicle, status = status)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 60.dp, end = 60.dp, top = 14.dp, bottom = 8.dp)
            ) {
                Box(Modifier.fillMaxWidth()) {
                    ClockWidget(
                        Modifier.align(if (clockRight) Alignment.TopEnd else Alignment.TopStart)
                    )
                }

                Spacer(Modifier.weight(1f))

                // 车模按钮（原车桌面同款图标，进车机设置）
                Row(modifier = Modifier.fillMaxWidth()) {
                    CarSettingsButton { launchSystemSettings(context) }
                }
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NavCard(apps, Modifier.width(230.dp).fillMaxHeight())
                    Spacer(Modifier.width(16.dp))
                    MediaMiniCard(
                        apps = apps,
                        nowPlaying = nowPlaying,
                        onPrevious = nowPlayingRepo::previous,
                        onToggle = nowPlayingRepo::toggle,
                        onNext = nowPlayingRepo::next,
                        modifier = Modifier.width(250.dp).fillMaxHeight()
                    )
                    Spacer(Modifier.width(16.dp))
                    QuickAppsMiniCard(
                        apps = apps,
                        slots = quickSlots,
                        onLongPressSlot = { pickerSlot = it },
                        modifier = Modifier.width(230.dp).fillMaxHeight()
                    )
                    Spacer(Modifier.width(16.dp))
                    TireMiniCard(vehicle, Modifier.width(212.dp).fillMaxHeight())
                }
            }

            TaskBar(
                climate = climateSource,
                nowPlaying = nowPlaying,
                onPlayPause = nowPlayingRepo::toggle,
                onNext = nowPlayingRepo::next,
                // 软件键：第一次打开软件管家，再按一次退出
                onApps = { showApps = !showApps },
                onSettings = { showSettings = true },
                onBack = {
                    when {
                        showApps -> showApps = false
                        showSettings -> showSettings = false
                        else -> Unit
                    }
                }
            )
        }

        if (showApps) {
            // 软件管家铺满「顶栏和底栏之间」的区域：顶栏底栏保持常驻，不被盖住
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = TOP_BAR_HEIGHT_DP.dp,
                        bottom = BOTTOM_BAR_TOTAL_DP.dp
                    )
                    .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
                    // 吃掉空白点击，防止透传到后面的桌面
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
            ) {
                TaskPanel(
                    apps = apps,
                    quickSlots = quickSlots,
                    vehicle = vehicle,
                    modifier = Modifier.fillMaxSize(),
                    onQuickSlotsChange = { updated ->
                        quickSlots = updated
                        QuickAppsPrefs.save(context, updated)
                    },
                    onClose = { showApps = false }
                )
            }
        }
        if (showSettings) {
            // 设置页也只在「顶栏和底栏之间」显示，顶栏底栏常驻
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = TOP_BAR_HEIGHT_DP.dp,
                        bottom = BOTTOM_BAR_TOTAL_DP.dp
                    )
            ) {
                SettingsDialog(apps = apps, onDismiss = { showSettings = false })
            }
        }
    }

    // 长按常用应用 → 选择替换的 App
    pickerSlot?.let { slot ->
        AppPickerDialog(
            apps = apps,
            onPick = { pkg ->
                val updated = quickSlots.toMutableList()
                updated[slot] = pkg
                quickSlots = updated
                QuickAppsPrefs.save(context, updated)
                pickerSlot = null
            },
            onDismiss = { pickerSlot = null }
        )
    }
}

@Composable
private fun LauncherBackground() {
    val context = LocalContext.current
    val wallpaper = remember {
        runCatching {
            context.assets.open("wallpaper.jpg").use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.asImageBitmap()
    }

    if (wallpaper != null) {
        Image(
            bitmap = wallpaper,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.12f))
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
        )
    }
}

@Composable
fun TopBar(vehicle: VehicleState, status: SystemStatus) {
    val context = LocalContext.current
    val notificationCount by NotificationCenter.count.collectAsState()
    val notifConnected by NotificationCenter.connected.collectAsState()
    // 顶栏只圆上面两个角（贴着屏幕顶部），底栏只圆下面两个角
    val shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    val now by produceState(initialValue = Date()) {
        while (true) {
            value = Date()
            delay(1000)
        }
    }
    val time = remember(now) { SimpleDateFormat("HH:mm", Locale.CHINA).format(now) }

    // 外层只负责尺寸和位置，不裁剪：先铺满纯黑，圆角缺口就是黑色
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(TOP_BAR_HEIGHT_DP.dp)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black))

        // 内层裁剪出圆角，画原来的半透明玻璃背景和内容
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
        ) {
            // 与底部工具条、挂件卡片统一的深色半透明玻璃
            Box(Modifier.fillMaxSize().background(CardBg))

            // 底部细线
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.12f))
            )

            Box(modifier = Modifier.fillMaxSize().padding(horizontal = 40.dp)) {

                // 左：汉桌面 · 时间 · 车内温度 · 车内/车外 PM2.5
                Row(
                    modifier = Modifier.align(Alignment.CenterStart),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "汉",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Accent
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(time, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary)

                    val infoColor = TextPrimary.copy(alpha = 0.90f)

                    Spacer(Modifier.width(16.dp))
                    TempBadge(
                        inCar = status.inCarTempC,
                        outCar = status.outCarTempC,
                        valueColor = infoColor
                    )

                    Spacer(Modifier.width(14.dp))
                    Image(
                        painter = painterResource(R.drawable.ic_status_pm25),
                        contentDescription = "PM2.5",
                        colorFilter = ColorFilter.tint(infoColor),
                        modifier = Modifier.height(10.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "内${status.pmInside?.toString() ?: "--"} 外${status.pmOutside?.toString() ?: "--"}",
                        fontSize = 12.sp,
                        color = infoColor
                    )
                }

                // 中：本次行程
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "本次行程  %02d:%02d  ·  %.1f km".format(
                            vehicle.tripMinutes / 60,
                            vehicle.tripMinutes % 60,
                            vehicle.tripDistanceKm
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { openTripInfo(context) }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }

                // 右：蓝牙 / WiFi / 信号 + 5G / 行车记录 / 海拔 / 坡度 + 车辆数据连接状态
                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // WiFi 在前、蓝牙在后；WiFi 只有真正连上才显示
                    if (status.wifiOn) {
                        StatusImage(R.drawable.ic_status_wifi, "WiFi", true)
                    }
                    StatusImage(R.drawable.ic_status_bt, "蓝牙", status.bluetoothOn)

                    // 信号：只在用移动数据时显示 4G/5G + 上下行，跟原车一致
                    SignalGlyph(
                        active = status.cellLevel > 0,
                        net = status.cellNet,
                        dataActive = status.mobileDataActive
                    )

                    // 行车记录仪状态：原车图标本身带绿点/灰点，不再统一染色
                    StatusImage(
                        if (status.dashcamOn == true) R.drawable.ic_status_dvr_on
                        else R.drawable.ic_status_dvr_off,
                        "行车记录",
                        status.dashcamOn == true,
                        tint = false
                    )

                    Icon(
                        imageVector = Icons.Default.Accessibility,
                        contentDescription = if (status.connected) "车辆数据已连接" else "车辆数据未连接",
                        tint = if (status.connected) Success else TextSecondary.copy(alpha = 0.45f),
                        modifier = Modifier.size(16.dp)
                    )

                    // 消息提醒放在顶栏最右侧
                    NotificationBell(context, notificationCount, notifConnected)
                }
            }
        }
    }
}

/**
 * 顶栏温度：温度计图标 + 车内/车外温度。
 * 图标颜色按车内温度动态变化：舒适(绿) / 偏高(红) / 偏低(蓝)。
 */
@Composable
private fun TempBadge(inCar: Int?, outCar: Int?, valueColor: Color) {
    val tint = when {
        inCar == null -> TextSecondary.copy(alpha = 0.55f)
        inCar >= ComfortHighC -> Danger
        inCar <= ComfortLowC -> AccentBlue
        else -> Success
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Default.Thermostat,
            contentDescription = "车内温度",
            tint = tint,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = buildString {
                append(inCar?.let { "内${it}°" } ?: "内--")
                append(" ")
                append(outCar?.let { "外${it}°" } ?: "外--")
            },
            fontSize = 11.sp,
            color = valueColor
        )
    }
}

/** 车内温度舒适区间：低于则偏冷（蓝），高于则偏热（红） */
private const val ComfortLowC = 17
private const val ComfortHighC = 28

/** 顶栏高度：和原车系统栏像素对齐（原车 48px = 32dp），全局悬浮顶栏也用这个值 */
const val TOP_BAR_HEIGHT_DP = 32

/** 底栏（含上边距）总高度，原车 90px = 60dp */
const val BOTTOM_BAR_TOTAL_DP = 60

/**
 * 顶栏消息铃铛：有活跃通知显示红点，点击拉下通知列表。
 *
 * 通知监听没连上时，红点永远不会亮（车机 ssc_skip 的坑），
 * 所以额外用一个琥珀色小点表示「监听掉线」，点击会先尝试重连。
 */
@Composable
private fun NotificationBell(context: Context, count: Int, connected: Boolean) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable {
                if (!connected) {
                    MediaListenerService.ensureConnected(context)
                    Toast.makeText(context, "通知使用权没连上，正在重连…", Toast.LENGTH_SHORT).show()
                }
                if (!LauncherAccessibilityService.openNotifications(context)) {
                    Toast.makeText(context, "打不开通知列表", Toast.LENGTH_SHORT).show()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Notifications,
            contentDescription = "消息",
            tint = if (count > 0) TextPrimary else TextSecondary,
            modifier = Modifier.size(17.dp)
        )
        when {
            count > 0 -> Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF4D4F))
            )
            !connected -> Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(Warning.copy(alpha = 0.75f))
            )
        }
    }
}

/**
 * 点顶栏「本次行程」→ 打开车机自带的行程信息界面。
 *
 * 车机上的包名/Activity 没有公开文档，这里做两层：
 *  1. 已知候选包（负一屏 / 车辆设置 / 智慧出行）的启动页；
 *  2. 扫描所有桌面图标，标签或类名里带「行程 / trip / journey / driving」的页面。
 * 实际打开的组件会打到 logcat `HanTrip`，方便上车确认后收敛成固定入口。
 */
private fun openTripInfo(context: Context) {
    val pm = context.packageManager
    val candidates = mutableListOf<Intent>()

    // 实车确认：carsettings 会打开车辆设置主页，不是「旅程报告」。
    // 优先试智慧出行/负一屏，最后才退回车辆设置。
    val knownPackages = listOf(
        "com.byd.smarttravel",
        "com.byd.negativescreen",
        "com.byd.energy",
        "com.byd.carsettings"
    )
    for (pkg in knownPackages) {
        pm.getLaunchIntentForPackage(pkg)?.let {
            candidates += Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pkgIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(pkg)
        pm.queryIntentActivities(pkgIntent, 0).forEach { ri ->
            candidates += Intent().setComponent(
                ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    val keywords = listOf("行程", "trip", "journey", "driving", "negativescreen", "smarttravel")
    pm.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        0
    ).forEach { ri ->
        val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
        val name = ri.activityInfo.name.orEmpty()
        val pkg = ri.activityInfo.packageName.orEmpty()
        if (keywords.any {
                label.contains(it, true) || name.contains(it, true) || pkg.contains(it, true)
            }
        ) {
            candidates += Intent().setComponent(ComponentName(pkg, name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    for (intent in candidates.distinctBy { it.component }) {
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        if (ok) {
            Log.d("HanTrip", "打开行程: ${intent.component} label=${intent.component?.let { c ->
                runCatching {
                    pm.getActivityInfo(c, 0).loadLabel(pm).toString()
                }.getOrNull()
            }}")
            return
        }
    }
    Toast.makeText(context, "没有找到车机行程信息", Toast.LENGTH_SHORT).show()
}

/** 原车状态栏图标（PNG），统一尺寸和亮度；tint=false 时保留图标自带颜色（行车记录绿点） */
@Composable
private fun StatusImage(
    res: Int,
    label: String,
    active: Boolean,
    size: androidx.compose.ui.unit.Dp = 15.dp,
    tint: Boolean = true
) {
    Image(
        painter = painterResource(res),
        contentDescription = label,
        colorFilter = if (tint) {
            ColorFilter.tint(if (active) TextPrimary else TextSecondary.copy(alpha = 0.40f))
        } else null,
        modifier = Modifier.size(size)
    )
}

/** 信号格：用移动数据时在信号条左上方显示 4G/5G + 上下行标识 */
@Composable
private fun SignalGlyph(active: Boolean, net: String, dataActive: Boolean) {
    // 盒子 22dp：文字紧贴信号条顶部，信号条底边和其他图标对齐
    Box(
        modifier = Modifier
            .width(22.dp)
            .height(18.dp)
            .offset(y = (-2).dp)
    ) {
        Image(
            painter = painterResource(R.drawable.ic_status_signal),
            contentDescription = "信号",
            colorFilter = ColorFilter.tint(
                if (active) TextPrimary else TextSecondary.copy(alpha = 0.4f)
            ),
            modifier = Modifier
                .size(14.dp)
                .align(Alignment.BottomStart)
        )
        if (dataActive && (net == "5G" || net == "4G")) {
            // 原车 5G PNG 透明边太多，缩小后几乎看不见，直接用文字。
            // 压小到 6sp 并往下、往左挪，贴着信号条第一根柱子；后面跟上下行箭头
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-3).dp, y = (-11).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = net,
                    fontSize = 6.sp,
                    lineHeight = 6.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary.copy(alpha = 0.92f)
                )
                Spacer(Modifier.width(1.dp))
                Text(
                    text = "↑↓",
                    fontSize = 5.5.sp,
                    lineHeight = 5.5.sp,
                    color = TextPrimary.copy(alpha = 0.75f)
                )
            }
        }
    }
}
