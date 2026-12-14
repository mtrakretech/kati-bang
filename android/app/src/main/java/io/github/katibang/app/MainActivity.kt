package io.github.katibang.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

class MainActivity : ComponentActivity() {
    /** Bumped whenever settings, city or data change, so the screens read them again. */
    private var rev by mutableIntStateOf(0)

    private fun changed() {
        rev++
        Alarms.schedule(this)
        Ongoing.update(this)
        PrayerWidget.update(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { Prefs(this) }
            val theme = rev.let { prefs.theme }
            AppTheme(theme, rev.let { prefs.dynamicColor }, rev.let { Look.of(prefs) }) { App(rev, ::changed) }
        }
    }

    override fun onResume() {
        super.onResume()
        changed()
        Updater.checkIfDue(this)
        val prefs = Prefs(this)
        if (prefs.onboarded && prefs.autoLocation && Locator.allowed(this)) {
            val before = prefs.city
            Locator.apply(this) { city, _ -> if (city != null && city.id != before) changed() }
        }
    }
}

@Composable
fun App(rev: Int, changed: () -> Unit, start: Page = Page.Today) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var page by rememberSaveable { mutableStateOf(start) }
    var cities by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Rule?>(null) }
    var prayer by remember { mutableStateOf<Prayer?>(null) }
    val city = remember(rev) { Repository.selected(context) }
    val onboarded = remember(rev) { prefs.onboarded }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Room for the floating tab bar.
    val padding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp + bottom)

    Surface(Modifier.fillMaxSize()) {
        if (cities) {
            BackHandler { cities = false }
            Box(Modifier.statusBarsPadding()) {
                CitiesPage(city, PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + bottom), changed) { cities = false }
            }
        } else if (!onboarded) {
            Onboarding(city, rev, changed, { cities = true }) {
                prefs.onboarded = true
                changed()
            }
        } else {
            BackHandler(page != Page.Today) { page = Page.Today }
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    when (page) {
                        Page.Today -> TodayPage(city, rev, padding, { prayer = it }, { cities = true }, changed)
                        Page.Calendar -> CalendarPage(city, rev, padding)
                        Page.Alarms -> AlarmsPage(rev, padding, { editing = it }, changed)
                        Page.Quran -> QuranPage(padding)
                        Page.Tools -> ToolsPage(city, rev, padding)
                        Page.Settings -> SettingsPage(city, rev, padding, { cities = true }, changed)
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter)) {
                    // A new release found by the automatic check shows above the tabs on the Today page.
                    if (page == Page.Today && (Updater.phase == Updater.Phase.Available || Updater.phase == Updater.Phase.Downloading || Updater.phase == Updater.Phase.Ready)) {
                        Surface(
                            Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            tonalElevation = 4.dp,
                        ) { Column(Modifier.padding(16.dp)) { UpdatePanel(context, compact = true) } }
                    }
                    GlassTabBar(page, { page = it })
                }
            }
        }
    }
    prayer?.let { tapped ->
        PrayerSheet(tapped, city, rev, { prayer = null }, { prayer = null; editing = it }, changed)
    }
    editing?.let { rule -> RuleEditor(rule, changed) { editing = null } }
}
