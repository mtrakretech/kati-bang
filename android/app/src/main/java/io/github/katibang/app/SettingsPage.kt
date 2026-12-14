package io.github.katibang.app

import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.concurrent.thread

/** Whether something Android must allow for on-time alarms is still missing. */
fun permissionsMissing(context: Context): Boolean =
    !Alarms.notificationsAllowed(context) || !Alarms.canBeExact(context) || !Alarms.fullScreenAllowed(context) ||
        !Alarms.batteryUnrestricted(context) || (Prefs(context).autoLocation && !Locator.allowed(context))

/** Each thing Android must allow for alarms to be on time, with a way to allow it. Without `all`, only what is missing. */
@Composable
fun Permissions(rev: Int, changed: () -> Unit, all: Boolean = false) {
    val context = LocalContext.current
    val s = LocalLoc.current.s
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changed() }
    val locate = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { changed() }

    @Composable
    fun item(name: String, why: String, ok: Boolean, allow: () -> Unit) {
        if (ok && !all) return
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error, if (ok) s.allowed else s.notAllowed,
                tint = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            )
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!ok) FilledTonalButton(allow) { Text(s.allow) }
        }
    }

    // `rev` makes these re-check after returning from system settings.
    key(rev) {
        item(s.permNotifications, s.permNotificationsWhy, Alarms.notificationsAllowed(context)) {
            if (android.os.Build.VERSION.SDK_INT >= 33) notify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        item(s.permExact, s.permExactWhy, Alarms.canBeExact(context)) {
            Alarms.openSettings(context, Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        }
        item(s.permFullScreen, s.permFullScreenWhy, Alarms.fullScreenAllowed(context)) {
            Alarms.openSettings(context, "android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT")
        }
        item(s.permBattery, s.permBatteryWhy, Alarms.batteryUnrestricted(context)) {
            Alarms.openSettings(context, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        }
        val locationOk = Locator.allowed(context) || (!all && !Prefs(context).autoLocation)
        item(s.permLocation, s.permLocationWhy, locationOk) { locate.launch(LOCATION_PERMISSIONS) }
    }
}

@Composable
private fun key(value: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(value) { content() }

/** The three languages, each written in itself. */
@Composable
fun LanguagePicker(set: (Lang) -> Unit) {
    val current = LocalLoc.current.lang
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Lang.entries.forEachIndexed { index, lang ->
            SegmentedButton(current == lang, { set(lang) }, SegmentedButtonDefaults.itemShape(index, Lang.entries.size)) {
                Text(lang.native, maxLines = 1)
            }
        }
    }
}

/** A list of fonts, each drawn in itself, and any font from Google Fonts to download. */
@Composable
private fun FontSheet(
    title: String,
    fonts: List<AppFont>,
    selected: String,
    sample: String,
    needs: Lang,
    close: () -> Unit,
    pick: (AppFont) -> Unit,
) {
    val context = LocalContext.current
    val s = LocalLoc.current.s
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var missing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { GoogleFonts.loadCatalog() }
    Sheet(close) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            fonts.forEach { font ->
                val chosen = font.id == selected
                Card(
                    onClick = { pick(font) },
                    colors = CardDefaults.cardColors(if (chosen) colors.primaryContainer else colors.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (font.id == "system") s.systemFont else font.name,
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                            )
                            Text(
                                sample, maxLines = 1,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = font.family ?: FontFamily.Default,
                                    fontSize = MaterialTheme.typography.titleLarge.fontSize * font.scale,
                                ),
                            )
                            when {
                                font.downloaded -> Text(s.fromGoogleFonts, style = MaterialTheme.typography.labelSmall, color = colors.outline)
                                font.script == Script.Arabic -> Text(s.onlyArabic, style = MaterialTheme.typography.labelSmall, color = colors.outline)
                            }
                        }
                        if (chosen) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = colors.primary)
                        } else if (font.downloaded) {
                            IconButton({ GoogleFonts.remove(context, font) }) { Icon(Icons.Rounded.Delete, s.removeFont, tint = colors.onSurfaceVariant) }
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(s.googleFonts, style = MaterialTheme.typography.titleMedium)
            Text(s.googleFontsHint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth(),
                label = { Text(s.searchFonts) }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = MaterialTheme.shapes.large,
            )
            val arabicOnly = needs != Lang.En
            val source = GoogleFonts.catalog.ifEmpty { GoogleFonts.FEATURED }
            val q = query.trim().lowercase()
            val shown = source.filter { (!arabicOnly || it.arabic) && (q.isEmpty() || q in it.name.lowercase()) }.take(40)
            val have = GoogleFonts.installed.map { it.name.lowercase() }.toSet()
            if (GoogleFonts.loadingCatalog) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (GoogleFonts.catalogFailed) Text(s.catalogOffline, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            GoogleFonts.error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            missing?.let { Text(s.fontMissingLetters(it), color = colors.error, style = MaterialTheme.typography.bodySmall) }

            fun get(name: String) {
                missing = null
                GoogleFonts.download(context, name) { font ->
                    if (font != null) {
                        if (font in (if (title == s.quranFont) quranFonts() else fontsFor(needs))) pick(font) else missing = font.name
                    }
                }
            }

            val typed = query.trim()
            if (typed.isNotEmpty() && shown.none { it.name.equals(typed, ignoreCase = true) } && typed.lowercase() !in have) {
                GoogleFontRow(typed, s.typedFont, GoogleFonts.downloading == typed, false) { get(typed) }
            }
            shown.forEach { family ->
                GoogleFontRow(
                    family.name, family.category, GoogleFonts.downloading == family.name,
                    family.name.lowercase() in have,
                ) { get(family.name) }
            }
        }
    }
}

