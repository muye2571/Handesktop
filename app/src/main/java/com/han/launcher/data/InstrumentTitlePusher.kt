package com.han.launcher.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.delay

/**
 * 歌名 → 仪表顶部（BYDAutoInstrumentDevice 通道）的唯一入口。
 *
 * 桌面媒体卡（HomeScreen）和 LauncherApp 的看门狗都走这里，
 * 避免两处各写一套「读开关 + 反射 + 日志」。
 *
 * 系统媒体信息一变就会覆盖仪表文字，所以策略是：
 *  - 媒体卡歌名一变：立刻 [pushOnce] 一次；
 *  - 看门狗发现换歌：[pushBurst] 连推 3 次（间隔 800ms），抢在系统覆盖之前打上去；
 *  - 之后每 15 秒 [pushOnce] 补推，防止被系统媒体信息盖掉。
 */
object InstrumentTitlePusher {

    private const val TAG = "HanInstrument"
    private const val BURST_TIMES = 3
    private const val BURST_INTERVAL_MS = 800L

    @Volatile
    private var device: BydInstrumentDevice? = null

    private fun device(context: Context): BydInstrumentDevice {
        device?.let { return it }
        return synchronized(this) {
            device ?: BydInstrumentDevice(context.applicationContext ?: context).also {
                device = it
            }
        }
    }

    /**
     * 推一次歌名。
     *
     * 返回 [BydInstrumentDevice.pushText] 的原始结果（形如 `src(11)=0 state(1)=0 name=0`），
     * 跳过时返回 null：开关关掉 / 没有歌名 / 红绿灯正在占用仪表 / 车机没有仪表接口。
     */
    fun pushOnce(context: Context, title: String, reason: String = ""): String? {
        val text = title.trim()
        if (text.isEmpty()) return null
        if (!InstrumentTitlePrefs.isEnabled(context)) return null

        // 红绿灯读秒每秒都在刷仪表，歌名这时插进去会互相覆盖，让红绿灯优先
        if (LightSdkManager.isClusterActive(context)) {
            Log.d(TAG, "红绿灯占用仪表中，暂不推歌名: $text")
            return null
        }

        val d = device(context)
        if (!d.available) {
            Log.w(TAG, "车机没有 BYDAutoInstrumentDevice，无法推歌名")
            return null
        }
        Log.i(TAG, "pushText($reason) $text")
        return d.pushText(text)
    }

    /**
     * 连续重推：系统媒体信息会在切歌后覆盖仪表，间隔 800ms 推 3 次抢在前面。
     * 只给看门狗用，媒体卡的即时推送用 [pushOnce] 就够。
     */
    suspend fun pushBurst(context: Context, title: String, reason: String = "") {
        repeat(BURST_TIMES) { i ->
            pushOnce(context, title, reason = "$reason ${i + 1}/$BURST_TIMES")
            if (i != BURST_TIMES - 1) delay(BURST_INTERVAL_MS)
        }
    }
}
