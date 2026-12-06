package com.han.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * 结束其他应用：
 *  1. 标准接口 ActivityManager.killBackgroundProcesses；
 *  2. 车机如果给了 shell 能力（部分 DIY 系统/ADB 授权），再试 am force-stop；
 *  3. 结束后把包加入 RecentApps.killed，避免历史前台事件把它立刻加回列表。
 *
 * Android 10 普通应用无法真正强杀前台进程；遇到这种情况返回明确提示，
 * 而不是假装成功。
 */
object ProcessKiller {

    private const val TAG = "HanProcessKiller"

    data class Result(
        val shellForceStopped: Boolean,
        val stillForeground: Boolean,
        val message: String
    )

    fun kill(context: Context, packageName: String, label: String): Result {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        runCatching { am?.killBackgroundProcesses(packageName) }
            .onFailure { Log.w(TAG, "killBackgroundProcesses: ${it.message}") }

        val shellOk = runCatching {
            val p = Runtime.getRuntime()
                .exec(arrayOf("sh", "-c", "am force-stop $packageName"))
            val done = p.waitFor(1500, TimeUnit.MILLISECONDS)
            if (!done) p.destroy()
            val err = p.errorStream.bufferedReader().readText().trim()
            if (err.isNotEmpty()) Log.d(TAG, "am force-stop stderr: $err.take(200)")
            done && p.exitValue() == 0
        }.getOrDefault(false)

        // 等系统回收一下再判断
        runCatching { Thread.sleep(400) }
        val fg = RecentApps.currentForeground(context)
        val stillForeground = fg == packageName
        RecentApps.markKilled(packageName)
        Log.d(TAG, "kill $packageName shell=$shellOk stillForeground=$stillForeground")

        val message = when {
            stillForeground -> "$label 正在前台，系统不允许后台结束"
            shellOk -> "已强制停止 $label"
            else -> "已尝试结束后台进程 $label"
        }
        return Result(shellOk, stillForeground, message)
    }
}
