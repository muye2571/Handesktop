package com.han.launcher.data

import android.content.Context
import android.util.Log

/**
 * BYD 360 全景控制（`BYDAutoPanoramaDevice`）。
 * `setPanoOperation` 可以切前后左右视角，不需要依赖 360 应用自己的按键处理。
 *
 * 权限同样写在客户端框架里，用 [BypassContext] 绕过。
 */
class BydPanoramaDevice(base: Context) {

    private val context: Context = BypassContext(base.applicationContext ?: base)

    private val clazz: Class<*>? = runCatching {
        Class.forName("android.hardware.bydauto.panorama.BYDAutoPanoramaDevice")
    }.onFailure { Log.w(TAG, "找不到全景类: ${it.message}") }.getOrNull()

    private val device: Any? = clazz?.let { c ->
        runCatching { c.getMethod("getInstance", Context::class.java).invoke(null, context) }
            .onFailure { Log.w(TAG, "getInstance 失败", it) }
            .getOrNull()
    }

    val available: Boolean get() = device != null

    fun panoWorkState(): Int? = callInt("getPanoWorkState")

    fun displayMode(): Int? = callInt("getDisplayMode")

    fun outputState(): Int? = callInt("getPanoOutputState")

    fun setOperation(operation: Int): Int? = callInt("setPanoOperation", operation)

    /**
     * 360 是否正在显示。
     * `getPanoWorkState()` 实测常驻 1（全景系统在线），不能代表画面打开；
     * 用 displayMode / outputState 是否非 0 判断。
     */
    fun isOn(): Boolean {
        val work = panoWorkState()
        val mode = displayMode()
        val out = outputState()
        Log.d(TAG, "pano workState=$work displayMode=$mode output=$out")
        if (mode != null && mode != 0) return true
        if (out != null && out != 0) return true
        return false
    }

    private fun callInt(name: String, vararg args: Any?): Int? {
        val instance = device ?: return null
        val target = clazz ?: return null
        val method = runCatching {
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
        private const val TAG = "HanPano"

        const val PANORAMA_ON = 1
        const val PANORAMA_OFF = 2

        // 常量值来自 framework.jar dexdump
        const val FRONT = 4
        const val REAR = 5
        const val LEFT = 6
        const val RIGHT = 7
    }
}
