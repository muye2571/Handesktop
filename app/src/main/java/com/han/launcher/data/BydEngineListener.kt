package com.han.launcher.data

import android.hardware.bydauto.engine.AbsBYDAutoEngineListener

/**
 * 发动机监听：车机在转速变化时主动回调。
 * 实测 `getEngineSpeed()` 原地发电时仍返回 8191（无效），
 * 车况助手也是走这个 listener，所以优先用回调值。
 *
 * 父类由车机 framework 在运行时提供，编译期只依赖 app/libs/byd-stubs.jar。
 */
class BydEngineListener(
    private val onSpeed: (Int) -> Unit
) : AbsBYDAutoEngineListener() {

    override fun onEngineSpeedChanged(speed: Int) {
        onSpeed(speed)
    }
}
