package com.han.launcher.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.han.launcher.R
import com.han.launcher.data.AppEntry
import com.han.launcher.data.ClimateDataSource
import com.han.launcher.data.NowPlaying
import com.han.launcher.ui.theme.Accent
import com.han.launcher.ui.theme.AccentBlue
import com.han.launcher.ui.theme.CardBg
import com.han.launcher.ui.theme.Success
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary

@Composable
fun CardSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.07f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        content = content
    )
}

@Composable
fun StatusDot(active: Boolean) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (active) Accent else TextSecondary)
    )
}

@Composable
fun TaskBar(
    climate: ClimateDataSource,
    nowPlaying: NowPlaying,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onApps: () -> Unit,
    onSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // 底栏只圆下面两个角（贴着屏幕底部）
    val shape = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
    val climateState by climate.state.collectAsState()

    // 外层只负责尺寸和位置，不裁剪：先铺满纯黑，圆角缺口就是黑色
    Box(
        modifier = modifier
            .fillMaxWidth()
            // 铺满整个底部：宽度到边、高度等于原车底栏 60dp
            .height(60.dp)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black))

        // 内层裁剪出圆角，画原来的半透明玻璃背景和内容
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
        ) {
            // 深色半透明玻璃，不依赖壁纸
            Box(Modifier.fillMaxSize().background(CardBg))

            // 顶部高光边
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.15f))
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                // 左：返回 / Home / 多任务
                Row(
                    modifier = Modifier.align(Alignment.CenterStart),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 返回只关闭桌面上的面板/弹窗，不再把系统返回发给车机（会退回原车桌面）
                    TaskIcon(painterResource(R.drawable.ic_back_uturn), "返回", onClick = onBack)
                    TaskIcon(Icons.Default.Home, "主页") { launchHome(context) }
                    // 软件管家：四宫格图标
                    TaskIcon(Icons.Default.GridView, "应用与任务", onClick = onApps)
                }

                // 中：整个空调块（扇叶 + 主驾温度 + A/C 循环风向 + 副驾温度）居中
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TaskIcon(
                        painterResource(R.drawable.ic_ms_fan),
                        "空调总开关",
                        active = climateState.powerOn,
                        // 空调总开关打开时，扇叶右下角亮一个绿点
                        badge = climateState.powerOn
                    ) { climate.setPower(!climateState.powerOn) }

                    TempStepper(
                        temp = climateState.driverTemp,
                        onMinus = { climate.setDriverTemp(climateState.driverTemp - 1) },
                        onPlus = { climate.setDriverTemp(climateState.driverTemp + 1) }
                    )

                    ClimateCluster(
                        climateOn = climateState.powerOn,
                        acOn = climateState.acOn,
                        ventMode = climateState.ventMode,
                        fanLevel = climateState.fanLevel,
                        windMode = climateState.windMode,
                        // 通风状态下单击 = 进自动模式（等同车机空调界面点「自动」）；
                        // 之后雪花高亮与否只看车机压缩机状态，不再额外下发指令
                        onAcClick = {
                            if (climateState.ventMode) {
                                climate.setAuto()
                            } else {
                                climate.setAc(!climateState.acOn)
                            }
                        },
                        // 长按：进入通风模式（车机会同步）
                        onAcLongPress = { climate.setVent(true) },
                        onFanMinus = { climate.setFanLevel(climateState.fanLevel - 1) },
                        onFanPlus = { climate.setFanLevel(climateState.fanLevel + 1) },
                        onOpenAc = { launchAcSettings(context) }
                    )

                    TempStepper(
                        temp = climateState.passengerTemp,
                        onMinus = { climate.setPassengerTemp(climateState.passengerTemp - 1) },
                        onPlus = { climate.setPassengerTemp(climateState.passengerTemp + 1) }
                    )

                    // 内外循环放在副驾温度后面
                    RecircButton(
                        recircOn = climateState.recirculate,
                        climateOn = climateState.powerOn
                    ) {
                        climate.setRecirculate(!climateState.recirculate)
                    }
                }

                // 右：媒体控制 + 分屏 / 回系统桌面 / 设置
                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MediaControlGroup(
                        context = context,
                        nowPlaying = nowPlaying,
                        onPlayPause = onPlayPause,
                        onNext = onNext
                    )
                    Spacer(Modifier.width(10.dp))
                    TaskIcon(
                        painterResource(R.drawable.ic_ms_splitscreen),
                        "分屏",
                        rotation = 90f
                    ) {
                        launchComponent(context, "com.byd.carsettings", "com.byd.carsettings.MainActivity")
                    }
                    TaskIcon(Icons.Default.DesktopWindows, "回系统桌面") {
                        launchSystemDesktop(context)
                    }
                    TaskIcon(Icons.Default.Settings, "设置", onClick = onSettings)
                }
            }
        }
    }
}

