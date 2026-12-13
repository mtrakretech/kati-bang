package io.github.katibang.app

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class Page(val label: String) { Today("Today"), Month("Month"), Cities("Cities"), Settings("Settings") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(version: Int, changed: () -> Unit, refresh: ((Boolean) -> Unit) -> Unit, openAlarmSettings: () -> Unit) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf(Page.Today) }
    BackHandler(page != Page.Today) { page = Page.Today }
    val city = remember(version) { Repository.selected(context) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (page == Page.Today) "کاتەکانی بانگ" else page.label) },
                actions = { if (page != Page.Cities) TextButton({ page = Page.Cities }) { Text(city.kurdish, style = MaterialTheme.typography.titleLarge) } },
            )
        },
        bottomBar = {
            NavigationBar {
                Page.entries.forEach { item ->
                    NavigationBarItem(
                        selected = page == item,
                        onClick = { page = item },
                        icon = {
                            val tint = if (page == item) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                            Canvas(Modifier.size(24.dp)) { icon(item, tint) }
                        },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (page) {
            Page.Today -> Today(modifier, city, version)
            Page.Month -> Month(modifier, city, version)
            Page.Cities -> Cities(modifier, city, changed) { page = Page.Today }
            Page.Settings -> SettingsScreen(modifier, city, version, changed, refresh, openAlarmSettings)
        }
    }
}

/** The same four line icons as the desktop sidebar, on a 24 unit grid. */
private fun DrawScope.icon(page: Page, color: Color) {
    val u = size.width / 24f
    val width = 2f * u
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), width, StrokeCap.Round)
    fun circle(x: Float, y: Float, r: Float, fill: Boolean = false) =
        if (fill) drawCircle(color, r * u, Offset(x * u, y * u))
        else drawCircle(color, r * u, Offset(x * u, y * u), style = Stroke(width))
    when (page) {
        Page.Today -> { circle(12f, 12f, 9f); line(12f, 12f, 12f, 7f); line(12f, 12f, 16f, 14f) }
        Page.Month -> {
            drawRoundRect(color, Offset(3 * u, 5 * u), Size(18 * u, 16 * u), CornerRadius(3 * u), style = Stroke(width))
            line(3f, 10f, 21f, 10f); line(8f, 3f, 8f, 6f); line(16f, 3f, 16f, 6f)
        }
        Page.Cities -> { circle(12f, 9f, 7f); circle(12f, 9f, 2.5f, true); line(6.5f, 13.5f, 12f, 22f); line(17.5f, 13.5f, 12f, 22f) }
        Page.Settings -> {
            line(3f, 5f, 21f, 5f); circle(15f, 5f, 3f, true)
            line(3f, 12f, 21f, 12f); circle(8f, 12f, 3f, true)
            line(3f, 19f, 21f, 19f); circle(13f, 19f, 3f, true)
        }
    }
}

@Composable
private fun Today(modifier: Modifier, city: City, version: Int) {
    val context = LocalContext.current
    val prefs = remember(version) { Prefs(context) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000 - System.currentTimeMillis() % 1000)
            now = System.currentTimeMillis()
        }
    }
    val instant = Instant.ofEpochMilli(now)
    val today = instant.atZone(city.zone).toLocalDate()
    val day = remember(city, today, version) { city.day(today) }
    val next = city.next(instant)
    val previous = city.previous(instant)
    val colors = MaterialTheme.colorScheme

    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Box(
                Modifier.fillMaxWidth()
                    .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.surfaceContainerHigh)), RoundedCornerShape(28.dp))
                    .padding(24.dp),
            ) {
                if (next == null) {
                    Text("No timetable for today")
                } else {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Time until next prayer", style = MaterialTheme.typography.labelLarge)
                        Text(next.prayer.kurdish, style = MaterialTheme.typography.headlineLarge, color = colors.primary)
                        Text(countdown(next.at.toEpochMilli() - now, prefs.seconds), style = MaterialTheme.typography.displayLarge)
                        Text("${next.prayer.english} at ${formatTime(next.time, prefs.twelveHour)}")
                        if (previous != null) {
                            val total = (next.at.toEpochMilli() - previous.at.toEpochMilli()).coerceAtLeast(1)
                            val done = (now - previous.at.toEpochMilli()).toFloat() / total
                            LinearProgressIndicator(
                                progress = { done.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            )
                        }
                    }
                }
            }
        }
        if (day != null) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${day.weekday}  ${today.dayOfMonth} ${KURDISH_MONTHS[today.monthValue - 1]} ${today.year}", style = MaterialTheme.typography.titleMedium)
                    Text(day.hijri, color = colors.onSurfaceVariant)
                }
            }
            items(PRAYERS.filter { prefs.sunrise || it.id != "sunrise" }) { prayer ->
                val time = day.times[prayer.id] ?: return@items
                val at = today.atTime(time).atZone(city.zone).toInstant()
                val isNext = next?.prayer == prayer && next.at == at
                Card(
                    colors = CardDefaults.cardColors(if (isNext) colors.secondaryContainer else colors.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(prayer.kurdish, style = MaterialTheme.typography.titleLarge)
                            Text(prayer.english, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        }
                        Text(
                            formatTime(time, prefs.twelveHour),
                            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Default),
                            color = if (at.isBefore(instant)) colors.onSurfaceVariant.copy(alpha = 0.6f) else colors.onSurface,
                        )
                    }
                }
            }
        }
    }
}

