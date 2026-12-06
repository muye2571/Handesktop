package com.han.launcher.data

import android.content.Context
import android.util.Log
import java.lang.reflect.Method

/**
 * 保电控制（DM-i）：
 *  - `BYDAutoChargingDevice.getSocSaveSwitch()` / `setSocSaveSwitch()`
 *      2 = 强制保电，1 = 智能保电（常量 SOC_SAVE_SWITCH_ON/OFF）
 *  - `BYDAutoSettingDevice.getSOCTarget()` / `setSOCTarget()`
 *      目标 SOC 百分比，DM25 车型 25–70，DM20 15–70（常量 SET_DR_SOC_TARGET_MIN/MAX）
 */
class BydPowerHold(base: Context) {

    private val ctx: Context = BypassContext(base.applicationContext ?: base)

    private val chargingCls = runCatching {
        Class.forName("android.hardware.bydauto.charging.BYDAutoChargingDevice")
    }.getOrNull()
    private val charging = instance(chargingCls)

    private val settingCls = runCatching {
        Class.forName("android.hardware.bydauto.setting.BYDAutoSettingDevice")
    }.getOrNull()
    private val setting = instance(settingCls)

    val available: Boolean get() = charging != null || setting != null

    /** 2 = 强制保电，1 = 智能保电，null = 读不到 */
    fun saveSwitch(): Int? = callInt(charging, chargingCls, "getSocSaveSwitch")

    /** 目标 SOC 百分比 */
    fun target(): Int? = callInt(setting, settingCls, "getSOCTarget")

    fun setSaveSwitch(forced: Boolean): Int? =
        callInt(
            charging, chargingCls, "setSocSaveSwitch",
            if (forced) SWITCH_ON else SWITCH_OFF
        ).also { Log.d(TAG, "setSocSaveSwitch($forced) -> $it") }

    fun setTarget(percent: Int): Int? =
        callInt(setting, settingCls, "setSOCTarget", percent.coerceIn(TARGET_MIN, TARGET_MAX))
            .also { Log.d(TAG, "setSOCTarget($percent) -> $it") }

    private fun instance(cls: Class<*>?): Any? = cls?.let { c ->
        runCatching { c.getMethod("getInstance", Context::class.java).invoke(null, ctx) }
            .onFailure { Log.w(TAG, "${c.simpleName} getInstance 失败: ${it.message}") }
            .getOrNull()
    }

    private fun callInt(instance: Any?, cls: Class<*>?, name: String, vararg args: Any?): Int? {
        if (instance == null || cls == null) return null
        val m: Method = runCatching {
            cls.methods.first { it.name == name && it.parameterTypes.size == args.size }
        }.getOrNull() ?: return null
        return runCatching { (m.invoke(instance, *args) as? Number)?.toInt() }
            .onFailure { Log.w(TAG, "$name 调用失败: ${it.message}") }
            .getOrNull()
    }

    companion object {
        private const val TAG = "HanPowerHold"
        const val SWITCH_ON = 2
        const val SWITCH_OFF = 1
        const val TARGET_MIN = 25
        // framework 里 SET_DR_SOC_TARGET_MAX = 70，界面上用户要求可到 75，先按 75 下发
        const val TARGET_MAX = 75
    }
}
