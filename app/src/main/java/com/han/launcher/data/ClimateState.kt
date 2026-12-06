package com.han.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 底栏空调面板的数据模型。
 *
 * 现在由 [MockClimateDataSource] 驱动：只改本地状态，不会碰车上的空调。
 * 后续接 BYD 空调服务时，新增一个实现 [ClimateDataSource] 的类，
 * 在 `LauncherApp` 里把 `climateSource` 换掉即可，UI 一行都不用改：
 *  - 读：车机回调（风量/温度/内外循环/风向变化）写回 [state]
 *  - 写：[setPower]、[setFanLevel] 等方法把用户操作下发给车机
 */
data class ClimateState(
    // 初值以车机最常见的默认状态为准：空调关闭、A/C 关闭、内循环。
    // 这些只是界面占位，启动过程中不会向车机下发任何指令；
    // 第一次轮询读回车机真实状态后会被覆盖。
    val powerOn: Boolean = false,
    val acOn: Boolean = false,
    val recirculate: Boolean = true,
    /** 风量 0..[MAX_FAN]，0 表示自然风/关闭 */
    val fanLevel: Int = 3,
    /**
     * 风向（BYD 原始值）：
     * 1 吹面 / 2 吹面+吹脚 / 3 吹脚 / 4 吹脚+除霜 / 5 除霜 / 6 面+脚+除霜 / 7 吹面+除霜
     */
    val windMode: Int = 1,
    /** 主驾温度，℃ */
    val driverTemp: Int = 27,
    /** 副驾温度，℃；总控时始终等于 [driverTemp] */
    val passengerTemp: Int = 27,
    /** false = 总控（两侧同步），true = 分控（两侧独立） */
    val dualZone: Boolean = false,
    /** 通风模式（长按 A/C 雪花进入，车机状态同步） */
    val ventMode: Boolean = false,
    /** 数据来源标记，方便界面上排查 */
    val source: String = "mock",
    /** 是否已经从车机成功读到过一次真实状态（读到之前禁止下发指令） */
    val synced: Boolean = false
) {
    companion object {
        const val MIN_TEMP = 16
        const val MAX_TEMP = 32
        const val MAX_FAN = 7
    }
}

interface ClimateDataSource {
    val state: StateFlow<ClimateState>

    fun start()
    fun stop()

    fun setPower(on: Boolean)
    fun setAc(on: Boolean)
    fun setVent(on: Boolean)
    /** 进自动模式（等同原车空调界面的「自动」） */
    fun setAuto()
    fun setRecirculate(on: Boolean)
    fun setFanLevel(level: Int)
    fun setDualZone(on: Boolean)
    fun setDriverTemp(temp: Int)
    fun setPassengerTemp(temp: Int)
}

/**
 * 统一处理边界与「总控时两侧同步」的基类。
 * 真实数据源只需要覆盖 [pushXxx] 之类的下发方法，或直接在
 * 回调里 `_state.update { ... }` 写真实值。
 */
abstract class BaseClimateDataSource : ClimateDataSource {

    protected val _state = MutableStateFlow(ClimateState())
    override val state: StateFlow<ClimateState> = _state.asStateFlow()

    override fun start() {}
    override fun stop() {}

    override fun setPower(on: Boolean) {
        _state.update { it.copy(powerOn = on) }
    }

    override fun setAc(on: Boolean) {
        _state.update { it.copy(acOn = on) }
    }

    override fun setVent(on: Boolean) {
        // 和车机一致：进通风会先打开空调总开关
        _state.update { if (on) it.copy(ventMode = true, powerOn = true) else it.copy(ventMode = false) }
    }

    override fun setAuto() {
        // 自动模式：总开关打开、退出通风，A/C 交给车机自动决定
        _state.update { it.copy(ventMode = false, powerOn = true, acOn = true) }
    }

    override fun setRecirculate(on: Boolean) {
        _state.update { it.copy(recirculate = on) }
    }

    override fun setFanLevel(level: Int) {
        _state.update { it.copy(fanLevel = level.coerceIn(0, ClimateState.MAX_FAN)) }
    }

    override fun setDualZone(on: Boolean) {
        _state.update {
            if (on) it.copy(dualZone = true)
            else it.copy(dualZone = false, passengerTemp = it.driverTemp)
        }
    }

    override fun setDriverTemp(temp: Int) {
        val t = temp.coerceIn(ClimateState.MIN_TEMP, ClimateState.MAX_TEMP)
        _state.update {
            if (it.dualZone) it.copy(driverTemp = t)
            else it.copy(driverTemp = t, passengerTemp = t)
        }
    }

    override fun setPassengerTemp(temp: Int) {
        val t = temp.coerceIn(ClimateState.MIN_TEMP, ClimateState.MAX_TEMP)
        _state.update {
            if (it.dualZone) it.copy(passengerTemp = t)
            else it.copy(passengerTemp = t, driverTemp = t)
        }
    }
}

/**
 * 假数据源：界面可以正常点，但不会影响车上空调。
 * 下一次上车实测时用它先验证布局，再换成 BYD 真实现。
 */
class MockClimateDataSource : BaseClimateDataSource()
