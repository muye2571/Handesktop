package com.han.launcher.data

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * 电池健康数据：
 *  - 电芯最高/最低电压、最高/最低温度、电池寿命（SOH）：优先从 BYD 车辆状态 provider 里按 key 找
 *  - 小电瓶电压：BYDAutoOtaDevice.getBatteryVoltage()
 *
 * 有些字段这台车不一定有，读不到就是 null，界面显示 --。
 * 首次读取会把 provider 的列名和原始数据打到 logcat（TAG=HanBattery），方便上车后补 key。
 */
data class BatteryHealth(
    val cellMaxMv: Int? = null,
    val cellMinMv: Int? = null,
    val tempMaxC: Float? = null,
    val tempMinC: Float? = null,
    val sohPercent: Int? = null,
    val lowVoltBatteryV: Float? = null,
    val source: String = ""
) {
    val cellDeltaMv: Int?
        get() = if (cellMaxMv != null && cellMinMv != null) cellMaxMv - cellMinMv else null
}

object BatteryHealthReader {

    private const val TAG = "HanBattery"
    private var loggedProvider = false

    fun read(context: Context): BatteryHealth {
        Log.d(TAG, "开始读取电池健康")
        // 千古桌面的电池探针：service call autoservice；优先用它的值
        val probe = AutoserviceBatteryProbe.read()
        val kv = queryCarStatus(context)
        return BatteryHealth(
            cellMaxMv = probe.cellMaxMv
                ?: kv.find("cellvoltmax", "cellvoltagemax", "maxcellvolt", "cell_max_volt"),
            cellMinMv = probe.cellMinMv
                ?: kv.find("cellvoltmin", "cellvoltagemin", "mincellvolt", "cell_min_volt"),
            tempMaxC = probe.tempMaxC
                ?: kv.find("celltempmax", "maxtemp", "cell_max_temp")?.toFloat(),
            tempMinC = probe.tempMinC
                ?: kv.find("celltempmin", "mintemp", "cell_min_temp")?.toFloat(),
            sohPercent = probe.sohPercent
                ?: kv.find("soh", "batterylife", "battery_health", "batteryhealth"),
            lowVoltBatteryV = probe.voltage12v ?: readLowVoltBatteryVoltage(context),
            source = when {
                probe.any -> "autoservice"
                kv.isNotEmpty() -> "carstatus"
                else -> "byd-device"
            }
        )
    }

    // ---------------- provider ----------------

    /** 读 carStatusProvider 所有行，转成 key -> Int 的映射（会自动跳过非数字值） */
    private fun queryCarStatus(context: Context): Map<String, Int> {
        val result = HashMap<String, Int>()
        val uri = Uri.parse("content://com.byd.carStatusProvider/car_status")
        val cursor = runCatching {
            context.contentResolver.query(uri, null, null, null, null)
        }.onFailure { Log.w(TAG, "query 失败: ${it.message}") }.getOrNull()
        if (cursor == null) {
            Log.w(TAG, "car_status 没有返回数据")
            return result
        }

        cursor.use { c ->
            val cols = c.columnNames
            val first = !loggedProvider
            if (first) {
                Log.d(TAG, "car_status columns=${cols.joinToString(",")} rows=${c.count}")
                loggedProvider = true
            }
            val rawPairs = mutableListOf<String>()
            var n = 0
            while (c.moveToNext() && n < 500) {
                // 常见结构：一列 key 一列 value；退化情况把每一列都当 key 试一次
                val key = cols.firstOrNull { it.equals("key", true) || it.contains("name", true) }
                val value = cols.firstOrNull { it.equals("value", true) || it.contains("val", true) }
                if (key != null && value != null) {
                    val k = c.getString(c.getColumnIndex(key)).orEmpty().lowercase()
                    val v = c.getString(c.getColumnIndex(value)).orEmpty()
                    v.toIntOrNull()?.let { result[k] = it }
                    rawPairs += "$k=$v"
                } else {
                    for (i in cols.indices) {
                        val k = cols[i].lowercase()
                        val v = c.getString(i).orEmpty()
                        v.toIntOrNull()?.let { result[k] = it }
                        rawPairs += "$k=$v"
                    }
                }
                n++
            }
            if (first) {
                // 第一次读：把 provider 里可能和电池/发动机/转速有关的 key 全打出来，
                // 方便上车后对照千古桌面的电池插件到底用了哪些字段。
                rawPairs.take(120).forEach { Log.d(TAG, "kv $it") }
                val keys = rawPairs
                    .filter {
                        listOf("rpm", "engine", "battery", "current", "volt", "soh", "cell")
                            .any { k -> it.substringBefore('=').contains(k) }
                    }
                Log.d(TAG, "电池/发动机相关 key：${keys.joinToString(" | ")}")
            }
        }
        return result
    }

    private fun Map<String, Int>.find(vararg keys: String): Int? {
        for ((k, v) in this) {
            if (keys.any { k.contains(it) }) return v
        }
        return null
    }

