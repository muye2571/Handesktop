package com.han.launcher.data

/**
 * 上车测试用的运行时诊断信息。
 *
 * 这些值只用于「设置 → 测试工具」和调试悬浮窗，不影响正常界面逻辑。
 * 全部是内存态，进程重启后清零。
 */
object EngineDiagnostics {

    @Volatile
    var registerResult: Boolean? = null

    @Volatile
    var getterRpm: Int? = null

    @Volatile
    var callbackCount: Int = 0

    @Volatile
    var lastCallbackRpm: Int? = null

    @Volatile
    var lastCallbackAt: Long = 0L

    /** getEngineState() 原始字节（前 64 字节 hex），用于找被隐藏的转速 */
    @Volatile
    var engineStateHex: String = ""

    fun recordRegister(ok: Boolean) {
        registerResult = ok
    }

    fun recordState(bytes: ByteArray?) {
        engineStateHex = bytes?.take(64)?.joinToString("") { "%02x".format(it) }.orEmpty()
    }

    fun recordGetter(rpm: Int?) {
        getterRpm = rpm
    }

    fun recordCallback(rpm: Int) {
        callbackCount += 1
        lastCallbackRpm = rpm
        lastCallbackAt = System.currentTimeMillis()
    }

    fun summary(): String {
        val listener = when {
            callbackCount > 0 -> {
                val ago = (System.currentTimeMillis() - lastCallbackAt) / 1000
                "${callbackCount} 次，最近 ${lastCallbackRpm}（${ago}s 前）"
            }
            registerResult == true -> "已注册，暂无回调"
            registerResult == false -> "注册失败"
            else -> "未注册"
        }
        return "getter=${getterRpm ?: "--"} / 监听 $listener"
    }
}

object WheelDiagnostics {

    @Volatile
    var lastKey: String = ""

    @Volatile
    var lastAt: Long = 0L

    @Volatile
    var avcPresent: Boolean = false

    @Volatile
    var lastAction: String = ""

    fun recordKey(key: String, action: String, avc: Boolean) {
        lastKey = key
        lastAction = action
        avcPresent = avc
        lastAt = System.currentTimeMillis()
    }

    fun recordAction(action: String, avc: Boolean = avcPresent) {
        lastAction = action
        avcPresent = avc
        lastAt = System.currentTimeMillis()
    }

    fun summary(): String {
        if (lastAt == 0L) return "还没有收到方向盘按键"
        val ago = (System.currentTimeMillis() - lastAt) / 1000
        return "$lastKey $lastAction · AVC=$avcPresent · ${ago}s 前"
    }
}

/** 全局顶栏/底栏开关（在其他应用上接管原车顶栏底栏） */
object GlobalBarsPrefs {

    private const val FILE = "han_global_bars"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: android.content.Context): Boolean =
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: android.content.Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}

/** 原生红绿灯 SDK（liblight.so）开关 */
object NativeLightPrefs {

    private const val FILE = "han_native_light"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PUSH = "push_cluster"

    fun isEnabled(context: android.content.Context): Boolean =
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: android.content.Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun pushToCluster(context: android.content.Context): Boolean =
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_PUSH, true)

    fun setPushToCluster(context: android.content.Context, push: Boolean) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PUSH, push).apply()
    }
}

/** 测试悬浮窗：显示发动机转速 / 红绿灯读秒 */
object DebugHudPrefs {

    private const val FILE = "han_debug_hud"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: android.content.Context): Boolean =
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: android.content.Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}

/**
 * 把当前播放的歌名同步到仪表顶部（BYDAutoInstrumentDevice 通道）。
 * 系统媒体一变就会覆盖仪表文字，所以要定时重推。
 */
object InstrumentTitlePrefs {

    private const val FILE = "han_instrument_title"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: android.content.Context): Boolean =
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: android.content.Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}
