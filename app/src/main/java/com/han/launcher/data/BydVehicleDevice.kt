package com.han.launcher.data

import android.content.Context
import android.util.Log
import java.lang.reflect.Method
import kotlin.math.roundToInt

/**
 * 通过反射读取 BYD 车机的胎压和行程数据：
 *  - `android.hardware.bydauto.tyre.BYDAutoTyreDevice`
 *  - `android.hardware.bydauto.instrument.BYDAutoInstrumentDevice`
 *
 * 和空调一样，权限检查在客户端框架里，用 [BypassContext] 绕过。
 */
class BydVehicleDevice(context: Context) {

    private val ctx: Context = BypassContext(context.applicationContext ?: context)

    private val tyreCls = classOf("android.hardware.bydauto.tyre.BYDAutoTyreDevice")
    private val tyre = instance(tyreCls, "tyre")

    private val instrCls = classOf("android.hardware.bydauto.instrument.BYDAutoInstrumentDevice")
    private val instr = instance(instrCls, "instrument")

    private val speedCls = classOf("android.hardware.bydauto.speed.BYDAutoSpeedDevice")
    private val speed = instance(speedCls, "speed")

    private val gearCls = classOf("android.hardware.bydauto.gearbox.BYDAutoGearboxDevice")
    private val gearbox = instance(gearCls, "gearbox")

    private val engineCls = classOf("android.hardware.bydauto.engine.BYDAutoEngineDevice")
    private val engine = instance(engineCls, "engine")

    private val statCls = classOf("android.hardware.bydauto.statistic.BYDAutoStatisticDevice")
    private val stat = instance(statCls, "statistic")

    val available: Boolean get() = tyre != null || instr != null

    /** pos: 1 左前 / 2 右前 / 3 左后 / 4 右后 */
    fun tyrePressure(pos: Int): Int? =
        callInt(tyre, tyreCls, "getTyrePressureValue", pos)?.takeIf { it in 0..600 }

    /** 本次行程里程（单位待标定，见 getMileageUnit） */
    fun journeyMileage(): Double? =
        callDouble(instr, instrCls, "getCurrentJourneyDriveMileage")?.takeIf { it >= 0.0 }

    /** 本次行程时间 */
    fun journeyTime(): Double? =
        callDouble(instr, instrCls, "getCurrentJourneyDriveTime")?.takeIf { it >= 0.0 }

    /** 备选行程时间（统计接口，小时） */
    fun drivingTimeHours(): Double? =
        callDouble(stat, statCls, "getDrivingTimeValue")?.takeIf { it >= 0.0 }

    fun mileageUnit(): Int? = callInt(instr, instrCls, "getMileageUnit")

    /**
     * 动力电池电量百分比。
     * 优先仪表接口；它返回 0x80000008（-2147482648）表示无效，必须过滤。
     * 仪表读不到时退回统计接口 getSOCBatteryPercentage / getElecPercentageValue，
     * 这两个在部分 DM-i 版本上比仪表可靠。
     */
    fun batteryPercent(): Int? {
        callInt(instr, instrCls, "getBatteryPercent")?.takeIf { it in 0..100 }?.let { return it }
        callInt(stat, statCls, "getSOCBatteryPercentage")?.takeIf { it in 0..100 }?.let { return it }
        return callDouble(stat, statCls, "getElecPercentageValue")
            ?.takeIf { it in 0.0..100.0 }
            ?.roundToInt()
    }

    /** 当前车速 km/h */
    fun currentSpeedKmh(): Int? =
        callDouble(speed, speedCls, "getCurrentSpeed")?.toInt()?.takeIf { it in 0..300 }

    /** 当前档位：1=P 2=R 3=N 4=D 5=M 6=S */
    fun gearCode(): Int? = callInt(gearbox, gearCls, "getCurrentGear")?.takeIf { it in 1..6 }

    /** 档位文字（车况助手用的这个，直接返回 P/R/N/D 之类） */
    fun gearCodeText(): String? = callString(gearbox, gearCls, "getGearboxCode")
        ?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * 发动机/电机功率，来自 `BYDAutoEngineDevice.getEnginePower(): Int`。
     * 车况助手就是直接把这个值当 kW 显示。
     */
    fun enginePowerKw(): Int? =
        callInt(engine, engineCls, "getEnginePower")?.takeIf { it in -500..800 }

    /** 发动机转速原始值（可能返回 8191 无效哨兵），测试工具用 */
    fun engineSpeedRaw(): Int? = callInt(engine, engineCls, "getEngineSpeed")

    /**
     * 发动机状态原始字节（feature 1149）。
     * 普通 getEngineSpeed 被服务端限制返回 8191 时，尝试从原始 buffer 里找转速。
     */
    fun engineStateBuffer(): ByteArray? =
        callBytes(engine, engineCls, "getEngineState")

    /** 发动机转速 rpm；8191（0x1FFF）是无效哨兵，发动机没介入时也会返回它 */
    fun engineRpm(): Int? = engineSpeedRaw()?.takeIf { it in 0..8000 }

    /** 注册发动机监听（转速回调）；listener 需继承 AbsBYDAutoEngineListener */
    fun registerEngineListener(listener: Any): Boolean =
        callListener(engine, engineCls, "registerListener", listener)

    fun unregisterEngineListener(listener: Any): Boolean =
        callListener(engine, engineCls, "unregisterListener", listener)

