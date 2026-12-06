package com.han.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 活跃通知计数，供顶栏消息图标显示红点。
 *
 * 数据来自 [com.han.launcher.service.MediaListenerService]（通知使用权）。
 * 排除本应用自己的通知，其他都算。
 *
 * [connected] 表示通知监听服务当前是否真的连上：
 * 车机 BYD 的 ssc_skip 机制会在安装/强停后让「已授权但未绑定」，
 * 这时红点不会亮、歌词按钮也点不动，需要靠 requestRebind 重连。
 */
object NotificationCenter {

    private val active = mutableSetOf<String>()

    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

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
        _connected.value = true
    }

    @Synchronized
    fun setDisconnected() {
        _connected.value = false
        // 断开期间的增删不可靠，清空避免红点停在旧数字上
        if (active.isNotEmpty()) {
            active.clear()
            _count.value = 0
        }
    }
}
