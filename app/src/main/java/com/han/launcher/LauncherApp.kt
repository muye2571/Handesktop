package com.han.launcher

import android.app.Application
import android.content.BroadcastReceiver
import com.han.launcher.data.AmapTrafficLightBus
import com.han.launcher.data.AutoLaunchRunner
import com.han.launcher.data.BydClimateDataSource
import com.han.launcher.data.BydVehicleDataSource
import com.han.launcher.data.ClimateDataSource
import com.han.launcher.data.ClusterLightDisplay
import com.han.launcher.data.ClusterTrafficLightBridge
import com.han.launcher.data.HiddenApi
import com.han.launcher.data.InstrumentTitlePrefs
import com.han.launcher.data.InstrumentTitlePusher
import com.han.launcher.data.LightSdkManager
import com.han.launcher.data.MockClimateDataSource
import com.han.launcher.data.NativeLightPrefs
import com.han.launcher.data.NowPlayingRepository
import com.han.launcher.data.UiPrefs
import com.han.launcher.data.MockVehicleDataSource
import com.han.launcher.data.SystemStatusRepository
import com.han.launcher.data.VehicleDataSource
import com.han.launcher.data.automation.AutomationEngine
import com.han.launcher.data.automation.AutomationLog
import com.han.launcher.data.automation.AutomationStore
import com.han.launcher.service.MediaListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LauncherApp : Application() {

    /**
     * 车辆数据源：车机上有 BYD 胎压/行程接口就用真数据，
     * 在电脑上预览/模拟器上自动退回 mock。
     */
    val vehicleSource: VehicleDataSource by lazy {
        val mock = MockVehicleDataSource()
        val byd = BydVehicleDataSource(this, mock.state.value)
        if (byd.available) byd else mock
    }

    /**
     * 空调数据源：同上。
     */
    val climateSource: ClimateDataSource by lazy {
        val byd = BydClimateDataSource(this)
        if (byd.available) byd else MockClimateDataSource()
    }

    /** 顶栏状态：蓝牙 / WiFi / 信号 / 车内温度 / PM2.5 */
    val systemStatus: SystemStatusRepository by lazy { SystemStatusRepository(this) }

    /** 自动化规则引擎（设置 → 自动化） */
    val automationEngine: AutomationEngine by lazy {
        AutomationEngine(this, vehicleSource, climateSource, systemStatus)
    }

    private var trafficLightReceiver: BroadcastReceiver? = null

    /** 通知监听看门狗用 */
    private val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // 顶栏 5G 判断需要 ServiceState.getNrState()（隐藏 API）
        HiddenApi.unseal()
        UiPrefs.init(this)
        vehicleSource.start()
        climateSource.start()
        systemStatus.start()

        // 高德车机版红绿灯广播 + 可选的仪表推送
        trafficLightReceiver = AmapTrafficLightBus.register(this)
        ClusterTrafficLightBridge(this).start()

        // WHEN → THEN 自动化规则
        AutomationStore.init(this)
        AutomationLog.init(this)
        automationEngine.start()

        // 原生红绿灯 SDK（liblight.so），不依赖高德广播
        if (NativeLightPrefs.isEnabled(this)) {
            LightSdkManager.start(this)
        }

        // 红绿灯 → 仪表「媒体信息」位（setPlayMediaInfo）
        ClusterLightDisplay.init(this)

        // 桌面启动后自动打开指定应用（如 QQ 音乐），再定时回桌面
        AutoLaunchRunner.schedule(this)

        // 通知监听看门狗：车机 ssc_skip 会造成「已授权但未绑定」，
        // 表现为消息红点不亮、歌词按钮点不动，这里定期 requestRebind 把它拉回来
        watchdogScope.launch {
            while (isActive) {
                val connected = MediaListenerService.isConnected()
                if (!connected) MediaListenerService.ensureConnected(this@LauncherApp)
                delay(if (connected) 60_000L else 15_000L)
            }
        }

        // 歌名 → 仪表看门狗（设置 → 功能 → 投歌名到仪表）：
        // 系统媒体信息一变就会覆盖仪表文字。2 秒轮询；换歌时连推 3 次（间隔 800ms）
        // 抢在系统覆盖之前打上去，之后每 15 秒补推一次。
        val npRepo = NowPlayingRepository(this).also { it.start() }
        watchdogScope.launch {
            var lastPushed = ""
            var lastPushAt = 0L
            while (isActive) {
                if (InstrumentTitlePrefs.isEnabled(this@LauncherApp)) {
                    val title = npRepo.state.value.title
                    val now = System.currentTimeMillis()
                    if (title.isNotBlank() && title != lastPushed) {
                        lastPushed = title
                        lastPushAt = now
                        InstrumentTitlePusher.pushBurst(
                            this@LauncherApp,
                            title,
                            reason = "看门狗换歌"
                        )
                    } else if (title.isNotBlank() && now - lastPushAt >= 15_000) {
                        lastPushAt = now
                        InstrumentTitlePusher.pushOnce(
                            this@LauncherApp,
                            title,
                            reason = "看门狗补推"
                        )
                    }
                } else {
                    // 开关关掉：停止推送；下次打开后第一轮会重新推当前歌名
                    lastPushed = ""
                    lastPushAt = 0L
                }
                delay(2_000)
            }
        }
    }
}
