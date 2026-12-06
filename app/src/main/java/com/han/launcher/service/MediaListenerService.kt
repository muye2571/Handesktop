package com.han.launcher.service

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.han.launcher.data.NotificationCenter

/** 「词」按钮的点击结果，调用方据此决定要不要提示/回退 */
enum class LyricToggle {
    /** 已经点到 QQ 音乐通知里的「词」，桌面歌词状态被切换 */
    OK,

    /** 通知监听没连上，压根拿不到 QQ 音乐的通知 */
    NOT_CONNECTED,

    /** 连上了，但通知里没有「词」这个 action（可能没在播放，或版本变了） */
    NO_ACTION
}

/**
 * 通知监听服务：
 *  1. 让本应用拿到「通知使用权」，从而通过 MediaSessionManager 读取歌名并控制播放；
 *  2. 顺带统计活跃通知数，给顶栏消息图标显示红点；
 *  3. 点 QQ 音乐通知里的「词」按钮，用来开关桌面歌词。
 *
 * 授权命令：
 *   adb shell cmd notification allow_listener \
 *     com.han.launcher/com.han.launcher.service.MediaListenerService
 *
 * 注意：BYD 车机的 ssc_skip 会在安装/强停后出现「已授权但未绑定」，
 * 表现为红点不亮、歌词点不动。所以这里额外提供 [ensureConnected]，
 * 由桌面启动和前台恢复时调 requestRebind 主动重连。
 */
class MediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        val keys = runCatching {
            activeNotifications.orEmpty().filter { it.packageName != packageName }.map { it.key }
        }.getOrDefault(emptyList())
        NotificationCenter.onConnected(keys)
        Log.i(TAG, "通知监听已连接，活跃通知 ${keys.size} 条")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
        NotificationCenter.setDisconnected()
        Log.w(TAG, "通知监听断开，尝试重连")
        ensureConnected(applicationContext)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        NotificationCenter.setDisconnected()
        super.onDestroy()
    }

    /**
     * 点 QQ 音乐通知里的「词」按钮：找到通知 action 并触发它的 PendingIntent，
     * 相当于在通知栏点一下「词」，用来开关桌面歌词。
     */
    private fun clickLyricsAction(): LyricToggle {
        // 服务已断时 activeNotifications 会抛异常或返回空，这里直接判成未连接
        val list = runCatching { activeNotifications }.getOrNull()
            ?: return LyricToggle.NOT_CONNECTED
        for (sbn in list) {
            if (!sbn.packageName.contains("qqmusic", true) &&
                !sbn.packageName.contains("tencent", true)
            ) continue
            val actions = sbn.notification?.actions ?: continue
            Log.d(TAG, "QQ音乐通知 actions=${actions.joinToString { it.title?.toString().orEmpty() }}")
            for (action in actions) {
                val title = action.title?.toString().orEmpty()
                if (title.contains("词") || title.contains("lyric", true)) {
                    val ok = runCatching { action.actionIntent.send() }.isSuccess
                    Log.d(TAG, "点击歌词按钮「$title」-> $ok")
                    return if (ok) LyricToggle.OK else LyricToggle.NO_ACTION
                }
            }
        }
        return LyricToggle.NO_ACTION
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (n.packageName == packageName) return
        NotificationCenter.onPosted(n.key)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (n.packageName == packageName) return
        NotificationCenter.onRemoved(n.key)
    }

    companion object {
        private const val TAG = "HanMedia"

        @Volatile
        private var instance: MediaListenerService? = null

        /** 通知监听是否真的在跑（不是「已授权」，是「已绑定」） */
        fun isConnected(): Boolean = instance != null

        /**
         * 没连上就请求系统重绑。仅在「已授权」时有效；未授权时静默失败。
         * 由 LauncherApp 的看门狗和 UI 点击时调用。
         */
        fun ensureConnected(context: Context) {
            if (instance != null) return
            runCatching {
                requestRebind(
                    ComponentName(context.packageName, MediaListenerService::class.java.name)
                )
                Log.i(TAG, "requestRebind 已发出")
            }.onFailure {
                Log.w(TAG, "requestRebind 失败（多半是没给通知使用权）: ${it.message}")
            }
        }

        /** 供桌面「词」按钮调用 */
        fun toggleLyrics(context: Context): LyricToggle {
            val svc = instance ?: run {
                ensureConnected(context)
                return LyricToggle.NOT_CONNECTED
            }
            return svc.clickLyricsAction()
        }
    }
}
