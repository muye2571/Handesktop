package com.xlsyn.light.bean

/**
 * 路口红绿灯信息，对应 liblight.so 的 CrossTli。
 */
class CrossTli() {

    @JvmField
    var dist: Int = 0

    @JvmField
    var inAngle: Int = 0

    @JvmField
    var lat: Int = 0

    @JvmField
    var lightType: Int = 0

    @JvmField
    var lon: Int = 0

    @JvmField
    var phases: Array<LightPhase>? = null

    constructor(
        lat: Int,
        lon: Int,
        lightType: Int,
        dist: Int,
        inAngle: Int,
        phases: Array<LightPhase>?
    ) : this() {
        this.lat = lat
        this.lon = lon
        this.lightType = lightType
        this.dist = dist
        this.inAngle = inAngle
        this.phases = phases
    }
}
