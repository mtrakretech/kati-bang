package io.github.katibang.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** `./gradlew testDebugUnitTest -Pshots=/some/dir` draws every screen to PNG files. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val dir = System.getProperty("shots")

    private fun shot(name: String, theme: Theme = Theme.Dark, onboarded: Boolean = true, start: Page = Page.Today, lang: Lang = Lang.En, after: () -> Unit = {}) {
        assumeTrue(dir != null)
        Prefs(compose.activity).onboarded = onboarded
        Prefs(compose.activity).language = lang
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AppTheme(theme, false) {
                androidx.compose.runtime.CompositionLocalProvider(LocalInlineSheets provides true) { App(0, {}, start) }
            }
        }
        compose.mainClock.advanceTimeBy(1500)
        after()
        repeat(120) { compose.mainClock.advanceTimeByFrame() }
        System.setProperty("roborazzi.test.record", "true")
        com.github.takahirom.roborazzi.captureScreenRoboImage("$dir/$name.png")
    }

    @Test fun today() = shot("today")
    @Test fun todayLight() = shot("today-light", Theme.Light)
    @Test fun calendar() = shot("calendar", start = Page.Calendar)
    @Test fun alarms() = shot("alarms", start = Page.Alarms)
    @Test fun tools() = shot("tools", start = Page.Tools)
    @Test fun settings() = shot("settings", start = Page.Settings)
    @Test fun quran() = shot("quran", start = Page.Quran)
    @Test fun todayKurdish() = shot("today-ckb", lang = Lang.Ckb)
    @Test fun settingsArabic() = shot("settings-ar", start = Page.Settings, lang = Lang.Ar)
    @Test fun quranKurdish() = shot("quran-ckb", start = Page.Quran, lang = Lang.Ckb)

    @Test fun choosingKurdishChangesEveryTab() {
        Prefs(compose.activity).onboarded = true
        Prefs(compose.activity).language = Lang.Ckb
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(Theme.Dark, false) { App(0, {}) } }
        compose.mainClock.advanceTimeBy(1500)
        for (tab in listOf("ئەمڕۆ", "ساڵنامە", "قورئان", "ڕێکخستن")) {
            assertTrue(tab, compose.onAllNodesWithText(tab).fetchSemanticsNodes().isNotEmpty())
        }
        assertTrue(compose.onAllNodesWithText("Today").fetchSemanticsNodes().isEmpty())
    }

    @Test fun tabLabelsFitInEveryLanguage() {
        Prefs(compose.activity).onboarded = true
        var look by androidx.compose.runtime.mutableStateOf(Look(Lang.En, false, "zain", "inter", "amiri_quran", 130))
        compose.setContent { AppTheme(Theme.Dark, false, look) { App(0, {}, Page.Alarms) } }
        for (lang in Lang.entries) {
            for (font in fontsFor(lang).map { it.id }) {
                look = if (lang == Lang.En) look.copy(lang = lang, latinFont = font) else look.copy(lang = lang, arabicFont = font)
                compose.waitForIdle()
                for (page in Page.entries) {
                    val node = compose.onAllNodesWithText(page.label(lang.strings)).onLast().fetchSemanticsNode()
                    val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                    assertTrue("${lang.code} $font ${page.name} overflows", layouts.isNotEmpty() && !layouts.first().hasVisualOverflow)
                }
            }
        }
    }

    @Test fun quranTabListsTheSurahs() {
        Prefs(compose.activity).onboarded = true
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(Theme.Dark, false) { App(0, {}, Page.Quran) } }
        compose.mainClock.advanceTimeBy(3000)
        repeat(60) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("Surahs").assertExists()
    }
    @Test fun tappingATimeOpensItsSheet() {
        Prefs(compose.activity).onboarded = true
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(Theme.Dark, false) { App(0, {}) } }
        compose.mainClock.advanceTimeBy(1500)
        compose.onAllNodesWithText("Asr").onLast().performClick()
        repeat(120) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("Add alarm").assertExists()
        compose.onNodeWithText("Add alarm").performClick()
        repeat(120) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("Test it now").assertExists()
    }

    @Test fun welcome() = shot("welcome", onboarded = false)
    @Test fun sheet() = shot("sheet") { compose.onAllNodesWithText("Asr").onLast().performClick() }
    @Test fun editor() = shot("editor") {
        compose.onAllNodesWithText("Asr").onLast().performClick()
        compose.mainClock.advanceTimeBy(1500)
        compose.onNodeWithText("Add alarm").performClick()
    }
}