    // ---------------- 小电瓶电压 ----------------

    private fun readLowVoltBatteryVoltage(context: Context): Float? {
        val ctx = BypassContext(context.applicationContext ?: context)
        val candidates = listOf(
            "android.hardware.bydauto.ota.BYDAutoOtaDevice" to listOf("getBatteryVoltage", "getBatteryPowerVoltage"),
            "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice" to listOf("getBatteryVoltageLevel", "getBatteryPowerValue")
        )
        for ((clsName, methods) in candidates) {
            val d = runCatching { Class.forName(clsName) }.getOrNull() ?: continue
            val inst = runCatching {
                d.getMethod("getInstance", Context::class.java).invoke(null, ctx)
            }.getOrNull() ?: continue
            for (name in methods) {
                val m: Method = runCatching {
                    d.methods.first { it.name == name && it.parameterTypes.isEmpty() }
                }.getOrNull() ?: continue
                val raw = runCatching { m.invoke(inst) as? Number }.getOrNull() ?: continue
                val v = raw.toDouble()
                // 12V 电瓶一般 9~16V；超过 100 的多半是高压电池，忽略
                if (v in 5.0..30.0) return (v * 10).roundToInt() / 10f
            }
        }
        return null
    }
}

/** CPU 数据：占用率 / 温度 / 主频，能读到哪项算哪项 */
data class CpuInfo(
    val usage: Int? = null,
    val tempC: Float? = null,
    val freqMhz: Int? = null
)

/**
 * CPU 信息读取。
 *  - 占用率：两次读 /proc/stat 求差值，读不到退回 /proc/loadavg（车机 Android 10 的 SELinux 会拦 /proc）
 *  - 温度：/sys/class/thermal/thermal_zone*（按 type 匹配 cpu/soc/ap/tsens）
 *  - 主频：/sys/devices/system/cpu/cpu*\/cpufreq/scaling_cur_freq
 *  - 注意：BYD 框架的 BYDAutoCpuTempratureDevice 只有 setter，没有 getter，用不了。
 */
object CpuUsage {
    private const val TAG = "HanCpu"
    private var lastTotal = 0L
    private var lastIdle = 0L
    private var loggedFallback = false
    private var usageSource = ""

    // /proc/uptime 差值
    private var lastUptime = 0.0
    private var lastUptimeIdle = 0.0
    // cgroup cpuacct 差值
    private var lastAcctNs = 0L
    private var lastAcctAt = 0L
    // logcat 温度缓存
    private var lastLogTempAt = 0L
    private var lastLogTemp: Float? = null

    fun read(): CpuInfo = CpuInfo(
        usage = readUsage(),
        tempC = readTemperature() ?: readLogcatTemperature(),
        freqMhz = readFrequencyMhz()
    )

    /** 返回 null 表示这台系统不允许读 CPU 统计（Android 高版本会拦 /proc） */
    private fun readUsage(): Int? {
        readProcStat()?.let { return it.also { logSource("proc/stat") } }
        readUptimeUsage()?.let { return it.also { logSource("uptime") } }
        readCgroupUsage()?.let { return it.also { logSource("cpuacct") } }
        readLoadAvg()?.let { return it.also { logSource("loadavg") } }

        if (!loggedFallback) {
            Log.d(TAG, "CPU 统计接口都读不到（SELinux），占用改用温度/频率")
            loggedFallback = true
        }
        return null
    }

    private fun logSource(name: String) {
        if (usageSource != name) {
            usageSource = name
            Log.d(TAG, "CPU 占用来源: $name")
        }
    }

