package com.xlsyn.light

/** liblight.so 的常量（从迪友桌面 dexdump 提取） */
object LightConstant {

    const val COORD_TYPE_GCJ02 = 0
    const val COORD_TYPE_WGS84 = 1
    const val COORD_TYPE_BD09 = 2

    const val FLOW_DIR_NONE = 0
    const val FLOW_DIR_LEFT = 1
    const val FLOW_DIR_STRAIGHT = 2
    const val FLOW_DIR_RIGHT = 3
    const val FLOW_DIR_UTURN = 4

    const val LIGHT_STATE_NONE = 0
    const val LIGHT_STATE_RED = 1
    const val LIGHT_STATE_GREEN = 2
    const val LIGHT_STATE_YELLOW = 3
    const val LIGHT_STATE_FLASH_YELLOW = 4

    const val RET_SUCCESS = 0
    const val RET_UNKNOWN = 1
    const val RET_NOT_INIT = 2
    const val RET_AK_SK_INVALID = 3
    const val RET_QPS_TOO_HIGH = 4
    const val RET_QUOTA_EXCEEDED = 5
    const val RET_NETWORK_ERROR = 6
    const val RET_PARAM_ERROR = 7
    const val RET_GPS_MATCH_ERROR = 8
    const val RET_DEVICE_NOT_ACTIVATED = 9
    const val RET_DEVICE_DUPLICATED = 10
}
