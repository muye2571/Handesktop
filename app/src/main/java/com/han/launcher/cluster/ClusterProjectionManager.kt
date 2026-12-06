package com.han.launcher.cluster

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.widget.TextView

data class ClusterDisplayInfo(
    val id: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val densityDpi: Int,
    val isPrimary: Boolean
)

/**
 * 仪表盘投影的探测与实验入口。
 *
 * 车机上通常存在不止一个 Display（主屏 + 仪表副屏）。
 * 普通应用能否往副屏显示内容，取决于车机是否给第三方应用开放了对应权限，
 * 因此这里先做两件事：
 *   1. 枚举所有 Display，把 id / 分辨率打印出来；
 *   2. 用 Presentation 做一次真实投影尝试，把异常原样展示出来。
 *
 * 拿到实测结果后，再决定走 BYD 私有服务、ADB 授权还是官方 SDK。
 */
class ClusterProjectionManager(private val context: Context) {

    private val displayManager =
        context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    private var presentation: Presentation? = null

    fun displays(): List<ClusterDisplayInfo> {
        return displayManager.displays.map { display ->
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            display.getMetrics(metrics)
            ClusterDisplayInfo(
                id = display.displayId,
                name = display.name,
                width = metrics.widthPixels,
                height = metrics.heightPixels,
                densityDpi = metrics.densityDpi,
                isPrimary = display.displayId == Display.DEFAULT_DISPLAY
            )
        }
    }

    fun showTestPattern(displayId: Int): String {
        val display = displayManager.displays.firstOrNull { it.displayId == displayId }
            ?: return "找不到 displayId=$displayId"

        return try {
            presentation?.dismiss()
            val view = TextView(context).apply {
                text = "仪表盘投影测试\nDISPLAY ${display.displayId}\n${display.name}"
                setTextColor(Color.WHITE)
                textSize = 24f
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#B71C1C"))
            }
            presentation = Presentation(context, display).apply {
                setContentView(view)
                show()
            }
            "已尝试投影到 ${display.name}"
        } catch (e: Exception) {
            "投影失败：${e.javaClass.simpleName} ${e.message ?: ""}"
        }
    }

    fun dismiss() {
        presentation?.dismiss()
        presentation = null
    }
}