/** 媒体控制区：封面 + 歌名 + 播放/下一首，作为一个整体胶囊 */
@Composable
private fun MediaControlGroup(
    context: Context,
    nowPlaying: NowPlaying,
    onPlayPause: () -> Unit,
    onNext: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MediaBlock(context)
        Spacer(Modifier.width(2.dp))
        // 固定显示横向三角形（播放），不跟播放状态切换，免得和后面的分屏图标混淆
        TaskIcon(Icons.Default.PlayArrow, "播放") { onPlayPause() }
        TaskIcon(Icons.Default.SkipNext, "下一首") { onNext() }
    }
}

@Composable
private fun TaskIcon(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) Accent else TextPrimary,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun TaskIcon(
    painter: Painter,
    label: String,
    active: Boolean = false,
    rotation: Float = 0f,
    badge: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painter,
            contentDescription = label,
            tint = if (active) Accent else TextPrimary,
            modifier = Modifier.size(24.dp).rotate(rotation)
        )
        if (badge) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 7.dp, bottom = 7.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Success)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClimateCluster(
    climateOn: Boolean,
    acOn: Boolean,
    ventMode: Boolean,
    fanLevel: Int,
    windMode: Int,
    onAcClick: () -> Unit,
    onAcLongPress: () -> Unit,
    onFanMinus: () -> Unit,
    onFanPlus: () -> Unit,
    onOpenAc: () -> Unit
) {
    // 通风模式：雪花换成缓慢旋转的风扇
    val spin = ventSpin(ventMode)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChevronIcon(Icons.Default.ChevronLeft, "风量−", onClick = onFanMinus)

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if ((acOn || ventMode) && climateOn) Accent.copy(alpha = 0.18f)
                        else Color.Transparent
                    )
                    .combinedClickable(
                        onLongClickLabel = "通风模式",
                        onLongClick = onAcLongPress,
                        onClick = onAcClick
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(
                        if (ventMode) R.drawable.ic_ms_fan else R.drawable.ic_ms_ac
                    ),
                    contentDescription = if (ventMode) "通风" else "A/C",
                    tint = if ((acOn || ventMode) && climateOn) Accent else TextPrimary,
                    modifier = Modifier.size(24.dp).rotate(spin)
                )
            }

            // 风向：人形 + 三根风向线，分别对应吹面/除霜/吹脚，跟随真实风向点亮
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .clickable(onClick = onOpenAc),
                contentAlignment = Alignment.Center
            ) {
                WindModeIcon(windMode = windMode, enabled = climateOn)
            }

            ChevronIcon(Icons.Default.ChevronRight, "风量+", onClick = onFanPlus)
        }

        Spacer(Modifier.height(4.dp))

        // 7 段风量条：8dp × 7 + 4dp × 6 = 80dp，正好和上面的 A/C + 风向两个图标同宽
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(7) { index ->
                Box(
                    modifier = Modifier
                        .width(8.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(
                            if (index < fanLevel && climateOn) Accent
                            else Color.White.copy(alpha = 0.18f)
                        )
                )
            }
        }
    }
}

/** 内外循环：空调开启且处于外循环时高亮，内循环保持原车图标样式 */
@Composable
private fun RecircButton(recircOn: Boolean, climateOn: Boolean, onClick: () -> Unit) {
    val outer = !recircOn && climateOn
    Box(
        modifier = Modifier
            .width(62.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(11.dp))
            // 和空调开关一致：只加主题色底，不描边
            .background(if (outer) Accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(
                if (recircOn) R.drawable.ic_cycle_inner else R.drawable.ic_cycle_outer
            ),
            contentDescription = if (recircOn) "内循环" else "外循环",
            tint = if (outer) Accent else Color.White,
            modifier = Modifier.width(62.dp).height(36.dp)
        )
    }
}

@Composable
private fun MediaBlock(context: Context) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF25343F), Color(0xFF141F27))
                )
            )
            .border(1.dp, Accent.copy(alpha = 0.45f), shape)
            .clickable { launchMusic(context) },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = "音乐",
            tint = Accent,
            modifier = Modifier.size(20.dp)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp)
                .fillMaxWidth(0.52f)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Accent.copy(alpha = 0.85f))
        )
    }
}

/**
 * 风向指示：人形 + 三根风向线，分别对应 吹面 / 除霜 / 吹脚，
 * 哪个方向开启就点亮哪一根（颜色跟随主题色）。
 * windMode: 1 面 / 2 面+脚 / 3 脚 / 4 脚+除霜 / 5 除霜 / 6 面+脚+除霜 / 7 面+除霜
 */
/** 通风模式下风扇缓慢旋转；非通风返回 0 */
@Composable
private fun ventSpin(active: Boolean): Float {
    if (!active) return 0f
    val transition = rememberInfiniteTransition(label = "vent")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 2400, easing = LinearEasing)),
        label = "ventSpin"
    )
    return angle
}

