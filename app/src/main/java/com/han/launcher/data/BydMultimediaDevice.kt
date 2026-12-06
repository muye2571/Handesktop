package com.han.launcher.data

import android.content.Context
import android.util.Log

/**
 * 仪表顶部那行「媒体信息」（原车放广播时显示节目名的那块）。
 *
 * 走的是 BYD 框架自己的 `BYDAutoMultimediaDevice`：
 *   getPlayMediaInfo() : MediaInfo
 *   setPlayMediaInfo(mediaType, MediaInfo) : int   // 0 = MULTIMEDIA_COMMAND_SUCCESS
 *
 * MediaInfo 字段：fileName / artistName / albumName / duration。
 * 之前走 AudioManager 的同名方法是错的——车机 framework 里只有
 * `BYDAutoMultimediaDevice.setPlayMediaInfo`，所以一直失败。
 *
 * 写的是系统级媒体状态，会影响车机媒体中心和本桌面媒体卡，只在调试验证时手动触发。
 */
class BydMultimediaDevice(context: Context) {

    private val app: Context = context.applicationContext ?: context
    private val ctx: Context = runCatching { BypassContext(app) }.getOrDefault(app)

    private val cls: Class<*>? = runCatching {
        Class.forName("android.hardware.bydauto.multimedia.BYDAutoMultimediaDevice")
    }.onFailure { Log.d(TAG, "没有 BYDAutoMultimediaDevice: ${it.message}") }.getOrNull()

    private val device: Any? = cls?.let { c ->
        runCatching { c.getMethod("getInstance", Context::class.java).invoke(null, ctx) }
            .onFailure { Log.w(TAG, "getInstance 失败: ${it.message}") }
            .getOrNull()
    }

    private val mediaInfoClass: Class<*>? = runCatching {
        Class.forName("android.hardware.bydauto.multimedia.MediaInfo")
    }.onFailure { Log.d(TAG, "没有 MediaInfo: ${it.message}") }.getOrNull()

    val available: Boolean get() = device != null && mediaInfoClass != null

    /** 最近一次写入的返回码 / 错误，设置页展示用 */
    @Volatile
    var lastResult: String = ""
        private set

    data class Snapshot(
        val fileName: String?,
        val artistName: String?,
        val albumName: String?,
        val duration: Int
    ) {
        fun line(): String =
            "file=${fileName ?: "-"} | artist=${artistName ?: "-"} | album=${albumName ?: "-"} | ${duration}s"
    }

    /** 读当前仪表/媒体中心正在显示的媒体信息 */
    fun snapshot(): Snapshot? {
        val d = device ?: return null
        val c = cls ?: return null
        val info = runCatching { c.getMethod("getPlayMediaInfo").invoke(d) }
            .onFailure { Log.w(TAG, "getPlayMediaInfo 失败: ${it.message}") }
            .getOrNull() ?: return null
        val ic = info.javaClass
        fun field(name: String): Any? = runCatching { ic.getField(name).get(info) }.getOrNull()
        return Snapshot(
            fileName = field("fileName") as? String,
            artistName = field("artistName") as? String,
            albumName = field("albumName") as? String,
            duration = (field("duration") as? Number)?.toInt() ?: 0
        )
    }

    /**
     * 把一段文字写进系统媒体信息（仪表看到的歌名）。
     * [mediaType] 用 MODE_MUSIC(=1)；返回 0 表示框架接受。
     */
    fun write(fileName: String, artistName: String, mediaType: Int = MODE_MUSIC): Boolean {
        val d = device
        val c = cls
        val infoCls = mediaInfoClass
        if (d == null || c == null || infoCls == null) {
            lastResult = "没有 BYDAutoMultimediaDevice / MediaInfo"
            Log.w(TAG, lastResult)
            return false
        }
        HiddenApi.unseal()
        val info = runCatching { infoCls.getDeclaredConstructor().newInstance() }
            .onFailure { Log.w(TAG, "创建 MediaInfo 失败: ${it.message}") }
            .getOrNull()
        if (info == null) {
            lastResult = "创建 MediaInfo 失败"
            return false
        }
        runCatching {
            infoCls.getField("fileName").set(info, fileName)
            infoCls.getField("artistName").set(info, artistName)
            infoCls.getField("albumName").set(info, "汉桌面")
            infoCls.getField("duration").set(info, 0)
        }.onFailure {
            Log.w(TAG, "填 MediaInfo 失败: ${it.message}")
            lastResult = "填字段失败: ${it.message}"
            return false
        }

        return runCatching {
            val m = c.getMethod(
                "setPlayMediaInfo",
                Int::class.javaPrimitiveType,
                infoCls
            )
            val ret = (m.invoke(d, mediaType, info) as? Number)?.toInt()
            val ok = ret == MULTIMEDIA_COMMAND_SUCCESS
            lastResult = "setPlayMediaInfo(type=$mediaType) ret=$ret"
            Log.i(TAG, "$lastResult ok=$ok")
            ok
        }.onFailure {
            lastResult = "setPlayMediaInfo 失败: ${it.message}"
            Log.w(TAG, lastResult)
            false
        }.getOrDefault(false)
    }

    fun restore(s: Snapshot): Boolean =
        write(s.fileName ?: "", s.artistName ?: "")

    companion object {
        private const val TAG = "HanMultimedia"

        /** BYDAutoMultimediaDevice.MODE_MUSIC */
        const val MODE_MUSIC = 1

        /** BYDAutoMultimediaDevice.MULTIMEDIA_COMMAND_SUCCESS */
        const val MULTIMEDIA_COMMAND_SUCCESS = 0
    }
}
