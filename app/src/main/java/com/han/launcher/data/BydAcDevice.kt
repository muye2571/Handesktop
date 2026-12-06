package com.han.launcher.data

import android.content.Context
import android.util.Log
import java.lang.reflect.Method

/**
 * 通过反射调用 BYD 车机私有框架：
 * `android.hardware.bydauto.ac.BYDAutoAcDevice`
 *
 * BYD 把 `BYDAUTO_AC_*` 权限检查写在**客户端**框架类里
 * （BYDAutoAcDevice 内部调 context.enforceCallingOrSelfPermission），
 * 所以传入包一层 [BypassContext] 的 Context 就能正常调用。
 * 用户在本人车辆上明确同意使用此方案（千古桌面同样做法）。
 *
 * 所有调用都走反射，因为 BYD 的类不在 Android SDK 里，只有车机能找到。
 */
class BydAcDevice(base: Context) {

    private val context: Context = BypassContext(base.applicationContext ?: base)

    private val clazz: Class<*>? = runCatching { Class.forName(CLASS_NAME) }
        .onFailure { Log.w(TAG, "找不到 BYD 空调类: ${it.message}") }
        .getOrNull()

    private val device: Any? = clazz?.let { c ->
        runCatching { c.getMethod("getInstance", Context::class.java).invoke(null, context) }
            .onFailure { Log.w(TAG, "getInstance 失败", it) }
            .getOrNull()
    }

    val available: Boolean get() = device != null

    // ---- 读 ----

    fun acStartState(): Int? = callInt("getAcStartState")

    fun compressorMode(): Int? = callInt("getAcCompressorMode")

    fun cycleMode(): Int? = callInt("getAcCycleMode")

    fun windLevel(): Int? = callInt("getAcWindLevel")

    fun windMode(): Int? = callInt("getAcWindMode")

    /** zone: [TEMPERATURE_MAIN] 主驾 / [TEMPERATURE_DEPUTY] 副驾 */
    fun temperature(zone: Int): Int? = callInt("getTemprature", zone)

    fun temperatureControlMode(): Int? = callInt("getAcTemperatureControlMode")

    fun onlineState(): Int? = callInt("getAcOnlineState")

    /** 通风模式（长按 A/C 进） */
    fun ventilationState(): Int? = callInt("getAcVentilationState")

    /** 控制模式：[AC_CTRLMODE_AUTO] 自动 / [AC_CTRLMODE_MANUAL] 手动 */
    fun controlMode(): Int? = callInt("getAcControlMode")

    // ---- 写 ----
    // 返回值是 BYD 的结果码（AC_COMMAND_SUCCESS = 0 之类），null 表示调用失败

    fun setWindLevel(level: Int): Int? = callInt("setAcWindLevel", CTRL_SOURCE_UI_KEY, level)

    fun setCompressor(mode: Int): Int? = callInt("setAcCompressorMode", CTRL_SOURCE_UI_KEY, mode)

    fun setCycleMode(mode: Int): Int? = callInt("setAcCycleMode", CTRL_SOURCE_UI_KEY, mode)

    fun setWindMode(mode: Int): Int? = callInt("setAcWindMode", CTRL_SOURCE_UI_KEY, mode)

    /**
     * 实测出来的参数顺序：`setAcTemperature(zone, celsius, 0, 1)`
     * zone = [ZONE_BOTH]（主副驾一起，相当于总控）
     *      / [ZONE_MAIN]（只主驾）
     *      / [ZONE_DEPUTY]（只副驾，车机会自动打开分控）
     */
    fun setTemperature(zone: Int, celsius: Int): Int? =
        callInt("setAcTemperature", zone, celsius, 0, 1)

    /** 空调总开关：开 = start(1)，关 = stop(1)（实测 start(0) 关不掉） */
    fun setPower(on: Boolean): Int? =
        if (on) callInt("start", POWER_ON) else callInt("stop", POWER_ON)

