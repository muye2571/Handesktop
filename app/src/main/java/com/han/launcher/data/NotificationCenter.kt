package com.han.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 活跃通知计数，供顶栏消息图标显示红点。
 *
 * 数据来自 [com.han.launcher.service.MediaListenerService]（通知使用权）。
 * 排除本应用自己的通知，其他都算。
 */
object NotificationCenter {

    private val active = mutableSetOf<String>()

    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

    @Synchronized
    fun onPosted(key: String) {
        if (active.add(key)) _count.value = active.size
    }

    @Synchronized
    fun onRemoved(key: String) {
        if (active.remove(key)) _count.value = active.size
    }

    @Synchronized
    fun onConnected(keys: Collection<String>) {
        active.clear()
        active.addAll(keys)
        _count.value = active.size
    }
}
