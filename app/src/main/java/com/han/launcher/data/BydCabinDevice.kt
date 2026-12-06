package com.han.launcher.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * 车内温度 / 车内车外 PM2.5 / 海拔 / 坡度的 BYD 私有读取。
 *
 * 这些类不在 Android SDK 里，不同 DiLink 版本命名也不一样，
 * 所以这里按候选表逐个反射：命中一次就缓存，没命中的角色返回 null（界面显示 --）。
 *
 * 首次运行会把车机框架里所有 `android.hardware.bydauto.*` 类名和方法打到 logcat，
 * 用来补全候选表：
 *   adb logcat -s HanBydApi
 */
class BydCabinDevice(context: Context) {

    private val ctx: Context = BypassContext(context.applicationContext ?: context)

    private val classes: List<Class<*>> = CANDIDATE_CLASSES.mapNotNull { name ->
        runCatching { Class.forName(name) }
            .onFailure { Log.d(TAG, "没有 $name") }
            .getOrNull()
    }

    private val instances = HashMap<Class<*>, Any?>()

    /** role -> (class, method, argCount)；解析失败也缓存，避免每轮重复扫 */
    private val resolved = HashMap<String, Resolved?>()

    private data class Resolved(val cls: Class<*>, val method: Method, val arg: Int?)

    val available: Boolean get() = classes.isNotEmpty()

    /**
     * 车机 PM2.5：`BYDAutoPM2p5Device.getPM2p5Value()` 返回 int[]，
     * 按原车状态栏的顺序取 [0]=车内、[1]=车外（首次上车用日志确认）。
     */
    fun pmValues(): IntArray? {
        val r = resolve("pmArray", null, arrayOf("getPM2p5Value", "getPm2p5Value", "getPm25Value"))
            ?: return null
        val inst = instance(r.cls) ?: return null
        return runCatching {
            val v = r.method.invoke(inst)
            when (v) {
                is IntArray -> v
                is Array<*> -> v.mapNotNull { (it as? Number)?.toInt() }.toIntArray()
                else -> null
            }
        }.onFailure { Log.w(TAG, "pmArray 调用失败: ${it.message}") }.getOrNull()
    }

    private var lastTempRaw: Float? = null
    private var lastDmRaw: Int? = null

    /**
     * 车内温度。参考千古桌面，优先用 BYDAutoDeviceManager 的通用 getInt：
     *
     *   BYDAutoDeviceManager.getInstance(ctx).getInt(1000, 0x3d800030)
     *
     * 千古的 BYDAcDeviceManager.readCabinTempFromDeviceManager 就是这条命令，
     * 第二个参数是设备类型 1000，第三个是车内温度 FID。
     * 失败后再退回传感器 / 空调设备的 getter。
     */
    fun inCarTempC(): Int? {
        deviceManagerCabinTemp()?.let { raw ->
            val c = normalizeTemperature(raw.toFloat())
            if (raw != lastDmRaw) {
                lastDmRaw = raw
                Log.d(TAG, "cabinTemp dm raw=$raw -> ${c ?: "无效"}℃")
            }
            if (c != null) return c
        }

        val d = float(
            "cabinTemp", null,
            "getAcCarInnerTemperature", "getInCarTemperature", "getInCarTemp",
            "getInnerTemperature", "getCabinTemperature", "getInsideTemperature",
            "getInteriorTemperature", "getTemperatureSensorValue"
        ) ?: return null
        val c = normalizeTemperature(d) ?: return null
        if (lastTempRaw != d) {
            lastTempRaw = d
            Log.d(TAG, "cabinTemp raw=$d -> ${c}℃")
        }
        return c
    }

    private var dmCabinCache: Int? = null
    private var dmCabinAt = 0L

