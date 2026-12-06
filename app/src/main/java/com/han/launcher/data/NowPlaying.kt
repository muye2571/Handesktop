package com.han.launcher.data

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 当前正在播放的媒体信息 */
data class NowPlaying(
    val title: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val available: Boolean = false,
    /** 专辑封面（能读到 MediaSession 元数据时才有，车机上通常为空） */
    val artwork: android.graphics.Bitmap? = null
)

/**
 * 通过 MediaSessionManager 读取当前播放的音乐并控制播放。
 * 需要通知使用权（NotificationListenerService）：
 *   adb shell cmd notification allow_listener com.han.launcher/com.han.launcher.service.MediaListenerService
 */
class NowPlayingRepository(private val context: Context) {

    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state.asStateFlow()

    private val manager: MediaSessionManager? = runCatching {
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    }.getOrNull()

    private var controller: MediaController? = null

    /** 通知使用权对应的组件；getActiveSessions 必须传它，传 null 会报缺权限 */
    private val listenerComponent = ComponentName(
        context,
        com.han.launcher.service.MediaListenerService::class.java
    )

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list ->
            bind(pickSession(list))
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onSessionDestroyed() {
            controller = null
            _state.value = NowPlaying()
        }
    }

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main
    )
    private var busJob: kotlinx.coroutines.Job? = null
    private var playJob: kotlinx.coroutines.Job? = null

    fun start() {
        // 无障碍读到的通知歌名（BYD 拦截了通知监听，这是目前唯一能拿歌名的路）
        busJob = scope.launch {
            MediaNotifyBus.state.collect { np ->
                if (np.available) _state.value = np
            }
        }

        // 播放状态 + 歌名：
        //  播放状态用 AudioManager.isMusicActive()（不需要权限）；
        //  歌名用 BYD 给 AudioManager 加的 getPlayMediaInfo()（MediaInfo：fileName/artistName/albumName），
        //  也就是原车状态栏那套数据。反射调用，读不到就保持原值。
        playJob = scope.launch {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            var tick = 0
            while (isActive) {
                // 优先用 MediaSession 的真实播放状态；QQ 音乐暂停时
                // isMusicActive 可能仍是 true，会把图标卡在“暂停”上。
                val sessionState = controller?.playbackState?.state
                val playing = when (sessionState) {
                    PlaybackState.STATE_PLAYING -> true
                    PlaybackState.STATE_PAUSED,
                    PlaybackState.STATE_STOPPED,
                    PlaybackState.STATE_NONE -> false
                    else -> runCatching { am?.isMusicActive == true }.getOrDefault(false)
                }

                var title: String? = null
                var artist: String? = null
                if (am != null && tick % 2 == 0) {
                    val info = bydMediaInfo(am)
                    title = info?.first
                    artist = info?.second
                }

                _state.update { s ->
                    s.copy(
                        playing = playing,
                        title = title?.takeIf { it.isNotEmpty() } ?: s.title,
                        artist = artist?.takeIf { it.isNotEmpty() } ?: s.artist,
                        available = s.available || !title.isNullOrEmpty()
                    )
                }
                tick++
                kotlinx.coroutines.delay(800)
            }
        }

        val m = manager ?: return
        runCatching { m.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent) }
            .onFailure { Log.w(TAG, "addOnActiveSessionsChangedListener 失败: ${it.message}") }
        runCatching { m.getActiveSessions(listenerComponent) }
            .onSuccess { bind(pickSession(it)) }
            .onFailure { Log.w(TAG, "getActiveSessions 失败（可能没给通知使用权）: ${it.message}") }
    }

    private var loggedMediaInfo = false

    /**
     * BYD 在车机 AudioManager 上加了 getPlayMediaInfo()，
     * 返回 android.hardware.bydauto.multimedia.MediaInfo（Parcelable），
     * 字段：fileName（歌名）/ artistName（歌手）/ albumName（专辑）/ duration。
     * 原车状态栏显示的歌名就是这套数据。
     */
    private fun bydMediaInfo(am: android.media.AudioManager): Pair<String, String>? = runCatching {
        val info = am.javaClass.getMethod("getPlayMediaInfo").invoke(am)
            ?: return@runCatching null
        if (!loggedMediaInfo) {
            Log.d(TAG, "byd MediaInfo: $info")
            loggedMediaInfo = true
        }
        val cls = info.javaClass
        fun str(name: String): String = runCatching {
            cls.getDeclaredField(name).apply { isAccessible = true }.get(info) as? String ?: ""
        }.getOrDefault("")

        val title = str("fileName").substringBeforeLast('.').ifEmpty { str("albumName") }
        if (title.isEmpty()) null else title to str("artistName")
    }.getOrNull()

    fun stop() {
        busJob?.cancel()
        playJob?.cancel()
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(controllerCallback)
        controller = null
    }

    /** 优先选正在播放的会话，其次选有元数据的，避免绑到空的媒体中心会话 */
    private fun pickSession(list: List<MediaController>?): MediaController? {
        if (list.isNullOrEmpty()) return null
        return list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull { it.metadata != null }
            ?: list.first()
    }

    private fun bind(c: MediaController?) {
        controller?.unregisterCallback(controllerCallback)
        controller = c
        c?.registerCallback(controllerCallback)
        refresh()
    }

    private fun refresh() {
        // 会话被销毁时会回调 onSessionDestroyed 清空，这里拿不到 controller 直接返回，
        // 避免把无障碍从通知里读到的歌名冲掉
        val c = controller ?: return
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        val artwork = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (title.isEmpty()) {
            // 车机上有些会话（BYD 媒体中心）没有元数据，只同步播放状态，别清空歌名
            _state.update { it.copy(playing = playing) }
            return
        }
        _state.value = NowPlaying(
            title = title,
            artist = artist,
            playing = playing,
            available = true,
            artwork = artwork
        )
        Log.d(TAG, "now playing: $title / $artist playing=$playing")
    }

    fun toggle() {
        val c = controller
        if (c != null) {
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
            else c.transportControls.play()
        } else {
            sendKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
    }

    fun next() {
        if (controller != null) controller?.transportControls?.skipToNext()
        else sendKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun previous() {
        if (controller != null) controller?.transportControls?.skipToPrevious()
        else sendKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    /** 拿不到 MediaController 时退回按键事件（BYD 拦截了通知监听，暂时只能这样） */
    private fun sendKey(keyCode: Int) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val now = android.os.SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, keyCode, 0))
        }.onFailure { Log.w(TAG, "sendKey 失败: ${it.message}") }
    }

    companion object {
        private const val TAG = "HanMedia"
    }
}
