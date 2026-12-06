package com.han.launcher.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.han.launcher.R
import com.han.launcher.data.AppEntry
import com.han.launcher.data.NowPlaying
import com.han.launcher.data.VehicleState
import com.han.launcher.service.LyricToggle
import com.han.launcher.service.MediaListenerService
import com.han.launcher.ui.theme.Accent
import com.han.launcher.ui.theme.CardBg
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary
import com.han.launcher.ui.theme.Warning
import com.han.launcher.util.LunarDate
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 千古桌面式的壁纸挂件：大时钟、导航、媒体、常用应用、胎压、设置。
 */

@Composable
fun ClockWidget(modifier: Modifier = Modifier) {
    val now by produceState(initialValue = Date()) {
        while (true) {
            value = Date()
            delay(1000)
        }
    }
    val time = remember(now) { SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(now) }
    val date = remember(now) {
        val md = SimpleDateFormat("M月d日", Locale.CHINA).format(now)
        val week = SimpleDateFormat("EEEE", Locale.CHINA).format(now)
        val lunar = LunarDate.format(now)
        if (lunar.isEmpty()) "$md $week" else "$md 农历$lunar $week"
    }

    val shadow = TextStyle(
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.65f),
            offset = Offset(0f, 3f),
            blurRadius = 8f
        )
    )

    Column(modifier = modifier) {
        Text(
            text = time,
            fontSize = 72.sp,
            fontWeight = FontWeight.Light,
            color = Color.White,
            style = shadow
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = date,
            fontSize = 18.sp,
            color = Color.White.copy(alpha = 0.88f),
            style = shadow
        )
    }
}

@Composable
fun NavCard(apps: List<AppEntry>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val navApp = remember(apps) {
        apps.firstOrNull {
            it.label.contains("高德") ||
                it.packageName.contains("automap") ||
                it.packageName.contains("amap")
        }
    }

    CardSurface(modifier) {
        // 和媒体卡同高：左边大图标，右边上面歌名位、下面回家/去公司
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { navApp?.let { launchApp(context, it.packageName) } },
                contentAlignment = Alignment.Center
            ) {
                navApp?.let { AppIcon(it, size = 72.dp) }
            }
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = navApp?.label ?: "高德地图",
                    fontSize = 13.sp,
                    color = TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 12.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    MiniButton("回家") { openBydMap(context, "bydautomap://launch_go_home", navApp) }
                    MiniButton("去公司") { openBydMap(context, "bydautomap://launch_go_company", navApp) }
                }
            }
        }
    }
}

/** 车机自带高德定制版支持 bydautomap:// 协议，可直接发起回家/去公司导航 */
private fun openBydMap(context: Context, uri: String, navApp: AppEntry?) {
    val ok = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess
    if (!ok) {
        navApp?.let { launchApp(context, it.packageName) }
            ?: Toast.makeText(context, "未找到高德地图", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun MediaMiniCard(
    apps: List<AppEntry>,
    nowPlaying: NowPlaying,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val musicApp = remember(apps) {
        apps.firstOrNull {
            it.packageName.contains("music", ignoreCase = true) ||
                it.label.contains("音乐") ||
                it.label.contains("酷我") ||
                it.label.contains("酷狗")
        }
    }
    val title = when {
        nowPlaying.title.isNotEmpty() -> nowPlaying.title
        else -> "未在播放"
    }
    // 没有歌手信息就不显示第二行，去掉「点封面启动音乐」占位文案
    val subtitle = nowPlaying.artist

    // 默认封面用 QQ音乐 的 App 图标；能读到专辑图时优先显示专辑图
    val qqIcon = remember(context) {
        runCatching {
            context.packageManager
                .getApplicationIcon("com.tencent.qqmusiccar")
                .toBitmap(128, 128)
                .asImageBitmap()
        }.getOrNull()
    }

    CardSurface(modifier) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 封面：38dp 的 4 倍大小，左侧垂直居中
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(76.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1B2630))
                    .clickable {
                        musicApp?.let { launchApp(context, it.packageName) }
                    },
                contentAlignment = Alignment.Center
            ) {
                val artwork = nowPlaying.artwork
                when {
                    artwork != null -> Image(
                        bitmap = artwork.asImageBitmap(),
                        contentDescription = "专辑封面",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    qqIcon != null -> Image(
                        bitmap = qqIcon,
                        contentDescription = "QQ音乐",
                        modifier = Modifier.size(56.dp)
                    )
                    else -> Text("♪", fontSize = 34.sp, color = Accent)
                }
            }

            // 歌名 / 歌手：封面右侧、按钮上方
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 86.dp, end = 10.dp, top = 4.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        fontSize = 10.sp,
                        color = TextPrimary.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 上一首 / 播放暂停 / 下一首 / 词：紧挨着放在封面右侧底部
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 86.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaIconButton(Icons.Default.SkipPrevious, "上一首", onClick = onPrevious)
                MediaIconButton(
                    if (nowPlaying.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (nowPlaying.playing) "暂停" else "播放",
                    large = true,
                    onClick = onToggle
                )
                MediaIconButton(Icons.Default.SkipNext, "下一首", onClick = onNext)
                LyricsButton {
                    // 对应 QQ 音乐通知里的「词」按钮；通知监听没连上时提示重连，
                    // 连上了但没有「词」action（没在播放）才退回打开 QQ 音乐
                    when (MediaListenerService.toggleLyrics(context)) {
                        LyricToggle.OK -> Unit
                        LyricToggle.NOT_CONNECTED -> Toast.makeText(
                            context,
                            "通知使用权没连上，正在重连…",
                            Toast.LENGTH_SHORT
                        ).show()
                        LyricToggle.NO_ACTION ->
                            musicApp?.let { launchApp(context, it.packageName) }
                    }
                }
            }
        }
    }
}

