package com.han.launcher.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import com.xlsyn.light.LightConstant
import com.xlsyn.light.LightHandler
import com.xlsyn.light.NativeUtils
import com.xlsyn.light.bean.CrossTli
import com.xlsyn.light.bean.LightInfoResult
import com.xlsyn.light.bean.LightPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * 原生红绿灯 SDK（liblight.so，参考迪友桌面/千古桌面）。
 *
 * 不依赖高德广播：用 GPS 位置 + 服务端红绿灯数据。AK 从迪友桌面提取，
 * deviceUid 用车机 `ril.imei`。初始化失败/未激活会打 `HanLightSdk` 日志。
 */
object LightSdkManager {

    private const val TAG = "HanLightSdk"

    // 迪友桌面 nativeInit 用的 AK（XOR+Base64 解出）
    private const val AK = "lL3viedKZnO0RjTcuTR7QMO6"

    data class LightState(
        val color: String,
        val seconds: Int,
        val distanceMeters: Int,
        val crossLon: Int,
        val crossLat: Int,
        val updatedAt: Long
    )

    private val _state = MutableStateFlow<LightState?>(null)
    val state: StateFlow<LightState?> = _state.asStateFlow()

    @Volatile var initialized = false
    @Volatile var initOk = false
    @Volatile var version: String = ""
    @Volatile var lastStatus: Int = -1
    @Volatile var lastCrossCount: Int = 0
    @Volatile var lastError: String = ""
    @Volatile var lastUpdateAt: Long = 0L

