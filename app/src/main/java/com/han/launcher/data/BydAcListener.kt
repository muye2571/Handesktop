package com.han.launcher.data

import android.hardware.bydauto.ac.AbsBYDAutoAcListener

/**
 * 空调监听：车机状态变化时主动回调，替代 1 秒轮询。
 * 父类由车机 framework 提供，编译期只依赖 app/libs/byd-stubs.jar。
 */
class BydAcListener(
    private val onPower: (Boolean) -> Unit,
    private val onCompressor: (Int) -> Unit,
    private val onCycle: (Int) -> Unit,
    private val onFan: (Int) -> Unit,
    private val onVent: (Int) -> Unit,
    private val onTemperature: (Int, Int) -> Unit
) : AbsBYDAutoAcListener() {

    override fun onAcStarted() = onPower(true)

    override fun onAcStoped() = onPower(false)

    override fun onAcCompressorModeChanged(mode: Int) = onCompressor(mode)

    override fun onAcCycleModeChanged(mode: Int) = onCycle(mode)

    override fun onAcWindLevelChanged(level: Int) = onFan(level)

    override fun onAcVentilationStateChanged(state: Int) = onVent(state)

    override fun onTemperatureChanged(zone: Int, temp: Int) = onTemperature(zone, temp)
}
