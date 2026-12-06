package com.han.launcher.data.automation

import org.json.JSONObject
import java.util.UUID

/** 触发条件类型，参考 BYDMate 的 WHEN → THEN 规则模型 */
enum class AutomationTrigger(val label: String) {
    BOOT("桌面启动后"),
    GEAR_D("挂入 D 档"),
    CHARGING_START("开始充电"),
    SOC_BELOW("电量低于"),
    TEMP_ABOVE("车内温度高于"),
    TEMP_BELOW("车内温度低于"),
    TIME_DAILY("每天定时")
}

/** 动作类型：第一版只做安全、常用的几个 */
enum class AutomationAction(val label: String) {
    LAUNCH_APP("启动应用"),
    AC_ON("打开空调"),
    AC_OFF("关闭空调"),
    NAV_HOME("导航回家"),
    NAV_COMPANY("导航去公司"),
    TOAST("显示提示")
}

/** 附加条件：触发时再判断一次，等价于 BYDMate 的 AND */
enum class AutomationCondition(val label: String) {
    NONE("无附加条件"),
    GEAR_D("当前 D 档"),
    GEAR_P("当前 P 档"),
    GEAR_R("当前 R 档"),
    GEAR_N("当前 N 档"),
    SOC_BELOW("电量低于"),
    SOC_ABOVE("电量高于"),
    FUEL_BELOW("油量低于"),
    FUEL_ABOVE("油量高于"),
    SPEED_ABOVE("车速高于"),
    SPEED_BELOW("车速低于"),
    TEMP_ABOVE("车内温度高于"),
    TEMP_BELOW("车内温度低于"),
    CHARGING("正在充电"),
    NOT_CHARGING("未在充电")
}

data class AutomationRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val enabled: Boolean = true,
    val trigger: AutomationTrigger = AutomationTrigger.BOOT,
    /** 电量 / 温度阈值 */
    val threshold: Int = 20,
    val hour: Int = 8,
    val minute: Int = 0,
    val action: AutomationAction = AutomationAction.LAUNCH_APP,
    val packageName: String = "",
    val toastText: String = "",
    /** 触发后延迟多少秒再执行 */
    val delaySeconds: Int = 0,
    /** 附加条件（AND） */
    val condition: AutomationCondition = AutomationCondition.NONE,
    val conditionValue: Int = 20,
    /** 每天最多自动执行次数，0 = 不限 */
    val dailyLimit: Int = 0
) {
    fun triggerText(): String = when (trigger) {
        AutomationTrigger.BOOT -> "桌面启动后"
        AutomationTrigger.GEAR_D -> "挂入 D 档时"
        AutomationTrigger.CHARGING_START -> "开始充电时"
        AutomationTrigger.SOC_BELOW -> "电量 ≤ $threshold%"
        AutomationTrigger.TEMP_ABOVE -> "车内温度 ≥ $threshold°C"
        AutomationTrigger.TEMP_BELOW -> "车内温度 ≤ $threshold°C"
        AutomationTrigger.TIME_DAILY -> "每天 %02d:%02d".format(hour, minute)
    }

    fun delayText(): String = if (delaySeconds > 0) "延迟 ${delaySeconds}s " else ""

    fun conditionText(): String = when (condition) {
        AutomationCondition.NONE -> ""
        AutomationCondition.GEAR_D -> "当前在 D 档"
        AutomationCondition.GEAR_P -> "当前在 P 档"
        AutomationCondition.GEAR_R -> "当前在 R 档"
        AutomationCondition.GEAR_N -> "当前在 N 档"
        AutomationCondition.SOC_BELOW -> "电量 ≤ $conditionValue%"
        AutomationCondition.SOC_ABOVE -> "电量 ≥ $conditionValue%"
        AutomationCondition.FUEL_BELOW -> "油量 ≤ $conditionValue%"
        AutomationCondition.FUEL_ABOVE -> "油量 ≥ $conditionValue%"
        AutomationCondition.SPEED_ABOVE -> "车速 ≥ $conditionValue km/h"
        AutomationCondition.SPEED_BELOW -> "车速 ≤ $conditionValue km/h"
        AutomationCondition.TEMP_ABOVE -> "车内温度 ≥ $conditionValue°C"
        AutomationCondition.TEMP_BELOW -> "车内温度 ≤ $conditionValue°C"
        AutomationCondition.CHARGING -> "正在充电"
        AutomationCondition.NOT_CHARGING -> "未在充电"
    }

    fun limitText(): String = if (dailyLimit > 0) "每天≤${dailyLimit}次 " else ""

    fun summary(appLabel: String? = null): String = buildString {
        append("当 ${triggerText()}")
        if (condition != AutomationCondition.NONE) append("，且 ${conditionText()}")
        append(" → ${limitText()}${delayText()}${actionText(appLabel)}")
    }

    fun actionText(appLabel: String? = null): String = when (action) {
        AutomationAction.LAUNCH_APP -> "启动 ${appLabel ?: packageName.ifBlank { "应用" }}"
        AutomationAction.AC_ON -> "打开空调"
        AutomationAction.AC_OFF -> "关闭空调"
        AutomationAction.NAV_HOME -> "导航回家"
        AutomationAction.NAV_COMPANY -> "导航去公司"
        AutomationAction.TOAST -> "提示「$toastText」"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("enabled", enabled)
        put("trigger", trigger.name)
        put("threshold", threshold)
        put("hour", hour)
        put("minute", minute)
        put("action", action.name)
        put("packageName", packageName)
        put("toastText", toastText)
        put("delaySeconds", delaySeconds)
        put("condition", condition.name)
        put("conditionValue", conditionValue)
        put("dailyLimit", dailyLimit)
    }

    companion object {
        fun fromJson(o: JSONObject): AutomationRule? = runCatching {
            AutomationRule(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = o.optString("name", "未命名规则"),
                enabled = o.optBoolean("enabled", true),
                trigger = AutomationTrigger.valueOf(o.getString("trigger")),
                threshold = o.optInt("threshold", 20),
                hour = o.optInt("hour", 8).coerceIn(0, 23),
                minute = o.optInt("minute", 0).coerceIn(0, 59),
                action = AutomationAction.valueOf(o.getString("action")),
                packageName = o.optString("packageName", ""),
                toastText = o.optString("toastText", ""),
                delaySeconds = o.optInt("delaySeconds", 0).coerceIn(0, 120),
                condition = runCatching {
                    AutomationCondition.valueOf(o.optString("condition", "NONE"))
                }.getOrDefault(AutomationCondition.NONE),
                conditionValue = o.optInt("conditionValue", 20),
                dailyLimit = o.optInt("dailyLimit", 0).coerceIn(0, 99)
            )
        }.getOrNull()
    }
}
