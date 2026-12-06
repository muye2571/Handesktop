package com.han.launcher.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 真实的 BYD 空调数据源：通过 [BydAcDevice] 反射读写车机空调。
 * 轮询周期 1 秒（没有注册 BYD 的 listener，先用轮询，够用且简单）。
 *
 * 已实测可用：总开关、A/C、内外循环、风量、主驾温度、总控/分控切换。
 * 未解决：分控状态下单独调副驾温度（BYD 的 setAcTemperature 只有主驾入口）。
 */
class BydClimateDataSource(context: Context) : BaseClimateDataSource() {

    private val device = BydAcDevice(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private var listener: BydAcListener? = null
    @Volatile
    private var lastCallbackAt = 0L

    val available: Boolean get() = device.available

    override fun start() {
        if (!device.available) {
            Log.w(TAG, "BYD 空调接口不可用，保持 mock 状态")
            return
        }
        if (job?.isActive == true) return

        listener = runCatching { BydAcListener(
            onPower = { on ->
                lastCallbackAt = System.currentTimeMillis()
                _state.update { it.copy(powerOn = on, synced = true, source = "byd") }
                Log.d(TAG, "空调监听 power=$on")
            },
            onCompressor = { mode ->
                lastCallbackAt = System.currentTimeMillis()
                _state.update {
                    it.copy(acOn = mode == BydAcDevice.COMPRESSOR_ON, synced = true)
                }
                Log.d(TAG, "空调监听 compressor=$mode")
            },
            onCycle = { mode ->
                lastCallbackAt = System.currentTimeMillis()
                _state.update {
                    it.copy(recirculate = mode == BydAcDevice.CYCL_INLOOP, synced = true)
                }
            },
            onFan = { level ->
                lastCallbackAt = System.currentTimeMillis()
                _state.update {
                    it.copy(fanLevel = level.coerceIn(0, BydAcDevice.WIND_MAX), synced = true)
                }
            },
            onVent = { state ->
                lastCallbackAt = System.currentTimeMillis()
                _state.update {
                    it.copy(ventMode = state == BydAcDevice.VENT_ON, synced = true)
                }
            },
            onTemperature = { zone, temp ->
                lastCallbackAt = System.currentTimeMillis()
                val t = temp.coerceIn(BydAcDevice.TEMP_MIN, BydAcDevice.TEMP_MAX)
                _state.update { s ->
                    when (zone) {
                        BydAcDevice.TEMPERATURE_MAIN_DEPUTY ->
                            s.copy(driverTemp = t, passengerTemp = t, synced = true)
                        BydAcDevice.TEMPERATURE_MAIN -> s.copy(driverTemp = t, synced = true)
                        BydAcDevice.TEMPERATURE_DEPUTY -> s.copy(passengerTemp = t, synced = true)
                        else -> s
                    }
                }
                Log.d(TAG, "空调监听 temperature zone=$zone temp=$temp")
            }
        ) }.onFailure { Log.e(TAG, "创建空调监听失败，继续轮询", it) }.getOrNull()?.also {
            Log.d(TAG, "注册空调监听 -> ${device.registerListener(it)}")
        }

        job = scope.launch {
            while (isActive) {
                refresh()
                // 有回调时 5 秒轮询兜底；没有回调仍是 1 秒
                val live = System.currentTimeMillis() - lastCallbackAt < 30_000
                delay(if (live) 5000 else 1000)
            }
        }
    }

    override fun stop() {
        listener?.let { device.unregisterListener(it) }
        listener = null
        job?.cancel()
        job = null
    }

    private fun refresh() {
        val power = device.acStartState() ?: return
        val comp = device.compressorMode()
        val cycle = device.cycleMode()
        val fan = device.windLevel()
        val wind = device.windMode()
        val main = device.temperature(BydAcDevice.TEMPERATURE_MAIN)
        val deputy = device.temperature(BydAcDevice.TEMPERATURE_DEPUTY)
        val dual = device.temperatureControlMode()
        val vent = device.ventilationState()

        _state.update { s ->
            s.copy(
                powerOn = power != 0,
                acOn = comp == BydAcDevice.COMPRESSOR_ON,
                recirculate = cycle == BydAcDevice.CYCL_INLOOP,
                fanLevel = fan?.coerceIn(0, BydAcDevice.WIND_MAX) ?: s.fanLevel,
                windMode = wind ?: s.windMode,
                driverTemp = main ?: s.driverTemp,
                passengerTemp = deputy ?: s.passengerTemp,
                dualZone = dual == BydAcDevice.TEMPCTRL_SEPARATE_ON,
                ventMode = vent?.let { it == BydAcDevice.VENT_ON } ?: s.ventMode,
                source = "byd",
                synced = true
            )
        }
    }

    /** 还没读到车机真实状态之前不下发任何指令，避免用界面占位值误操作车辆 */
    private fun ready(): Boolean {
        if (_state.value.synced) return true
        Log.w(TAG, "尚未同步车机状态，忽略本次操作")
        return false
    }

    override fun setPower(on: Boolean) {
        if (!ready()) return
        device.setPower(on)
        refreshSoon()
    }

    override fun setAc(on: Boolean) {
        if (!ready()) return
        // 打开 A/C 时先退出通风，避免车机停留在通风模式
        if (on && _state.value.ventMode) device.setVentilation(false)
        device.setCompressor(if (on) BydAcDevice.COMPRESSOR_ON else BydAcDevice.COMPRESSOR_OFF)
        refreshSoon(400)
    }

    /**
     * 通风模式（长按 A/C 雪花）：
     * 打开时先把空调总开关打开，再下发通风；关闭时退出通风。
     * 关闭后由界面继续下发「打开 A/C」，两者组合成单击切回 AC 的效果。
     */
    override fun setVent(on: Boolean) {
        if (!ready()) return
        if (on && !_state.value.powerOn) device.setPower(true)
        device.setVentilation(on)
        Log.d(TAG, "setVentilation($on) -> 车机返回")
        refreshSoon(500)
    }

    override fun setRecirculate(on: Boolean) {
        if (!ready()) return
        device.setCycleMode(if (on) BydAcDevice.CYCL_INLOOP else BydAcDevice.CYCL_OUTLOOP)
        refreshSoon()
    }

    override fun setFanLevel(level: Int) {
        if (!ready()) return
        val clamp = level.coerceIn(0, BydAcDevice.WIND_MAX)
        // 风量为 0 在车机上等于关空调，先按 1 处理避免误关
        device.setWindLevel(if (clamp == 0) 1 else clamp)
        refreshSoon()
    }

    override fun setDualZone(on: Boolean) {
        if (!ready()) return
        device.setTemperatureControlMode(
            if (on) BydAcDevice.TEMPCTRL_SEPARATE_ON else BydAcDevice.TEMPCTRL_SEPARATE_OFF
        )
        refreshSoon()
    }

    /** 调主驾：zone=BOTH，车机会自动回到总控，两边温度一起变 */
    override fun setDriverTemp(temp: Int) {
        if (!ready()) return
        val t = temp.coerceIn(BydAcDevice.TEMP_MIN, BydAcDevice.TEMP_MAX)
        device.setTemperature(BydAcDevice.ZONE_BOTH, t)
        refreshSoon(400)
    }

    /** 调副驾：zone=DEPUTY，车机自动打开分控，只改副驾 */
    override fun setPassengerTemp(temp: Int) {
        if (!ready()) return
        val t = temp.coerceIn(BydAcDevice.TEMP_MIN, BydAcDevice.TEMP_MAX)
        device.setTemperature(BydAcDevice.ZONE_DEPUTY, t)
        refreshSoon(400)
    }

    /**
     * 自动模式：等同原车空调界面点「自动」（setAcControlMode(source, 0)）。
     * 只下发自动指令，之后雪花是否高亮完全跟车机压缩机状态走。
     */
    override fun setAuto() {
        if (!ready()) return
        if (!_state.value.powerOn) device.setPower(true)
        device.setControlMode(BydAcDevice.AC_CTRLMODE_AUTO)
        Log.d(TAG, "setAuto: 进入自动模式")
        refreshSoon(600)
    }

    private fun refreshSoon(delayMs: Long = 250) {
        scope.launch {
            delay(delayMs)
            refresh()
        }
    }

    companion object {
        private const val TAG = "HanBydAc"
    }
}
