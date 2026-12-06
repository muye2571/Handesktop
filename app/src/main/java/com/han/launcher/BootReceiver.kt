package com.han.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.han.launcher.service.OverlayBarsService
import com.han.launcher.service.OverlayDesktopService
import com.han.launcher.util.OverlayPrefs
import com.han.launcher.util.PermissionUtils

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        // 其他应用上的全局顶栏/底栏：默认开启，开机自动恢复
        OverlayBarsService.ensureStarted(context)

        // 已经是系统默认桌面时不需要悬浮桌面，否则按 Home 时悬浮层会盖在桌面上
        if (PermissionUtils.isDefaultLauncher(context)) {
            OverlayPrefs.setEnabled(context, false)
            return
        }

        // 用户启用过悬浮桌面：开机直接恢复，这是车机上的主要工作模式
        if (OverlayPrefs.isEnabled(context)) {
            val service = Intent(context, OverlayDesktopService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(service)
                } else {
                    context.startService(service)
                }
            }
            return
        }

        // 未启用悬浮模式时，尝试拉起 Activity 作为兜底。
        // Android 10 起后台启动 Activity 有限制，失败也不影响系统 HOME。
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
