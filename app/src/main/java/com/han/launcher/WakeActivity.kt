package com.han.launcher

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * 无界面唤醒 Activity。
 *
 * 车机的 ssc_skip 策略会阻止系统在安装后绑定本应用的
 * 无障碍/通知监听服务，必须先有前台 Activity。
 * adb 安装后执行：
 *   adb shell am start -n com.han.launcher/.WakeActivity
 * 它使用透明主题、1.5 秒后自动 finish，不遮挡当前导航界面。
 */
class WakeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 1500)
    }
}
