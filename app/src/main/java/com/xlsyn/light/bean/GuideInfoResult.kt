package com.xlsyn.light.bean

/**
 * 引导信息，对应 liblight.so 的 GuideInfoResult。
 */
class GuideInfoResult() {

    @JvmField
    var status: Int = 0

    @JvmField
    var sugSpeedType: Int = 0

    @JvmField
    var ttsMsg: String? = null

    constructor(status: Int, sugSpeedType: Int, ttsMsg: String?) : this() {
        this.status = status
        this.sugSpeedType = sugSpeedType
        this.ttsMsg = ttsMsg
    }
}
