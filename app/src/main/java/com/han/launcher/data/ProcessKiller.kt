package com.han.launcher.data

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * 结束其他应用。
 *
 * 优先级：
 *  1. `ActivityManager.forceStopPackage`（隐藏 API，需要 FORCE_STOP_PACKAGES；
 *     车机比较宽松，可以用 `pm grant` 授权，跟 READ_LOGS / WRITE_SECURE_SETTINGS 一样）；
 *  2. `killBackgroundProcesses`（普通权限，只能杀后台进程，任务卡片还在）；
 *  3. `am force-stop`（需要 shell，普通车上一定失败，留着兜底）。
 *
 * 结束后把包加入 RecentApps.killed，避免历史前台事件把它立刻加回列表。
 */
object ProcessKiller {

    private const val TAG = "HanProcessKiller"

    data class Result(
        val forceStopped: Boolean,
        val stillForeground: Boolean,
        val message: String
    )

    fun kill(context: Context, packageName: String, label: String): Result {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

        // 1. 真正强停（这一步成功的话任务会被系统回收，跟原车最近任务"关闭"效果一致）
        val forceStopped = forceStop(am, packageName)

        // 2. 没权限就只杀后台进程
        if (!forceStopped) {
            runCatching { am?.killBackgroundProcesses(packageName) }
                .onFailure { Log.w(TAG, "killBackgroundProcesses: ${it.message}") }
        }

        // 3. 最后的兜底：am force-stop（要 shell，通常失败）
        val shellOk = if (!forceStopped) runCatching {
            val p = Runtime.getRuntime()
                .exec(arrayOf("sh", "-c", "am force-stop $packageName"))
            val done = p.waitFor(1500, TimeUnit.MILLISECONDS)
            if (!done) p.destroy()
            val err = p.errorStream.bufferedReader().readText().trim()
            if (err.isNotEmpty()) Log.d(TAG, "am force-stop stderr: ${err.take(200)}")
            done && p.exitValue() == 0
        }.getOrDefault(false) else false

        runCatching { Thread.sleep(400) }
        val fg = RecentApps.currentForeground(context)
        val stillForeground = fg == packageName
        RecentApps.markKilled(packageName)
        Log.d(TAG, "kill $packageName force=$forceStopped shell=$shellOk stillForeground=$stillForeground")

        val message = when {
            forceStopped -> "已结束 $label"
            stillForeground -> "$label 正在前台，先切走再结束"
            shellOk -> "已强制停止 $label"
            else -> "没权限结束 $label（需 ADB 授予 FORCE_STOP_PACKAGES）"
        }
        return Result(forceStopped || shellOk, stillForeground, message)
    }

    /** ActivityManager.forceStopPackage（隐藏 API，需要 FORCE_STOP_PACKAGES） */
    private fun forceStop(am: ActivityManager?, pkg: String): Boolean {
        am ?: return false
        return runCatching {
            HiddenApi.unseal()
            val m = am.javaClass.getMethod("forceStopPackage", String::class.java)
            m.invoke(am, pkg)
            true
        }.onFailure { Log.d(TAG, "forceStopPackage 失败: ${it.message}") }
            .getOrDefault(false)
    }
}
