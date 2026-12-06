package com.han.launcher.data

import android.content.Context
import android.media.AudioManager
import android.util.Log

/**
 * 仪表盘顶部那行歌名，来自系统媒体信息：
 *   `AudioManager.getPlayMediaInfo() : MediaInfo`
 *   `AudioManager.setPlayMediaInfo(mode, MediaInfo)`
 * `MediaInfo` 是 BYD 加的类（`android.hardware.bydauto.multimedia.MediaInfo`），
 * 字段：fileName / artistName / albumName / duration。
 *
 * 这个类只用于「设置 → 隐藏的仪表文字测试」：
 * 读当前媒体信息、写一段测试文字、再恢复，用来验证能不能占用仪表的歌名位。
 * 注意写的是系统级媒体状态，会影响车机媒体中心和本桌面的媒体卡显示，
 * 所以不要放进正式 UI，只在调试里手动触发。
 */
class BydMultimediaDevice(context: Context) {

    private val app: Context = context.applicationContext ?: context
    private val am: AudioManager? = runCatching {
        app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }.getOrNull()

    val available: Boolean get() = mediaInfoClass != null && am != null

    private val mediaInfoClass: Class<*>? = runCatching {
        Class.forName("android.hardware.bydauto.multimedia.MediaInfo")
    }.onFailure { Log.d(TAG, "没有 MediaInfo: ${it.message}") }.getOrNull()

    data class Snapshot(
        val fileName: String?,
        val artistName: String?,
        val albumName: String?,
        val duration: Int
    ) {
        fun line(): String = "file=${fileName ?: "-"} | artist=${artistName ?: "-"} | album=${albumName ?: "-"} | ${duration}s"
    }

    /** 读当前仪表/媒体中心正在显示的媒体信息 */
    fun snapshot(): Snapshot? {
        val manager = am ?: return null
        val info = runCatching {
            manager.javaClass.getMethod("getPlayMediaInfo").invoke(manager)
        }.onFailure { Log.w(TAG, "getPlayMediaInfo 失败: ${it.message}") }.getOrNull() ?: return null
        val c = info.javaClass
        fun field(name: String): Any? = runCatching { c.getField(name).get(info) }.getOrNull()
        return Snapshot(
            fileName = field("fileName") as? String,
            artistName = field("artistName") as? String,
            albumName = field("albumName") as? String,
            duration = (field("duration") as? Number)?.toInt() ?: 0
        )
    }

    /**
     * 把一段文字写进系统媒体信息（仪表看到的歌名）。
     * mode 是 AudioManager.setPlayMediaInfo 的第一个参数，原车媒体中心传什么没确认，
     * 先默认 0，测试时如果无效再试 1。
     */
    fun write(fileName: String, artistName: String, mode: Int = 0): Boolean {
        val manager = am ?: return false
        val infoCls = mediaInfoClass ?: return false
        HiddenApi.unseal()
        val info = runCatching { infoCls.getDeclaredConstructor().newInstance() }
            .onFailure { Log.w(TAG, "创建 MediaInfo 失败: ${it.message}") }
            .getOrNull() ?: return false
        runCatching {
            infoCls.getField("fileName").set(info, fileName)
            infoCls.getField("artistName").set(info, artistName)
            infoCls.getField("albumName").set(info, "汉桌面测试")
            infoCls.getField("duration").set(info, 0)
        }.onFailure { Log.w(TAG, "填 MediaInfo 失败: ${it.message}") }.getOrElse { return false }

        return runCatching {
            manager.javaClass.getMethod(
                "setPlayMediaInfo",
                Int::class.javaPrimitiveType,
                infoCls
            ).invoke(manager, mode, info)
            Log.i(TAG, "已写入媒体信息: $fileName / $artistName (mode=$mode)")
            true
        }.onFailure { Log.w(TAG, "setPlayMediaInfo 失败: ${it.message}") }.getOrDefault(false)
    }

    fun restore(s: Snapshot): Boolean =
        write(s.fileName ?: "", s.artistName ?: "")

    companion object {
        private const val TAG = "HanMultimedia"
    }
}
