package com.han.launcher.data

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
import kotlin.math.sin

/**
 * 桌面展示需要的车辆状态。
 * 真实实现会由 VehicleDataSource 的不同实现填充（ADB / 官方 SDK / OBD）。
 */
data class VehicleState(
    val socPercent: Int = 0,
    val rangeKm: Int = 0,
    /** 纯电续航（km） */
    val evRangeKm: Int? = null,
    /** 燃油续航（km），总续航 = 纯电 + 燃油 */
    val fuelRangeKm: Int? = null,
    /** 油量百分比 0-100 */
    val fuelPercent: Int? = null,
    val gear: String = "P",
    val speedKmh: Int = 0,
    val powerKw: Int = 0,
    /** 发动机转速（rpm），发动机没介入时为 null */
    val engineRpm: Int? = null,
    val tirePressures: List<Float> = listOf(0f, 0f, 0f, 0f),
    val charging: Boolean = false,
    val doorsOpen: Boolean = false,
    val tripMinutes: Int = 0,
    val tripDistanceKm: Float = 0f,
    val source: String = "mock"
)

interface VehicleDataSource {
    val state: StateFlow<VehicleState>
    fun start()
    fun stop()
}

/**
 * 假数据源：先让 UI 和桌面逻辑跑起来，后续替换成真实数据源即可。
 */
class MockVehicleDataSource : VehicleDataSource {

    private val _state = MutableStateFlow(
        VehicleState(
            socPercent = 72,
            rangeKm = 436,
            evRangeKm = 436,
            fuelRangeKm = 180,
            fuelPercent = 45,
            gear = "P",
            speedKmh = 0,
            powerKw = 0,
            tirePressures = listOf(240f, 240f, 190f, 250f),
            charging = false,
            doorsOpen = false,
            tripMinutes = 42,
            tripDistanceKm = 18.6f,
            source = "mock"
        )
    )

    override val state: StateFlow<VehicleState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000)
                tick++
                _state.update {
                    it.copy(powerKw = (sin(tick / 6.0) * 8).toInt())
                }
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
    }
}