@Composable
private fun GoogleFontRow(name: String, detail: String, busy: Boolean, installed: Boolean, download: () -> Unit) {
    val s = LocalLoc.current.s
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        when {
            busy -> CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
            installed -> Icon(Icons.Rounded.CheckCircle, s.installedFont, Modifier.padding(12.dp), tint = colors.primary)
            else -> TextButton(download, enabled = GoogleFonts.downloading == null) { Text(s.downloadFont) }
        }
    }
}

/** What the updater is doing, with the one button that moves it on. */
@Composable
fun UpdatePanel(context: Context, compact: Boolean = false) {
    val loc = LocalLoc.current
    val s = loc.s
    val release = Updater.release
    val colors = MaterialTheme.colorScheme
    when (Updater.phase) {
        Updater.Phase.Checking -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(s.checking)
        }
        Updater.Phase.Available -> {
            Text(s.updateAvailable(loc.digits(release?.version.orEmpty())), style = MaterialTheme.typography.titleMedium, color = colors.primary)
            if (!compact) release?.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                Text(notes.lines().filter { it.isNotBlank() }.take(8).joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Button({ Updater.download(context) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Download, null, Modifier.padding(end = 8.dp))
                Text(s.downloadUpdate)
            }
        }
        Updater.Phase.Downloading -> {
            Text(s.downloadingUpdate(loc.num((Updater.progress * 100).toInt())))
            LinearProgressIndicator(progress = { Updater.progress }, modifier = Modifier.fillMaxWidth())
        }
        Updater.Phase.Ready -> {
            Text(s.readyToInstall(loc.digits(release?.version.orEmpty())), style = MaterialTheme.typography.titleMedium, color = colors.primary)
            Button({ Updater.install(context) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.InstallMobile, null, Modifier.padding(end = 8.dp))
                Text(s.installNow)
            }
        }
        Updater.Phase.Installing -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(s.installing)
        }
        Updater.Phase.UpToDate -> if (!compact) Text(s.upToDate, color = colors.tertiary)
        Updater.Phase.Failed -> if (!compact) Text(Updater.error, color = colors.error)
        Updater.Phase.Idle -> Unit
    }
    if (!compact && Updater.phase in listOf(Updater.Phase.Idle, Updater.Phase.UpToDate, Updater.Phase.Failed)) {
        FilledTonalButton({ Updater.check(context, manual = true) }, Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Refresh, null, Modifier.padding(end = 8.dp))
            Text(s.checkNow)
        }
    }
    if (Updater.needsPermission) {
        AlertDialog(
            onDismissRequest = { Updater.needsPermission = false },
            title = { Text(s.allowInstallTitle) },
            text = { Text(s.allowInstallBody) },
            confirmButton = { TextButton({ Updater.openInstallPermission(context) }) { Text(s.openSettings) } },
            dismissButton = { TextButton({ Updater.needsPermission = false }) { Text(s.later) } },
        )
    }
}

