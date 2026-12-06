package com.han.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.han.launcher.data.AppEntry
import com.han.launcher.ui.components.AppIcon
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary

/** 长按「常用应用」后弹出的应用选择器 */
@Composable
fun AppPickerDialog(
    apps: List<AppEntry>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择常用应用", color = TextPrimary, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                Text("长按常用应用图标可以随时换回来", fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(10.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(apps, key = { it.packageName }) { app ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.05f))
                                .clickable { onPick(app.packageName) }
                                .padding(vertical = 8.dp, horizontal = 4.dp)
                        ) {
                            AppIcon(app, size = 40.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = app.label,
                                fontSize = 10.sp,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
