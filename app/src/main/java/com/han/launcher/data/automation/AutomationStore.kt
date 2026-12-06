package com.han.launcher.data.automation

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/** 自动化规则的持久化。规则不多，直接存 SharedPreferences 里的 JSON。 */
object AutomationStore {

    private const val FILE = "han_automation"
    private const val KEY = "rules"

    private val _rules = MutableStateFlow<List<AutomationRule>>(emptyList())
    val rules: StateFlow<List<AutomationRule>> = _rules.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val raw = prefs(context).getString(KEY, null) ?: return
        _rules.value = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                AutomationRule.fromJson(arr.getJSONObject(i))
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, list: List<AutomationRule>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
        _rules.value = list
    }

    fun upsert(context: Context, rule: AutomationRule) {
        val list = _rules.value.toMutableList()
        val index = list.indexOfFirst { it.id == rule.id }
        if (index >= 0) list[index] = rule else list.add(rule)
        save(context, list)
    }

    fun delete(context: Context, id: String) {
        save(context, _rules.value.filterNot { it.id == id })
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        save(context, _rules.value.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    /** 检查是否已经有「桌面启动 → 启动某应用」的规则，用于快捷添加 */
    fun hasBootLaunch(pkg: String): Boolean = _rules.value.any {
        it.trigger == AutomationTrigger.BOOT &&
            it.action == AutomationAction.LAUNCH_APP &&
            it.packageName == pkg
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
