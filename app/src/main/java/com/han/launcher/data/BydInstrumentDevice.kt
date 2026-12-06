package com.han.launcher.data

import android.content.Context
import android.util.Log
import java.lang.reflect.Method

/**
 * 仪表媒体文字推送（框架里真正的仪表歌名接口）。
 *
 * `BYDAutoInstrumentDevice` 除了各种 getter，还有一组 sendMusic*：
 *   sendMusicName(String)            -> 仪表顶部歌名
 *   sendMusicSource(int)             -> 来源（MUSIC_SOURCE_YUNTING / BT / FM ...）
 *   sendMusicState(int)              -> MUSIC_PLAY / MUSIC_PAUSE / MUSIC_STOP
 *   sendMusicPlaybackProgress(int)
 *   sendMusicInfo(byte[])
 *
 * sendMusicName 内部把字符串转成 UnicodeLittleUnmarked 字节后交给
 * MediaStateDelegate.sendMusicInfo()，长度上限 255 字节。
 * 权限是 BYDAUTO_INSTRUMENT_SET（signature），照旧用 [BypassContext] 绕过。
 *
 * 只用于隐藏的仪表测试，验证完要发 stop 恢复。
 */
class BydInstrumentDevice(context: Context) {

    private val ctx: Context = BypassContext(context.applicationContext ?: context)

    private val cls: Class<*>? = runCatching {
        Class.forName("android.hardware.bydauto.instrument.BYDAutoInstrumentDevice")
    }.onFailure { Log.d(TAG, "没有 BYDAutoInstrumentDevice: ${it.message}") }.getOrNull()

    private val device: Any? = cls?.let { c ->
        runCatching { c.getMethod("getInstance", Context::class.java).invoke(null, ctx) }
            .onFailure { Log.w(TAG, "getInstance 失败: ${it.message}") }
            .getOrNull()
    }

    val available: Boolean get() = device != null

    /** 仪表顶部歌名 */
    fun sendMusicName(name: String): Int? = call("sendMusicName", name)

    fun sendMusicSource(source: Int): Int? = call("sendMusicSource", source)

    fun sendMusicState(state: Int): Int? = call("sendMusicState", state)

    fun sendMusicProgress(progress: Int): Int? = call("sendMusicPlaybackProgress", progress)

    /** 读框架里的静态常量值（MUSIC_SOURCE_* / MUSIC_*） */
    fun constant(name: String): Int? = runCatching {
        cls?.getField(name)?.getInt(null)
    }.onFailure { Log.d(TAG, "没有常量 $name") }.getOrNull()

    /** 测试用：推一行文字并标记为正在播放（来源用 OTHERS，取不到就用 0） */
    fun sendTestPlaying(name: String): Boolean {
        val src = constant("MUSIC_SOURCE_OTHERS") ?: constant("MUSIC_SOURCE_YUNTING") ?: 0
        val play = constant("MUSIC_PLAY") ?: 1
        Log.i(TAG, "测试推送 name=$name source=$src state=$play")
        sendMusicSource(src)
        sendMusicState(play)
        return sendMusicName(name) != null
    }

    /**
     * 推文字并回传三步的原始返回码，方便在车机上判断是哪一步被拒。
     * 返回格式：src=.. state=.. name=..
     */
    fun pushText(name: String): String {
        val src = constant("MUSIC_SOURCE_OTHERS") ?: constant("MUSIC_SOURCE_YUNTING") ?: 0
        val play = constant("MUSIC_PLAY") ?: 1
        val rs = sendMusicSource(src)
        val rp = sendMusicState(play)
        val rn = sendMusicName(name)
        val msg = "src($src)=$rs state($play)=$rp name=$rn"
        Log.i(TAG, "pushText $msg")
        return msg
    }

    fun stopMusic() {
        val stop = constant("MUSIC_STOP") ?: 0
        sendMusicState(stop)
    }

    fun logConstants() {
        listOf(
            "MUSIC_SOURCE_OTHERS", "MUSIC_SOURCE_YUNTING", "MUSIC_SOURCE_BT",
            "MUSIC_SOURCE_FM", "MUSIC_SOURCE_LOCAL", "MUSIC_PLAY",
            "MUSIC_PAUSE", "MUSIC_STOP"
        ).forEach { n ->
            Log.i(TAG, "$n = ${constant(n)}")
        }
    }

    private fun call(name: String, vararg args: Any?): Int? {
        val target = device ?: return null
        val c = cls ?: return null
        val m: Method = runCatching {
            c.methods.first { it.name == name && it.parameterTypes.size == args.size }
        }.getOrNull() ?: run {
            Log.w(TAG, "没有方法 $name/${args.size}")
            return null
        }
        return runCatching { (m.invoke(target, *args) as? Number)?.toInt() }
            .onFailure { Log.w(TAG, "$name 失败: ${it.message}") }
            .getOrNull()
    }

    companion object {
        private const val TAG = "HanInstrument"
    }
}
