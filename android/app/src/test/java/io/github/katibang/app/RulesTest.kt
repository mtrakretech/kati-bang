package io.github.katibang.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.random.Random

class RulesTest {
    private fun cities() = parseCities(
        File("../../data/prayer-times.json").readText(),
        File("../../data/world-cities.json").readText(),
    )
    private val erbil = cities().first { it.id == "Erbil" }
    private fun at(value: String) = OffsetDateTime.parse(value).toInstant()
    private fun local(due: Due) = due.at.atZone(ZoneId.of("Asia/Baghdad")).toLocalDateTime().toString()

    // Erbil, 8 December 2026: asr 14:35.
    @Test
    fun beforeAfterAndDuplicatesFireInOrder() {
        val rules = listOf(
            Rule(id = "a", prayer = "asr", offset = -5),
            Rule(id = "b", prayer = "asr", offset = -5),
            Rule(id = "c", prayer = "asr", offset = 7),
        )
        val first = nextDue(erbil, rules, at("2026-12-08T14:00:00+03:00"))!!
        assertEquals("2026-12-08T14:30", local(first))
        assertEquals(listOf("a", "b"), first.rules.map { it.id })
        val prayer = nextDue(erbil, rules, first.at)!!
        assertTrue(prayer.rules.isEmpty())
        val after = nextDue(erbil, rules, prayer.at)!!
        assertEquals("2026-12-08T14:42", local(after))
    }

    @Test
    fun weekdaysAndDisabledRulesAreSkipped() {
        val friday = Rule(prayer = "dhuhr", days = setOf(DayOfWeek.FRIDAY))
        val off = Rule(prayer = "asr", enabled = false)
        var after = at("2026-12-08T00:00:00+03:00")
        var due = nextDue(erbil, listOf(friday, off), after)!!
        while (due.rules.isEmpty()) {
            after = due.at
            due = nextDue(erbil, listOf(friday, off), after)!!
        }
        assertTrue(local(due).startsWith("2026-12-11T"))
    }

    @Test
    fun aLongOffsetReachesIntoTheNextDay() {
        val due = nextDue(erbil, listOf(Rule(prayer = "isha", offset = 720)), at("2026-12-08T18:12:00+03:00"))!!
        assertTrue(local(due) > "2026-12-09")
    }

    @Test
    fun shufflePlaysEverySoundBeforeRepeating() {
        val rule = Rule(prayer = "asr", sounds = listOf("a", "b", "c"))
        var history = emptyList<String>()
        var last = ""
        repeat(20) {
            val round = (1..3).map {
                val (sound, next) = pickSound(rule, history) { n -> Random.nextInt(n) }
                history = next
                assertTrue("repeated $sound", sound != last)
                last = sound!!
                sound
            }
            assertEquals(setOf("a", "b", "c"), round.toSet())
        }
    }

    @Test
    fun uploadReplacesTimesAndRejectsRubbish() {
        val cities = cities()
        val times = PRAYERS.joinToString(",") { "\"${it.id}\":\"09:00\"" }
        val upload = """{"id":"Erbil","months":[{"days":[{"date":"2026-12-08","times":{$times}}]}]}"""
        assertEquals(1 to 1, importInto(cities, upload))
        val day = cities.first { it.id == "Erbil" }.day(java.time.LocalDate.of(2026, 12, 8))!!
        assertEquals("09:00", day.times["asr"].toString())
        assertTrue(runCatching { importInto(cities, "{\"id\":\"Nowhere\",\"months\":[]}") }.isFailure)
        assertTrue(runCatching { importInto(cities, "not json") }.isFailure)
    }
}