@Composable
private fun WindModeIcon(windMode: Int, enabled: Boolean) {
    val active = Accent
    val inactive = Color.White.copy(alpha = if (enabled) 0.30f else 0.16f)
    val figureColor = Color.White.copy(alpha = if (enabled) 0.88f else 0.45f)

    val faceOn = enabled && windMode in setOf(1, 2, 6, 7)
    val footOn = enabled && windMode in setOf(2, 3, 4, 6)
    val defrostOn = enabled && windMode in setOf(4, 5, 6, 7)

    // 原车空调界面那套图标：三根风线 + 后仰人形，拆成 4 层单独上色
    Box(modifier = Modifier.width(38.dp).height(27.dp)) {
        WindLayer(R.drawable.ic_wind_line_top, if (defrostOn) active else inactive)
        WindLayer(R.drawable.ic_wind_line_mid, if (faceOn) active else inactive)
        WindLayer(R.drawable.ic_wind_line_bottom, if (footOn) active else inactive)
        WindLayer(R.drawable.ic_wind_person_figure, figureColor)
    }
}

@Composable
private fun WindLayer(drawableRes: Int, color: Color) {
    Image(
        painter = painterResource(drawableRes),
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Fit,
        colorFilter = ColorFilter.tint(color)
    )
}

@Composable
private fun TempStepper(
    temp: Int,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    enabled: Boolean = true
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChevronIcon(
            Icons.Default.ChevronLeft,
            "温度−",
            enabled = enabled,
            onClick = onMinus
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "${temp}℃",
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.45f),
            maxLines = 1
        )
        Spacer(Modifier.width(6.dp))
        ChevronIcon(
            Icons.Default.ChevronRight,
            "温度+",
            enabled = enabled,
            onClick = onPlus
        )
    }
}

@Composable
private fun ChevronIcon(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.30f),
            modifier = Modifier.size(24.dp)
        )
    }
}

private fun launchMusic(context: Context) {
    for (pkg in listOf("com.tencent.qqmusiccar", "com.byd.mediacenter", "com.kugou.android")) {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        }
    }
}

private fun launchHome(context: Context) {
    val intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_HOME)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppShortcut(app: AppEntry, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        AppIcon(app, size = 34.dp)
        Spacer(Modifier.height(3.dp))
        Text(
            text = app.label,
            fontSize = 9.sp,
            color = TextSecondary,
            maxLines = 1
        )
    }
}

internal fun launchApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (intent != null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } else {
        Toast.makeText(context, "未找到应用：$packageName", Toast.LENGTH_SHORT).show()
    }
}

private fun launchComponent(context: Context, packageName: String, className: String) {
    val intent = Intent(Intent.ACTION_MAIN)
        .setComponent(ComponentName(packageName, className))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, "启动失败：$packageName", Toast.LENGTH_SHORT).show()
        }
}

/**
 * 打开原车「前排座椅通风/加热」面板。
 * AC App 里 fragment id 3 就是 displayFrontSeatingFragment（反编译确认），
 * 通过 OPEN_AIR_CONDITIONING_FUNCTION + FRAGMENT_ID 直达。
 */
fun launchSeatSettings(context: Context) {
    val intent = Intent("OPEN_AIR_CONDITIONING_FUNCTION")
        .setComponent(
            ComponentName(
                "com.byd.airconditioning",
                "com.byd.airconditioning.mainactivity.FullScreenMainActivity"
            )
        )
        .putExtra("OPEN_AIR_CONDITIONING_FRAGMENT_ID", 3)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, "无法打开座椅设置界面", Toast.LENGTH_SHORT).show()
        }
}

/** 打开 BYD 原车空调界面（不是车机设置） */
private fun launchAcSettings(context: Context) {
    val intent = Intent("OPEN_AIR_CONDITIONING")
        .setComponent(
            ComponentName(
                "com.byd.airconditioning",
                "com.byd.airconditioning.mainactivity.FullScreenMainActivity"
            )
        )
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, "无法打开空调界面", Toast.LENGTH_SHORT).show()
        }
}

/** 一键回原生系统桌面（Launcher3）；按 Home 仍回汉桌面 */
internal fun launchSystemDesktop(context: Context) {
    val intent = Intent(Intent.ACTION_MAIN)
        .setComponent(ComponentName("com.android.launcher3", "com.android.launcher3.Launcher"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, "无法打开系统桌面", Toast.LENGTH_SHORT).show()
        }
}

/** 打开车机设置主界面（原车车模按钮打开的页面） */
internal fun launchSystemSettings(context: Context) {
    val intent = Intent(Intent.ACTION_MAIN)
        .setComponent(ComponentName("com.byd.carsettings", "com.byd.carsettings.MainActivity"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, "无法打开设置", Toast.LENGTH_SHORT).show()
        }
}

internal fun sendMediaKey(context: Context, keyCode: Int) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val now = SystemClock.uptimeMillis()
    audioManager.dispatchMediaKeyEvent(
        KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
    )
    audioManager.dispatchMediaKeyEvent(
        KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
    )
}

@Composable
fun AppIcon(app: AppEntry, size: Dp) {
    val bitmap = app.icon
    val shape = RoundedCornerShape(size * 0.22f)

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = app.label,
            modifier = Modifier
                .size(size)
                .clip(shape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(AccentBlue),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = app.label.take(1),
                fontSize = (size.value * 0.4f).sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF04231F)
            )
        }
    }
}
