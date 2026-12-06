package com.han.launcher.data

import android.content.Context

/** 「常用应用」：桌面固定 3 格，软件管家最多 7 格，长按/编辑可自定义 */
object QuickAppsPrefs {

    /** 桌面常用应用卡固定 3 格 */
    const val HOME_SLOTS = 3
    /** 软件管家「常用应用」最多 7 格（正好一行） */
    const val SLOTS = 7
    private const val FILE = "han_quick_apps"
    private const val KEY = "slots"

    fun load(context: Context): List<String> {
        val raw = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY, "")
            .orEmpty()
        val saved = raw.split("|").filter { it.isNotBlank() }
        return (saved + List(SLOTS) { "" }).take(SLOTS)
    }

    fun save(context: Context, slots: List<String>) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, slots.take(SLOTS).joinToString("|"))
            .apply()
    }
}
