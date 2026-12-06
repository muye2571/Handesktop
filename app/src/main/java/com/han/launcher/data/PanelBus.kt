package com.han.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 全局面板请求：悬浮顶栏/底栏在其他应用上点击「应用」「设置」时，
 * 拉起 MainActivity 并告诉它要打开哪个面板。
 *
 * 用单例而不是 Intent extra，是因为 MainActivity 是 singleTask，
 * 已经在前台时 onNewIntent 不会重建 Compose，extra 传不进去。
 */
object PanelBus {

    const val APPS = "apps"
    const val SETTINGS = "settings"

    private val _panel = MutableStateFlow<String?>(null)
    val panel: StateFlow<String?> = _panel.asStateFlow()

    fun request(panel: String?) {
        _panel.value = panel
    }

    fun consume() {
        _panel.value = null
    }
}
