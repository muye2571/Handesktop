package com.xlsyn.light.bean

/**
 * 路线点（纬度/经度 ×1e8），对应 liblight.so 的 LLPoint。
 */
class LLPoint() {

    @JvmField
    var lat: Int = 0

    @JvmField
    var lon: Int = 0

    constructor(lat: Int, lon: Int) : this() {
        this.lat = lat
        this.lon = lon
    }
}