private fun countdown(millis: Long, seconds: Boolean): String {
    val total = millis.coerceAtLeast(0) / 1000
    return if (seconds) "%02d:%02d:%02d".format(Locale.US, total / 3600, total / 60 % 60, total % 60)
    else "%d:%02d".format(Locale.US, (total + 59) / 3600, (total + 59) / 60 % 60)
}

@Composable
private fun Month(modifier: Modifier, city: City, version: Int) {
    val context = LocalContext.current
    val twelve = remember(version) { Prefs(context).twelveHour }
    val today = LocalDate.now(city.zone)
    var offset by rememberSaveable { mutableStateOf(0) }
    val month = YearMonth.from(today).plusMonths(offset.toLong())
    val days = remember(city, month, version) { (1..month.lengthOfMonth()).mapNotNull { city.day(month.atDay(it)) } }
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    LaunchedEffect(month) { list.scrollToItem(if (offset == 0) (today.dayOfMonth - 1).coerceAtLeast(0) else 0) }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ offset-- }) { Text("‹ Previous") }
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)),
                Modifier.weight(1f).clickable { offset = 0 },
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleLarge,
            )
            TextButton({ offset++ }) { Text("Next ›") }
        }
        LazyColumn(state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(days, key = { it.date.toEpochDay() }) { day ->
                Card(
                    colors = CardDefaults.cardColors(if (day.date == today) colors.secondaryContainer else colors.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row {
                            Text("${day.date.dayOfMonth}  ${day.weekday}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(day.hijri, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(Modifier.padding(top = 6.dp)) {
                            PRAYERS.forEach { prayer ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(prayer.kurdish, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                    Text(
                                        day.times[prayer.id]?.let { formatTime(it, twelve).substringBefore(' ') } ?: "—",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cities(modifier: Modifier, selected: City, changed: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val cities = remember { Repository.cities(context) }
    val shown = remember(query, selected) {
        val q = query.trim().lowercase()
        cities.filter { q.isEmpty() || q in it.id.lowercase() || q in it.kurdish || q in it.country.lowercase() }
            .sortedByDescending { it.id == selected.id }
    }
    fun choose(city: City) {
        Prefs(context).city = city.id
        changed()
        close()
    }
    fun locate() {
        val manager = context.getSystemService(LocationManager::class.java)
        val provider = listOf(LocationManager.NETWORK_PROVIDER, "fused", LocationManager.GPS_PROVIDER)
            .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) }
        if (provider == null) {
            message = "Turn on location, then try again."
            return
        }
        message = "Finding your location…"
        try {
            LocationManagerCompat.getCurrentLocation(
                manager, provider, null as android.os.CancellationSignal?, context.mainExecutor,
            ) { location ->
                val city = location?.let { nearest(cities, it.latitude, it.longitude) }
                if (city == null) message = "Could not find your location." else choose(city)
            }
        } catch (_: SecurityException) {
            message = "Location permission is needed."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) locate() else message = "Location permission was not given. Pick a city below."
    }

    Column(modifier.padding(horizontal = 16.dp)) {
        FilledTonalButton(
            {
                val name = Manifest.permission.ACCESS_COARSE_LOCATION
                if (context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) locate()
                else permission.launch(name)
            },
            Modifier.fillMaxWidth(),
        ) { Text("Use my location") }
        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), label = { Text("Search city or country") }, singleLine = true)
        LazyColumn {
            items(shown, key = { it.country + it.id }) { city ->
                ListItem(
                    headlineContent = { Text(city.id, fontWeight = if (city.id == selected.id) FontWeight.Bold else null) },
                    supportingContent = { Text(city.country + if (city.calculated) " · calculated" else " · official timetable") },
                    trailingContent = { Text(city.kurdish, style = MaterialTheme.typography.titleLarge) },
                    modifier = Modifier.clickable { choose(city) },
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { set(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, set)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen(
    modifier: Modifier, city: City, version: Int, changed: () -> Unit,
    refresh: ((Boolean) -> Unit) -> Unit, openAlarmSettings: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var status by remember { mutableStateOf("") }
    // Every control reads through `version`, so it redraws after a change.
    fun <T> read(value: () -> T): T = version.let { value() }
    fun save(change: () -> Unit) {
        change()
        changed()
    }

    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Section("Notifications") {
                Toggle("Prayer notifications", read { prefs.notifications }) { save { prefs.notifications = it } }
                if (read { !Alarms.allowed(context) }) {
                    Text("Notifications are blocked for this app. Allow them in Android settings.", color = MaterialTheme.colorScheme.error)
                }
                if (read { !Alarms.canBeExact(context) }) {
                    FilledTonalButton(openAlarmSettings) { Text("Allow exact alarms") }
                }
                Text("Sound")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tone.entries.forEach { tone ->
                        FilterChip(read { prefs.tone == tone }, { save { prefs.tone = tone } }, { Text(tone.label) })
                    }
                }
                FilledTonalButton({ Alarms.notify(context, PRAYERS[0], "test", 0) }) { Text("Send a test notification") }
            }
        }
        item {
            Section("Per prayer") {
                PRAYERS.forEach { prayer ->
                    val alert = read { prefs.alert(prayer.id) }
                    Toggle("${prayer.kurdish}  ·  ${prayer.english}", alert.atTime) { save { prefs.setAlert(prayer.id, alert.copy(atTime = it)) } }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 5, 10, 15, 30).forEach { minutes ->
                            FilterChip(
                                alert.before == minutes,
                                { save { prefs.setAlert(prayer.id, alert.copy(before = minutes)) } },
                                { Text(if (minutes == 0) "No reminder" else "$minutes min") },
                            )
                        }
                    }
                }
            }
        }
        item {
            Section("Appearance") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Theme.entries.forEachIndexed { index, theme ->
                        SegmentedButton(
                            read { prefs.theme == theme },
                            { save { prefs.theme = theme } },
                            SegmentedButtonDefaults.itemShape(index, Theme.entries.size),
                        ) { Text(theme.name) }
                    }
                }
                Toggle("Colours from wallpaper (Android 12+)", read { prefs.dynamicColor }) { save { prefs.dynamicColor = it } }
                Toggle("12-hour clock", read { prefs.twelveHour }) { save { prefs.twelveHour = it } }
                Toggle("Seconds in the countdown", read { prefs.seconds }) { save { prefs.seconds = it } }
                Toggle("Show sunrise", read { prefs.sunrise }) { save { prefs.sunrise = it } }
            }
        }
        item {
            Section("Timetable") {
                Text("${city.id}, ${city.country} · " + if (city.calculated) "calculated astronomically" else "Amozhgary (amozhgary.tv)")
                if (!city.calculated) {
                    FilledTonalButton({
                        status = "Refreshing…"
                        refresh { ok -> status = if (ok) "Timetable updated." else "Refresh unavailable. Showing saved times." }
                    }) { Text("Refresh timetable") }
                    if (status.isNotEmpty()) Text(status)
                }
                Text("Add the Kati Bang widget to your home screen for a live countdown.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
