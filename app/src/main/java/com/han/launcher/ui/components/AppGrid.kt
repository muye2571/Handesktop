package com.han.launcher.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.han.launcher.data.AppEntry
import com.han.launcher.ui.theme.CardBg
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary

@Composable
fun AppGridPanel(apps: List<AppEntry>, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)

    Column(
        modifier = modifier
            .shadow(elevation = 18.dp, shape = shape, clip = false)
            .clip(shape)
            .background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .padding(horizontal = 28.dp, vertical = 22.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(
                    text = "全部应用",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "共 ${apps.size} 个应用",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.weight(1f))
            Text("点击图标启动", fontSize = 11.sp, color = TextSecondary)
        }

        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.08f))
        )
        Spacer(Modifier.height(16.dp))

        if (apps.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在读取应用…", color = TextSecondary, fontSize = 13.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(7),
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(apps, key = { it.packageName }) { app ->
                    AppGridItem(app)
                }
            }
        }
    }
}

@Composable
private fun AppGridItem(app: AppEntry) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(16.dp)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.045f))
            .clickable { launchApp(context, app.packageName) }
            .padding(vertical = 14.dp, horizontal = 6.dp)
    ) {
        AppIcon(app, size = 60.dp)
        Spacer(Modifier.height(9.dp))
        Text(
            text = app.label,
            fontSize = 12.sp,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
