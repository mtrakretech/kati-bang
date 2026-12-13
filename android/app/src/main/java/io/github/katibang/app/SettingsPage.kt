package io.github.katibang.app

import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.concurrent.thread

/** Each thing Android must allow for alarms to be on time, with a way to allow it. */
@Composable
fun Permissions(rev: Int, changed: () -> Unit) {
    val context = LocalContext.current
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changed() }
    val locate = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { changed() }

    @Composable
    fun item(name: String, why: String, ok: Boolean, allow: () -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error, if (ok) "Allowed" else "Not allowed",
                tint = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            )
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!ok) FilledTonalButton(allow) { Text("Allow") }
        }
    }

    // `rev` makes these re-check after returning from system settings.
    key(rev) {
        item("Notifications", "Show prayer alerts", Alarms.notificationsAllowed(context)) {
            if (android.os.Build.VERSION.SDK_INT >= 33) notify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        item("Exact alarms", "Ring at the right minute", Alarms.canBeExact(context)) {
            Alarms.openSettings(context, Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        }
        item("Full-screen alarm", "Show the alarm on the lock screen", Alarms.fullScreenAllowed(context)) {
            Alarms.openSettings(context, "android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT")
        }
        item("No battery limits", "Stops the phone delaying alarms", Alarms.batteryUnrestricted(context)) {
            Alarms.openSettings(context, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        }
        item("Location", "Pick your city automatically", Locator.allowed(context)) { locate.launch(LOCATION_PERMISSIONS) }
    }
}

@Composable
private fun key(value: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(value) { content() }

@Composable
fun SettingsPage(city: City, rev: Int, padding: PaddingValues, openCities: () -> Unit, changed: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var status by remember { mutableStateOf("") }
    fun <T> read(value: () -> T): T = rev.let { value() }
    fun save(change: () -> Unit) {
        change()
        changed()
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = runCatching {
            val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            require(text.length < 20_000_000) { "File is too large" }
            val (cities, days) = Repository.import(context, text)
            changed()
            "Updated $days days for $cities ${if (cities == 1) "city" else "cities"}."
        }.getOrElse { "Could not read this file: ${it.message}" }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(exportJson(city)) }
            "Saved. Edit it and upload it again to change times."
        }.getOrElse { "Could not save: ${it.message}" }
    }

    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }
        item {
            Section("Location") {
                Text("${city.kurdish} · ${city.id}, ${city.country}", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(openCities, Modifier.fillMaxWidth()) { Text("Change city or find me") }
                Toggle("Follow my location", read { prefs.autoLocation }, "Updates the city each time you open the app") {
                    save { prefs.autoLocation = it }
                }
            }
        }
        item { Section("Permissions") { Permissions(rev, changed) } }
        item {
            Section("Pinned notification") {
                Toggle("Keep the next prayer in the notification bar", read { prefs.ongoing }) { save { prefs.ongoing = it } }
            }
        }
        item {
            Section("Appearance") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Theme.entries.forEachIndexed { index, theme ->
                        SegmentedButton(read { prefs.theme == theme }, { save { prefs.theme = theme } }, SegmentedButtonDefaults.itemShape(index, 3)) { Text(theme.name) }
                    }
                }
                Toggle("Colours from wallpaper", read { prefs.dynamicColor }, "Android 12 and newer") { save { prefs.dynamicColor = it } }
                Toggle("12-hour clock", read { prefs.twelveHour }) { save { prefs.twelveHour = it } }
                Toggle("Seconds in the countdown", read { prefs.seconds }) { save { prefs.seconds = it } }
                Toggle("Show sunrise", read { prefs.sunrise }) { save { prefs.sunrise = it } }
            }
        }
        item {
            Section("Time correction") {
                Text("Add or remove minutes if your mosque differs.", style = MaterialTheme.typography.bodySmall)
                PRAYERS.forEach { prayer ->
                    val minutes = read { prefs.adjustment(prayer.id) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${prayer.kurdish}  ${prayer.english}", Modifier.weight(1f))
                        IconButton({ save { prefs.setAdjustment(prayer.id, (minutes - 1).coerceAtLeast(-60)) } }) { Icon(Icons.Rounded.Remove, "One minute earlier") }
                        Text(if (minutes > 0) "+$minutes" else "$minutes", style = MaterialTheme.typography.titleMedium.tabular)
                        IconButton({ save { prefs.setAdjustment(prayer.id, (minutes + 1).coerceAtMost(60)) } }) { Icon(Icons.Rounded.Add, "One minute later") }
                    }
                }
            }
        }
        item {
            Section("Timetable") {
                Text(
                    when {
                        city.imported -> "Using your uploaded timetable."
                        city.calculated -> "Calculated astronomically."
                        else -> "Official Amozhgary timetable (amozhgary.tv)."
                    },
                )
                FilledTonalButton({ import.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, Modifier.fillMaxWidth()) {
                    Text("Upload Amozhgary JSON")
                }
                FilledTonalButton({ export.launch("kati-bang-${city.id}-${LocalDate.now().year}.json") }, Modifier.fillMaxWidth()) {
                    Text("Export this city as JSON")
                }
                if (!city.calculated && !city.imported) {
                    FilledTonalButton({
                        status = "Downloading…"
                        val app = context.applicationContext
                        val main = android.os.Handler(android.os.Looper.getMainLooper())
                        thread {
                            val ok = runCatching { Refresh.update(app, city) }.isSuccess
                            main.post {
                                status = if (ok) "Timetable updated." else "Download unavailable. Showing saved times."
                                if (ok) changed()
                            }
                        }
                    }, Modifier.fillMaxWidth()) { Text("Download latest from Amozhgary") }
                }
                if (read { Repository.imported(context) }) {
                    TextButton({
                        Repository.resetImport(context)
                        status = "Uploaded timetables removed."
                        changed()
                    }) { Text("Remove uploaded timetables") }
                }
                if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** This year's times for one city, in the format the upload accepts. */
fun exportJson(city: City): String {
    val year = LocalDate.now(city.zone).year
    val months = (1..12).joinToString(",") { month ->
        val days = java.time.YearMonth.of(year, month).let { ym -> (1..ym.lengthOfMonth()).mapNotNull { city.day(ym.atDay(it)) } }
        val rows = days.joinToString(",\n") { day ->
            val times = PRAYERS.joinToString(",") { "\"${it.id}\":\"${day.times[it.id]}\"" }
            "{\"date\":\"${day.date}\",\"times\":{$times}}"
        }
        "{\"month\":$month,\"days\":[\n$rows]}"
    }
    return "{\"cities\":[{\"id\":${org.json.JSONObject.quote(city.id)},\"months\":[$months]}]}"
}
