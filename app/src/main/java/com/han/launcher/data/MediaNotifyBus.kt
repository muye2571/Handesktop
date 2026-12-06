package com.han.launcher.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 无障碍服务从媒体通知里解析出来的歌曲信息，供界面读取。
 * （BYD 拦截了第三方通知监听，只能走无障碍读通知。）
 */
object MediaNotifyBus {
    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state.asStateFlow()

    fun update(np: NowPlaying) {
        _state.value = np
    }

    fun clear() {
        _state.value = NowPlaying()
    }
}
