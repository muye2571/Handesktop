package com.han.launcher.data

import android.content.Context
import android.util.Log

/**
 * 把红绿灯读秒塞进仪表「媒体信息」位。
 *
 * 车机播放广播/音乐时，仪表顶部那块显示节目名的区域来自系统媒体信息：
 * `AudioManager.getPlayMediaInfo()` / `setPlayMediaInfo(mode, MediaInfo)`。
 * 之前实测这条通道能写进去（`sendMusicName` 那套框架接口在车机上没反应）。
 *
 * 规则：
 * - 第一次写之前先存一份原媒体信息，读秒结束后原样恢复，不把用户的歌名弄丢；
 * - 每秒刷新一次，避免被媒体中心的状态覆盖；
 * - 写的是系统级状态，会临时改动媒体中心和桌面媒体卡，所以只在开关打开时用。
 */
class ClusterLightDisplay private constructor(context: Context) {

    private val app: Context = context.applicationContext ?: context
    // 仪表顶部文字：v38 实测可用的是 BYDAutoInstrumentDevice 通道；
    // BYDAutoMultimediaDevice 只是写系统媒体信息，仪表不一定认，作为兜底。
    private val instrument = BydInstrumentDevice(app)
    private val media = BydMultimediaDevice(app)
    private var saved: BydMultimediaDevice.Snapshot? = null
    private var lastText = ""
    private var lastWriteAt = 0L

    @Volatile
    var lastResult: String = "未推送"
        private set

    val available: Boolean get() = media.available

    /** 推一行文字到仪表媒体位；同一句话 800ms 内不重复写 */
    fun show(text: String, force: Boolean = false): Boolean {
        if (text.isEmpty()) return false
        if (!instrument.available && !media.available) {
            lastResult = "车机没有仪表/媒体接口"
            return false
        }
        val now = System.currentTimeMillis()
        if (!force && text == lastText && now - lastWriteAt < 800) return true
        if (saved == null) saved = runCatching { media.snapshot() }.getOrNull()
        // 优先走 BYDAutoInstrumentDevice（v38 实测能写到仪表顶部），失败再退回媒体信息通道
        val ok = instrument.sendTestPlaying(text) || media.write(text, ARTIST)
        lastText = text
        lastWriteAt = now
        lastResult = if (ok) "已推送「$text」" else "写入失败"
        Log.d(TAG, lastResult)
        return ok
    }

    /** 恢复原媒体信息（关开关 / 数据过期时调用） */
    fun clear() {
        val s = saved
        // 先清仪表顶部文字
        runCatching {
            instrument.sendMusicName("")
            instrument.stopMusic()
        }
        // 原来有在播的歌才还原媒体信息，否则不写空串（会把仪表留成一个音乐符号没文字）
        if (!s?.fileName.isNullOrEmpty()) {
            runCatching { media.write(s!!.fileName!!, s.artistName ?: "") }
        }
        saved = null
        lastText = ""
        lastResult = "已清空仪表文字"
        Log.d(TAG, lastResult)
    }

    /** 设置页测试用：直接写一行，不改 saved，便于连续试不同 mode */
    fun testWrite(text: String, mode: Int): Boolean {
        if (!media.available) {
            lastResult = "车机没有 MediaInfo 接口"
            return false
        }
        val ok = media.write(text, ARTIST, mode)
        lastResult = if (ok) "mode=$mode 已写入「$text」" else "mode=$mode 写入失败"
        Log.d(TAG, lastResult)
        return ok
    }

    /** 当前系统媒体信息（调试展示） */
    fun snapshotLine(): String = runCatching { media.snapshot()?.line() ?: "读不到" }
        .getOrDefault("读不到")

    companion object {
        private const val TAG = "HanClusterLight"
        private const val ARTIST = "汉桌面"

        @Volatile
        private var instance: ClusterLightDisplay? = null

        fun init(context: Context): ClusterLightDisplay =
            instance ?: synchronized(this) {
                instance ?: ClusterLightDisplay(context.applicationContext ?: context).also {
                    instance = it
                }
            }

        fun get(): ClusterLightDisplay? = instance
    }
}
