package com.han.launcher.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.ui.Modifier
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
import com.han.launcher.ui.HomeScreen
import com.han.launcher.ui.theme.BgTop
import com.han.launcher.ui.theme.HanTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 车机实测：千古桌面是系统应用 com.byd.qiangu.launcher，Home 键被系统接管，
 * 标准 HOME intent 和无障碍服务都被 BYD 的 ssc_skip 策略限制。
 *
 * 因此这里用全屏悬浮窗直接渲染完整桌面，并通过使用情况统计轮询前台应用：
 * - 前台是系统桌面 / 自己 -> 显示悬浮桌面
 * - 前台是其他应用        -> 收起悬浮层，让用户正常使用
 * 这样点开应用不会一直被悬浮窗盖住，按 Home 也会自动回到汉桌面。
 */
class OverlayDesktopService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var composeView: ComposeView? = null
    private var showing = false

    private val owner = OverlayOwner()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var usageStatsManager: UsageStatsManager

    private var lastUsageQuery = System.currentTimeMillis() - 60_000
    private var foregroundPackage: String? = null
    private var lastLoggedForeground: String? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        owner.onCreate()
        usageStatsManager = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val app = application as LauncherApp
        val overlayContext = OverlayContext(this)

        composeView = ComposeView(overlayContext).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                HanTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(BgTop)
                            // 开启全局沉浸后系统栏会隐藏，inset 为 0；
                            // 如果系统栏重新出现，这里会自动避让。
                            .windowInsetsPadding(WindowInsets.systemBars)
                    ) {
                        HomeScreen(
                            vehicleSource = app.vehicleSource,
                            climateSource = app.climateSource,
                            systemStatus = app.systemStatus
                        )
                    }
                }
            }
        }

        showOverlay()
        startWatchingForeground()
    }

    override fun onDestroy() {
        scope.cancel()
        hideOverlay()
        setSystemBarsHidden(false)
        composeView = null
        owner.onDestroy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startWatchingForeground() {
        scope.launch {
            while (isActive) {
                pollForeground()
                val pkg = foregroundPackage
                if (pkg != lastLoggedForeground) {
                    Log.d(TAG, "foreground=${pkg ?: "unknown"}")
                    lastLoggedForeground = pkg
                }
                // 刚启动时 UsageStats 可能还没返回，先按桌面处理，避免悬浮层被误收起
                if (pkg == null ||
                    pkg == QIANGU_LAUNCHER ||
                    pkg == LAUNCHER3 ||
                    pkg == packageName
                ) {
                    showOverlay()
                } else {
                    hideOverlay()
                }
                delay(800)
            }
        }
    }

    private fun pollForeground() {
        val now = System.currentTimeMillis()
        val events = usageStatsManager.queryEvents(lastUsageQuery, now) ?: return
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                foregroundPackage = event.packageName
            }
        }
        lastUsageQuery = now
    }

    private fun showOverlay() {
        if (showing) return
        val view = composeView ?: return
        runCatching { windowManager.addView(view, params) }
        showing = true
        isShowing = true
        setSystemBarsHidden(true)
    }

    private fun hideOverlay() {
        if (!showing) return
        val view = composeView ?: return
        runCatching { windowManager.removeView(view) }
        showing = false
        isShowing = false
        setSystemBarsHidden(false)
    }

    /**
     * 桌面显示时隐藏系统状态栏和底部栏，让汉桌面铺满整块屏；
     * 打开其他应用时恢复，避免影响车机原有操作。
     * 需要 WRITE_SECURE_SETTINGS（已通过 ADB 授权）。
     */
    private fun setSystemBarsHidden(hidden: Boolean) {
        runCatching {
            Settings.Global.putString(
                contentResolver,
                "policy_control",
                if (hidden) "immersive.full=*" else null
            )
        }
    }

    /**
     * 从悬浮桌面点开其他应用时立即收起悬浮层，
     * 不用等轮询，点击响应更快。
     */
    private inner class OverlayContext(base: Context) : ContextWrapper(base) {

        override fun startActivity(intent: Intent) = launch(intent, null)

        override fun startActivity(intent: Intent, options: Bundle?) = launch(intent, options)

        private fun launch(intent: Intent, options: Bundle?) {
            if (intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
                hideOverlay()
            }
            val safeIntent = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (options != null) {
                super.startActivity(safeIntent, options)
            } else {
                super.startActivity(safeIntent)
            }
        }
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "桌面悬浮窗",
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
            .setContentTitle("汉桌面悬浮模式")
            .setContentText("按 Home 自动回到汉桌面")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "HanOverlay"
        private const val CHANNEL_ID = "overlay_desktop"
        private const val NOTIFICATION_ID = 1001
        private const val QIANGU_LAUNCHER = "com.byd.qiangu.launcher"
        private const val LAUNCHER3 = "com.android.launcher3"

        /** 悬浮桌面是否正在显示；全局栏据此决定要不要动 system bars */
        @Volatile
        var isShowing: Boolean = false
            private set
    }
}

private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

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
        if (lifecycleRegistry.currentState != Lifecycle.State.INITIALIZED) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
        viewModelStore.clear()
    }
}
