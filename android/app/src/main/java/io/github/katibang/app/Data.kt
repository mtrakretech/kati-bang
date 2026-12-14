package io.github.katibang.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class Prayer(val id: String, val kurdish: String, val english: String, val arabic: String)

val PRAYERS = listOf(
    Prayer("fajr", "بەیانی", "Fajr", "الفجر"),
    Prayer("sunrise", "خۆرهەڵاتن", "Sunrise", "الشروق"),
    Prayer("dhuhr", "نیوەڕۆ", "Dhuhr", "الظهر"),
    Prayer("asr", "عەسر", "Asr", "العصر"),
    Prayer("maghrib", "مەغریب", "Maghrib", "المغرب"),
    Prayer("isha", "عیشاء", "Isha", "العشاء"),
)

val KURDISH_MONTHS = listOf(
    "کانونی دووەم", "شوبات", "ئازار", "نیسان", "ئایار", "حوزەیران",
    "تەممووز", "ئاب", "ئەیلوول", "تشرینی یەکەم", "تشرینی دووەم", "کانونی یەکەم",
)

private val WEEKDAYS = listOf("دووشەممە", "سێشەممە", "چوارشەممە", "پێنج شەممە", "هەینی", "شەممە", "یەکشەممە")

data class Day(val date: LocalDate, val hijri: String, val weekday: String, val times: Map<String, LocalTime>)

/** One moment to count down to or to announce. */
data class Event(val prayer: Prayer, val at: Instant, val time: LocalTime)

class City(
    val id: String,
    val kurdish: String,
    val country: String,
    val countryKurdish: String,
    val latitude: Double?,
    val longitude: Double?,
    val zone: ZoneId,
    private val method: String? = null,
    private val hanafi: Boolean = false,
    private val published: MutableMap<LocalDate, Map<String, LocalTime>> = mutableMapOf(),
) {
    var adjustments: Map<String, Int> = emptyMap()
    var imported = false
    /** Hijri dates as published, which follow the moon rather than the tabular calendar. */
    private val moon = mutableMapOf<LocalDate, String>()
    val calculated get() = method != null && !imported

    fun day(date: LocalDate): Day? {
        // An imported timetable wins over calculation; dates it lacks are still calculated.
        val times = if (method == null) {
            published[date] ?: borrowed(date)
        } else {
            published[date] ?: Calc.times(date, latitude!!, longitude!!, zone, method, hanafi)
        } ?: return null
        val adjusted = times.mapValues { (id, time) -> time.plusMinutes((adjustments[id] ?: 0).toLong()) }
        return Day(date, moon[date] ?: Calc.hijri(date), WEEKDAYS[date.dayOfWeek.value - 1], adjusted)
    }

    /** Published tables follow the solar year, so a later year reuses the latest saved one. */
    private fun borrowed(date: LocalDate): Map<String, LocalTime>? {
        for (back in 1..10) {
            val year = date.year - back
            // 29 February borrows the 28th.
            val day = minOf(date.dayOfMonth, date.month.length(java.time.Year.isLeap(year.toLong())))
            published[LocalDate.of(year, date.month, day)]?.let { return it }
        }
        return null
    }

    fun hasPublished(date: LocalDate) = date in published

    fun add(months: JSONArray) {
        for (m in 0 until months.length()) {
            val days = months.getJSONObject(m).getJSONArray("days")
            for (d in 0 until days.length()) {
                val day = days.getJSONObject(d)
                // The source lists some days out of order; never count down to those.
                if (day.has("source_issue")) continue
                val times = day.getJSONObject("times")
                val date = LocalDate.parse(day.getString("date"))
                day.optString("hijri_date").takeIf { it.isNotEmpty() }?.let { moon[date] = it }
                published[date] =
                    PRAYERS.associate { it.id to LocalTime.parse(times.getString(it.id)) }
            }
        }
    }

    /** Today's and the coming days' moments, in order. */
    fun events(from: Instant, days: Int = 3): List<Event> {
        val today = from.atZone(zone).toLocalDate()
        return (0 until days).flatMap { offset ->
            val date = today.plusDays(offset.toLong())
            val day = day(date) ?: return@flatMap emptyList()
            PRAYERS.mapNotNull { prayer ->
                val time = day.times[prayer.id] ?: return@mapNotNull null
                Event(prayer, date.atTime(time).atZone(zone).toInstant(), time)
            }
        }.filter { it.at.isAfter(from) }
    }

    /** The next prayer (sunrise is not one). */
    fun next(now: Instant) = events(now).firstOrNull { it.prayer.id != "sunrise" }

    fun previous(now: Instant): Event? =
        events(now.minusSeconds(36 * 3600)).lastOrNull { it.prayer.id != "sunrise" && !it.at.isAfter(now) }
}

