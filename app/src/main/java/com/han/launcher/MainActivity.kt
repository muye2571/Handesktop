package com.han.launcher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.han.launcher.data.PanelBus
import com.han.launcher.service.OverlayBarsService
import com.han.launcher.ui.HomeScreen
import com.han.launcher.ui.theme.HanTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        // 顶栏要读移动信号/5G，需要普通运行时权限（只需授权一次）
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), 1001)
        }

        handlePanelIntent(intent)
        OverlayBarsService.ensureStarted(this)

        val app = application as LauncherApp
        setContent {
            HanTheme {
                HomeScreen(
                    vehicleSource = app.vehicleSource,
                    climateSource = app.climateSource,
                    systemStatus = app.systemStatus
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 从设置里开启「全局顶栏/底栏」后回到桌面就立即生效
        OverlayBarsService.ensureStarted(this)
    }

    private fun handlePanelIntent(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_PANEL)) {
            PanelBus.APPS -> PanelBus.request(PanelBus.APPS)
            PanelBus.SETTINGS -> PanelBus.request(PanelBus.SETTINGS)
        }
        intent?.removeExtra(EXTRA_PANEL)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePanelIntent(intent)
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    companion object {
        const val EXTRA_PANEL = "panel"
    }
}
