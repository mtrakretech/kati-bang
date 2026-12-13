package io.github.katibang.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

/** Astronomical prayer times; a port of the desktop app's calc.rs. */
object Calc {
    /** Fajr angle, Isha angle, Isha minutes after Maghrib, Maghrib angle. */
    private class Method(
        val fajr: Double, val isha: Double = 0.0, val ishaMinutes: Double = 0.0, val maghrib: Double = 0.0,
    )

    private val methods = mapOf(
        "mwl" to Method(18.0, 17.0), "isna" to Method(15.0, 15.0), "egypt" to Method(19.5, 17.5),
        "makkah" to Method(18.5, ishaMinutes = 90.0), "karachi" to Method(18.0, 18.0),
        "tehran" to Method(17.7, 14.0, maghrib = 4.5), "gulf" to Method(19.5, ishaMinutes = 90.0),
        "kuwait" to Method(18.0, 17.5), "qatar" to Method(18.0, ishaMinutes = 90.0),
        "singapore" to Method(20.0, 18.0), "france" to Method(12.0, 12.0), "russia" to Method(16.0, 15.0),
        "jordan" to Method(18.0, 18.0), "tunisia" to Method(18.0, 18.0), "algeria" to Method(18.0, 17.0),
        "morocco" to Method(19.0, 17.0), "turkey" to Method(18.0, 17.0),
    )

    private fun sind(d: Double) = sin(Math.toRadians(d))
    private fun cosd(d: Double) = cos(Math.toRadians(d))
    private fun tand(d: Double) = tan(Math.toRadians(d))
    private fun acosd(x: Double) = Math.toDegrees(acos(x))

    private fun julian(date: LocalDate): Double {
        var y = date.year.toDouble()
        var m = date.monthValue.toDouble()
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + date.dayOfMonth + (2 - a + floor(a / 4)) - 1524.5
    }

    /** Declination (degrees) and equation of time (hours). */
    private fun sun(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = (357.529 + 0.98560028 * d).mod(360.0)
        val q = (280.459 + 0.98564736 * d).mod(360.0)
        val l = (q + 1.915 * sind(g) + 0.020 * sind(2 * g)).mod(360.0)
        val e = 23.439 - 0.00000036 * d
        val ra = (Math.toDegrees(atan2(cosd(e) * sind(l), cosd(l))) / 15).mod(24.0)
        val eqt = (q / 15 - ra + 12).mod(24.0) - 12
        return Math.toDegrees(asin(sind(e) * sind(l))) to eqt
    }

    fun times(
        date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId, method: String, hanafi: Boolean,
    ): Map<String, LocalTime> {
        val params = methods[method] ?: methods.getValue("mwl")
        val jd = julian(date) - longitude / 360
        fun at(hour: Double) = sun(jd + hour / 24)
        val noon = 12 - longitude / 15 - at(12.0).second
        fun hourAngle(angle: Double, hour: Double): Double? {
            val decl = at(hour).first
            val value = (-sind(angle) - sind(decl) * sind(latitude)) / (cosd(decl) * cosd(latitude))
            return if (abs(value) > 1) null else acosd(value) / 15
        }
        val sunrise = noon - (hourAngle(0.833, 6.0) ?: 6.0)
        val sunset = noon + (hourAngle(0.833, 18.0) ?: 6.0)
        val night = 24 - (sunset - sunrise)
        // High latitudes: never more than a seventh of the night from sunrise/sunset.
        val fajr = hourAngle(params.fajr, 5.0)?.let { noon - it }
            ?.takeIf { sunrise - it <= night / 7 * 3 } ?: (sunrise - night / 7)
        val asrDecl = at(15.0).first
        val factor = if (hanafi) 2.0 else 1.0
        val asrAngle = -Math.toDegrees(atan(1 / (factor + tand(abs(latitude - asrDecl)))))
        val asrValue = (-sind(asrAngle) - sind(asrDecl) * sind(latitude)) / (cosd(asrDecl) * cosd(latitude))
        val asr = noon + acosd(asrValue.coerceIn(-1.0, 1.0)) / 15
        val maghrib = params.maghrib.takeIf { it > 0 }?.let { hourAngle(it, 18.0) }?.let { noon + it } ?: sunset
        val isha = if (params.ishaMinutes > 0) {
            maghrib + params.ishaMinutes / 60
        } else {
            hourAngle(params.isha, 19.0)?.let { noon + it }
                ?.takeIf { it - sunset <= night / 7 * 3 } ?: (sunset + night / 7)
        }
        val midnight = LocalDateTime.of(date, LocalTime.MIDNIGHT).toInstant(ZoneOffset.UTC)
        return PRAYERS.map { it.id }.zip(listOf(fajr, sunrise, noon, asr, maghrib, isha)).associate { (id, hour) ->
            id to midnight.plusSeconds((hour * 60).roundToLong() * 60).atZone(zone).toLocalTime()
        }
    }

    private val hijriMonths = listOf(
        "محرم", "صفر", "ربيع الأول", "ربيع الثاني", "جمادى الأولى", "جمادى الثاني",
        "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة",
    )

    /** Tabular (Kuwaiti) Hijri date; may differ by a day from moon sighting. */
    fun hijri(date: LocalDate): String {
        val jd = floor(julian(date) + 0.5).toLong()
        var l = jd - 1948440 + 10632
        val n = (l - 1) / 10631
        l = l - 10631 * n + 354
        val j = ((10985 - l) / 5316) * ((50 * l) / 17719) + (l / 5670) * ((43 * l) / 15238)
        l = l - ((30 - j) / 15) * ((17719 * j) / 50) - (j / 16) * ((15238 * j) / 43) + 29
        val month = (24 * l) / 709
        val day = l - (709 * month) / 24
        return "${day}ی ${hijriMonths[((month + 11) % 12).toInt()]} ${30 * n + j - 30}"
    }
}