@Composable
fun QuickAppsMiniCard(
    apps: List<AppEntry>,
    slots: List<String>,
    onLongPressSlot: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val byPkg = remember(apps) { apps.associateBy { it.packageName } }
    val fallback = remember(apps) { apps.take(3) }
    val display = remember(apps, slots) {
        (0 until 3).map { i ->
            slots.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { byPkg[it] }
                ?: fallback.getOrNull(i)
        }
    }

    CardSurface(modifier) {
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            display.forEachIndexed { index, app ->
                if (index > 0) Spacer(Modifier.width(16.dp))
                if (app != null) {
                    AppShortcut(
                        app = app,
                        onClick = { launchApp(context, app.packageName) },
                        onLongClick = { onLongPressSlot(index) }
                    )
                } else {
                    EmptyShortcut { onLongPressSlot(index) }
                }
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

/** 空位：长按/点击都打开应用选择器 */
@Composable
private fun EmptyShortcut(onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("+", fontSize = 18.sp, color = TextSecondary)
        }
        Spacer(Modifier.height(3.dp))
        Text("添加", fontSize = 9.sp, color = TextSecondary)
    }
}

@Composable
fun TireMiniCard(state: VehicleState, modifier: Modifier = Modifier) {
    val pressures = state.tirePressures
    val context = LocalContext.current

    CardSurface(modifier) {
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            // 车模竖放（车头朝上），保持原来的 62dp；单击进原车座椅通风/加热界面
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(62.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { launchSeatSettings(context) },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.car_model_top),
                    contentDescription = "车辆（点击打开座椅设置）",
                    modifier = Modifier
                        .width(112.dp)
                        .height(58.dp)
                        .graphicsLayer { rotationZ = 90f },
                    contentScale = ContentScale.Fit
                )
            }
            // 车头朝上：上左=左前(0)，上右=右前(1)，下左=左后(2)，下右=右后(3)
            TireValue(
                pressures.getOrElse(0) { 0f },
                Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 2.dp)
            )
            TireValue(
                pressures.getOrElse(1) { 0f },
                Modifier.align(Alignment.TopEnd).padding(end = 20.dp, top = 2.dp)
            )
            TireValue(
                pressures.getOrElse(2) { 0f },
                Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 2.dp)
            )
            TireValue(
                pressures.getOrElse(3) { 0f },
                Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 2.dp)
            )
        }
    }
}

@Composable
private fun TireValue(
    pressureKpa: Float,
    modifier: Modifier = Modifier
) {
    // 原车返回 kPa，正常区间按 220~280 kPa
    val normal = pressureKpa in 220f..280f
    Row(modifier = modifier, verticalAlignment = Alignment.Bottom) {
        Text(
            text = "%.0f".format(pressureKpa),
            fontSize = 14.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            color = if (normal) TextPrimary else Warning
        )
        Text(" kPa", fontSize = 8.sp, color = TextSecondary)
        if (!normal) {
            Text(" ⚠", fontSize = 8.sp, color = Warning)
        }
    }
}

/**
 * 车模按钮：原车桌面/迪友桌面那种「小车」图标，点击进车机设置。
 */
@Composable
fun CarSettingsButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .size(64.dp)
            .clip(shape)
            .background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_car_settings),
            contentDescription = "车辆设置",
            tint = TextPrimary,
            modifier = Modifier.width(34.dp).height(27.dp)
        )
    }
}


@Composable
fun SettingsMiniCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.07f), shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = "设置",
            tint = TextPrimary,
            modifier = Modifier.size(30.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text("设置", fontSize = 12.sp, color = TextSecondary)
    }
}

/** 桌面歌词开关，和上一首/下一首同尺寸 */
@Composable
private fun LyricsButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFF1B2630))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("词", fontSize = 13.sp, color = TextPrimary)
    }
}

/** 媒体控制按钮：圆形深色底 + 音乐 App 那套图标（上一首 / 播放暂停 / 下一首） */
@Composable
private fun MediaIconButton(
    icon: ImageVector,
    label: String,
    large: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(if (large) 34.dp else 30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFF1B2630))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = TextPrimary,
            modifier = Modifier.size(if (large) 20.dp else 17.dp)
        )
    }
}

@Composable
private fun MiniButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1B2630))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, fontSize = 10.sp, color = TextPrimary, maxLines = 1)
    }
}
