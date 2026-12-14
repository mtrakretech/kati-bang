package io.github.katibang.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class I18nTest {
    private val texts = Strings::class.java.methods.filter {
        it.declaringClass == Strings::class.java && it.parameterCount == 0 && it.returnType == String::class.java
    }

    @Test
    fun everyTextIsTranslated() {
        assertTrue(texts.size > 200)
        for (lang in listOf(Lang.Ar, Lang.Ckb)) {
            for (text in texts) {
                assertNotEquals("${lang.code} ${text.name}", text.invoke(Strings.English), text.invoke(lang.strings))
            }
            assertEquals(Strings.English.soundNames.keys, lang.strings.soundNames.keys)
            assertNotEquals(Strings.English.soundNames, lang.strings.soundNames)
            // Sentences with placeholders are translated too.
            assertNotEquals(Strings.English.timeFor("x", "y"), lang.strings.timeFor("x", "y"))
            assertNotEquals(Strings.English.updateAvailable("1"), lang.strings.updateAvailable("1"))
        }
    }

    @Test
    fun timesStayInOneLanguage() {
        val noon = LocalTime.of(12, 10)
        assertEquals("12:10 PM", Loc(Lang.En, false).time(noon, true))
        assertEquals("١٢:١٠ د.ن", Loc(Lang.Ckb, true).time(noon, true))
        assertEquals("12:10 م", Loc(Lang.Ar, false).time(noon, true))
        assertEquals("٠٥:٠٣", Loc(Lang.Ar, true).time(LocalTime.of(5, 3), false))
        for (lang in listOf(Lang.Ar, Lang.Ckb)) {
            val text = Loc(lang, false).time(noon, true)
            assertFalse(text, "PM" in text || "AM" in text)
        }
    }

    @Test
    fun prayerNamesFollowTheLanguage() {
        val dhuhr = PRAYERS.first { it.id == "dhuhr" }
        assertEquals("Dhuhr", Loc(Lang.En, false).prayer(dhuhr))
        assertEquals("نیوەڕۆ", Loc(Lang.Ckb, false).prayer(dhuhr))
        assertEquals("الظهر", Loc(Lang.Ar, false).prayer(dhuhr))
    }
}
