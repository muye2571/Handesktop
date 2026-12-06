package com.han.launcher.data

import android.os.Build
import android.util.Log
import java.lang.reflect.Method

/**
 * 解除 Android 隐藏 API 限制（只对 Android 9–10 有效）。
 *
 * 车机是 Android 10；`AudioManager.setPlayMediaInfo` / `setPlayState`
 * 这类 BYD 加进 framework 的方法在 dexdump 里标了 `hiddenapi BLOCKED`，
 * 直接反射会抛 NoSuchMethodException。setHiddenApiExemptions("L") 放行全部。
 *
 * Android 11 以后这条路被系统封了，本机用不到，失败就静默返回 false。
 */
object HiddenApi {

    private const val TAG = "HanHiddenApi"

    @Volatile
    private var done = false

    @Synchronized
    fun unseal(): Boolean {
        if (done) return true
        if (Build.VERSION.SDK_INT !in 28..30) {
            done = true
            return false
        }
        val ok = runCatching {
            val forName: Method = Class::class.java.getDeclaredMethod("forName", String::class.java)
            val getDeclaredMethod: Method = Class::class.java.getDeclaredMethod(
                "getDeclaredMethod",
                String::class.java,
                arrayOf<Class<*>>().javaClass
            )
            val vmRuntime = forName.invoke(null, "dalvik.system.VMRuntime") as Class<*>
            val getRuntime = getDeclaredMethod.invoke(vmRuntime, "getRuntime", null) as Method
            val setExemptions = getDeclaredMethod.invoke(
                vmRuntime,
                "setHiddenApiExemptions",
                arrayOf<Class<*>>(arrayOf<String>().javaClass)
            ) as Method
            val runtime = getRuntime.invoke(null)
            setExemptions.invoke(runtime, arrayOf("L") as Any)
            true
        }.onFailure { Log.w(TAG, "解除隐藏 API 限制失败: ${it.message}") }.getOrDefault(false)
        done = ok
        Log.i(TAG, "hidden api exemptions: $ok")
        return ok
    }
}
