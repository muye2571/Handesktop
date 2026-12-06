package com.han.launcher.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 真实的车辆数据源：胎压 + 本次行程，来自 BYD 私有框架
 * （BYDAutoTyreDevice / BYDAutoInstrumentDevice）。
 * 读不到时保留 mock 数据，避免界面空白。
 */
class BydVehicleDataSource(
    context: Context,
    private val fallback: VehicleState = VehicleState()
) : VehicleDataSource {

    private val device = BydVehicleDevice(context)
    private val _state = MutableStateFlow(fallback)
    override val state: StateFlow<VehicleState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    // 本次行程本地计时：仪表时间有时只算行驶、不含等灯/怠速，会比实际小
    private var tripStartWall = 0L
    private var lastRefreshWall = 0L
    private var lastDeviceTripMin = -1
    private var lastTripKm = -1f

    // 发动机转速监听：getEngineSpeed() 实测原地发电时仍返回 8191，
    // 车况助手走 AbsBYDAutoEngineListener.onEngineSpeedChanged
    private var engineListener: BydEngineListener? = null
    @Volatile
    private var listenerRpm: Int? = null
    @Volatile
    private var listenerAt = 0L

    // 统计 / 车速 / 胎压监听：监听值 10 秒内有效，否则退回 getter 轮询
    private var statListener: BydStatisticListener? = null
    private var speedListener: BydSpeedListener? = null
    private var tyreListener: BydTyreListener? = null

    @Volatile private var statAt = 0L
    @Volatile private var speedAt = 0L
    @Volatile private var tyreAt = 0L
    @Volatile private var lSoc: Int? = null
    @Volatile private var lFuelPercent: Int? = null
    @Volatile private var lTripHours: Double? = null
    @Volatile private var lEvRange: Int? = null
    @Volatile private var lFuelRange: Int? = null
    @Volatile private var lSpeed: Int? = null
    private val lTyre = FloatArray(4) { -1f }
    private var lastEngineStateHex = ""

    val available: Boolean get() = device.available

    override fun start() {
        if (!device.available) return
        if (job?.isActive == true) return

        runCatching {
        engineListener = BydEngineListener(::onEngineSpeed).also {
            val ok = device.registerEngineListener(it)
            EngineDiagnostics.recordRegister(ok)
            Log.d(TAG, "注册发动机监听 -> $ok")
        }
        statListener = BydStatisticListener(
            onSoc = { v ->
                if (v in 0.0..100.0) {
                    lSoc = v.roundToInt()
                    statAt = System.currentTimeMillis()
                    _state.update { it.copy(socPercent = lSoc!!) }
                    Log.d(TAG, "监听 SOC=${lSoc}")
                }
            },
            onFuelPercent = { v ->
                if (v in 0..100) {
                    lFuelPercent = v
                    statAt = System.currentTimeMillis()
                    _state.update { it.copy(fuelPercent = v) }
                    Log.d(TAG, "监听 油量=$v%")
                }
            },
            onTripHours = { h ->
                if (h >= 0.0) {
                    lTripHours = h
                    statAt = System.currentTimeMillis()
                }
            },
            onEvRange = { km ->
                if (km in 0..2000) {
                    lEvRange = km
                    statAt = System.currentTimeMillis()
                    _state.update { it.copy(evRangeKm = km, rangeKm = km) }
                    Log.d(TAG, "监听 纯电续航=$km km")
                }
            },
            onFuelRange = { km ->
                if (km in 0..2000) {
                    lFuelRange = km
                    statAt = System.currentTimeMillis()
                    _state.update { it.copy(fuelRangeKm = km) }
                    Log.d(TAG, "监听 燃油续航=$km km")
                }
            }
        ).also {
            Log.d(TAG, "注册统计监听 -> ${device.registerStatisticListener(it)}")
        }
        speedListener = BydSpeedListener { v ->
            if (v in 0.0..300.0) {
                val last = lSpeed
                lSpeed = v.toInt()
                speedAt = System.currentTimeMillis()
                _state.update { it.copy(speedKmh = lSpeed!!) }
                if (last == null || kotlin.math.abs(last - lSpeed!!) >= 5) {
                    Log.d(TAG, "监听 车速=$lSpeed km/h")
                }
            }
        }.also {
            Log.d(TAG, "注册车速监听 -> ${device.registerSpeedListener(it)}")
        }
        tyreListener = BydTyreListener { pos, kpa ->
            // 车机回调的轮位映射还没确认（同一轮位会连续报不同值），
            // 先只记日志，胎压仍用 getter 轮询，避免界面被错误值覆盖
            Log.d(TAG, "监听 胎压[$pos]=$kpa kPa（仅日志，暂不采用）")
        }.also {
            Log.d(TAG, "注册胎压监听 -> ${device.registerTyreListener(it)}")
        }
        }.onFailure { Log.e(TAG, "注册监听失败，继续轮询", it) }

        job = scope.launch {
            // 刚启动时车机服务还没就绪，油量/续航这类 getter 前几轮常返回 null。
            // 先快速补几轮（0.6 秒），让界面立刻有数，再转常规频率。
            var warmup = 0
            while (isActive) {
                refresh()
                if (warmup < 8) {
                    warmup++
                    delay(600)
                    continue
                }
                // 监听有数据时降低轮询频率；完全没回调就保持 3 秒
                val live = System.currentTimeMillis() -
                    maxOf(statAt, speedAt, tyreAt, listenerAt) < 30_000
                delay(if (live) 10_000 else 3_000)
            }
        }
    }

    override fun stop() {
        engineListener?.let { device.unregisterEngineListener(it) }
        statListener?.let { device.unregisterStatisticListener(it) }
        speedListener?.let { device.unregisterSpeedListener(it) }
        tyreListener?.let { device.unregisterTyreListener(it) }
        engineListener = null
        statListener = null
        speedListener = null
        tyreListener = null
        job?.cancel()
        job = null
    }

    private fun onEngineSpeed(rpm: Int) {
        EngineDiagnostics.recordCallback(rpm)
        if (rpm in 1..8000) {
            listenerRpm = rpm
            listenerAt = System.currentTimeMillis()
            _state.update { it.copy(engineRpm = rpm) }
            android.util.Log.d(TAG, "发动机回调 rpm=$rpm")
        } else {
            android.util.Log.d(TAG, "发动机回调无效值 rpm=$rpm")
        }
    }

    private fun engineRpmFromListener(): Int? =
        listenerRpm.takeIf { it != null && System.currentTimeMillis() - listenerAt < 6000 }

    private fun refresh() {
        val now = System.currentTimeMillis()
        val statFresh = now - statAt < 10_000
        // 胎压监听暂不采用，始终轮询
        val tyreFresh = false
        val speedFresh = now - speedAt < 10_000

        val p = if (tyreFresh) {
            (0..3).map { lTyre[it].takeIf { v -> v >= 0f } }
        } else {
            listOf(
                device.tyrePressure(BydVehicleDevice.LEFT_FRONT),
                device.tyrePressure(BydVehicleDevice.RIGHT_FRONT),
                device.tyrePressure(BydVehicleDevice.LEFT_REAR),
                device.tyrePressure(BydVehicleDevice.RIGHT_REAR)
            ).map { kpa ->
                // BYD 返回的就是 kPa，界面原样显示（如 255 kPa）
                kpa?.toFloat()
            }
        }

        val km = device.journeyMileage()
        val hours = device.journeyTime()
            ?: (if (statFresh) lTripHours else device.drivingTimeHours())
        val deviceTripMinutes = hours?.let { (it * 60).roundToInt() }
        val tripMinutes = correctedTripMinutes(deviceTripMinutes, km)
        val soc = if (statFresh) lSoc else device.batteryPercent()
        val speed = if (speedFresh) lSpeed else device.currentSpeedKmh()
        val rawGetterRpm = device.engineSpeedRaw()
        EngineDiagnostics.recordGetter(rawGetterRpm)
        val getterRpm = rawGetterRpm?.takeIf { it in 0..8000 }
        val rpm = engineRpmFromListener() ?: getterRpm

        // 诊断：getEngineSpeed 被服务端限制返回 8191 时，看看原始状态 buffer 有没有转速
        val engineState = device.engineStateBuffer()
        EngineDiagnostics.recordState(engineState)
        val stateHex = engineState?.take(64)?.joinToString("") { "%02x".format(it) }.orEmpty()
        if (stateHex.isNotEmpty() && stateHex != lastEngineStateHex) {
            lastEngineStateHex = stateHex
            Log.d(TAG, "engineState(${engineState?.size}) $stateHex")
        }
        val evRange = if (statFresh) (lEvRange ?: device.evRangeKm()) else device.evRangeKm()
        val fuelRange = if (statFresh) (lFuelRange ?: device.fuelRangeKm()) else device.fuelRangeKm()
        val fuelPercent = if (statFresh) (lFuelPercent ?: device.fuelPercent()) else device.fuelPercent()
        // 优先用 getGearboxCode 的字符串（车况助手同款），失败再退回数字映射
        val gear = normalizeGear(device.gearCodeText()) ?: device.gearCode()?.let { code ->
            when (code) {
                1 -> "P"
                2 -> "R"
                3 -> "N"
                4 -> "D"
                5 -> "M"
                6 -> "S"
                else -> null
            }
        }
        val powerKw = device.enginePowerKw()

        _state.update { s ->
            s.copy(
                tirePressures = p.mapIndexed { i, v -> v ?: s.tirePressures.getOrElse(i) { 0f } },
                tripDistanceKm = km?.toFloat() ?: s.tripDistanceKm,
                tripMinutes = tripMinutes ?: s.tripMinutes,
                socPercent = soc ?: s.socPercent,
                speedKmh = speed ?: s.speedKmh,
                gear = gear ?: s.gear,
                // 转速为 0 视为发动机没介入
                engineRpm = rpm?.takeIf { it > 0 },
                evRangeKm = evRange,
                fuelRangeKm = fuelRange,
                fuelPercent = fuelPercent,
                // 总续航 = 纯电续航（原有逻辑）；功率来自 getEnginePower
                rangeKm = evRange ?: 0,
                powerKw = powerKw ?: 0,
                source = "byd"
            )
        }
        Log.d(
            TAG,
            "tyre=$p tripKm=$km tripH=$hours soc=$soc speed=$speed gear=$gear rpm=$rpm evRange=$evRange fuelRange=$fuelRange power=$powerKw"
        )
    }

    /**
     * 行程时间校正：
     *  - 仪表 getCurrentJourneyDriveTime 有时只统计行驶时间，等灯/怠速不计，会比实际小；
     *  - 这里用本地墙钟兜底，显示两者较大的那个；
     *  - 仪表行程归零（时间或里程明显回退）时开始新一段；
     *  - 进程长时间没刷新（车机休眠）时把那段时间跳过。
     */
    private fun correctedTripMinutes(deviceMin: Int?, km: Double?): Int? {
        if (deviceMin == null && km == null) return null
        val now = System.currentTimeMillis()
        if (lastRefreshWall > 0 && now - lastRefreshWall > 10 * 60_000L) {
            tripStartWall += now - lastRefreshWall
        }
        lastRefreshWall = now

        val kmF = km?.toFloat()
        val reset = (deviceMin != null && lastDeviceTripMin >= 0 && deviceMin + 2 < lastDeviceTripMin) ||
            (kmF != null && lastTripKm >= 0 && kmF + 0.5f < lastTripKm)
        if (tripStartWall <= 0L || reset) {
            tripStartWall = now - (deviceMin ?: 0).coerceAtLeast(0) * 60_000L
        } else if (deviceMin != null) {
            // 车机时间往前跳，说明本地起点落后，按车机修正
            val implied = now - deviceMin * 60_000L
            if (implied < tripStartWall - 60_000L) tripStartWall = implied
        }
        deviceMin?.let { lastDeviceTripMin = it }
        kmF?.let { lastTripKm = it }

        val wallMin = ((now - tripStartWall) / 60_000L).toInt().coerceAtLeast(0)
        return maxOf(deviceMin ?: 0, wallMin)
    }

    /** getGearboxCode 有的版本返回字母，有的返回数字，统一成 P/R/N/D/M/S */
    private fun normalizeGear(text: String?): String? {
        val t = text?.trim()?.uppercase() ?: return null
        if (t.length == 1 && t[0] in "PRNDMS") return t
        return when (t.toIntOrNull()) {
            1 -> "P"
            2 -> "R"
            3 -> "N"
            4 -> "D"
            5 -> "M"
            6 -> "S"
            else -> null
        }
    }

    companion object {
        private const val TAG = "HanBydVehicle"
    }
}
