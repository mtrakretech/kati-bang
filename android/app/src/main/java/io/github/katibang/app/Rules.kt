package io.github.katibang.app

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.util.UUID

enum class Style(val label: String) { Notify("Notification"), Alarm("Full alarm") }

enum class Order(val label: String) { Shuffle("Shuffle"), Random("Random"), InOrder("In order") }

/** One alert the user made. Any number may exist for a prayer, including copies. */
data class Rule(
    val id: String = UUID.randomUUID().toString(),
    val prayer: String,
    /** Minutes from the prayer time: negative is before, positive after. */
    val offset: Int = 0,
    val style: Style = Style.Notify,
    /** Built-in names or content URIs of the user's own files. Empty means silent. */
    val sounds: List<String> = listOf("chime"),
    val order: Order = Order.Shuffle,
    val volume: Int = 100,
    val boost: Boolean = false,
    val gradual: Boolean = false,
    val vibrate: Boolean = true,
    val snooze: Int = 5,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val enabled: Boolean = true,
) {
    val timing: String
        get() = when {
            offset == 0 -> "At prayer time"
            offset < 0 -> "${-offset} min before"
            else -> "$offset min after"
        }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("prayer", prayer).put("offset", offset).put("style", style.name)
        .put("sounds", JSONArray(sounds)).put("order", order.name).put("volume", volume)
        .put("boost", boost).put("gradual", gradual).put("vibrate", vibrate).put("snooze", snooze)
        .put("days", JSONArray(days.map { it.value })).put("enabled", enabled)

    companion object {
        fun fromJson(o: JSONObject): Rule {
            val sounds = o.getJSONArray("sounds")
            val days = o.getJSONArray("days")
            return Rule(
                o.getString("id"), o.getString("prayer"), o.getInt("offset"), Style.valueOf(o.getString("style")),
                (0 until sounds.length()).map { sounds.getString(it) }, Order.valueOf(o.getString("order")),
                o.getInt("volume"), o.getBoolean("boost"), o.getBoolean("gradual"), o.getBoolean("vibrate"),
                o.getInt("snooze"), (0 until days.length()).map { DayOfWeek.of(days.getInt(it)) }.toSet(),
                o.getBoolean("enabled"),
            )
        }
    }
}

/** A moment the app has to wake up for. `rules` is empty for a bare prayer change. */
data class Due(val at: Instant, val event: Event, val rules: List<Rule>)

/** The first moment after `after` at which something happens, with every rule due then. */
fun nextDue(city: City, rules: List<Rule>, after: Instant): Due? {
    // Offsets may reach across a day, so look at yesterday's prayers and a week ahead.
    val events = city.events(after.minusSeconds(2 * 86400), 10)
    val moments = events.flatMap { event ->
        val day = event.at.atZone(city.zone).dayOfWeek
        val own = rules.filter { it.enabled && it.prayer == event.prayer.id && day in it.days }
            .map { Triple(event.at.plusSeconds(it.offset * 60L), event, it as Rule?) }
        own + Triple(event.at, event, null)
    }.filter { it.first.isAfter(after) }
    val first = moments.minByOrNull { it.first } ?: return null
    val together = moments.filter { it.first == first.first }
    val event = together.firstOrNull { it.third != null }?.second ?: first.second
    return Due(first.first, event, together.mapNotNull { it.third })
}

/** The sound to play now. Shuffle goes through every sound before repeating any. */
fun pickSound(rule: Rule, played: List<String>, random: (Int) -> Int): Pair<String?, List<String>> {
    val sounds = rule.sounds
    if (sounds.isEmpty()) return null to emptyList()
    return when (rule.order) {
        Order.Random -> sounds[random(sounds.size)] to emptyList()
        Order.InOrder -> {
            val next = sounds[(sounds.indexOf(played.lastOrNull()) + 1) % sounds.size]
            next to listOf(next)
        }
        Order.Shuffle -> {
            var used = played.filter { it in sounds }
            if (used.size >= sounds.size) used = used.takeLast(1).takeIf { sounds.size > 1 }.orEmpty()
            val left = sounds.filter { it !in used }
            // The sound that ended the last round stays out of this pick only.
            val pick = left[random(left.size)]
            val history = if (used.size == 1 && played.size >= sounds.size) listOf(pick) else used + pick
            pick to history
        }
    }
}
