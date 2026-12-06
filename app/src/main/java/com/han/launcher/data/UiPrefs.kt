package com.han.launcher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 界面偏好：时钟在左/右 */
object UiPrefs {

    private const val FILE = "han_ui"
    private const val KEY_CLOCK_RIGHT = "clock_right"

    private val _clockRight = MutableStateFlow(false)
    val clockRight: StateFlow<Boolean> = _clockRight.asStateFlow()

    fun init(context: Context) {
        _clockRight.value = prefs(context).getBoolean(KEY_CLOCK_RIGHT, false)
    }

    fun setClockRight(context: Context, right: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLOCK_RIGHT, right).apply()
        _clockRight.value = right
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