    private fun readProcStat(): Int? {
        val line = runCatching {
            File("/proc/stat").readLines().firstOrNull { it.startsWith("cpu ") }
        }.getOrNull() ?: return null

        val parts = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 5) return null
        val idle = parts[3] + parts[4]
        val total = parts.sum()
        val dTotal = total - lastTotal
        val dIdle = idle - lastIdle
        lastTotal = total
        lastIdle = idle
        if (dTotal <= 0) return null
        return ((dTotal - dIdle) * 100.0 / dTotal).roundToInt().coerceIn(0, 100)
    }

    /**
     * /proc/uptime 第二列是「所有核累计空闲秒数」。
     * 用两次差值算总利用率：busy = 1 - Δidle / (Δuptime × 核数)。
     * 很多 ROM 允许读这个文件，比 /proc/stat 常见。
     */
    private fun readUptimeUsage(): Int? {
        val text = runCatching { File("/proc/uptime").readText().trim() }.getOrNull() ?: return null
        val parts = text.split(Regex("\\s+"))
        if (parts.size < 2) return null
        val up = parts[0].toDoubleOrNull() ?: return null
        val idle = parts[1].toDoubleOrNull() ?: return null
        val dUp = up - lastUptime
        val dIdle = idle - lastUptimeIdle
        lastUptime = up
        lastUptimeIdle = idle
        if (dUp <= 0) return null
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val busy = 1.0 - dIdle / (dUp * cores)
        return (busy * 100).roundToInt().coerceIn(0, 100)
    }

    /** cgroup v1 cpuacct：全系统累计 CPU 纳秒数 */
    private fun readCgroupUsage(): Int? {
        val path = listOf(
            "/acct/cpuacct.usage",
            "/sys/fs/cgroup/cpuacct/cpuacct.usage",
            "/sys/fs/cgroup/cpu/cpuacct.usage"
        ).firstOrNull { runCatching { File(it).canRead() }.getOrDefault(false) } ?: return null

        val ns = runCatching { File(path).readText().trim().toLongOrNull() }.getOrNull() ?: return null
        val now = SystemClock.elapsedRealtimeNanos()
        val dNs = ns - lastAcctNs
        val dWall = now - lastAcctAt
        lastAcctNs = ns
        lastAcctAt = now
        if (dWall <= 0 || dNs <= 0) return null
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        return (dNs.toDouble() / (dWall.toDouble() * cores) * 100).roundToInt().coerceIn(0, 100)
    }

    private fun readLoadAvg(): Int? {
        val load = runCatching {
            File("/proc/loadavg").readText().trim().split(Regex("\\s+"))[0].toFloat()
        }.getOrNull() ?: return null
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        return ((load / cores) * 100).roundToInt().coerceIn(0, 100)
    }

    /** sysfs 里的 CPU 温度，单位 ℃；优先匹配 CPU 相关的 zone，读不到返回 null */
    private fun readTemperature(): Float? {
        val zones = runCatching {
            File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }
        }.getOrNull()
        if (zones.isNullOrEmpty()) {
            logOnce("thermal", "读不到 /sys/class/thermal")
            return null
        }
        var fallback: Float? = null
        for (zone in zones) {
            val type = runCatching { File(zone, "type").readText().trim().lowercase() }
                .getOrNull() ?: continue
            val raw = runCatching { File(zone, "temp").readText().trim().toFloat() }
                .getOrNull() ?: continue
            // 一般是毫摄氏度（45000），少数直接给摄氏度
            val c = when {
                raw > 1000f -> raw / 1000f
                raw > 200f -> raw / 10f
                else -> raw
            }
            if (c !in 1f..125f) continue
            if (CPU_ZONE_HINTS.any { type.contains(it) }) {
                logOnce("thermal", "CPU 温度来自 $type: ${c}℃")
                return c
            }
            if (fallback == null) fallback = c
        }
        // 没有明确叫 cpu/soc 的 zone 时不乱报（可能是电池/环境温度），只记日志
        if (fallback != null) logOnce("thermal", "没有 CPU 相关 zone，忽略 ${fallback}℃")
        return null
    }

    /**
     * 兜底温度：系统 TecControl 每秒打印 `cpuTemp:44000`（毫摄氏度）。
     * 需要 READ_LOGS（设置里的 ADB 命令已包含）；读不到返回 null。
     */
    private fun readLogcatTemperature(): Float? {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLogTempAt < 5_000) return lastLogTemp
        lastLogTempAt = now
        val text = runCatching {
            val process = ProcessBuilder(
                "/system/bin/logcat", "-d", "-t", "80", "-s", "TecControl:V"
            ).redirectErrorStream(true).start()
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroy()
            process.inputStream.bufferedReader().readText()
        }.getOrNull()
        val raw = Regex("cpuTemp:(\\d{2,6})").findAll(text.orEmpty()).lastOrNull()
            ?.groupValues?.get(1)?.toFloatOrNull() ?: return null
        val c = if (raw > 1000f) raw / 1000f else raw
        lastLogTemp = c.takeIf { it in 1f..125f }
        lastLogTemp?.let { logOnce("logtemp", "CPU 温度来自 TecControl 日志: ${it}℃") }
        return lastLogTemp
    }

    /** 所有核里的最高当前频率，MHz */
    private fun readFrequencyMhz(): Int? {
        val cpus = runCatching {
            File("/sys/devices/system/cpu").listFiles { f -> CPU_DIR.matches(f.name) }
        }.getOrNull() ?: return null
        var maxKhz = 0L
        for (cpu in cpus) {
            val khz = runCatching { File(cpu, "cpufreq/scaling_cur_freq").readText().trim().toLong() }
                .getOrNull() ?: continue
            if (khz > maxKhz) maxKhz = khz
        }
        return if (maxKhz > 0) (maxKhz / 1000).toInt() else null
    }

    private val loggedOnce = mutableSetOf<String>()
    private fun logOnce(key: String, msg: String) {
        if (loggedOnce.add(key)) Log.d(TAG, msg)
    }

    private val CPU_ZONE_HINTS = listOf("cpu", "soc", "ap_", "tsens", "cluster", "big", "little")
    private val CPU_DIR = Regex("cpu\\d+")
}
