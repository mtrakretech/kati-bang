package io.github.katibang.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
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

    private fun shot(name: String, theme: Theme = Theme.Dark, onboarded: Boolean = true, start: Page = Page.Today, after: () -> Unit = {}) {
        assumeTrue(dir != null)
        Prefs(compose.activity).onboarded = onboarded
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
    @Test fun tappingATimeOpensItsSheet() {
        Prefs(compose.activity).onboarded = true
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(Theme.Dark, false) { App(0, {}) } }
        compose.mainClock.advanceTimeBy(1500)
        compose.onNodeWithText("Asr").performClick()
        repeat(120) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("Add alarm").assertExists()
        compose.onNodeWithText("Add alarm").performClick()
        repeat(120) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("Test it now").assertExists()
    }

    @Test fun welcome() = shot("welcome", onboarded = false)
    @Test fun sheet() = shot("sheet") { compose.onNodeWithText("Asr").performClick() }
    @Test fun editor() = shot("editor") {
        compose.onNodeWithText("Asr").performClick()
        compose.mainClock.advanceTimeBy(1500)
        compose.onNodeWithText("Add alarm").performClick()
    }
}
