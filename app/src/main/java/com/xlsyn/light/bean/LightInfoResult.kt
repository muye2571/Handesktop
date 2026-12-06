package com.xlsyn.light.bean

/**
 * liblight.so 返回的红绿灯查询结果。
 */
class LightInfoResult() {

    @JvmField
    var crossTlis: Array<CrossTli>? = null

    @JvmField
    var lastReqTime: Long = 0L

    @JvmField
    var status: Int = 0

    constructor(
        status: Int,
        lastReqTime: Long,
        crossTlis: Array<CrossTli>?
    ) : this() {
        this.status = status
        this.lastReqTime = lastReqTime
        this.crossTlis = crossTlis
    }
}
