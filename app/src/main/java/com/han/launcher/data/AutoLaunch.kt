package com.han.launcher.data

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * 桌面启动后自动打开指定应用，再按设定时间回到桌面。
 *
 * 参考千古桌面的「开机启动应用」：开机后先放音乐，界面过几秒自己退回桌面，
 * 不用手动点。默认目标是 QQ 音乐，可换成任意已安装应用。
 */
data class AutoLaunchConfig(
    val enabled: Boolean = false,
    val packageName: String = DEFAULT_PACKAGE,
    /** 桌面启动后多少秒打开应用 */
    val openDelaySec: Int = 20,
    /** 打开后多少秒回到桌面 */
    val backHomeSec: Int = 3,
    val backHome: Boolean = true
) {
    companion object {
        const val DEFAULT_PACKAGE = "com.tencent.qqmusic"
        const val MIN_OPEN_DELAY = 3
        const val MAX_OPEN_DELAY = 300
        const val MIN_HOME_DELAY = 1
        const val MAX_HOME_DELAY = 120
    }
}

object AutoLaunchPrefs {

    private const val FILE = "han_autolaunch"
    private const val K_ENABLED = "enabled"
    private const val K_PKG = "pkg"
    private const val K_OPEN = "open_sec"
    private const val K_HOME = "home_sec"
    private const val K_BACK_HOME = "back_home"

    fun load(context: Context): AutoLaunchConfig {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val d = AutoLaunchConfig()
        return AutoLaunchConfig(
            enabled = p.getBoolean(K_ENABLED, d.enabled),
            packageName = p.getString(K_PKG, d.packageName) ?: d.packageName,
            openDelaySec = p.getInt(K_OPEN, d.openDelaySec)
                .coerceIn(AutoLaunchConfig.MIN_OPEN_DELAY, AutoLaunchConfig.MAX_OPEN_DELAY),
            backHomeSec = p.getInt(K_HOME, d.backHomeSec)
                .coerceIn(AutoLaunchConfig.MIN_HOME_DELAY, AutoLaunchConfig.MAX_HOME_DELAY),
            backHome = p.getBoolean(K_BACK_HOME, d.backHome)
        )
    }

    fun save(context: Context, config: AutoLaunchConfig) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(K_ENABLED, config.enabled)
            .putString(K_PKG, config.packageName)
            .putInt(K_OPEN, config.openDelaySec)
            .putInt(K_HOME, config.backHomeSec)
            .putBoolean(K_BACK_HOME, config.backHome)
            .apply()
    }
}

object AutoLaunchRunner {

    private const val TAG = "HanAutoLaunch"
    private val handler = Handler(Looper.getMainLooper())
    private var armed: Runnable? = null

    /** 桌面进程启动时调用一次；开关关着就什么都不做 */
    fun schedule(context: Context) {
        cancel()
        val app = context.applicationContext ?: context
        val cfg = AutoLaunchPrefs.load(app)
        if (!cfg.enabled) return
        val pkg = resolvePackage(app, cfg.packageName)
        if (launchIntent(app, pkg) == null) {
            Log.w(TAG, "$pkg 没装，跳过自动启动")
            return
        }
        val openTask = Runnable {
            val ok = launchApp(app, pkg)
            Log.i(TAG, "自动启动 $pkg -> $ok")
            if (ok && cfg.backHome) {
                handler.postDelayed({ goHome(app) }, cfg.backHomeSec * 1000L)
            }
        }
        armed = openTask
        handler.postDelayed(openTask, cfg.openDelaySec * 1000L)
        Log.i(TAG, "${cfg.openDelaySec}s 后启动 $pkg，再 ${cfg.backHomeSec}s 回桌面")
    }

    fun cancel() {
        armed?.let { handler.removeCallbacks(it) }
        armed = null
    }

    /** 设置页「立即试一次」：马上打开，再按配置回桌面 */
    fun runNow(context: Context) {
        val app = context.applicationContext ?: context
        val cfg = AutoLaunchPrefs.load(app)
        val pkg = resolvePackage(app, cfg.packageName)
        val ok = launchApp(app, pkg)
        Log.i(TAG, "手动触发 $pkg -> $ok")
        if (ok && cfg.backHome) {
            handler.postDelayed({ goHome(app) }, cfg.backHomeSec * 1000L)
        }
    }

    /**
     * 车机上的 QQ 音乐包名不一定是 com.tencent.qqmusic：
     * 这台是 com.tencent.qqmusiccar。所以按「包名含 qqmusic」→「应用名含 QQ音乐」
     * 的顺序兜底解析，解析不到再用配置里的原值。
     */
    fun resolvePackage(context: Context, preferred: String): String {
        if (isInstalled(context, preferred)) return preferred
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = runCatching { pm.queryIntentActivities(launcher, 0) }
            .getOrDefault(emptyList())
        candidates.firstOrNull {
            it.activityInfo.packageName.contains("qqmusic", true)
        }?.let { return it.activityInfo.packageName }
        candidates.firstOrNull {
            runCatching { it.loadLabel(pm).toString().contains("QQ音乐") }.getOrDefault(false)
        }?.let { return it.activityInfo.packageName }
        return preferred
    }

    /** 设置页展示用：解析出真实包名后再取应用名 */
    fun displayName(context: Context, preferred: String): String =
        label(context, resolvePackage(context, preferred))

    fun isInstalledResolved(context: Context, preferred: String): Boolean =
        launchIntent(context, resolvePackage(context, preferred)) != null

    fun launchIntent(context: Context, pkg: String): Intent? =
        runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()

    fun isInstalled(context: Context, pkg: String): Boolean =
        launchIntent(context, pkg) != null

    /** 应用显示名，设置页展示用 */
    fun label(context: Context, pkg: String): String = runCatching {
        val info = context.packageManager.getApplicationInfo(pkg, 0)
        context.packageManager.getApplicationLabel(info).toString()
    }.getOrDefault(pkg)

    private fun launchApp(context: Context, pkg: String): Boolean {
        val intent = launchIntent(context, pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }
            .onFailure { Log.w(TAG, "启动失败: ${it.message}") }
            .isSuccess
    }

    private fun goHome(context: Context) {
        val home = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(home) }
            .onFailure { Log.w(TAG, "回桌面失败: ${it.message}") }
    }
}
