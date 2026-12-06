package com.han.launcher.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.util.Log
import kotlin.concurrent.thread

/**
 * 仪表歌名测试：注册一个自己的 [MediaSession]，往里写标题，
 * 验证仪表会不会显示第三方 MediaSession 的内容。
 *
 * 背景：云听播放时仪表能显示节目名，`dumpsys media_session` 里
 * 云听的 session metadata 就是节目名；而 BYD 私有 `getPlayMediaInfo()`
 * 读不到第三方内容。所以仪表走的是标准 MediaSession 通道。
 *
 * 默认只注册 session、不播声音；如果仪表不理，再用 [start] 的
 * withSilence=true 播一段全 0 的 AudioTrack，让自己成为当前
 * 「媒体按键会话」。测试完务必 [stop]。
 */
class ClusterTestSession(context: Context) {

    private val app: Context = context.applicationContext ?: context

    private var session: MediaSession? = null
    private var track: AudioTrack? = null

    @Volatile
    private var writing = false

    val running: Boolean get() = session != null

    fun start(title: String, artist: String, withSilence: Boolean = false): Boolean {
        val ok = runCatching {
            val s = session ?: MediaSession(app, "HanClusterTest").also { session = it }
            s.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, "汉桌面测试")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, 0)
                    .build()
            )
            s.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PLAYING, 0, 1f)
                    .setActions(PlaybackState.ACTION_PLAY_PAUSE)
                    .build()
            )
            s.isActive = true
            true
        }.onFailure { Log.w(TAG, "创建 MediaSession 失败: ${it.message}") }.getOrDefault(false)
        if (!ok) return false

        if (withSilence) startSilence()
        Log.i(TAG, "session start: $title (silence=$withSilence)")
        return true
    }

    fun stop() {
        stopSilence()
        runCatching {
            session?.isActive = false
            session?.release()
        }
        session = null
        Log.i(TAG, "session stop")
    }

    /** 全 0 的 AudioTrack：不发声，但让系统认为我们正在播放媒体 */
    private fun startSilence() {
        if (track != null) return
        runCatching {
            val minBuf = AudioTrack.getMinBufferSize(
                8000,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(8000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf.coerceAtLeast(2048) * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            t.play()
            track = t
            writing = true
            thread(name = "han-silence") {
                val buf = ShortArray(800)
                while (writing) {
                    val n = runCatching { t.write(buf, 0, buf.size) }.getOrDefault(-1)
                    if (n < 0) break
                }
            }
            Log.i(TAG, "静音音轨已开始")
        }.onFailure { Log.w(TAG, "静音音轨失败: ${it.message}") }
    }

    private fun stopSilence() {
        writing = false
        runCatching {
            track?.stop()
            track?.release()
        }
        track = null
    }

    companion object {
        private const val TAG = "HanClusterTest"
    }
}
