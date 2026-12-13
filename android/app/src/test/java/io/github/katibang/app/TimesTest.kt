package io.github.katibang.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.OffsetDateTime

class TimesTest {
    private val cities = parseCities(
        File("../../data/prayer-times.json").readText(),
        File("../../data/world-cities.json").readText(),
    )
    private val erbil = cities.first { it.id == "Erbil" }
    private fun at(value: String) = OffsetDateTime.parse(value).toInstant()

    @Test
    fun countdownSkipsSunriseAndUsesBaghdadTime() {
        val next = erbil.next(at("2026-12-08T14:08:00+03:00"))!!
        assertEquals("asr" to "14:35", next.prayer.id to next.time.toString())
        assertEquals("dhuhr", erbil.next(at("2026-12-08T06:00:00+03:00"))!!.prayer.id)
    }

    @Test
    fun countdownContinuesIntoAnUnpublishedYear() {
        assertEquals("fajr", erbil.next(at("2026-12-31T23:59:00+03:00"))!!.prayer.id)
    }

    @Test
    fun everyCityHasANextPrayer() {
        val now = at("2027-06-15T12:00:00+03:00")
        assertTrue(cities.all { it.next(now) != null })
    }

    @Test
    fun nearestCityToErbilIsErbil() {
        assertEquals("Erbil", nearest(cities, 36.20, 44.01)!!.id)
    }
}