    /** 调试用：原样调用 setAcTemperature 四个参数 */
    fun setTemperatureRaw(zone: Int, celsius: Int, c: Int, d: Int): Int? =
        callInt("setAcTemperature", zone, celsius, c, d)

    /** [TEMPCTRL_SEPARATE_ON] / [TEMPCTRL_SEPARATE_OFF] / [TEMPCTRL_RANGE_SINGLE] */
    fun setTemperatureControlMode(mode: Int): Int? =
        callInt("setAcTemperatureControlMode", CTRL_SOURCE_UI_KEY, mode)

    /** 通风模式：true = 进通风，false = 退出通风 */
    fun setVentilation(on: Boolean): Int? =
        callInt("setAcVentilationState", CTRL_SOURCE_UI_KEY, if (on) VENT_ON else VENT_OFF)

    /** 自动 / 手动（等同原车空调界面点「自动」） */
    fun setControlMode(mode: Int): Int? =
        callInt("setAcControlMode", CTRL_SOURCE_UI_KEY, mode)

    /** 调试入口：按名字直接调用，用来试参数 */
    fun callIntPublic(name: String, vararg args: Any?): Int? = callInt(name, *args)

    fun registerListener(listener: Any): Boolean = callListener("registerListener", listener)

    fun unregisterListener(listener: Any): Boolean = callListener("unregisterListener", listener)

    private fun callListener(name: String, listener: Any): Boolean {
        val instance = device ?: return false
        val target = clazz ?: return false
        return runCatching {
            val superClass = listener.javaClass.superclass
            val method = target.methods.firstOrNull {
                it.name == name && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == superClass
            } ?: target.methods.first {
                it.name == name && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0].isInstance(listener)
            }
            method.invoke(instance, listener)
            true
        }.onFailure { Log.w(TAG, "$name(ac) 失败", it) }.getOrDefault(false)
    }

    private fun callInt(name: String, vararg args: Any?): Int? {
        val instance = device ?: return null
        val target = clazz ?: return null
        val method: Method = runCatching {
            target.methods.first { it.name == name && it.parameterTypes.size == args.size }
        }.getOrNull() ?: run {
            Log.w(TAG, "没有方法 $name/${args.size}")
            return null
        }
        return runCatching { method.invoke(instance, *args) as? Int }
            .onFailure { Log.w(TAG, "$name 调用失败", it) }
            .getOrNull()
    }

    companion object {
        private const val TAG = "HanBydAc"
        private const val CLASS_NAME = "android.hardware.bydauto.ac.BYDAutoAcDevice"

        // 常量值来自 framework.jar 反编译（dexdump）
        const val TEMPERATURE_MAIN = 1
        const val TEMPERATURE_DEPUTY = 2
        const val TEMPERATURE_MAIN_DEPUTY = 0
        const val ZONE_BOTH = 0
        const val ZONE_MAIN = 1
        const val ZONE_DEPUTY = 2
        const val CTRL_SOURCE_UI_KEY = 1
        const val COMPRESSOR_ON = 1
        const val COMPRESSOR_OFF = 0
        const val CYCL_INLOOP = 1
        const val CYCL_OUTLOOP = 0
        const val WIND_FACE = 1
        const val WIND_FACEFOOT = 2
        const val WIND_FOOT = 3
        const val WIND_FOOTDEFROST = 4
        const val WIND_DEFROST = 5
        const val TEMP_MIN = 17
        const val TEMP_MAX = 33
        const val WIND_MAX = 7
        const val POWER_ON = 1
        const val POWER_OFF = 0
        const val TEMPCTRL_SEPARATE_OFF = 0
        const val TEMPCTRL_SEPARATE_ON = 1
        const val TEMPCTRL_RANGE_SINGLE = 3
        const val VENT_ON = 1
        const val VENT_OFF = 0
        const val AC_CTRLMODE_AUTO = 0
        const val AC_CTRLMODE_MANUAL = 1
    }
}

