package com.xlsyn.light

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager

/**
 * liblight.so 可能通过 JNI 回调这些静态方法获取 APK/数据目录/设备 UID。
 */
object NativeUtils {

    @JvmStatic
    fun getApkFilePath(context: Context): String = runCatching {
        context.packageManager.getApplicationInfo(context.packageName, 0).sourceDir
    }.getOrDefault("")

    @JvmStatic
    fun getAppDataDir(context: Context): String = runCatching {
        context.applicationInfo.dataDir
    }.getOrDefault("")

    @SuppressLint("HardwareIds", "MissingPermission")
    @JvmStatic
    fun getDeviceUid(context: Context): String = runCatching {
        // Android 10 普通应用拿不到 TelephonyManager.getImei()，
        // 但 BYD 车机的 ril.imei 属性可读（迪友桌面也是这么取的）。
        val prop = runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val m = cls.getMethod("get", String::class.java)
            (m.invoke(null, "ril.imei") as? String).orEmpty()
        }.getOrDefault("")
        if (prop.isNotBlank()) return@runCatching prop

        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val imei = runCatching { tm?.imei }.getOrNull()
        if (!imei.isNullOrBlank()) return@runCatching imei
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        )
        if (!androidId.isNullOrBlank()) return@runCatching androidId
        Build.SERIAL
    }.getOrDefault("")
}
