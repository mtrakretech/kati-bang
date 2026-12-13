package io.github.katibang.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate

/** Downloads the published monthly table; follows scripts/scrape_prayer_times.py. */
object Refresh {
    private val row = Regex("""<tr\b(?:(?!<tr\b).)*?</tr>""", RegexOption.DOT_MATCHES_ALL)
    private val cell = Regex("""<td\b[^>]*>(.*?)</td>""", RegexOption.DOT_MATCHES_ALL)
    private val streamed = Regex("""<div hidden id="S:([0-9a-f]+)">(<span\b.*?</span>|<br/>)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val segment = Regex("""^<tr id="S:([\da-f]+)">""")
    private val placeholder = Regex("""<template id="P:([\da-f]+)"></template>""")
    private val tag = Regex("<[^>]*>")

    fun parse(page: String, month: Int): JSONObject {
        val rows = row.findAll(page).map { it.value }.toList()
        val cells = streamed.findAll(page).associate { it.groupValues[1] to it.groupValues[2] }.toMutableMap()
        rows.forEach { fragment ->
            segment.find(fragment)?.let { cells[it.groupValues[1]] = fragment.substring(it.value.length, fragment.length - 5) }
        }
        val days = JSONArray()
        for (raw in rows) {
            if (raw.startsWith("<tr id=\"S:")) continue
            val fragment = placeholder.replace(raw) { cells[it.groupValues[1]].orEmpty() }
            val values = cell.findAll(fragment).map { tag.replace(it.groupValues[1], "").trim() }.toList()
            if (values.isEmpty() || (values.size == 1 && "colspan=" in fragment.lowercase())) continue
            require(values.size == 9) { "Unexpected timetable layout" }
            val date = values[1].split(" - ")
            val day = date[0].toInt()
            val year = date[2].toInt()
            val valid = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: continue
            val times = values.drop(3).mapIndexed { index, value ->
                val (hour, minute) = value.split(":").map { it.toInt() }
                // The source writes afternoon prayers on a 12-hour clock.
                "%02d:%02d".format(java.util.Locale.ROOT, if (index >= 3 && hour < 12) hour + 12 else hour, minute)
            }
            val entry = JSONObject().put("date", valid.toString()).put("hijri_date", values[2])
                .put("times", JSONObject(PRAYERS.map { it.id }.zip(times).toMap()))
            if (times != times.sorted()) entry.put("source_issue", "times_out_of_order")
            days.put(entry)
        }
        require(days.length() >= 28) { "Timetable is incomplete" }
        return JSONObject().put("days", days)
    }

    /** Fetch this month and the next. Blocking; call off the main thread. */
    fun update(context: Context, city: City) {
        if (city.calculated) return
        val month = LocalDate.now(city.zone).monthValue
        val months = JSONArray()
        for (m in listOf(month, month % 12 + 1)) {
            val path = URLEncoder.encode(city.id, "UTF-8").replace("+", "%20")
            val connection = URL("https://amozhgary.tv/bang/$path?month=$m").openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            try {
                months.put(parse(connection.inputStream.bufferedReader().use { it.readText() }, m))
            } finally {
                connection.disconnect()
            }
        }
        city.add(months)
        Repository.cacheFile(context, city.id).writeText(months.toString())
    }
}