    private fun deviceManagerCabinTemp(): Int? {
        val viaReflect = runCatching {
            val cls = Class.forName("android.hardware.bydauto.BYDAutoDeviceManager")
            val inst = cls.getMethod("getInstance", Context::class.java)
                .invoke(null, ctx)
            val m = cls.getMethod(
                "getInt",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            (m.invoke(inst, DEVICE_AC, FID_CABIN_TEMP) as? Number)?.toInt()
        }.onFailure {
            Log.d(TAG, "cabinTemp BYDAutoDeviceManager 不可用: ${it.message}")
        }.getOrNull()
        if (viaReflect != null) {
            dmCabinCache = viaReflect
            dmCabinAt = SystemClock.elapsedRealtime()
            return viaReflect
        }

        // 实车验证：app UID 可以直接 service call autoservice 读这个 FID。
        // 反射失败时每 10 秒补一次 shell，避免 2 秒轮询一直 fork。
        val now = SystemClock.elapsedRealtime()
        if (now - dmCabinAt < 10_000) return dmCabinCache
        val viaShell = runCatching {
            val p = Runtime.getRuntime().exec(
                arrayOf("sh", "-c", "service call autoservice 5 i32 1000 i32 1031798832")
            )
            if (!p.waitFor(1200, TimeUnit.MILLISECONDS)) {
                p.destroy()
                return@runCatching null
            }
            val out = p.inputStream.bufferedReader().readText() +
                p.errorStream.bufferedReader().readText()
            Regex("(?i)\\b[0-9a-f]{8}\\b").findAll(out)
                .lastOrNull()?.value?.toLong(16)?.toInt()
        }.getOrNull()
        dmCabinAt = now
        dmCabinCache = viaShell
        if (viaShell != null) Log.d(TAG, "cabinTemp autoservice raw=$viaShell")
        return viaShell
    }

    private fun normalizeTemperature(raw: Float): Int? {
        // 这台汉的车内温度传感器没有数据时返回 -1（实测 raw=-1.0），当作无效
        if (raw == -1f) return null
        val c = when {
            raw in -40f..99f -> raw
            raw in 100f..800f -> raw / 10f
            raw in 800f..8000f -> raw / 100f
            else -> return null
        }
        return c.roundToInt().takeIf { it in -40..80 }
    }

    /** 车外温度：BYDAutoInstrumentDevice.getOutCarTemperature() */
    fun outCarTempC(): Int? = int("outCarTemp", null, "getOutCarTemperature")

    /**
     * 行车记录仪状态。
     *
     * 实车确认：
     *  - `getDrivingRecorderSwitchState()` 读系统属性 `sys.byd.cdr_recording`，
     *    录制中 = 1（之前误用了 `getDrivingRecorder()`，它返回 2，是检测状态，
     *    导致录制中仍显示灰色图标）；
     *  - `getCarRecorderRecording()` 在本车返回 65535（无效），只能兜底；
     *  - `getDrivingRecorder()` = SET_CAR_DRVING_RECORD_DET，不是录制开关。
     */
    fun dashcamOn(): Boolean? {
        val switch = int("dvrSwitchState", null, "getDrivingRecorderSwitchState")
        val recorder = int("dvrRecorder", null, "getCarRecorderRecording")
        val detect = int("dvrDetect", null, "getDrivingRecorder")
        val prop = cdrRecordingProp()
        Log.d(
            TAG,
            "dvr raw: switchState=$switch recorder=$recorder detect=$detect prop=$prop"
        )
        val v = switch?.takeIf { it in 0..1 }
            ?: prop?.takeIf { it in 0..1 }
            ?: recorder?.takeIf { it in 0..1 }
            ?: return null
        return v == 1
    }

    /** 直接读 `sys.byd.cdr_recording`，不依赖 BYDAutoSettingDevice 的签名权限 */
    private fun cdrRecordingProp(): Int? = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod(
            "getInt",
            String::class.java,
            Int::class.javaPrimitiveType
        )
        (m.invoke(null, "sys.byd.cdr_recording", 0) as? Number)?.toInt()
    }.getOrNull()

    private fun int(role: String, argHint: Int?, vararg names: String): Int? {
        val r = resolve(role, argHint, names) ?: return null
        val inst = instance(r.cls) ?: return null
        return runCatching {
            val v = if (r.arg == null) r.method.invoke(inst) else r.method.invoke(inst, r.arg)
            (v as? Number)?.toInt()
        }.onFailure { Log.w(TAG, "$role 调用失败: ${it.message}") }.getOrNull()
    }

    private fun float(role: String, argHint: Int?, vararg names: String): Float? {
        val r = resolve(role, argHint, names) ?: return null
        val inst = instance(r.cls) ?: return null
        return runCatching {
            val v = if (r.arg == null) r.method.invoke(inst) else r.method.invoke(inst, r.arg)
            (v as? Number)?.toFloat()
        }.onFailure { Log.w(TAG, "$role 调用失败: ${it.message}") }.getOrNull()
    }

    /** 优先零参同名方法，其次带一个 int 参数的同名方法（用 argHint 作为参数） */
    private fun resolve(role: String, argHint: Int?, names: Array<out String>): Resolved? {
        if (resolved.containsKey(role)) return resolved[role]
        var found: Resolved? = null
        outer@ for (c in classes) {
            for (m in c.methods) {
                if (m.name !in names) continue
                if (m.parameterTypes.isEmpty()) {
                    found = Resolved(c, m, null)
                    break@outer
                }
            }
        }
        if (found == null && argHint != null) {
            outer2@ for (c in classes) {
                for (m in c.methods) {
                    if (m.name !in names) continue
                    if (m.parameterTypes.size == 1 && m.parameterTypes[0] == Int::class.javaPrimitiveType) {
                        found = Resolved(c, m, argHint)
                        break@outer2
                    }
                }
            }
        }
        resolved[role] = found
        if (found != null) Log.i(TAG, "$role -> ${found.cls.simpleName}.${found.method.name}(${found.arg ?: ""})")
        return found
    }

