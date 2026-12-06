package com.han.launcher.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.han.launcher.data.BydPanoramaDevice
import com.han.launcher.data.MediaNotifyBus
import com.han.launcher.data.NowPlaying
import com.han.launcher.data.SteeringWheelPrefs
import com.han.launcher.data.WheelDiagnostics
import com.han.launcher.util.OverlayPrefs

/**
 * 1. 原来的用途：千古桌面回到前台时重新拉起悬浮桌面。
 * 2. 新用途：从媒体通知里解析歌名/歌手，给桌面底栏显示
 *    （BYD 拒绝第三方通知监听，只能靠无障碍读通知）。
 */
class LauncherAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // 允许接收方向盘/媒体按键；读取 360 窗口里的视角按钮需要交互窗口权限
        serviceInfo?.let { info ->
            info.flags = info.flags or
                AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            serviceInfo = info
            Log.d(WHEEL_TAG, "服务已连接，flags=${info.flags}")
        }
    }

    private val pano by lazy { BydPanoramaDevice(this) }

    @Volatile
    private var foregroundPkg = ""

    /** 给全局顶栏/底栏用的 WindowManager（无障碍服务的 context 才允许加 type 2032 窗口） */
    private var overlayWindowManager: android.view.WindowManager? = null

    /**
     * 以无障碍悬浮窗（TYPE_ACCESSIBILITY_OVERLAY = 2032）形式挂载一个 View。
     * 千古桌面就是这么做的：不隐藏原车系统栏，用更高层级的无障碍悬浮窗直接盖在上面，
     * 这样应用仍按系统栏留边，不会被我们的栏盖住。
     */
    fun addOverlayWindow(view: android.view.View, lp: android.view.WindowManager.LayoutParams): Boolean =
        runCatching {
            val wm = overlayWindowManager
                ?: (getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager)
                    .also { overlayWindowManager = it }
            wm.addView(view, lp)
            true
        }.onFailure { android.util.Log.w("HanAccessibility", "addOverlayWindow 失败: ${it.message}") }
            .getOrDefault(false)

    fun removeOverlayWindow(view: android.view.View) {
        runCatching { overlayWindowManager?.removeView(view) }
    }

    private var lastPanoCheckAt = 0L
    private var lastPanoActive: Boolean? = null

    /**
     * 360 是否在当前前台。用 UsageStats 查最近的前台包，
     * 比无障碍的 window 事件可靠（360 有时是覆盖层）。
     * 返回 null 表示查不到，交给 BYD 全景接口判断。
     */
    private fun panoForegroundState(): Boolean? = runCatching {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        // 窗口要足够长，否则桌面启动超过 10 秒就查不到前台包
        val events = usm.queryEvents(now - 5 * 60_000, now)
        var last = ""
        var count = 0
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                last = e.packageName.orEmpty()
                count++
            }
        }
        if (count == 0) {
            Log.d(WHEEL_TAG, "UsageStats 没有前台事件")
            return@runCatching null
        }
        Log.d(WHEEL_TAG, "最近前台=$last")
        listOf(
            "pano", "avm", "surround", "360",
            "com.byd.avc", "cameramanager", "auto_camera"
        ).any { last.contains(it, true) }
    }.getOrNull()

    private fun panoActive(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPanoCheckAt < 800) return lastPanoActive ?: false
        lastPanoCheckAt = now
        val fg = panoForegroundState()
        val active = fg ?: runCatching { pano.available && pano.isOn() }.getOrDefault(false)
        lastPanoActive = active
        return active
    }

    /**
     * 方向盘控制（设置里单独开关）：
     *  - 静音/滚轮按下（293）在所有场景都改成播放/暂停，包括 360 界面；
     *  - 360 打开时：滚轮上/下 = 前/后视角，上一曲/下一曲 = 左/右视角。
     *
     * 360 的切换方式参考千古桌面：不调 setPanoOperation，而是用无障碍
     * `findAccessibilityNodeInfosByViewId` 找到 AutoVideo 的视角按钮并点击
     * （view id 见 [AVC_VIEW_IDS]）。这是实车验证过的路径。
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        Log.d(
            WHEEL_TAG,
            "onKeyEvent ${KeyEvent.keyCodeToString(event.keyCode)} action=${event.action} " +
                "enabled=${SteeringWheelPrefs.isEnabled(this)}"
        )
        if (!SteeringWheelPrefs.isEnabled(this)) return false

        val code = event.keyCode
        val isDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val isScroll = code == KEY_AUTO_VOLUME_UP || code == KEY_AUTO_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
        val isTrack = code == KeyEvent.KEYCODE_MEDIA_PREVIOUS ||
            code == KeyEvent.KEYCODE_MEDIA_NEXT ||
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
        val isMute = code == KEY_AUTO_VOLUME_MUTE ||
            code == KeyEvent.KEYCODE_MUTE || code == KeyEvent.KEYCODE_VOLUME_MUTE

        WheelDiagnostics.recordKey(
            KeyEvent.keyCodeToString(code),
            if (event.action == KeyEvent.ACTION_DOWN) "down" else "up",
            avcPresent()
        )

        // 滚轮按下 = 播放/暂停：放在 360 分支之前，保证任何界面都生效。
        // 千古桌面也是只把 88/87/291/292 映射到 360 按钮，293 始终走播放/暂停。
        if (isMute) {
            if (isDown) {
                Log.d(WHEEL_TAG, "滚轮按下 -> 播放/暂停")
                sendPlayPause()
                WheelDiagnostics.recordAction("播放/暂停")
            }
            return true
        }

        if (!isScroll && !isTrack) return false

        if (avcPresent()) {
            val viewId = AVC_VIEW_IDS[code]
            if (viewId != null) {
                if (isDown) {
                    val clicked = clickAvcNode(viewId)
                    Log.d(WHEEL_TAG, "360 视角 $viewId clicked=$clicked")
                    WheelDiagnostics.recordAction(
                        "360 ${viewId.substringAfterLast('/')} clicked=$clicked",
                        avc = true
                    )
                    // 无障碍节点找不到时退回 BYD 全景接口（历史方案，部分固件无效）
                    if (!clicked) {
                        val operation = when (viewId) {
                            AVC_FRONT -> BydPanoramaDevice.FRONT
                            AVC_BACK -> BydPanoramaDevice.REAR
                            AVC_LEFT -> BydPanoramaDevice.LEFT
                            AVC_RIGHT -> BydPanoramaDevice.RIGHT
                            else -> 0
                        }
                        if (operation != 0) {
                            Log.d(WHEEL_TAG, "节点未找到，setOperation=$operation")
                            pano.setOperation(operation)
                        }
                    }
                }
                // 360 里消费这些键，避免同时调音量/切歌
                return true
            }
        }

        // 非 360 场景不拦截滚轮/曲目键，保持原车音量/切歌
        return false
    }

    /** 当前屏幕上是否存在 AutoVideo（360）窗口；比只看前台包可靠 */
    private fun avcPresent(): Boolean = runCatching {
        val active = rootInActiveWindow
        if (active != null) {
            val pkg = active.packageName?.toString()
            active.recycle()
            if (pkg == AVC_PACKAGE) return@runCatching true
        }
        windows.any { w ->
            val root = w.root ?: return@any false
            val pkg = root.packageName?.toString()
            root.recycle()
            pkg == AVC_PACKAGE
        }
    }.getOrDefault(false)

    /**
     * 在 360 的所有窗口里按 view id 找视角按钮并点击。
     * 点击顺序：节点自己可点 → 父节点可点 → 按节点中心做一次手势点击。
     */
    private fun clickAvcNode(viewId: String): Boolean {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        runCatching {
            rootInActiveWindow?.let { if (it.packageName?.toString() == AVC_PACKAGE) roots += it else it.recycle() }
            windows.forEach { w ->
                val root = w.root ?: return@forEach
                if (root.packageName?.toString() == AVC_PACKAGE) roots += root else root.recycle()
            }
        }.onFailure { Log.w(WHEEL_TAG, "collectAvcRoots: ${it.message}") }

        var clicked = false
        for (root in roots) {
            val nodes = runCatching {
                root.findAccessibilityNodeInfosByViewId(viewId)
            }.getOrNull()
            val node = nodes?.firstOrNull()
            if (node != null) {
                clicked = clickNode(node)
                node.recycle()
                nodes.drop(1).forEach { it.recycle() }
            }
            if (clicked) break
        }
        roots.forEach { it.recycle() }
        return clicked
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val parent = node.parent
        if (parent != null) {
            val ok = parent.isClickable &&
                parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            parent.recycle()
            if (ok) return true
        }
        // 有些 AutoVideo 按钮的可点区域在父容器上，节点本身 clickable=false，
        // 直接用节点中心补一次手势点击。
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun sendPlayPause() {
        runCatching {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(
                KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
            )
            am.dispatchMediaKeyEvent(
                KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0)
            )
        }.onFailure { Log.w(WHEEL_TAG, "播放/暂停失败: ${it.message}") }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> onWindowChanged(e)
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> onNotification(e)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // 高德导航界面的红绿灯读秒只存在于 UI 里，先抓文本节点诊断
                if (e.packageName?.toString() == AMAP_PACKAGE) dumpAmapUi()
            }
        }
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            e.packageName?.toString() == AMAP_PACKAGE
        ) {
            dumpAmapUi()
        }
    }

    private var lastAmapUiAt = 0L

    /** 诊断用：把高德界面的文本/描述节点打到 HanAmapUi，找红绿灯读秒 */
    private fun dumpAmapUi() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAmapUiAt < 2000) return
        lastAmapUiAt = now
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != AMAP_PACKAGE) {
            root.recycle()
            return
        }
        val sb = StringBuilder()
        val light = StringBuilder()
        collectText(root, 0, sb, light, intArrayOf(0))
        root.recycle()
        if (sb.isNotEmpty()) {
            Log.d(AMAP_UI_TAG, sb.toString())
        }
        if (light.isNotEmpty()) {
            Log.d(AMAP_UI_TAG, "LIGHT ${light.toString()}")
        }
    }

    private fun collectText(
        node: AccessibilityNodeInfo,
        depth: Int,
        out: StringBuilder,
        light: StringBuilder,
        count: IntArray
    ) {
        if (depth > 12 || count[0] > 400 || out.length > 1800) return
        count[0]++
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (text.isNotBlank() || desc.isNotBlank()) {
            out.append("  ".repeat(depth))
                .append("t=").append(text)
                .append(" d=").append(desc)
                .append(" id=").append(node.viewIdResourceName.orEmpty())
                .append(';')
            if (text.contains("红") || text.contains("绿") || text.contains("黄") ||
                text.contains("秒") || desc.contains("红") || desc.contains("绿") ||
                desc.contains("秒")
            ) {
                light.append(text).append('/').append(desc).append("; ")
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectText(child, depth + 1, out, light, count)
            child.recycle()
        }
    }

    private fun onWindowChanged(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        foregroundPkg = pkg
        Log.d(TAG, "window changed: $pkg")

        if (pkg == QIANGU_LAUNCHER && OverlayPrefs.isEnabled(this)) {
            Log.d(TAG, "系统桌面回到前台，重新拉起悬浮桌面")
            val intent = Intent(this, OverlayDesktopService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
    }

    private fun onNotification(e: AccessibilityEvent) {
        Log.d(TAG, "notify event from ${e.packageName} / ${e.className} / data=${e.parcelableData?.javaClass?.simpleName}")
        val n = e.parcelableData as? Notification ?: return
        val extras = n.extras ?: return

        // 只处理媒体通知
        val isMedia = n.category == Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            extras.containsKey("android.mediaSession")
        if (!isMedia) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        // 通知里带「暂停」按钮说明正在播放
        val playing = n.actions?.any { a ->
            val t = a.title?.toString().orEmpty()
            t.contains("暂停") || t.contains("Pause", ignoreCase = true)
        } ?: false

        Log.d(TAG, "media notify: $title / $text playing=$playing")
        MediaNotifyBus.update(
            NowPlaying(
                title = title,
                artist = text,
                playing = playing,
                available = true
            )
        )
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val TAG = "HanAccessibility"
        private const val WHEEL_TAG = "HanWheel"
        private const val AMAP_PACKAGE = "com.byd.automap"
        private const val AMAP_UI_TAG = "HanAmapUi"
        private const val QIANGU_LAUNCHER = "com.byd.qiangu.launcher"

        // BYD 方向盘自定义键值（实测：291/292/293）
        private const val KEY_AUTO_VOLUME_UP = 291
        private const val KEY_AUTO_VOLUME_DOWN = 292
        private const val KEY_AUTO_VOLUME_MUTE = 293

        // 千古桌面的 AutoVideo 视角按钮 id（dexdump 提取，实车可用）
        private const val AVC_PACKAGE = "com.byd.avc"
        private const val AVC_FRONT = "com.byd.avc:id/hc_front_2d_button"
        private const val AVC_BACK = "com.byd.avc:id/hc_back_2d_button"
        private const val AVC_LEFT = "com.byd.avc:id/hc_left_2d_button"
        private const val AVC_RIGHT = "com.byd.avc:id/hc_right_2d_button"

        private val AVC_VIEW_IDS = mapOf(
            KEY_AUTO_VOLUME_UP to AVC_FRONT,
            KEY_AUTO_VOLUME_DOWN to AVC_BACK,
            KeyEvent.KEYCODE_VOLUME_UP to AVC_FRONT,
            KeyEvent.KEYCODE_VOLUME_DOWN to AVC_BACK,
            KeyEvent.KEYCODE_DPAD_UP to AVC_FRONT,
            KeyEvent.KEYCODE_DPAD_DOWN to AVC_BACK,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS to AVC_LEFT,
            KeyEvent.KEYCODE_MEDIA_NEXT to AVC_RIGHT,
            KeyEvent.KEYCODE_DPAD_LEFT to AVC_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT to AVC_RIGHT
        )

        @Volatile
        private var instance: LauncherAccessibilityService? = null

        /** 给全局顶栏/底栏用：拿到正在运行的无障碍服务实例 */
        fun host(): LauncherAccessibilityService? = instance

        /** 模拟系统返回键（桌面接管 Home 之后，返回键需要靠无障碍全局动作） */
        fun goBack(): Boolean =
            instance?.performGlobalAction(GLOBAL_ACTION_BACK) ?: false

        /** 打开原车最近任务（底栏正方形图标那个界面） */
        fun openRecents(): Boolean {
            val ok = instance?.performGlobalAction(GLOBAL_ACTION_RECENTS) ?: false
            Log.d(TAG, "openRecents -> $ok")
            return ok
        }

        /**
         * 拉下原车通知/消息列表。
         * 优先无障碍全局动作；部分车机不支持，再退回 StatusBarManager（EXPAND_STATUS_BAR）。
         */
        fun openNotifications(context: android.content.Context): Boolean {
            val ok = instance?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) ?: false
            if (ok) return true
            val fallback = runCatching {
                val sb = context.getSystemService("statusbar") ?: return@runCatching false
                val m = sb.javaClass.getMethod("expandNotificationsPanel")
                m.invoke(sb)
                true
            }.getOrDefault(false)
            Log.d(TAG, "openNotifications -> 无障碍=$ok, statusbar=$fallback")
            return fallback
        }
    }
}
