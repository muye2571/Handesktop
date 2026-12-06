package com.han.launcher.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.han.launcher.LauncherApp
import com.han.launcher.data.AppEntry
import com.han.launcher.data.automation.AutomationAction
import com.han.launcher.data.automation.AutomationCondition
import com.han.launcher.data.automation.AutomationLog
import com.han.launcher.data.automation.AutomationRule
import com.han.launcher.data.automation.AutomationStore
import com.han.launcher.data.automation.AutomationTrigger
import com.han.launcher.ui.theme.Accent
import com.han.launcher.ui.theme.TextPrimary
import com.han.launcher.ui.theme.TextSecondary
import com.han.launcher.ui.theme.Warning

private const val QQ_MUSIC_PKG = "com.tencent.qqmusiccar"

/** 设置 → 自动化：WHEN → THEN 规则列表 */
@Composable
fun AutomationDialog(apps: List<AppEntry>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AutomationStore.init(context)
    AutomationLog.init(context)
    val rules by AutomationStore.rules.collectAsState()
    val logs by AutomationLog.entries.collectAsState()
    var editor by remember { mutableStateOf<AutomationRule?>(null) }
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    val engine = (context.applicationContext as LauncherApp).automationEngine

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .width(820.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xE8101820))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                .padding(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("自动化", fontSize = 20.sp, color = TextPrimary)
                    Text(
                        "条件满足时自动执行动作，和 BYDMate 的 WHEN → THEN 一样",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Text(
                        "共 ${rules.size} 条 · 启用 ${rules.count { it.enabled }} 条",
                        fontSize = 10.sp,
                        color = Accent
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "关闭",
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 推荐：开机拉起 QQ 音乐，让媒体卡更早拿到歌名
            if (apps.any { it.packageName == QQ_MUSIC_PKG } && !AutomationStore.hasBootLaunch(QQ_MUSIC_PKG)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent.copy(alpha = 0.10f))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("推荐规则", fontSize = 10.sp, color = Accent)
                        Text("桌面启动后自动打开 QQ 音乐", fontSize = 13.sp, color = TextPrimary)
                        Text(
                            "让媒体卡更早读到歌名，避免显示不及时",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                    TextButtonSmall("添加") {
                        AutomationStore.upsert(
                            context,
                            AutomationRule(
                                name = "启动 QQ 音乐",
                                trigger = AutomationTrigger.BOOT,
                                action = AutomationAction.LAUNCH_APP,
                                packageName = QQ_MUSIC_PKG
                            )
                        )
                        Toast.makeText(context, "已添加，下次桌面启动生效", Toast.LENGTH_SHORT).show()
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 330.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (rules.isEmpty()) {
                    item {
                        Text(
                            "还没有规则。点下面的「新建规则」，例如：电量 ≤ 20% 时打开空调。",
                            fontSize = 11.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    }
                }
                items(rules, key = { it.id }) { rule ->
                    RuleRow(
                        rule = rule,
                        actionLabel = labels[rule.packageName],
                        onEdit = { editor = rule },
                        onToggle = { AutomationStore.setEnabled(context, rule.id, it) },
                        onRun = { engine.runNow(rule) },
                        onDelete = { AutomationStore.delete(context, rule.id) }
                    )
                }
            }

            if (logs.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("最近执行", fontSize = 10.sp, color = TextSecondary)
                logs.take(3).forEach { e ->
                    Text(
                        "%s  %s · %s".format(
                            java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA)
                                .format(java.util.Date(e.at)),
                            e.ruleName,
                            e.detail
                        ),
                        fontSize = 10.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButtonSmall("＋ 新建规则") { editor = newRule() }
                Spacer(Modifier.weight(1f))
                Text(
                    "规则存在本机；车机休眠时，定时规则不会补跑",
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }
        }
    }

    editor?.let { initial ->
        RuleEditorDialog(
            initial = initial,
            apps = apps,
            isNew = rules.none { it.id == initial.id },
            onDismiss = { editor = null },
            onSave = { rule ->
                AutomationStore.upsert(context, rule)
                editor = null
            },
            onRun = { rule ->
                AutomationStore.upsert(context, rule)
                engine.runNow(rule)
            }
        )
    }
}

@Composable
private fun RuleRow(
    rule: AutomationRule,
    actionLabel: String?,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onRun: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable(onClick = onEdit)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Accent.copy(alpha = if (rule.enabled) 0.14f else 0.06f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                triggerIcon(rule.trigger),
                fontSize = 12.sp,
                color = if (rule.enabled) Accent else TextSecondary
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                rule.name,
                fontSize = 13.sp,
                color = if (rule.enabled) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                rule.summary(actionLabel),
                fontSize = 10.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButtonSmall("执行", color = TextSecondary, onClick = onRun)
        TextButtonSmall("删除", color = Warning, onClick = onDelete)
        Spacer(Modifier.width(4.dp))
        Switch(checked = rule.enabled, onCheckedChange = onToggle)
    }
}

private fun newRule() = AutomationRule(name = "新规则")

private fun triggerIcon(trigger: AutomationTrigger): String = when (trigger) {
    AutomationTrigger.BOOT -> "▶"
    AutomationTrigger.GEAR_D -> "D"
    AutomationTrigger.CHARGING_START -> "⚡"
    AutomationTrigger.SOC_BELOW -> "🔋"
    AutomationTrigger.TEMP_ABOVE, AutomationTrigger.TEMP_BELOW -> "🌡"
    AutomationTrigger.TIME_DAILY -> "⏰"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditorDialog(
    initial: AutomationRule,
    apps: List<AppEntry>,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (AutomationRule) -> Unit,
    onRun: (AutomationRule) -> Unit
) {
    val context = LocalContext.current
    var name by remember(initial.id) { mutableStateOf(if (isNew) "" else initial.name) }
    var trigger by remember(initial.id) { mutableStateOf(initial.trigger) }
    var condition by remember(initial.id) { mutableStateOf(initial.condition) }
    var conditionValue by remember(initial.id) { mutableStateOf(initial.conditionValue.toString()) }
    var dailyLimit by remember(initial.id) { mutableStateOf(initial.dailyLimit.toString()) }
    var action by remember(initial.id) { mutableStateOf(initial.action) }
    var threshold by remember(initial.id) { mutableStateOf(initial.threshold.toString()) }
    var hour by remember(initial.id) { mutableStateOf(initial.hour.toString().padStart(2, '0')) }
    var minute by remember(initial.id) { mutableStateOf(initial.minute.toString().padStart(2, '0')) }
    var pkg by remember(initial.id) { mutableStateOf(initial.packageName) }
    var toastText by remember(initial.id) { mutableStateOf(initial.toastText) }
    var delayText by remember(initial.id) { mutableStateOf(initial.delaySeconds.toString()) }
    var appMenu by remember { mutableStateOf(false) }

    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    val selectedLabel = labels[pkg] ?: pkg

    fun build(): AutomationRule? {
        val th = threshold.toIntOrNull() ?: return null
        val h = hour.toIntOrNull()?.coerceIn(0, 23) ?: 8
        val m = minute.toIntOrNull()?.coerceIn(0, 59) ?: 0
        if (action == AutomationAction.LAUNCH_APP && pkg.isBlank()) return null
        val autoName = when (action) {
            AutomationAction.LAUNCH_APP -> "启动 ${labels[pkg] ?: "应用"}"
            AutomationAction.AC_ON -> "打开空调"
            AutomationAction.AC_OFF -> "关闭空调"
            AutomationAction.NAV_HOME -> "导航回家"
            AutomationAction.NAV_COMPANY -> "导航去公司"
            AutomationAction.TOAST -> "提示"
        }
        return initial.copy(
            name = name.ifBlank { autoName },
            trigger = trigger,
            threshold = th,
            hour = h,
            minute = m,
            action = action,
            packageName = pkg,
            toastText = toastText,
            delaySeconds = delayText.toIntOrNull()?.coerceIn(0, 120) ?: 0,
            condition = condition,
            conditionValue = conditionValue.toIntOrNull() ?: 20,
            dailyLimit = dailyLimit.toIntOrNull()?.coerceIn(0, 99) ?: 0
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141C24),
        title = {
            Text(
                if (isNew) "新建规则" else "编辑规则",
                color = TextPrimary,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("规则名称（可留空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("当（触发条件）", fontSize = 12.sp, color = TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutomationTrigger.entries.forEach { t ->
                        SelectChip(t.label, trigger == t) { trigger = t }
                    }
                }

                when (trigger) {
                    AutomationTrigger.SOC_BELOW -> NumberRow("电量阈值", threshold, "%") { threshold = it }
                    AutomationTrigger.TEMP_ABOVE, AutomationTrigger.TEMP_BELOW ->
                        NumberRow("温度阈值", threshold, "°C") { threshold = it }
                    AutomationTrigger.TIME_DAILY -> Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = hour,
                            onValueChange = { if (it.length <= 2) hour = it.filter { c -> c.isDigit() } },
                            label = { Text("时") },
                            singleLine = true,
                            modifier = Modifier.width(110.dp)
                        )
                        OutlinedTextField(
                            value = minute,
                            onValueChange = { if (it.length <= 2) minute = it.filter { c -> c.isDigit() } },
                            label = { Text("分") },
                            singleLine = true,
                            modifier = Modifier.width(110.dp)
                        )
                    }
                    else -> Unit
                }

                Text("附加条件（可选，AND）", fontSize = 12.sp, color = TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutomationCondition.entries.forEach { c ->
                        SelectChip(c.label, condition == c) { condition = c }
                    }
                }
                when (condition) {
                    AutomationCondition.SOC_BELOW, AutomationCondition.SOC_ABOVE,
                    AutomationCondition.FUEL_BELOW, AutomationCondition.FUEL_ABOVE ->
                        NumberRow("条件阈值", conditionValue, "%") { conditionValue = it }
                    AutomationCondition.TEMP_ABOVE, AutomationCondition.TEMP_BELOW ->
                        NumberRow("条件阈值", conditionValue, "°C") { conditionValue = it }
                    AutomationCondition.SPEED_ABOVE, AutomationCondition.SPEED_BELOW ->
                        NumberRow("条件阈值", conditionValue, "km/h") { conditionValue = it }
                    else -> Unit
                }

                Text("则（执行动作）", fontSize = 12.sp, color = TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AutomationAction.entries.forEach { a ->
                        SelectChip(a.label, action == a) { action = a }
                    }
                }

                when (action) {
                    AutomationAction.LAUNCH_APP -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            selectedLabel.ifBlank { "未选择应用" },
                            fontSize = 12.sp,
                            color = if (pkg.isBlank()) Warning else TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box {
                            TextButtonSmall("选择应用") { appMenu = true }
                            DropdownMenu(
                                expanded = appMenu,
                                onDismissRequest = { appMenu = false }
                            ) {
                                apps.sortedBy { it.label }.forEach { app ->
                                    DropdownMenuItem(
                                        text = { Text(app.label, fontSize = 12.sp) },
                                        onClick = {
                                            pkg = app.packageName
                                            appMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                    AutomationAction.TOAST -> OutlinedTextField(
                        value = toastText,
                        onValueChange = { toastText = it },
                        label = { Text("提示文字") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    else -> Unit
                }

                NumberRow("延迟执行（0 = 立即）", delayText, "秒") { delayText = it }
                NumberRow("每天最多执行（0 = 不限）", dailyLimit, "次") { dailyLimit = it }
            }
        },
        confirmButton = {
            Row {
                if (!isNew) {
                    TextButton(onClick = {
                        val rule = build()
                        if (rule == null) {
                            Toast.makeText(context, "请补全规则参数", Toast.LENGTH_SHORT).show()
                        } else {
                            onRun(rule)
                        }
                    }) { Text("保存并执行", color = TextSecondary) }
                }
                TextButton(onClick = {
                    val rule = build()
                    if (rule == null) {
                        Toast.makeText(context, "启动应用要先选择一个应用", Toast.LENGTH_SHORT).show()
                    } else {
                        onSave(rule)
                    }
                }) { Text("保存", color = Accent) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = TextSecondary) }
        }
    )
}

@Composable
private fun NumberRow(label: String, value: String, unit: String, onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = { if (it.length <= 3) onChange(it.filter { c -> c.isDigit() }) },
            label = { Text(label) },
            suffix = { Text(unit) },
            singleLine = true,
            modifier = Modifier.width(170.dp)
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

@Composable
private fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 11.sp,
        color = if (selected) Color(0xFF04231F) else TextPrimary,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Accent else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
