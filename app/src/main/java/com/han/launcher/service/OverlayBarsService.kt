package com.han.launcher.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.han.launcher.LauncherApp
import com.han.launcher.MainActivity
import com.han.launcher.R
import com.han.launcher.data.GlobalBarsPrefs
import com.han.launcher.data.NowPlayingRepository
import com.han.launcher.data.PanelBus
import com.han.launcher.ui.BOTTOM_BAR_TOTAL_DP
import com.han.launcher.ui.TOP_BAR_HEIGHT_DP
import com.han.launcher.ui.TopBar
import com.han.launcher.ui.components.TaskBar
import com.han.launcher.ui.theme.HanTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 全局顶栏 / 底栏。
 *
 * 车机上除了汉桌面自己的 Activity，其他应用（QQ 音乐、360、车辆设置…）
 * 会露出原车的顶栏和底栏。这个服务用两个 TYPE_APPLICATION_OVERLAY 窗口
 * 把汉桌面的顶栏/底栏画在其他应用上面：
 *
 *  - 前台是汉桌面自己        → 不显示（Activity 已经画了，避免重影）
 *  - 前台是原车桌面/Launcher3 → 不显示（用户要求原车桌面保留原样）
 *  - 前台是其他任何应用      → 显示顶栏 + 底栏
 *
 * 窗口只占顶栏 46dp / 底栏 96dp，其他地方不拦截触摸。
 */
class OverlayBarsService : Service() {

    private lateinit var windowManager: WindowManager
    private var topView: ComposeView? = null
    private var bottomView: ComposeView? = null
    private var showing = false
    /** 这一轮是不是挂在无障碍服务上的（true 就不用还原系统栏） */
    private var usingA11y = false

    private val owner = BarsOwner()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var usageStatsManager: UsageStatsManager
    private lateinit var powerManager: PowerManager
    private lateinit var nowPlayingRepo: NowPlayingRepository

    private var lastQueryAt = System.currentTimeMillis() - 5 * 60_000L
    private var lastForeground: String? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (!Settings.canDrawOverlays(this) || !GlobalBarsPrefs.isEnabled(this)) {
            stopSelf()
            return
        }

        owner.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        usageStatsManager = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        powerManager = getSystemService(POWER_SERVICE) as PowerManager
        nowPlayingRepo = NowPlayingRepository(this).also { it.start() }

