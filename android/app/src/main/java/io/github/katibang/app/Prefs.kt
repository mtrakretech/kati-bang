package io.github.katibang.app

import android.content.Context

enum class Theme { System, Light, Dark }

enum class Tone(val label: String) { Chime("Chime"), Bell("Bell"), System("Phone default"), Silent("Silent") }

data class Alert(val atTime: Boolean, val before: Int)

class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var city: String
        get() = store.getString("city", "Erbil")!!
        set(value) = store.edit().putString("city", value).apply()

    var twelveHour: Boolean
        get() = store.getBoolean("twelve", false)
        set(value) = store.edit().putBoolean("twelve", value).apply()

    var seconds: Boolean
        get() = store.getBoolean("seconds", true)
        set(value) = store.edit().putBoolean("seconds", value).apply()

    var sunrise: Boolean
        get() = store.getBoolean("sunrise", true)
        set(value) = store.edit().putBoolean("sunrise", value).apply()

    var theme: Theme
        get() = Theme.entries[store.getInt("theme", 0)]
        set(value) = store.edit().putInt("theme", value.ordinal).apply()

    var dynamicColor: Boolean
        get() = store.getBoolean("dynamic", false)
        set(value) = store.edit().putBoolean("dynamic", value).apply()

    var notifications: Boolean
        get() = store.getBoolean("notifications", true)
        set(value) = store.edit().putBoolean("notifications", value).apply()

    var tone: Tone
        get() = Tone.entries[store.getInt("tone", 0)]
        set(value) = store.edit().putInt("tone", value.ordinal).apply()

    fun alert(id: String) = Alert(
        store.getBoolean("at_$id", id != "sunrise"),
        store.getInt("before_$id", 0),
    )

    fun setAlert(id: String, alert: Alert) =
        store.edit().putBoolean("at_$id", alert.atTime).putInt("before_$id", alert.before).apply()

    /** Set once the user has been asked for notification permission. */
    var asked: Boolean
        get() = store.getBoolean("asked", false)
        set(value) = store.edit().putBoolean("asked", value).apply()
}
