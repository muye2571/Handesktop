package com.han.launcher.data

import android.hardware.bydauto.speed.AbsBYDAutoSpeedListener
import android.hardware.bydauto.statistic.AbsBYDAutoStatisticListener
import android.hardware.bydauto.tyre.AbsBYDAutoTyreListener

/**
 * BYD 车辆数据回调。父类由车机 framework 在运行时提供，
 * 编译期只依赖 app/libs/byd-stubs.jar（compileOnly，不打包）。
 *
 * 车况助手就是用这套 listener，而不是每 3 秒轮询 getter。
 * 我们仍然保留轮询兜底，监听到了就优先用监听值。
 */
class BydStatisticListener(
    private val onSoc: (Double) -> Unit,
    private val onFuelPercent: (Int) -> Unit,
    private val onTripHours: (Double) -> Unit,
    private val onEvRange: (Int) -> Unit,
    private val onFuelRange: (Int) -> Unit
) : AbsBYDAutoStatisticListener() {

    override fun onElecPercentageChanged(value: Double) = onSoc(value)
    override fun onFuelPercentageChanged(value: Int) = onFuelPercent(value)
    override fun onDrivingTimeChanged(hours: Double) = onTripHours(hours)
    override fun onElecDrivingRangeChanged(km: Int) = onEvRange(km)
    override fun onFuelDrivingRangeChanged(km: Int) = onFuelRange(km)
}

class BydSpeedListener(
    private val onSpeed: (Double) -> Unit
) : AbsBYDAutoSpeedListener() {

    override fun onSpeedChanged(kmh: Double) = onSpeed(kmh)
}

class BydTyreListener(
    private val onPressure: (position: Int, kPa: Int) -> Unit
) : AbsBYDAutoTyreListener() {

    override fun onTyrePressureValueChanged(position: Int, kPa: Int) = onPressure(position, kPa)
}