    private var started = false
    private var appContext: Context? = null
    private var handlerThread: HandlerThread? = null
    private var locationManager: LocationManager? = null
    private var listener: LocationListener? = null
    private var lastLocLogAt = 0L
    private var lastStatusLogAt = 0L
    private var lastRetryAt = 0L
    private var lastPushedText = ""
    private var lastPushAt = 0L

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "light-sdk-init")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null

    @Synchronized
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext ?: context
        appContext = app
        executor.execute { initSdk(app) }
        startTicker()
    }

    @Synchronized
    fun stop() {
        started = false
        ticker?.cancel()
        ticker = null
        try {
            listener?.let { locationManager?.removeUpdates(it) }
        } catch (_: Exception) {
        }
        listener = null
        locationManager = null
        handlerThread?.quitSafely()
        handlerThread = null
        runCatching { LightHandler.getInstance().nativeDestroy() }
        initialized = false
        initOk = false
        _state.value = null
        lastPushedText = ""
    }

    private fun initSdk(context: Context) {
        try {
            val h = LightHandler.getInstance()
            val uidText = NativeUtils.getDeviceUid(context)
            val uid = uidText.toLongOrNull() ?: (uidText.hashCode().toLong() and 0x7fffffff)
            Log.i(TAG, "init start uid=$uidText($uid)")
            val ok = h.nativeInit(AK, uid, LightConstant.COORD_TYPE_WGS84, 2000, "")
            version = runCatching { h.nativeGetVersion() }.getOrNull().orEmpty()
            initialized = true
            initOk = ok
            Log.i(TAG, "nativeInit=$ok version=$version")
            if (!ok) {
                lastError = "nativeInit=false"
                return
            }
            startLocation(context)
        } catch (t: Throwable) {
            initialized = true
            initOk = false
            lastError = t.message ?: t.javaClass.simpleName
            Log.e(TAG, "SDK 初始化失败", t)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocation(context: Context) {
        val ht = HandlerThread("light-sdk-loc").also { it.start() }
        handlerThread = ht
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        locationManager = lm
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                onLocation(location)
            }

            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        listener = l
        runCatching {
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { onLocation(it) }
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                0f,
                l,
                ht.looper
            )
            Log.i(TAG, "GPS 监听已启动")
        }.onFailure {
            Log.w(TAG, "GPS 监听失败: ${it.message}")
            lastError = "gps ${it.message}"
        }
    }

    private fun onLocation(location: Location) {
        try {
            val h = LightHandler.getInstance()
            val ok = h.nativeUpdateGeoPos(
                location.time,
                (location.longitude * 1e8).toInt(),
                (location.latitude * 1e8).toInt(),
                location.bearing.toInt(),
                (location.speed * 3.6f).toInt(),
                location.accuracy.toInt(),
                location.altitude.toInt()
            )
            val info = h.nativeGetLightInfo()
            lastUpdateAt = System.currentTimeMillis()
            val now = System.currentTimeMillis()
            if (now - lastLocLogAt > 10_000) {
                lastLocLogAt = now
                Log.d(
                    TAG,
                    "loc lat=%.6f lon=%.6f speed=%.1f acc=%.0f update=%s".format(
                        location.latitude, location.longitude,
                        location.speed * 3.6f, location.accuracy, ok
                    )
                )
            }
            if (!ok) lastError = "nativeUpdateGeoPos=false"
            handleInfo(info)
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            Log.w(TAG, "位置更新失败: ${t.message}")
        }
    }

    private fun handleInfo(info: LightInfoResult?) {
        if (info == null) {
            lastError = "LightInfoResult=null"
            return
        }
        lastStatus = info.status
        lastCrossCount = info.crossTlis?.size ?: 0
        if (info.status != LightConstant.RET_SUCCESS) {
            lastError = "status=${info.status}"
            val now = System.currentTimeMillis()
            if (now - lastStatusLogAt > 10_000) {
                lastStatusLogAt = now
                Log.d(TAG, "status=${info.status} cross=${lastCrossCount}")
            }
            // 迪友桌面在 status=2（not init）时每 20 秒重试 nativeInit
            if (info.status == LightConstant.RET_NOT_INIT && now - lastRetryAt > 15_000) {
                lastRetryAt = now
                retryInit()
            }
            return
        }
        val cross = info.crossTlis?.minByOrNull { if (it.dist <= 0) Int.MAX_VALUE else it.dist }
            ?: return
        val phase = pickPhase(cross)
        if (phase == null || phase.curState == LightConstant.LIGHT_STATE_NONE) {
            return
        }
        val (color, seconds) = phaseToText(phase)
        if (seconds < 0) return
        val st = LightState(
            color = color,
            seconds = seconds,
            distanceMeters = cross.dist,
            crossLon = cross.lon,
            crossLat = cross.lat,
            updatedAt = System.currentTimeMillis()
        )
        _state.value = st
        Log.d(TAG, "$color ${seconds}s dist=${cross.dist} type=${cross.lightType}")
    }

    private fun retryInit() {
        val ht = handlerThread ?: return
        val ctx = appContext ?: return
        android.os.Handler(ht.looper).post {
            try {
                val uidText = NativeUtils.getDeviceUid(ctx)
                val uid = uidText.toLongOrNull()
                    ?: (uidText.hashCode().toLong() and 0x7fffffff)
                val ok = LightHandler.getInstance().nativeInit(
                    AK, uid, LightConstant.COORD_TYPE_WGS84, 2000, ""
                )
                initOk = ok
                Log.i(TAG, "nativeInit retry=$ok")
            } catch (t: Throwable) {
                Log.w(TAG, "nativeInit retry 失败: ${t.message}")
            }
        }
    }

    private fun pickPhase(cross: CrossTli): LightPhase? {
        val phases = cross.phases ?: return null
        return phases.firstOrNull {
            it.flowDir == LightConstant.FLOW_DIR_STRAIGHT &&
                it.curState != LightConstant.LIGHT_STATE_NONE
        } ?: phases.firstOrNull {
            it.flowDir != LightConstant.FLOW_DIR_NONE &&
                it.curState != LightConstant.LIGHT_STATE_NONE
        } ?: phases.firstOrNull { it.curState != LightConstant.LIGHT_STATE_NONE }
    }

    private fun phaseToText(phase: LightPhase): Pair<String, Int> {
        val color = when (phase.curState) {
            LightConstant.LIGHT_STATE_RED -> "红灯"
            LightConstant.LIGHT_STATE_GREEN -> "绿灯"
            LightConstant.LIGHT_STATE_YELLOW, LightConstant.LIGHT_STATE_FLASH_YELLOW -> "黄灯"
            else -> "未知"
        }
        val now = System.currentTimeMillis()
        val end = phase.curEndTime
        val seconds = when {
            end <= 0L -> -1
            end > 10_000_000_000L -> ((end - now) / 1000L).toInt()  // epoch ms
            else -> end.toInt()                                     // 直接是剩余秒
        }
        return color to seconds.coerceIn(0, 999)
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(1000)
                val ctx = appContext
                // 设置里关掉「投红绿灯到仪表」：立刻停止推送，并撤掉之前写上去的读秒
                if (ctx != null && !NativeLightPrefs.pushToCluster(ctx)) {
                    if (lastPushedText.isNotEmpty()) clearCluster()
                    continue
                }
                val st = _state.value ?: continue
                // 只保留 6 秒内的数据；每秒按 curEndTime 重新计算读秒
                if (System.currentTimeMillis() - st.updatedAt > 6000) {
                    _state.value = null
                    clearCluster()
                    continue
                }
                val next = st.copy(
                    seconds = (st.seconds - 1).coerceAtLeast(0),
                    updatedAt = st.updatedAt // 不刷新时间，保持过期判断
                )
                if (next.seconds == st.seconds) continue
                _state.value = next
                pushToCluster(next)
            }
        }
    }

    /** 红绿灯当前是否正占用仪表（开关打开且数据在 6 秒内） */
    fun isClusterActive(context: Context): Boolean {
        if (!NativeLightPrefs.pushToCluster(context)) return false
        val st = _state.value ?: return false
        return System.currentTimeMillis() - st.updatedAt <= 6000L
    }

    /** 设置里关掉「投红绿灯到仪表」时调用：马上清空仪表上的读秒 */
    fun clearClusterNow() {
        lastPushedText = ""
        lastPushAt = 0L
        runCatching { ClusterLightDisplay.get()?.clear() }
        Log.d(TAG, "投红绿灯开关关闭，清空仪表")
    }

    private fun pushToCluster(st: LightState) {
        val ctx = appContext ?: return
        if (!NativeLightPrefs.pushToCluster(ctx)) return
        val text = "${st.color} ${st.seconds}s"
        val now = System.currentTimeMillis()
        if (text == lastPushedText && now - lastPushAt < 900) return
        val ok = ClusterLightDisplay.get()?.show(text) == true
        if (ok) {
            lastPushedText = text
            lastPushAt = now
            Log.d(TAG, "推仪表: $text")
        }
    }

    private fun clearCluster() {
        if (lastPushedText.isEmpty()) return
        lastPushedText = ""
        ClusterLightDisplay.get()?.clear()
        Log.d(TAG, "清空仪表红绿灯")
    }

    fun summary(): String {
        if (!started) return "未启动"
        if (!initialized) return "初始化中…"
        if (!initOk) return "初始化失败: $lastError"
        val st = _state.value
        return "v=$version status=$lastStatus cross=$lastCrossCount " +
            (st?.let { "${it.color} ${it.seconds}s dist=${it.distanceMeters}m" }
                ?: "暂无红绿灯${if (lastError.isNotEmpty()) " ($lastError)" else ""}")
    }
}
