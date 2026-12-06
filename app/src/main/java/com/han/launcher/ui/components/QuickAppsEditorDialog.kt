package com.han.launcher.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.han.launcher.data.AppEntry
import com.han.launcher.data.QuickAppsPrefs
import com.han.launcher.ui.theme.Accent
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary
import com.han.launcher.ui.theme.Warning

/** 软件管家「常用应用」编辑：最多 7 个，点已选可移除，点下方应用可添加 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickAppsEditorDialog(
    apps: List<AppEntry>,
    current: List<String>,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val byPkg = remember(apps) { apps.associateBy { it.packageName } }
    var selected by remember {
        mutableStateOf(
            current.mapNotNull { byPkg[it] }
                .distinctBy { it.packageName }
                .take(QuickAppsPrefs.SLOTS)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141C24),
        title = {
            Text(
                "常用应用（${selected.size}/${QuickAppsPrefs.SLOTS}）",
                color = TextPrimary,
                fontSize = 17.sp
            )
        },
        text = {
            Column(modifier = Modifier.height(460.dp)) {
                Text(
                    "桌面固定显示前 3 个；这里最多选 7 个，正好占满软件管家上面一行",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))

                if (selected.isEmpty()) {
                    Text("还没有选择，点下面的应用添加", fontSize = 11.sp, color = Warning)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        selected.forEach { app ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        selected = selected.filterNot {
                                            it.packageName == app.packageName
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                AppIcon(app, size = 22.dp)
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    app.label,
                                    fontSize = 10.sp,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.size(4.dp))
                                Text("×", fontSize = 12.sp, color = Warning)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("全部应用（点一下添加）", fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))

                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        apps.filterNot { a ->
                            selected.any { it.packageName == a.packageName }
                        },
                        key = { it.packageName }
                    ) { app ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .clickable {
                                    if (selected.size < QuickAppsPrefs.SLOTS) {
                                        selected = selected + app
                                    }
                                }
                                .padding(vertical = 7.dp, horizontal = 4.dp)
                        ) {
                            AppIcon(app, size = 36.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                app.label,
                                fontSize = 9.sp,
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
            TextButton(onClick = {
                onSave(selected.map { it.packageName })
            }) { Text("保存", color = Accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = TextSecondary) }
        }
    )
}
