package com.han.launcher.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import android.util.Log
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
import org.json.JSONArray

/**
 * 高德车机版红绿灯广播。
 *
 * 高德车机版（com.autonavi.amapauto，BYD 内置的高德一般也沿用同一套）
 * 会发 `AUTONAVI_STANDARD_BROADCAST_SEND`，其中：
 *  - `KEY_TYPE = 60073` 红绿灯（非 20180813 标准，属扩展）
 *  - `trafficLightStatus`：1=红，4=绿，0/2/3/5/6=黄灯各阶段
 *  - `redLightCountDownSeconds`：倒计时秒数（红灯/绿灯共用这个字段）
 *  - 巡航模式下可能在 `lightsData` 里放 JSONArray 多方向数据
 *
 * 不同高德版本字段略有差异，这里全部做容错，原始 extras 打进 logcat（TAG=HanAmapLight）。
 */
data class TrafficLightState(
    val status: Int,
    val seconds: Int,
    val direction: String? = null,
    val receivedAt: Long = SystemClock.elapsedRealtime()
) {
    val isRed: Boolean get() = status == 1
    val isGreen: Boolean get() = status == 4

    /** 仪表上显示的文字，例如「红灯 32s」 */
    fun label(): String {
        val color = when {
            isRed -> "红灯"
            isGreen -> "绿灯"
            else -> "黄灯"
        }
        return if (seconds > 0) "$color ${seconds}s" else color
    }
}

object AmapTrafficLightBus {
    private const val TAG = "HanAmapLight"
    private const val KEY_TYPE = "KEY_TYPE"
    private const val KEY_TRAFFIC_LIGHT = 60073

    private val _state = MutableStateFlow<TrafficLightState?>(null)
    val state: StateFlow<TrafficLightState?> = _state.asStateFlow()

    private var lastOtherLogAt = 0L

    /** 测试工具：清除当前红绿灯状态 */
    fun clear() {
        _state.value = null
    }

    fun onBroadcast(intent: Intent) {
        val type = intExtra(intent, KEY_TYPE, intExtra(intent, "key_type", -1))
        val action = intent.action.orEmpty()
        val isLight = type == KEY_TRAFFIC_LIGHT || action == ACTION_TRAFFIC_LIGHT

        if (!isLight) {
            // 其他 KEY_TYPE 低频记录，便于车上确认高德到底发了什么
            val now = SystemClock.elapsedRealtime()
            if (now - lastOtherLogAt > 10_000) {
                lastOtherLogAt = now
                Log.d(TAG, "其他广播 action=$action type=$type keys=${intent.extras?.keySet()?.joinToString()}")
            }
            return
        }

        var status = intExtra(intent, "trafficLightStatus", -1)
        var seconds = intExtra(intent, "redLightCountDownSeconds", -1)
        var direction = intent.getStringExtra("dir") ?: intent.getStringExtra("direction")

        // 巡航模式：lightsData 是 JSON 数组，取第一个有效方向
        if (status < 0) {
            parseLightsData(intent.getStringExtra("lightsData"))?.let { st ->
                status = st.first
                seconds = st.second
            }
        }

        Log.d(
            TAG,
            "红绿灯 action=$action type=$type status=$status sec=$seconds dir=$direction " +
                "keys=${intent.extras?.keySet()?.joinToString()}"
        )

        if (status < 0 || seconds < 0) return
        _state.value = TrafficLightState(
            status = status,
            seconds = seconds,
            direction = direction
        )
    }

    /** lightsData 里各版本字段名不统一，按几种常见写法找 */
    private fun parseLightsData(json: String?): Pair<Int, Int>? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = o.optInt("trafficLightStatus", o.optInt("status", -1))
                val seconds = o.optInt(
                    "redLightCountDownSeconds",
                    o.optInt("countdown", o.optInt("remainSeconds", -1))
                )
                if (status >= 0 && seconds >= 0) return@runCatching status to seconds
            }
            null
        }.getOrNull()
    }

    private fun intExtra(intent: Intent, key: String, def: Int): Int {
        val v = intent.extras?.get(key) ?: return def
        return when (v) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: def
            else -> def
        }
    }

    const val ACTION_SEND = "AUTONAVI_STANDARD_BROADCAST_SEND"
    private const val ACTION_SEND_PKG = "com.autonavi.amapauto.$ACTION_SEND"
    private const val ACTION_TRAFFIC_LIGHT = "com.autonavi.amapauto.AUTO_WIDGET_UPDATE_TRAFFIC_LIGHT_INFO"

    /** 动态注册接收器；Android 13+ 需要显式 RECEIVER_EXPORTED */
    fun register(context: Context): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                intent?.let { onBroadcast(it) }
            }
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_SEND)
            addAction(ACTION_SEND_PKG)
            addAction(ACTION_TRAFFIC_LIGHT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        Log.d(TAG, "已注册高德红绿灯广播（${ACTION_SEND}）")
        return receiver
    }
}

/** 隐藏调试开关：高德红绿灯是否推到仪表 */
object DebugPrefs {
    private const val FILE = "han_debug"
    private const val KEY_AMAP_CLUSTER = "amap_cluster_traffic_light"

    fun amapClusterEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_AMAP_CLUSTER, false)

    fun setAmapClusterEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AMAP_CLUSTER, enabled).apply()
    }
}

/**
 * 把收到的红绿灯文字推到仪表顶部（复用 sendMusicName）。
 * 默认关闭，设置里长按标题打开隐藏项后手动开启。
 * 超过 6 秒没有新广播就清空，避免路口的读秒一直停在仪表上。
 */
class ClusterTrafficLightBridge(private val context: Context) {

    private val instrument = BydInstrumentDevice(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastText = ""
    private var lastPushAt = 0L
    private var jobs = mutableListOf<Job>()

    fun start() {
        if (jobs.isNotEmpty()) return
        jobs += scope.launch {
            AmapTrafficLightBus.state.collect { light ->
                if (light == null) return@collect
                if (!DebugPrefs.amapClusterEnabled(context)) return@collect
                // 「投红绿灯到仪表」总开关关掉时不推
                if (!NativeLightPrefs.pushToCluster(context)) return@collect
                push(light.label())
            }
        }
        jobs += scope.launch {
            while (isActive) {
                delay(1000)
                val enabled = DebugPrefs.amapClusterEnabled(context) &&
                    NativeLightPrefs.pushToCluster(context)
                if (!enabled) {
                    // 关闭开关后把之前推的文字撤掉
                    if (lastText.isNotEmpty()) {
                        clearCluster()
                    }
                    continue
                }
                val light = AmapTrafficLightBus.state.value
                val stale = light == null ||
                    SystemClock.elapsedRealtime() - light.receivedAt > STALE_MS
                if (lastText.isNotEmpty() && stale) {
                    clearCluster()
                }
            }
        }
    }

    private fun push(text: String) {
        val now = SystemClock.elapsedRealtime()
        // 同一句话也每秒刷新一次，模拟倒计时
        if (text == lastText && now - lastPushAt < 900) return
        val ok = instrument.sendTestPlaying(text)
        if (ok) {
            lastText = text
            lastPushAt = now
            Log.d(TAG, "推仪表: $text")
        }
    }

    private fun clearCluster() {
        instrument.sendMusicName("")
        instrument.stopMusic()
        lastText = ""
        Log.d(TAG, "清空仪表红绿灯文字")
    }

    companion object {
        private const val TAG = "HanAmapLight"
        private const val STALE_MS = 6_000L
    }
}
