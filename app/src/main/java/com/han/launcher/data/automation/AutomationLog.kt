package com.han.launcher.data.automation

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class AutomationLogEntry(
    val at: Long,
    val ruleName: String,
    val detail: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("at", at)
        put("rule", ruleName)
        put("detail", detail)
    }

    companion object {
        fun fromJson(o: JSONObject): AutomationLogEntry? = runCatching {
            AutomationLogEntry(
                at = o.optLong("at"),
                ruleName = o.optString("rule"),
                detail = o.optString("detail")
            )
        }.getOrNull()
    }
}

/** 自动化执行记录，最多保留 30 条 */
object AutomationLog {

    private const val FILE = "han_automation"
    private const val KEY = "logs"
    private const val MAX = 30

    private val _entries = MutableStateFlow<List<AutomationLogEntry>>(emptyList())
    val entries: StateFlow<List<AutomationLogEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val raw = prefs(context).getString(KEY, null) ?: return
        _entries.value = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { AutomationLogEntry.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, ruleName: String, detail: String) {
        val list = (listOf(
            AutomationLogEntry(System.currentTimeMillis(), ruleName, detail)
        ) + _entries.value).take(MAX)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
        _entries.value = list
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
