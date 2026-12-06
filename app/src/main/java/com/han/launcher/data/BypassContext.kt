package com.han.launcher.data

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager

/**
 * 把 BYD 框架类内部的权限检查变成"总是通过"。
 * 只在本人的车机上、用户明确同意后使用（空调/胎压/行程）。
 */
internal class BypassContext(base: Context) : ContextWrapper(base) {
    /** 有些 BYD 类会取 getApplicationContext() 再检查权限，这里返回自身 */
    override fun getApplicationContext(): Context = this

    override fun enforceCallingOrSelfPermission(permission: String, message: String?) = Unit
    override fun checkCallingOrSelfPermission(permission: String): Int = PackageManager.PERMISSION_GRANTED
    override fun enforceCallingPermission(permission: String, message: String?) = Unit
    override fun checkCallingPermission(permission: String): Int = PackageManager.PERMISSION_GRANTED
    override fun checkSelfPermission(permission: String): Int = PackageManager.PERMISSION_GRANTED
    override fun enforcePermission(permission: String, pid: Int, uid: Int, message: String?) = Unit
    override fun checkPermission(permission: String, pid: Int, uid: Int): Int = PackageManager.PERMISSION_GRANTED
}