    fun registerStatisticListener(listener: Any): Boolean =
        callListener(stat, statCls, "registerListener", listener)

    fun unregisterStatisticListener(listener: Any): Boolean =
        callListener(stat, statCls, "unregisterListener", listener)

    fun registerSpeedListener(listener: Any): Boolean =
        callListener(speed, speedCls, "registerListener", listener)

    fun unregisterSpeedListener(listener: Any): Boolean =
        callListener(speed, speedCls, "unregisterListener", listener)

    fun registerTyreListener(listener: Any): Boolean =
        callListener(tyre, tyreCls, "registerListener", listener)

    fun unregisterTyreListener(listener: Any): Boolean =
        callListener(tyre, tyreCls, "unregisterListener", listener)

    private fun callListener(
        inst: Any?,
        cls: Class<*>?,
        name: String,
        listener: Any
    ): Boolean {
        if (inst == null || cls == null) return false
        return runCatching {
            // 优先精确匹配父类，避免选中 AbsBYDAutoDevice 的通用 registerListener(IBYDAutoListener)
            val superClass = listener.javaClass.superclass
            val m = cls.methods.firstOrNull {
                it.name == name && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == superClass
            } ?: cls.methods.first {
                it.name == name && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0].isInstance(listener)
            }
            m.invoke(inst, listener)
            true
        }.onFailure { Log.w(TAG, "$name(${cls.simpleName}) 失败", it) }.getOrDefault(false)
    }

    /** 纯电续航 km */
    fun evRangeKm(): Int? =
        callInt(stat, statCls, "getElecDrivingRangeValue")?.takeIf { it in 0..2000 }

    /** 燃油续航 km（总续航 = 纯电 + 燃油） */
    fun fuelRangeKm(): Int? =
        callInt(stat, statCls, "getFuelDrivingRangeValue")?.takeIf { it in 0..2000 }

    /** 油量百分比 */
    fun fuelPercent(): Int? =
        callInt(stat, statCls, "getFuelPercentageValue")?.takeIf { it in 0..100 }

    private fun classOf(name: String): Class<*>? =
        runCatching { Class.forName(name) }
            .onFailure { Log.w(TAG, "找不到 $name: ${it.message}") }
            .getOrNull()

    private fun instance(cls: Class<*>?, tag: String): Any? = cls?.let { c ->
        runCatching { c.getMethod("getInstance", Context::class.java).invoke(null, ctx) }
            .onFailure { Log.w(TAG, "$tag getInstance 失败", it) }
            .getOrNull()
    }

    private fun callInt(instance: Any?, cls: Class<*>?, name: String, vararg args: Any?): Int? {
        if (instance == null || cls == null) return null
        val m: Method = runCatching {
            cls.methods.first { it.name == name && it.parameterTypes.size == args.size }
        }.getOrNull() ?: run {
            Log.w(TAG, "没有方法 $name/${args.size}")
            return null
        }
        return runCatching { (m.invoke(instance, *args) as? Number)?.toInt() }
            .onFailure { Log.w(TAG, "$name 调用失败", it) }
            .getOrNull()
    }

    private fun callString(instance: Any?, cls: Class<*>?, name: String, vararg args: Any?): String? {
        if (instance == null || cls == null) return null
        val m: Method = runCatching {
            cls.methods.first { it.name == name && it.parameterTypes.size == args.size }
        }.getOrNull() ?: return null
        return runCatching { m.invoke(instance, *args) as? String }
            .onFailure { Log.w(TAG, "$name 调用失败", it) }
            .getOrNull()
    }

    private fun callDouble(instance: Any?, cls: Class<*>?, name: String, vararg args: Any?): Double? {
        if (instance == null || cls == null) return null
        val m: Method = runCatching {
            cls.methods.first { it.name == name && it.parameterTypes.size == args.size }
        }.getOrNull() ?: return null
        return runCatching { (m.invoke(instance, *args) as? Number)?.toDouble() }
            .onFailure { Log.w(TAG, "$name 调用失败", it) }
            .getOrNull()
    }

    private fun callBytes(instance: Any?, cls: Class<*>?, name: String): ByteArray? {
        if (instance == null || cls == null) return null
        // 先用 getDeclaredMethod（能拿到 methods 列表里被 hiddenapi 过滤掉的），
        // 失败再退回 methods；两条路都记日志，方便在车机上判断是「方法不存在」还是「调用被拒」
        val m = runCatching { cls.getDeclaredMethod(name) }
            .onFailure { Log.d(TAG, "getDeclaredMethod($name) 失败: ${it.message}") }
            .getOrNull()
            ?: runCatching {
                cls.methods.first { it.name == name && it.parameterTypes.isEmpty() }
            }.getOrElse {
                Log.w(TAG, "$name 在 methods 里也找不到: ${it.message}")
                return null
            }
        return runCatching {
            m.isAccessible = true
            m.invoke(instance) as? ByteArray
        }.onFailure { Log.w(TAG, "$name 调用失败: ${it.message}") }
            .getOrNull()
    }

    companion object {
        private const val TAG = "HanBydVehicle"

        const val LEFT_FRONT = 1
        const val RIGHT_FRONT = 2
        const val LEFT_REAR = 3
        const val RIGHT_REAR = 4
    }
}
