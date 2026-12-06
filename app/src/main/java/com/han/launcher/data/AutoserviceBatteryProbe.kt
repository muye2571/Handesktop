package com.han.launcher.data

import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * 参考千古桌面的「电池探针」：
 * 通过 `service call autoservice <tx> i32 <device> i32 <fid>` 读取电池 FID。
 *
 * 千古不是 BYD 证书也能执行，说明 autoservice 大概率没有按签名权限拦截；
 * 如果我们的 app UID 被拒绝，这里会返回 null，不影响原有 provider/SDK 读取。
 */
object AutoserviceBatteryProbe {

    private const val TAG = "HanBattery"

    private const val TX_INT = 5
    private const val TX_FLOAT = 7

    private const val DEV_BODY = 1001
    private const val DEV_STAT = 1014

    // FID 来自千古 AutoserviceFidReader 的 dexdump
    private const val FID_CELL_MAX = 1147142192
    private const val FID_CELL_MIN = 1147142160
    private const val FID_SOC = 1246777400
    private const val FID_SOH = 1145045032
    private const val FID_TEMP_MAX = 1148190752
    private const val FID_TEMP_MIN = 1148190736
    private const val FID_VOLTAGE_12V = 1128267816

    data class Result(
        val cellMaxMv: Int? = null,
        val cellMinMv: Int? = null,
        val socPercent: Int? = null,
        val sohPercent: Int? = null,
        val tempMaxC: Float? = null,
        val tempMinC: Float? = null,
        val voltage12v: Float? = null
    ) {
        val any: Boolean
            get() = listOf(
                cellMaxMv, cellMinMv, socPercent, sohPercent,
                tempMaxC, tempMinC, voltage12v
            ).any { it != null }
    }

    fun read(): Result {
        val cellMax = readInt(DEV_STAT, FID_CELL_MAX)?.let(::normalizeMv)
        val cellMin = readInt(DEV_STAT, FID_CELL_MIN)?.let(::normalizeMv)
        val soc = readFloat(DEV_STAT, FID_SOC)?.let(::normalizePercent)
        val soh = readSoh()
        val tempMax = readInt(DEV_STAT, FID_TEMP_MAX)?.let { normalizeTemp(it) }
        val tempMin = readInt(DEV_STAT, FID_TEMP_MIN)?.let { normalizeTemp(it) }
        val v12 = readFloat(DEV_BODY, FID_VOLTAGE_12V)?.let(::normalizeVolt)

        val result = Result(cellMax, cellMin, soc, soh, tempMax, tempMin, v12)
        Log.d(TAG, "autoservice probe=$result")
        return result
    }

    private fun readSoh(): Int? {
        readInt(DEV_STAT, FID_SOH)?.let { return normalizeSoh(it.toDouble()) }
        readFloat(DEV_STAT, FID_SOH)?.let { return normalizeSoh(it.toDouble()) }
        return null
    }

    private fun readInt(device: Int, fid: Int): Int? {
        val raw = readRaw(TX_INT, device, fid) ?: return null
        return lastWord(raw)
    }

    private fun readFloat(device: Int, fid: Int): Float? {
        val raw = readRaw(TX_FLOAT, device, fid) ?: return null
        val bits = lastWord(raw) ?: return null
        val f = Float.fromBits(bits)
        return f.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    private fun readRaw(tx: Int, device: Int, fid: Int): String? = runCatching {
        val cmd = "service call autoservice $tx i32 $device i32 $fid"
        val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
        val finished = process.waitFor(1500, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroy()
            Log.w(TAG, "$cmd 超时")
            return null
        }
        val out = process.inputStream.bufferedReader().readText()
        val err = process.errorStream.bufferedReader().readText()
        val text = (out + err).trim()
        Log.d(TAG, "$cmd -> ${text.replace('\n', ' ').take(220)}")
        text
    }.getOrNull()

    /** service call 的 Parcel 输出里取最后一个 8 位十六进制字 */
    private fun lastWord(output: String): Int? {
        val words = Regex("(?i)\\b[0-9a-f]{8}\\b")
            .findAll(output)
            .map { it.value.toLong(16).toInt() }
            .toList()
        return words.lastOrNull()
    }

    private fun normalizeMv(raw: Int): Int? = when {
        raw in 1000..5000 -> raw        // 已经是 mV
        raw in 1..10 -> raw * 1000      // V 小数，如 3.3
        else -> null
    }

    private fun normalizePercent(raw: Float): Int? = when {
        raw in 0f..1f -> (raw * 100).toInt()
        raw in 1f..100f -> raw.toInt()
        else -> null
    }

    private fun normalizeSoh(raw: Double): Int? = when {
        raw in 0.0..1.0 -> (raw * 100).toInt()
        raw in 1.0..100.0 -> raw.toInt()
        raw in 100.0..10000.0 -> (raw / 100).toInt()
        else -> null
    }

    private fun normalizeTemp(raw: Int): Float? {
        // 千古 readTempCOfs40：原始值 - 40 = ℃
        val c = raw - 40
        return if (c in -40..100) c.toFloat()
        else raw.toFloat().takeIf { it >= -40f && it <= 100f }
    }

    private fun normalizeVolt(raw: Float): Float? = when {
        raw in 5f..30f -> raw
        raw in 50f..300f -> raw / 10f
        else -> null
    }
}