/** Coordinates of the larger published cities, used only to pick the nearest one. */
private val COORDINATES = mapOf(
    "Baghdad" to (33.3152 to 44.3661), "Basrah" to (30.5085 to 47.7804), "Erbil" to (36.1911 to 44.0092),
    "Sulaymaniyah" to (35.5613 to 45.4306), "Kirkuk" to (35.4681 to 44.3922), "Duhok" to (36.8669 to 42.9503),
    "Halabja" to (35.1787 to 45.9864), "Zakho" to (37.1445 to 42.6872), "Darbandikhan" to (35.1110 to 45.6890),
    "Chamchamal" to (35.5360 to 44.8280), "Ranya" to (36.2520 to 44.8830), "Koysinjaq" to (36.0829 to 44.6286),
    "Penjwen" to (35.6190 to 45.9430), "Qaladiza" to (36.1830 to 45.1240), "Kalar" to (34.6290 to 45.3220),
    "Akre" to (36.7414 to 43.8933), "Bardarash" to (36.5040 to 43.5860), "Daquq" to (35.1390 to 44.4470),
    "Makhmur" to (35.7750 to 43.5800), "Mandali" to (33.7430 to 45.5460), "Kifri" to (34.6890 to 44.9610),
    "Tal Afar" to (36.3740 to 42.4490), "Tuz Khurma" to (34.8880 to 44.6330), "Mosul" to (36.3489 to 43.1577),
    "Karbala" to (32.6160 to 44.0249), "Najaf" to (31.9956 to 44.3148), "Hillah" to (32.4637 to 44.4199),
    "Tikrit" to (34.5972 to 43.6766), "Diwaniyah" to (31.9929 to 44.9255), "Kut" to (32.5128 to 45.8182),
    "Samawah" to (31.3132 to 45.2803), "Samarra" to (34.1959 to 43.8857), "Al-Fallujah" to (33.3500 to 43.7833),
    "Hadithah" to (34.1390 to 42.3780), "Khanaqin" to (34.3479 to 45.3860), "Jalawla" to (34.2720 to 45.1680),
    "Miqdadiyah" to (33.9780 to 44.9370), "Al-Hamdaniya" to (36.2710 to 43.3760), "Khalis" to (33.8120 to 44.5320),
    "Dokan" to (35.9540 to 44.9530), "Al Shirqat" to (35.5130 to 43.2380), "Al-Shikhan" to (36.6930 to 43.3500),
)

fun parseCities(published: String, world: String): List<City> {
    val iraq = ZoneId.of("Asia/Baghdad")
    val list = mutableListOf<City>()
    val cities = JSONObject(published).getJSONArray("cities")
    for (i in 0 until cities.length()) {
        val c = cities.getJSONObject(i)
        val id = c.getString("id")
        val at = COORDINATES[id]
        list += City(id, c.getString("name_ckb"), "Iraq", "عێراق", at?.first, at?.second, iraq).apply {
            add(c.getJSONArray("months"))
        }
    }
    val countries = JSONArray(world)
    for (i in 0 until countries.length()) {
        val country = countries.getJSONObject(i)
        val places = country.getJSONArray("cities")
        for (j in 0 until places.length()) {
            val p = places.getJSONObject(j)
            list += City(
                p.getString("id"), p.getString("name_ckb"), country.getString("country"), country.getString("country_ckb"),
                p.getDouble("lat"), p.getDouble("lon"), ZoneId.of(p.getString("tz")),
                country.getString("method"), country.optString("asr") == "hanafi",
            )
        }
    }
    return list
}

