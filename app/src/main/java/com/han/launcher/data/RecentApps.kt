package com.han.launcher.data

import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * 「正在运行的软件」：使用情况统计里最近切到前台的包。
 *
 * 第三方应用拿不到完整的运行进程列表（Android 10 限制），
 * 所以这里用最近的前台事件，并在软件管家打开期间 2.5 秒轮询一次，
 * 让列表跟实际切换基本同步。
 *
 * 「结束运行」后会把这个包加入 [killed]，短时间内不再出现在列表里，
 * 避免杀完又被历史事件加回来，看起来像没杀掉。
 */
object RecentApps {

    private const val TAG = "HanRecentApps"
    private const val KILL_HIDE_MS = 5 * 60_000L

    private val killed = ConcurrentHashMap<String, Long>()

    fun markKilled(packageName: String) {
        killed[packageName] = System.currentTimeMillis()
        Log.d(TAG, "标记已结束: $packageName")
    }

    /** 当前前台包（用于悬浮栏和结束运行判断） */
    fun currentForeground(context: Context): String? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null
        val now = System.currentTimeMillis()
        var last: String? = null
        runCatching {
            val events = usm.queryEvents(now - 10_000, now) ?: return null
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    last = e.packageName
                }
            }
        }.onFailure { Log.w(TAG, "queryEvents 失败: ${it.message}") }
        return last
    }

    fun load(context: Context, apps: List<AppEntry>, limit: Int = 8): List<AppEntry> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()
        val end = System.currentTimeMillis()
        val start = end - 30 * 60 * 1000L
        val seen = LinkedHashMap<String, Long>()

        runCatching {
            val events = usm.queryEvents(start, end) ?: return emptyList()
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val resumed = e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    (android.os.Build.VERSION.SDK_INT >= 29 &&
                        e.eventType == UsageEvents.Event.ACTIVITY_RESUMED)
                if (resumed) {
                    seen[e.packageName] = e.timeStamp
                }
            }
        }.onFailure { Log.w(TAG, "queryEvents 失败: ${it.message}") }

        // getRunningAppProcesses 在第三方应用上通常只返回自己，但部分车机
        // 的定制 ROM 会返回更多，能拿到就一起并进列表。
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getRunningAppProcesses()?.forEach { p ->
                p.pkgList?.forEach { pkg ->
                    if (pkg !in seen) seen[pkg] = end - 1
                }
            }
        }

        // 自己永远排最前
        seen[context.packageName] = Long.MAX_VALUE

        val now = System.currentTimeMillis()
        killed.entries.removeAll { now - it.value > KILL_HIDE_MS }

        val result = seen.entries
            .filterNot { (pkg, _) -> killed.containsKey(pkg) }
            .sortedByDescending { it.value }
            .mapNotNull { pkg -> apps.firstOrNull { it.packageName == pkg.key } }
            .distinctBy { it.packageName }
            .take(limit)
        Log.d(TAG, "最近前台 ${seen.size} 个包，匹配到 ${result.size} 个应用")
        return result
    }
}
