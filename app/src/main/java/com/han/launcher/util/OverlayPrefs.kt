package com.han.launcher.util

import android.content.Context

/**
 * 记录用户是否主动启用了悬浮桌面。
 * 用于区分「用户点停止」和「启动应用后临时隐藏」，
 * 避免无障碍服务把用户关掉的悬浮桌面又拉起来。
 */
object OverlayPrefs {

    private const val FILE = "overlay_prefs"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}