fun nearest(cities: List<City>, latitude: Double, longitude: Double): City? {
    val scale = Math.cos(Math.toRadians(latitude))
    return cities.filter { it.latitude != null }.minByOrNull {
        val y = it.latitude!! - latitude
        val x = (it.longitude!! - longitude) * scale
        x * x + y * y
    }
}

/** Cities of an uploaded file in the Amozhgary format: the whole file or a single city. */
fun timetableCities(text: String): List<Pair<String, JSONArray>> {
    val root = JSONObject(text.trim().removePrefix("\uFEFF"))
    val cities = root.optJSONArray("cities") ?: JSONArray().put(root)
    return (0 until cities.length()).map {
        val city = cities.getJSONObject(it)
        city.getString("id") to city.getJSONArray("months")
    }
}

/** Apply an upload to `cities`; returns (cities, days) changed. Throws on a bad file. */
fun importInto(cities: List<City>, text: String): Pair<Int, Int> {
    val parsed = timetableCities(text)
    // Validate everything before changing anything.
    var days = 0
    for ((_, months) in parsed) {
        for (m in 0 until months.length()) {
            val list = months.getJSONObject(m).getJSONArray("days")
            for (d in 0 until list.length()) {
                val day = list.getJSONObject(d)
                LocalDate.parse(day.getString("date"))
                val times = day.getJSONObject("times")
                PRAYERS.forEach { LocalTime.parse(times.getString(it.id)) }
                days++
            }
        }
    }
    val known = parsed.mapNotNull { (id, months) ->
        cities.firstOrNull { it.id.equals(id, ignoreCase = true) }?.let { it to months }
    }
    require(days > 0 && known.isNotEmpty()) { "No matching city in this file" }
    known.forEach { (city, months) ->
        city.add(months)
        city.imported = true
    }
    return known.size to known.sumOf { (_, months) ->
        (0 until months.length()).sumOf { months.getJSONObject(it).getJSONArray("days").length() }
    }
}

/** All cities, loaded once per process, with downloads and then uploads on top. */
object Repository {
    @Volatile private var cached: List<City>? = null

    fun cities(context: Context): List<City> = cached ?: synchronized(this) {
        cached ?: run {
            fun asset(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }
            parseCities(asset("prayer-times.json"), asset("world-cities.json")).also { list ->
                list.forEach { city ->
                    val file = cacheFile(context, city.id)
                    if (file.exists()) runCatching { city.add(JSONArray(file.readText())) }
                }
                val upload = importFile(context)
                if (upload.exists()) runCatching { importInto(list, upload.readText()) }
                cached = list
            }
        }
    }

    fun cacheFile(context: Context, id: String) = File(context.filesDir, "months-$id.json")

    private fun importFile(context: Context) = File(context.filesDir, "imported.json")

    fun imported(context: Context) = importFile(context).exists()

    /** Merge the upload with earlier ones so several files can be added one by one. */
    fun import(context: Context, text: String): Pair<Int, Int> {
        val result = importInto(cities(context), text)
        val file = importFile(context)
        val merged = linkedMapOf<String, JSONArray>()
        val sources = if (file.exists()) listOf(file.readText(), text) else listOf(text)
        sources.forEach { source ->
            timetableCities(source).forEach { (id, months) ->
                val all = merged.getOrPut(id) { JSONArray() }
                for (m in 0 until months.length()) all.put(months.get(m))
            }
        }
        val cities = JSONArray(merged.map { (id, months) -> JSONObject().put("id", id).put("months", months) })
        file.writeText(JSONObject().put("cities", cities).toString())
        return result
    }

    fun resetImport(context: Context) {
        importFile(context).delete()
        cached = null
    }

    fun selected(context: Context): City {
        val cities = cities(context)
        val prefs = Prefs(context)
        val city = cities.firstOrNull { it.id == prefs.city } ?: cities.first { it.id == "Erbil" }
        city.adjustments = PRAYERS.associate { it.id to prefs.adjustment(it.id) }
        return city
    }
}