@Composable
fun SettingsPage(city: City, rev: Int, padding: PaddingValues, openCities: () -> Unit, changed: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val loc = LocalLoc.current
    val s = loc.s
    var status by remember { mutableStateOf("") }
    var fonts by remember { mutableStateOf<Script?>(null) }
    var corrections by rememberSaveable { mutableStateOf(false) }
    var timetable by rememberSaveable { mutableStateOf(false) }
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
            s.updatedDays(loc.num(days), loc.num(cities), cities == 1)
        }.getOrElse { s.cannotRead(it.message.orEmpty()) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(exportJson(city)) }
            s.savedExport
        }.getOrElse { s.couldNotSave(it.message.orEmpty()) }
    }
    val missing = read { permissionsMissing(context) }
    val colors = MaterialTheme.colorScheme

    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.settings, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                Text(
                    s.version(loc.digits(Updater.current(context))),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                )
            }
        }
        if (missing) {
            item {
                Section(s.permissions, Icons.Rounded.Shield) {
                    Text(s.permissionsMissing, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Permissions(rev, changed)
                }
            }
        }
        if (Updater.phase == Updater.Phase.Available || Updater.phase == Updater.Phase.Ready) {
            item { Section(s.updates, Icons.Rounded.SystemUpdate) { UpdatePanel(context) } }
        }
        item {
            Section(s.language, Icons.Rounded.Translate) {
                LanguagePicker { save { prefs.language = it } }
                Text(s.languageHint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (loc.lang != Lang.En) {
                    Toggle(s.easternDigits, read { prefs.easternDigits }, s.easternDigitsHint) { save { prefs.easternDigits = it } }
                }
                Toggle(s.twelveHour, read { prefs.twelveHour }) { save { prefs.twelveHour = it } }
            }
        }
        item {
            Section(s.appearance, Icons.Rounded.Palette) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Theme.entries.forEachIndexed { index, theme ->
                        val label = when (theme) {
                            Theme.System -> s.themeSystem
                            Theme.Light -> s.themeLight
                            Theme.Dark -> s.themeDark
                        }
                        SegmentedButton(read { prefs.theme == theme }, { save { prefs.theme = theme } }, SegmentedButtonDefaults.itemShape(index, 3)) { Text(label) }
                    }
                }
                Toggle(s.dynamicColor, read { prefs.dynamicColor }, s.dynamicColorHint) { save { prefs.dynamicColor = it } }
                Text(s.textSize, style = MaterialTheme.typography.titleSmall)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val sizes = listOf(90 to s.sizeSmall, 100 to s.sizeDefault, 115 to s.sizeLarge, 130 to s.sizeLarger)
                    sizes.forEachIndexed { index, (value, label) ->
                        SegmentedButton(read { prefs.textScale == value }, { save { prefs.textScale = value } }, SegmentedButtonDefaults.itemShape(index, sizes.size)) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
                val ui = read { uiFont(loc.lang, prefs.arabicFont, prefs.latinFont) }
                LinkRow(s.appFont, if (ui.id == "system") s.systemFont else ui.name, Icons.Rounded.FontDownload) {
                    fonts = if (loc.lang == Lang.En) Script.Latin else Script.Kurdish
                }
                LinkRow(s.quranFont, read { quranFont(prefs.quranFont).name }, Icons.AutoMirrored.Rounded.MenuBook) { fonts = Script.Quran }
            }
        }
        item {
            Section(s.prayerTimes, Icons.Rounded.Schedule) {
                LinkRow(loc.city(city), "${loc.country(city)} · ${s.changeCityOrFind}", Icons.Rounded.LocationOn, openCities)
                Toggle(s.followLocation, read { prefs.autoLocation }, s.followLocationHint) { save { prefs.autoLocation = it } }
                Toggle(s.seconds, read { prefs.seconds }) { save { prefs.seconds = it } }
                Toggle(s.showSunrise, read { prefs.sunrise }) { save { prefs.sunrise = it } }
                HorizontalDivider(color = colors.outlineVariant)
                LinkRow(s.timeCorrection, s.timeCorrectionHint, Icons.Rounded.Tune) { corrections = !corrections }
                if (corrections) {
                    PRAYERS.forEach { prayer ->
                        val minutes = read { prefs.adjustment(prayer.id) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(loc.prayer(prayer), Modifier.weight(1f))
                            IconButton({ save { prefs.setAdjustment(prayer.id, (minutes - 1).coerceAtLeast(-60)) } }) { Icon(Icons.Rounded.Remove, s.oneMinEarlier) }
                            Text(
                                Loc.isolate(if (minutes > 0) "+${loc.num(minutes)}" else loc.num(minutes)),
                                style = MaterialTheme.typography.titleMedium.tabular,
                            )
                            IconButton({ save { prefs.setAdjustment(prayer.id, (minutes + 1).coerceAtMost(60)) } }) { Icon(Icons.Rounded.Add, s.oneMinLater) }
                        }
                    }
                }
                LinkRow(
                    s.timetable,
                    when {
                        city.imported -> s.usingUploaded
                        city.calculated -> s.calculatedAstro
                        else -> s.officialSource
                    },
                    Icons.Rounded.TableChart,
                ) { timetable = !timetable }
                if (timetable) {
                    FilledTonalButton({ import.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, Modifier.fillMaxWidth()) {
                        Text(s.uploadJson)
                    }
                    FilledTonalButton({ export.launch("kati-bang-${city.id}-${LocalDate.now().year}.json") }, Modifier.fillMaxWidth()) {
                        Text(s.exportJson)
                    }
                    if (!city.calculated && !city.imported) {
                        FilledTonalButton({
                            status = s.downloading
                            val app = context.applicationContext
                            val main = android.os.Handler(android.os.Looper.getMainLooper())
                            thread {
                                val ok = runCatching { Refresh.update(app, city) }.isSuccess
                                main.post {
                                    status = if (ok) s.timetableUpdated else s.downloadUnavailable
                                    if (ok) changed()
                                }
                            }
                        }, Modifier.fillMaxWidth()) { Text(s.downloadLatest) }
                    }
                    if (read { Repository.imported(context) }) {
                        TextButton({
                            Repository.resetImport(context)
                            status = s.uploadsRemoved
                            changed()
                        }) { Text(s.removeUploaded) }
                    }
                }
                if (status.isNotEmpty()) Text(status, color = colors.primary)
            }
        }
        item {
            Section(s.notifications, Icons.Rounded.Notifications) {
                Toggle(s.pinned, read { prefs.ongoing }, s.pinnedHint) { save { prefs.ongoing = it } }
                Text(s.clearAfter, style = MaterialTheme.typography.bodyLarge)
                Text(s.clearAfterHint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val options = listOf(15 to s.minutes(loc.num(15)), 30 to s.minutes(loc.num(30)), 60 to s.hour1, 0 to s.never)
                    options.forEachIndexed { index, (value, label) ->
                        SegmentedButton(read { prefs.clearAfter == value }, { save { prefs.clearAfter = value } }, SegmentedButtonDefaults.itemShape(index, options.size)) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }
        }
        item {
            Section(s.about, Icons.Rounded.Info) {
                if (Updater.phase != Updater.Phase.Available && Updater.phase != Updater.Phase.Ready) UpdatePanel(context)
                Toggle(s.autoCheck, read { prefs.autoUpdateCheck }, s.autoCheckHint) { save { prefs.autoUpdateCheck = it } }
                Toggle(s.autoInstall, read { prefs.autoUpdateInstall }, s.autoInstallHint) { save { prefs.autoUpdateInstall = it } }
                Text(s.credits, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }

    fonts?.let { script ->
        val list = if (script == Script.Quran) quranFonts() else fontsFor(loc.lang)
        val selected = when {
            script == Script.Quran -> prefs.quranFont
            loc.lang == Lang.En -> prefs.latinFont
            else -> prefs.arabicFont
        }
        val sample = if (script == Script.Quran) "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ" else s.fontSample
        FontSheet(if (script == Script.Quran) s.quranFont else s.appFont, list, read { selected }, sample, if (script == Script.Quran) Lang.Ar else loc.lang, { fonts = null }) { font ->
            save {
                when {
                    script == Script.Quran -> prefs.quranFont = font.id
                    loc.lang == Lang.En -> prefs.latinFont = font.id
                    else -> prefs.arabicFont = font.id
                }
            }
            fonts = null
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
