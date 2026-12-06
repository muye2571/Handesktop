package com.han.launcher.service

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.han.launcher.data.NotificationCenter

/**
 * 通知监听服务：
 *  1. 让本应用拿到「通知使用权」，从而通过 MediaSessionManager 读取歌名并控制播放；
 *  2. 顺带统计活跃通知数，给顶栏消息图标显示红点。
 *
 * 授权命令：
 *   adb shell cmd notification allow_listener \
 *     com.han.launcher/com.han.launcher.service.MediaListenerService
 */
class MediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        val keys = runCatching {
            activeNotifications.orEmpty().filter { it.packageName != packageName }.map { it.key }
        }.getOrDefault(emptyList())
        NotificationCenter.onConnected(keys)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * 点 QQ 音乐通知里的「词」按钮：找到通知 action 并触发它的 PendingIntent，
     * 相当于在通知栏点一下「词」，用来开关桌面歌词。
     */
    private fun clickLyricsAction(): Boolean {
        val list = runCatching { activeNotifications }.getOrNull() ?: return false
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
                    return ok
                }
            }
        }
        return false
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

        /** 供桌面「词」按钮调用；通知监听没连上时返回 false */
        fun toggleLyrics(context: Context): Boolean =
            instance?.clickLyricsAction() == true
    }
}
