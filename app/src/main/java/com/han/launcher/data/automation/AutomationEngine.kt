package com.han.launcher.data.automation

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import com.han.launcher.data.ClimateDataSource
import com.han.launcher.data.SystemStatus
import com.han.launcher.data.SystemStatusRepository
import com.han.launcher.data.VehicleDataSource
import com.han.launcher.data.VehicleState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 自动化规则引擎（WHEN → THEN）。
 *
 * 车辆数据仍然是 3 秒轮询，但规则判断都是「边沿触发」：
 * 例如电量从 21% 掉到 20% 才触发一次，不会每 3 秒重复执行。
 */
class AutomationEngine(
    context: Context,
    private val vehicle: VehicleDataSource,
    private val climate: ClimateDataSource,
    private val status: SystemStatusRepository
) {

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private var lastGear: String? = null
    private var lastSoc: Int? = null
    private var lastCharging: Boolean? = null
    private var lastTemp: Int? = null
    private val firedTimeRules = mutableSetOf<String>()
    private val runCounts = mutableMapOf<String, Int>()
    private var runDate = LocalDate.now().toString()

    @Volatile
    private var latestVehicle: VehicleState? = null
    @Volatile
    private var latestStatus: SystemStatus? = null

    fun start() {
        if (job?.isActive == true) return
        AutomationStore.init(app)
        job = scope.launch {
            coroutineScope {
                // 先开始收集车辆状态，BOOT 规则触发时才能判断附加条件
                launch { vehicle.state.collect(::onVehicle) }
                launch { status.state.collect(::onStatus) }
                launch {
                    while (isActive) {
                        onClock()
                        delay(15_000)
                    }
                }
                launch {
                    // 等车机启动稳定、桌面进入前台后再执行「桌面启动」规则
                    delay(3500)
                    fire(AutomationTrigger.BOOT)
                }
            }
        }
        Log.d(TAG, "规则引擎已启动")
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** 设置页「立即执行」用 */
    fun runNow(rule: AutomationRule) {
        run(rule, manual = true)
    }

    private fun onVehicle(s: VehicleState) {
        latestVehicle = s
        val gear = s.gear.trim().uppercase()
        val prevGear = lastGear
        if (prevGear != null && gear == "D" && prevGear != "D") {
            fire(AutomationTrigger.GEAR_D)
        }
        lastGear = gear

        val soc = s.socPercent
        val prevSoc = lastSoc
        if (prevSoc != null && soc in 1..100) {
            fire(AutomationTrigger.SOC_BELOW) { rule ->
                prevSoc > rule.threshold && soc <= rule.threshold
            }
        }
        lastSoc = soc

        val prevCharging = lastCharging
        if (prevCharging != null && s.charging && !prevCharging) {
            fire(AutomationTrigger.CHARGING_START)
        }
        lastCharging = s.charging
    }

    private fun onStatus(s: SystemStatus) {
        latestStatus = s
        val temp = s.inCarTempC ?: return
        val prev = lastTemp
        if (prev != null) {
            fire(AutomationTrigger.TEMP_ABOVE) { rule ->
                prev < rule.threshold && temp >= rule.threshold
            }
            fire(AutomationTrigger.TEMP_BELOW) { rule ->
                prev > rule.threshold && temp <= rule.threshold
            }
        }
        lastTemp = temp
    }

    private fun onClock() {
        resetIfNewDay()
        val now = LocalDateTime.now()
        val date = now.toLocalDate().toString()
        AutomationStore.rules.value
            .filter {
                it.enabled &&
                    it.trigger == AutomationTrigger.TIME_DAILY &&
                    it.hour == now.hour && it.minute == now.minute
            }
            .forEach { rule ->
                if (firedTimeRules.add("${rule.id}@$date")) run(rule)
            }
    }

    private fun fire(
        trigger: AutomationTrigger,
        filter: (AutomationRule) -> Boolean = { true }
    ) {
        resetIfNewDay()
        AutomationStore.rules.value.forEach { rule ->
            if (!rule.enabled || rule.trigger != trigger || !filter(rule)) return@forEach
            if (!conditionMatches(rule)) {
                Log.d(TAG, "条件不满足，跳过: ${rule.name} / ${rule.conditionText()}")
                return@forEach
            }
            val used = runCounts[rule.id] ?: 0
            if (rule.dailyLimit > 0 && used >= rule.dailyLimit) {
                Log.d(TAG, "今日次数已用完，跳过: ${rule.name} ($used/${rule.dailyLimit})")
                return@forEach
            }
            run(rule)
            runCounts[rule.id] = used + 1
        }
    }

    private fun resetIfNewDay() {
        val today = LocalDate.now().toString()
        if (today != runDate) {
            runDate = today
            runCounts.clear()
            firedTimeRules.clear()
        }
    }

    /** 附加条件（AND）：用当前车辆/环境状态判断 */
    private fun conditionMatches(rule: AutomationRule): Boolean {
        val v = latestVehicle
        val s = latestStatus
        return when (rule.condition) {
            AutomationCondition.NONE -> true
            AutomationCondition.GEAR_D -> v?.gear?.equals("D", true) == true
            AutomationCondition.GEAR_P -> v?.gear?.equals("P", true) == true
            AutomationCondition.GEAR_R -> v?.gear?.equals("R", true) == true
            AutomationCondition.GEAR_N -> v?.gear?.equals("N", true) == true
            AutomationCondition.SOC_BELOW ->
                v != null && v.socPercent in 1..100 && v.socPercent <= rule.conditionValue
            AutomationCondition.SOC_ABOVE ->
                v != null && v.socPercent >= rule.conditionValue
            AutomationCondition.FUEL_BELOW ->
                v?.fuelPercent?.let { it <= rule.conditionValue } == true
            AutomationCondition.FUEL_ABOVE ->
                v?.fuelPercent?.let { it >= rule.conditionValue } == true
            AutomationCondition.SPEED_ABOVE -> v?.speedKmh?.let { it >= rule.conditionValue } == true
            AutomationCondition.SPEED_BELOW -> v?.speedKmh?.let { it <= rule.conditionValue } == true
            AutomationCondition.TEMP_ABOVE ->
                s?.inCarTempC?.let { it >= rule.conditionValue } == true
            AutomationCondition.TEMP_BELOW ->
                s?.inCarTempC?.let { it <= rule.conditionValue } == true
            AutomationCondition.CHARGING -> v?.charging == true
            AutomationCondition.NOT_CHARGING -> v?.charging == false
        }
    }

    private fun run(rule: AutomationRule, manual: Boolean = false) {
        Log.d(
            TAG,
            "执行规则${if (manual) "（手动）" else ""}: ${rule.name} / " +
                "${rule.triggerText()} → ${rule.delayText()}${rule.actionText()}"
        )
        scope.launch(Dispatchers.Main) {
            if (rule.delaySeconds > 0) delay(rule.delaySeconds * 1000L)
            val ok = when (rule.action) {
                AutomationAction.LAUNCH_APP -> launchApp(rule.packageName)
                AutomationAction.AC_ON -> {
                    climate.setPower(true); true
                }
                AutomationAction.AC_OFF -> {
                    climate.setPower(false); true
                }
                AutomationAction.NAV_HOME -> openBydMap("bydautomap://launch_go_home")
                AutomationAction.NAV_COMPANY -> openBydMap("bydautomap://launch_go_company")
                AutomationAction.TOAST -> {
                    Toast.makeText(
                        app,
                        rule.toastText.ifBlank { rule.name },
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
            }
            val prefix = if (manual) "手动" else "自动"
            AutomationLog.add(
                app,
                rule.name,
                "$prefix ${rule.triggerText()} → ${if (ok) "成功" else "失败"}"
            )
        }
    }

    /** 车机自带高德定制版支持 bydautomap:// 协议 */
    private fun openBydMap(uri: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { app.startActivity(intent) }.isSuccess) return true

        val nav = app.packageManager.getLaunchIntentForPackage("com.byd.automap")
            ?: app.packageManager.getLaunchIntentForPackage("com.autonavi.amapauto")
            ?: return false
        nav.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { app.startActivity(nav) }.isSuccess
    }

    private fun launchApp(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        val intent = app.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            Log.w(TAG, "应用未安装或没有启动页: $pkg")
            return false
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { app.startActivity(intent) }
            .onFailure { Log.w(TAG, "启动失败 $pkg: ${it.message}") }
            .isSuccess
    }

    companion object {
        private const val TAG = "HanAutomation"
    }
}
