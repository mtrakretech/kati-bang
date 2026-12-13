package io.github.katibang.app

import android.content.Context
import org.json.JSONArray

enum class Theme { System, Light, Dark }

class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun flag(key: String, default: Boolean) = store.getBoolean(key, default)
    private fun put(key: String, value: Boolean) = store.edit().putBoolean(key, value).apply()

    var city: String
        get() = store.getString("city", "Erbil")!!
        set(value) = store.edit().putString("city", value).apply()

    var autoLocation: Boolean
        get() = flag("auto", false)
        set(value) = put("auto", value)

    var onboarded: Boolean
        get() = flag("onboarded", false)
        set(value) = put("onboarded", value)

    var twelveHour: Boolean
        get() = flag("twelve", false)
        set(value) = put("twelve", value)

    var seconds: Boolean
        get() = flag("seconds", true)
        set(value) = put("seconds", value)

    var sunrise: Boolean
        get() = flag("sunrise", true)
        set(value) = put("sunrise", value)

    var ongoing: Boolean
        get() = flag("ongoing", true)
        set(value) = put("ongoing", value)

    var notifications: Boolean
        get() = flag("notifications", true)
        set(value) = put("notifications", value)

    var theme: Theme
        get() = Theme.entries[store.getInt("theme", 0)]
        set(value) = store.edit().putInt("theme", value.ordinal).apply()

    var dynamicColor: Boolean
        get() = flag("dynamic", false)
        set(value) = put("dynamic", value)

    var tasbih: Int
        get() = store.getInt("tasbih", 0)
        set(value) = store.edit().putInt("tasbih", value).apply()

    var tasbihGoal: Int
        get() = store.getInt("tasbih_goal", 33)
        set(value) = store.edit().putInt("tasbih_goal", value).apply()

    fun adjustment(prayer: String) = store.getInt("adjust_$prayer", 0)
    fun setAdjustment(prayer: String, minutes: Int) = store.edit().putInt("adjust_$prayer", minutes).apply()

    fun prayed(date: String): Set<String> = store.getStringSet("prayed_$date", emptySet())!!
    fun setPrayed(date: String, prayers: Set<String>) = store.edit().putStringSet("prayed_$date", prayers).apply()

    /** The user's own sound files, as content URI to name. */
    var customSounds: Map<String, String>
        get() = store.getStringSet("custom", emptySet())!!.associate { it.substringBefore('\n') to it.substringAfter('\n') }
        set(value) = store.edit().putStringSet("custom", value.map { "${it.key}\n${it.value}" }.toSet()).apply()

    fun history(rule: String): List<String> = store.getString("played_$rule", "")!!.split('\n').filter { it.isNotEmpty() }
    fun setHistory(rule: String, played: List<String>) =
        store.edit().putString("played_$rule", played.joinToString("\n")).apply()

    var rules: List<Rule>
        get() {
            val saved = store.getString("rules", null)
                ?: return PRAYERS.filter { it.id != "sunrise" }.flatMap { prayer ->
                    // First run, or an upgrade from 0.6 which stored one toggle and one reminder.
                    listOfNotNull(
                        Rule(id = prayer.id, prayer = prayer.id).takeIf { flag("at_${prayer.id}", true) },
                        store.getInt("before_${prayer.id}", 0).takeIf { it > 0 }
                            ?.let { Rule(id = "${prayer.id}-before", prayer = prayer.id, offset = -it) },
                    )
                }
            val array = JSONArray(saved)
            return (0 until array.length()).map { Rule.fromJson(array.getJSONObject(it)) }
        }
        set(value) = store.edit().putString("rules", JSONArray(value.map { it.toJson() }).toString()).apply()

    fun save(rule: Rule) {
        val list = rules
        rules = if (list.any { it.id == rule.id }) list.map { if (it.id == rule.id) rule else it } else list + rule
    }

    fun delete(rule: Rule) {
        rules = rules.filter { it.id != rule.id }
    }
}
