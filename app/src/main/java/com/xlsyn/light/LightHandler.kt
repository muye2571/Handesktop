package com.xlsyn.light

import com.xlsyn.light.bean.GuideInfoResult
import com.xlsyn.light.bean.LLPoint
import com.xlsyn.light.bean.LightInfoResult

/**
 * `liblight.so` 的 JNI 包装（参考迪友桌面 / 千古桌面的 LightHandler）。
 *
 * 方法名、参数类型必须和原生库一致：
 *  nativeInit(String ak, long deviceUid, int coordType, int intervalMs, String sk)
 *  nativeUpdateGeoPos(long time, int lonE8, int latE8, int bearing,
 *                     int speedKmh, int accuracy, int altitude)
 *  nativeGetLightInfo(): LightInfoResult
 */
class LightHandler private constructor() {

    external fun nativeInit(
        ak: String?,
        deviceUid: Long,
        coordType: Int,
        intervalMs: Int,
        sk: String?
    ): Boolean

    external fun nativeSetRoute(points: Array<LLPoint>?, coordType: Int): Boolean

    external fun nativeSetTTSLevel(level: Int): Boolean

    external fun nativeUpdateGeoPos(
        time: Long,
        lonE8: Int,
        latE8: Int,
        bearing: Int,
        speedKmh: Int,
        accuracy: Int,
        altitude: Int
    ): Boolean

    external fun nativeGetLightInfo(): LightInfoResult?

    external fun nativeGetGuideInfo(): GuideInfoResult?

    external fun nativeGetVersion(): String?

    external fun nativeDestroy()

    companion object {
        private val singleton: LightHandler by lazy {
            System.loadLibrary("light")
            LightHandler()
        }

        @JvmStatic
        fun getInstance(): LightHandler = singleton
    }
}