        buildViews()
        // 老版本用 policy_control 隐藏过系统栏，这里一次性还原，避免残留导致应用内容被顶到全屏
        setSystemBarsHidden(false)
        startWatchingForeground()
    }

    override fun onDestroy() {
        scope.cancel()
        removeBars()
        runCatching { nowPlayingRepo.stop() }
        // 服务停了（用户关掉开关）：把原车系统栏还回去
        if (!OverlayDesktopService.isShowing) setSystemBarsHidden(false)
        owner.onDestroy()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!GlobalBarsPrefs.isEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildViews() {
        val app = application as LauncherApp

        topView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                HanTheme {
                    val vehicle by app.vehicleSource.state.collectAsState()
                    val status by app.systemStatus.state.collectAsState()
                    Box(Modifier.fillMaxSize().background(Color(0xF0101820))) {
                        TopBar(vehicle = vehicle, status = status)
                    }
                }
            }
        }

        bottomView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                HanTheme {
                    val nowPlaying by nowPlayingRepo.state.collectAsState()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xF0101820))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.weight(1f))
                            TaskBar(
                                climate = app.climateSource,
                                nowPlaying = nowPlaying,
                                onPlayPause = nowPlayingRepo::toggle,
                                onNext = nowPlayingRepo::next,
                                onApps = { openPanel(PanelBus.APPS) },
                                onSettings = { openPanel(PanelBus.SETTINGS) },
                                onBack = { LauncherAccessibilityService.goBack() }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun startWatchingForeground() {
        scope.launch {
            // 服务刚启动时先查最近 5 分钟，拿到当前前台包
            pollForeground(System.currentTimeMillis() - 5 * 60_000L)
            while (isActive) {
                pollForeground(lastQueryAt)
                val pkg = lastForeground
                val screenOn = powerManager.isInteractive
                val show = screenOn && pkg != null && pkg !in HIDDEN_PACKAGES

                if (show != showing) {
                    if (show) addBars() else removeBars()
                    Log.d(TAG, "foreground=$pkg showBars=$show")
                }
                delay(700)
            }
        }
    }

    private fun pollForeground(from: Long) {
        val now = System.currentTimeMillis()
        runCatching {
            val events = usageStatsManager.queryEvents(from, now) ?: return
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    lastForeground = event.packageName
                }
            }
        }.onFailure { Log.w(TAG, "queryEvents: ${it.message}") }
        lastQueryAt = now
    }

    private fun addBars() {
        if (showing) return
        val top = topView ?: return
        val bottom = bottomView ?: return
        // 首选：交给无障碍服务挂 TYPE_ACCESSIBILITY_OVERLAY（和千古桌面同款，层级在系统栏之上），
        // 这样原车系统栏不用隐藏，应用会正常让位。
        val host = LauncherAccessibilityService.host()
        val ok = host != null &&
            host.addOverlayWindow(top, topParams()) &&
            host.addOverlayWindow(bottom, bottomParams())

        usingA11y = ok
        if (!ok) {
            runCatching { host?.removeOverlayWindow(top) }
            runCatching { host?.removeOverlayWindow(bottom) }
            // 回退：普通悬浮窗 + 隐藏系统栏（老方案）
            setSystemBarsHidden(true)
            runCatching { windowManager.addView(top, topParams(legacy = true)) }
            runCatching { windowManager.addView(bottom, bottomParams(legacy = true)) }
        }
        showing = true
    }

    private fun removeBars() {
        if (!showing) return
        if (usingA11y) {
            val host = LauncherAccessibilityService.host()
            topView?.let { host?.removeOverlayWindow(it) }
            bottomView?.let { host?.removeOverlayWindow(it) }
        } else {
            topView?.let { runCatching { windowManager.removeView(it) } }
            bottomView?.let { runCatching { windowManager.removeView(it) } }
            if (!OverlayDesktopService.isShowing) setSystemBarsHidden(false)
        }
        showing = false
    }

    /** 需要 WRITE_SECURE_SETTINGS（已通过 ADB 授权） */
    private fun setSystemBarsHidden(hidden: Boolean) {
        runCatching {
            Settings.Global.putString(
                contentResolver,
                "policy_control",
                if (hidden) "immersive.full=*" else null
            )
        }
    }

    private fun topParams(legacy: Boolean = false): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(TOP_BAR_HEIGHT_DP),
            overlayType(legacy),
            BASE_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = 0
        }

    private fun bottomParams(legacy: Boolean = false): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(BOTTOM_BAR_TOTAL_DP),
            overlayType(legacy),
            BASE_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            // 无障碍悬浮窗按「应用区」（1080 - 90 导航栏 = 990）布局，
            // 只靠 flag 顶不到屏幕最下面；底部再往下补一个导航栏高度，
            // 底栏才真正贴在屏幕最底部、盖住原车那条 OFF/返回/主页。
            // BOTTOM 重力下 y 为正会往上移，所以要取负值把栏往下压，盖住原车导航栏
            y = if (legacy) 0 else -navBarHeight()
        }

    /**
     * 2032 = TYPE_ACCESSIBILITY_OVERLAY（和千古桌面同款，层级在系统栏之上）。
     * 拿不到就用回 2038 = TYPE_APPLICATION_OVERLAY。
     */
    private fun overlayType(legacy: Boolean): Int =
        if (legacy) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else 2032

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /**
     * 原车导航栏高度（px）。
     * 无障碍悬浮窗会被导航栏 inset 掉，底栏要再往下压这么多才能盖住它。
     */
    private fun navBarHeight(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) {
            runCatching { resources.getDimensionPixelSize(id) }.getOrDefault(dp(BOTTOM_BAR_TOTAL_DP))
        } else {
            dp(BOTTOM_BAR_TOTAL_DP)
        }
    }

    private fun openPanel(panel: String) {
        PanelBus.request(panel)
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_PANEL, panel)
        runCatching { startActivity(intent) }
            .onFailure {
                Log.w(TAG, "拉起 MainActivity 失败: ${it.message}")
                PanelBus.consume()
            }
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "全局顶栏底栏",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("汉桌面 · 全局顶栏")
            .setContentText("在其他应用上显示汉桌面顶栏/底栏")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "HanOverlayBars"
        private const val CHANNEL_ID = "overlay_bars"
        private const val NOTIFICATION_ID = 1002

        private const val BASE_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        private val HIDDEN_PACKAGES = setOf(
            "com.han.launcher",
            "com.byd.qiangu.launcher",
            "com.android.launcher3",
            "com.android.systemui"
        )

        fun ensureStarted(context: Context) {
            if (!GlobalBarsPrefs.isEnabled(context)) return
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, OverlayBarsService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { Log.w(TAG, "启动失败: ${it.message}") }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayBarsService::class.java))
        }
    }
}

private class BarsOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore = ViewModelStore()

    fun onCreate() {
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    fun onDestroy() {
        // 服务可能因为没权限/开关关闭在 onCreate 里直接 stopSelf，
        // 这时 lifecycle 还是 INITIALIZED，不能直接置 DESTROYED。
        if (lifecycleRegistry.currentState != Lifecycle.State.INITIALIZED) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
        viewModelStore.clear()
    }
}
