package com.xlsyn.light.bean

/**
 * 红绿灯相位，对应 liblight.so 的 LightPhase。
 * 字段名/类型必须和原生库的 JNI 定义一致，不能改成 Kotlin 属性。
 */
class LightPhase() {

    @JvmField
    var curEndTime: Long = 0L

    @JvmField
    var curState: Int = 0

    @JvmField
    var flowDir: Int = 0

    @JvmField
    var nextEndTime: Long = 0L

    @JvmField
    var nextState: Int = 0

    constructor(
        curState: Int,
        flowDir: Int,
        nextState: Int,
        curEndTime: Long,
        nextEndTime: Long
    ) : this() {
        this.curState = curState
        this.flowDir = flowDir
        this.nextState = nextState
        this.curEndTime = curEndTime
        this.nextEndTime = nextEndTime
    }
}
