package com.han.launcher.data

import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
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

/**
 * 顶栏需要的系统状态：蓝牙 / WiFi / 移动信号 / 行车记录 /
 * 车内温度 / 车内车外 PM2.5。
 *
 * 蓝牙、WiFi、信号走标准 Android API；
 * 其余走 BYD 私有框架（见 [BydCabinDevice]），拿不到就是 null，界面上不显示。
 */
data class SystemStatus(
    val connected: Boolean = false,
    val bluetoothOn: Boolean = false,
    val wifiOn: Boolean = false,
    val cellLevel: Int = 0,
    val cellNet: String = "",
    /** 当前是否在用移动数据上网（原车只有这时才显示 4G/5G 字样） */
    val mobileDataActive: Boolean = false,
    val dashcamOn: Boolean? = null,
    val inCarTempC: Int? = null,
    val outCarTempC: Int? = null,
    val pmInside: Int? = null,
    val pmOutside: Int? = null
)

class SystemStatusRepository(context: Context) {

    private val app = context.applicationContext ?: context
    private val cabin = BydCabinDevice(app)

    private val _state = MutableStateFlow(
        SystemStatus(connected = cabin.available)
    )
    val state: StateFlow<SystemStatus> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        cabin.dumpApis()
        BydFrameworkProbe.dumpAsync()
        job = scope.launch {
            while (isActive) {
                refresh()
                delay(2000)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun refresh() {
        val pm = cabin.pmValues()
        if (pm != null) Log.d(TAG, "PM2.5 values=${pm.joinToString(",")}")
        val s = SystemStatus(
            connected = cabin.available,
            bluetoothOn = bluetoothOn(),
            wifiOn = wifiOn(),
            cellLevel = cellLevel(),
            cellNet = cellNet(),
            mobileDataActive = mobileDataActive(),
            dashcamOn = cabin.dashcamOn(),
            inCarTempC = cabin.inCarTempC(),
            outCarTempC = cabin.outCarTempC(),
            // 原车状态栏顺序：车内在前，车外在后
            pmInside = pm?.getOrNull(0),
            pmOutside = pm?.getOrNull(1)
        )
        _state.value = s
    }

    private fun bluetoothOn(): Boolean = runCatching {
        val mgr = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        mgr?.adapter?.isEnabled == true
    }.getOrDefault(false)

    /**
     * WiFi 是否已连接（不是“开关打开”，而是真的有 WiFi 网络）。
     * 不能只看默认网络：车机可能同时连着 WiFi，但上网走 4G/5G，
     * 所以遍历所有网络找 WiFi transport。
     */
    private fun wifiOn(): Boolean = runCatching {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        @Suppress("DEPRECATION")
        cm.allNetworks.any { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }.onFailure { Log.d(TAG, "WiFi 状态读取失败: ${it.message}") }.getOrDefault(false)

    /**
     * 当前默认网络是不是移动数据。
     * 原车只在走 4G/5G 流量时才在信号条旁显示制式，连 WiFi 时不显示。
     */
    private fun mobileDataActive(): Boolean = runCatching {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    private fun cellLevel(): Int = runCatching {        if (android.os.Build.VERSION.SDK_INT < 28) return 0
        val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        tm.signalStrength?.level ?: 0
    }.onFailure { Log.d(TAG, "信号读取失败: ${it.message}") }.getOrDefault(0)

    private var lastNetLog = ""

    private fun cellNet(): String = runCatching {
        val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val type = tm.dataNetworkType
        val nr = nrState(tm)
        val bydHint = bydNetHint()
        val name = when {
            bydHint.isNotEmpty() -> bydHint
            nr != null && nr > 0 -> "5G"
            else -> netName(type)
        }
        val log = "type=$type(${netName(type)}) nrState=$nr byd=$bydHint -> ${name.ifEmpty { "无" }}"
        if (log != lastNetLog) {
            lastNetLog = log
            Log.d(TAG, "移动网络: $log")
        }
        name
    }.onFailure { Log.d(TAG, "网络类型读取失败: ${it.message}") }.getOrDefault("")

    /**
     * 用 BYD 自己的网络类型属性做主判断（车机在 LTE 时就是 4G，不能因为硬件支持 5G
     * 就一直显示 5G）。属性读不到时再退回 Android 的 dataNetworkType。
     */
    private fun bydNetHint(): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java)
        val type = (get.invoke(null, "persist.byd.telephony.networkType") as? String).orEmpty()
        when {
            type.contains("NR", true) || type.contains("5G", true) -> "5G"
            type.contains("LTE", true) || type.contains("4G", true) -> "4G"
            else -> ""
        }
    }.getOrDefault("")

    /**
     * 5G NSA 在 Android 10 上网络类型可能仍报 LTE，
     * 系统状态栏用的是 ServiceState.getNrState()（隐藏 API，需要先 unseal）。
     * 0=没有 5G，1=不受限，2=受限，3=毫米波。
     */
    private fun nrState(tm: TelephonyManager): Int? = runCatching {
        val ss = tm.serviceState ?: return null
        val m = ss.javaClass.getMethod("getNrState")
        (m.invoke(ss) as? Number)?.toInt()
    }.getOrNull()

    private fun netName(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G"
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT -> "2G"
        else -> ""
    }

    companion object {
        private const val TAG = "HanSystemStatus"
    }
}