    private fun instance(cls: Class<*>): Any? {
        if (instances.containsKey(cls)) return instances[cls]
        val obj = runCatching {
            cls.getMethod("getInstance", Context::class.java).invoke(null, ctx)
        }.recoverCatching {
            cls.getMethod("getInstance", Context::class.java, Int::class.javaPrimitiveType)
                .invoke(null, ctx, 0)
        }.onFailure { Log.w(TAG, "${cls.simpleName} getInstance 失败: ${it.message}") }
            .getOrNull()
        instances[cls] = obj
        return obj
    }

    /** 把候选类实际存在的方法打到 logcat，方便补全方法名 */
    fun dumpApis() {
        if (classes.isEmpty()) return
        thread(name = "byd-cabin-dump") {
            for (c in classes) {
                val methods = runCatching {
                    c.methods.filter { it.declaringClass == c }
                        .joinToString(", ") { m ->
                            m.name + "(" + m.parameterTypes.joinToString(",") { it.simpleName } + ")"
                        }
                }.getOrElse { "读取失败: ${it.message}" }
                methods.chunked(3000).forEachIndexed { i, part ->
                    Log.d(TAG, "== ${c.name}#[$i] $part")
                }
            }
        }
    }

    companion object {
        private const val TAG = "HanBydCabin"

        // 千古 BYDAcDeviceManager.readCabinTempFromDeviceManager：
        // BYDAutoDeviceManager.getInt(1000, 0x3d800030)
        private const val DEVICE_AC = 1000
        private const val FID_CABIN_TEMP = 0x3d800030

        // 类名来自 framework.jar 反编译（dexdump），这台车机上确定存在的
        private val CANDIDATE_CLASSES = listOf(
            "android.hardware.bydauto.pm2p5.BYDAutoPM2p5Device",
            "android.hardware.bydauto.sensor.BYDAutoSensorDevice",
            "android.hardware.bydauto.instrument.BYDAutoInstrumentDevice",
            "android.hardware.bydauto.ac.BYDAutoAcDevice",
            "android.hardware.bydauto.location.BYDAutoLocationDevice",
            "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice",
            "android.hardware.bydauto.setting.BYDAutoSettingDevice"
        )
    }
}

/**
 * 一次性诊断：把车机系统框架里所有 BYD 类名和它们的方法打进 logcat。
 * 只在有车机框架 jar 的时候执行，模拟器上是空操作。
 */
object BydFrameworkProbe {

    private const val TAG = "HanBydApi"

    fun dumpAsync() = thread(name = "byd-api-dump") {
        val dir = File("/system/framework")
        val jars = dir.listFiles()?.filter {
            it.isFile && (it.name.contains("byd", ignoreCase = true) || it.name == "framework.jar")
        }.orEmpty()
        if (jars.isEmpty()) {
            Log.d(TAG, "没有找到 BYD 框架 jar")
            return@thread
        }
        val names = sortedSetOf<String>()
        for (f in jars) {
            runCatching {
                @Suppress("DEPRECATION")
                val dex = dalvik.system.DexFile(f.path)
                val e = dex.entries()
                while (e.hasMoreElements()) {
                    val n = e.nextElement()
                    if (n.startsWith("android.hardware.bydauto.")) names.add(n)
                }
                dex.close()
            }.onFailure { Log.w(TAG, "读取 ${f.name} 失败: ${it.message}") }
        }
        Log.d(TAG, "共 ${names.size} 个 BYD 类")
        names.forEach { Log.d(TAG, it) }

        names.filter { it.endsWith("Device") }.forEach { n ->
            runCatching {
                val c = Class.forName(n)
                val ms = c.methods.filter { it.declaringClass == c }.joinToString(", ") { m ->
                    m.name + "(" + m.parameterTypes.joinToString(",") { it.simpleName } + ")"
                }
                // logcat 单行 4KB 会截断，按 3000 字符切块
                ms.chunked(3000).forEachIndexed { i, part ->
                    Log.d(TAG, "$n#[$i] $part")
                }
            }.onFailure { Log.w(TAG, "$n 读取失败: ${it.message}") }
        }
        Log.d(TAG, "==== dump done ====")
    }
}
