package com.han.launcher.data

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Log
import kotlin.concurrent.thread

/**
 * 临时诊断工具：把 BYD 车机自带的 content provider 全量打印到 logcat，
 * 用来确认哪些车辆数据能免权限读到。确认完可以删掉。
 *
 * 用法：装好后看
 *   adb logcat -s HanBydProbe
 */
object BydProbe {

    private const val TAG = "HanBydProbe"

    fun dumpAll(context: Context) {
        thread(name = "byd-probe") {
            queryUri(context, Uri.parse("content://com.byd.carStatusProvider/car_status"))
            queryUri(context, Uri.parse("content://com.byd.carStatusProvider/dicare_record"))
            queryUri(context, Uri.parse("content://carsettings/system_settings"))
            queryUri(context, Uri.parse("content://carsettings/settings"))
            Log.d(TAG, "==== dump done ====")
        }
    }

    private fun queryUri(context: Context, uri: Uri) {
        Log.d(TAG, "---- $uri")
        val cursor: Cursor? = runCatching {
            context.contentResolver.query(uri, null, null, null, null)
        }.onFailure {
            Log.w(TAG, "query failed: ${it.message}")
        }.getOrNull()

        if (cursor == null) {
            Log.w(TAG, "null cursor")
            return
        }
        cursor.use { c ->
            val columns = c.columnNames
            Log.d(TAG, "columns=${columns.joinToString(",")} rows=${c.count}")
            var i = 0
            while (c.moveToNext() && i < 200) {
                val sb = StringBuilder()
                columns.forEachIndexed { index, name ->
                    sb.append(name).append('=').append(c.getString(index)).append(' ')
                }
                Log.d(TAG, sb.toString())
                i++
            }
            if (c.count > i) Log.d(TAG, "... ${c.count - i} more rows")
        }
    }
}
