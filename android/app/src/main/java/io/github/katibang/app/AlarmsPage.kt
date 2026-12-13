package io.github.katibang.app

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.util.UUID

private fun summary(context: android.content.Context, rule: Rule): String {
    val sounds = when (rule.sounds.size) {
        0 -> "Silent"
        1 -> soundName(context, rule.sounds[0])
        else -> "${rule.sounds.size} sounds · ${rule.order.label.lowercase()}"
    }
    val days = if (rule.days.size == 7) "Every day" else rule.days.sorted().joinToString(" ") { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
    return "${rule.style.label} · $sounds · $days"
}

@Composable
fun AlarmsPage(rev: Int, padding: PaddingValues, edit: (Rule) -> Unit, changed: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val rules = remember(rev) { prefs.rules }
    val enabled = remember(rev) { prefs.notifications }
    val colors = MaterialTheme.colorScheme
    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column {
                Text("Alarms", style = MaterialTheme.typography.headlineMedium)
                Text("Add as many as you like, before, at or after each prayer.", color = colors.onSurfaceVariant)
            }
        }
        item {
            Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(colors.surfaceContainer)) {
                Column(Modifier.padding(16.dp)) {
                    Toggle("All alerts", enabled, "Turn every alarm and notification on or off") {
                        prefs.notifications = it
                        changed()
                    }
                }
            }
        }
        PRAYERS.forEach { prayer ->
            item(key = prayer.id) {
                Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(colors.surfaceContainer)) {
                    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${prayer.kurdish}  ", style = MaterialTheme.typography.titleLarge)
                            Text(prayer.english, Modifier.weight(1f), color = colors.onSurfaceVariant)
                            IconButton({ edit(Rule(prayer = prayer.id)) }) { Icon(Icons.Rounded.Add, "Add alert for ${prayer.english}", tint = colors.primary) }
                        }
                        rules.filter { it.prayer == prayer.id }.sortedBy { it.offset }.forEach { rule ->
                            Card(
                                onClick = { edit(rule) },
                                colors = CardDefaults.cardColors(colors.surfaceContainerHigh),
                                modifier = Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 8.dp),
                            ) {
                                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (rule.style == Style.Alarm) Icons.Rounded.Alarm else Icons.Rounded.NotificationsActive, null, tint = colors.primary)
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(rule.timing, style = MaterialTheme.typography.titleMedium)
                                        Text(summary(context, rule), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    IconButton({
                                        prefs.save(rule.copy(id = UUID.randomUUID().toString()))
                                        changed()
                                    }) { Icon(Icons.Rounded.ContentCopy, "Duplicate") }
                                    Switch(rule.enabled, {
                                        prefs.save(rule.copy(enabled = it))
                                        changed()
                                    }, Modifier.padding(end = 10.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Everything about one alert, in a bottom sheet. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RuleEditor(initial: Rule, changed: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var rule by remember { mutableStateOf(initial) }
    var minutes by remember { mutableStateOf(kotlin.math.abs(initial.offset).takeIf { it > 0 }?.toString() ?: "5") }
    var custom by remember { mutableStateOf(prefs.customSounds) }
    var playing by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var playingName by remember { mutableStateOf("") }
    val exists = remember { prefs.rules.any { it.id == initial.id } }
    val prayer = PRAYERS.first { it.id == initial.prayer }

    fun stop() {
        playing?.release()
        playing = null
        playingName = ""
    }
    DisposableEffect(Unit) { onDispose { playing?.release() } }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        uris.forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "My sound"
            custom = custom + (uri.toString() to name.substringBeforeLast('.'))
            rule = rule.copy(sounds = (rule.sounds + uri.toString()).distinct())
        }
        prefs.customSounds = custom
    }

    fun offsetFor(direction: Int, text: String) = direction * (text.toIntOrNull()?.coerceIn(1, 720) ?: 5)

    Sheet(close) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("${prayer.kurdish} · ${prayer.english}", style = MaterialTheme.typography.headlineSmall)

            Text("When", style = MaterialTheme.typography.titleSmall)
            val direction = rule.offset.coerceIn(-1, 1)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(-1 to "Before", 0 to "On time", 1 to "After").forEachIndexed { index, (value, label) ->
                    SegmentedButton(direction == value, { rule = rule.copy(offset = if (value == 0) 0 else offsetFor(value, minutes)) }, SegmentedButtonDefaults.itemShape(index, 3)) { Text(label) }
                }
            }
            if (direction != 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        minutes,
                        {
                            minutes = it.filter(Char::isDigit).take(3)
                            rule = rule.copy(offset = offsetFor(direction, minutes))
                        },
                        label = { Text("Minutes (1–720)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true, modifier = Modifier.weight(1f),
                    )
                    listOf(5, 10, 30).forEach { value ->
                        FilterChip(minutes == "$value", { minutes = "$value"; rule = rule.copy(offset = offsetFor(direction, minutes)) }, { Text("$value") })
                    }
                }
            }

            Text("Type", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Style.entries.forEachIndexed { index, style ->
                    SegmentedButton(rule.style == style, { rule = rule.copy(style = style) }, SegmentedButtonDefaults.itemShape(index, 2)) { Text(style.label) }
                }
            }
            Text(
                if (rule.style == Style.Alarm) "Rings until you stop or snooze it, even on silent, with a full-screen page."
                else "One notification. Stays quiet if the phone is on silent.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Sounds (choose one or more)", style = MaterialTheme.typography.titleSmall)
            Column {
                (BUILT_IN_SOUNDS.keys + custom.keys).forEach { sound ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(sound in rule.sounds, { on -> rule = rule.copy(sounds = if (on) rule.sounds + sound else rule.sounds - sound) })
                        Text(if (sound in BUILT_IN_SOUNDS) soundName(context, sound) else custom.getValue(sound), Modifier.weight(1f))
                        IconButton({
                            val same = playingName == sound
                            stop()
                            if (!same) {
                                playing = runCatching { android.media.MediaPlayer.create(context, soundUri(context, sound))?.apply { start() } }.getOrNull()
                                playingName = sound
                            }
                        }) { Icon(if (playingName == sound) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, "Listen") }
                        if (sound !in BUILT_IN_SOUNDS) {
                            IconButton({
                                stop()
                                custom = custom - sound
                                prefs.customSounds = custom
                                rule = rule.copy(sounds = rule.sounds - sound)
                            }) { Icon(Icons.Rounded.Delete, "Remove sound") }
                        }
                    }
                }
            }
            FilledTonalButton({ pick.launch(arrayOf("audio/*")) }) { Text("Add my own sounds (adhan, music…)") }
            if (rule.sounds.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Order.entries.forEach { order -> FilterChip(rule.order == order, { rule = rule.copy(order = order) }, { Text(order.label) }) }
                }
            }

            Text("Volume ${rule.volume}%", style = MaterialTheme.typography.titleSmall)
            Slider(rule.volume.toFloat(), { rule = rule.copy(volume = it.toInt()) }, valueRange = 10f..100f)
            Toggle("Extra loud", rule.boost, "Boosts the sound above its normal level") { rule = rule.copy(boost = it) }
            Toggle("Rise gradually", rule.gradual) { rule = rule.copy(gradual = it) }
            Toggle("Vibrate", rule.vibrate) { rule = rule.copy(vibrate = it) }

            if (rule.style == Style.Alarm) {
                Text("Snooze", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 5, 10, 15, 30).forEach { value ->
                        FilterChip(rule.snooze == value, { rule = rule.copy(snooze = value) }, { Text("$value min") })
                    }
                }
            }

            Text("Repeat on", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(6, 7, 1, 2, 3, 4, 5).map(DayOfWeek::of).forEach { day ->
                    FilterChip(
                        day in rule.days,
                        { rule = rule.copy(days = if (day in rule.days) rule.days - day else rule.days + day) },
                        { Text(day.name.take(3).lowercase().replaceFirstChar(Char::uppercase)) },
                    )
                }
            }

            FilledTonalButton({
                stop()
                Ring.start(context, rule, "${prayer.kurdish} · test", "Test of ${prayer.english}: ${rule.timing.lowercase()}")
            }, Modifier.fillMaxWidth()) { Text("Test it now") }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (exists) TextButton({ prefs.delete(rule); changed(); close() }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                Button({ prefs.save(rule); changed(); close() }, Modifier.weight(1f), enabled = rule.days.isNotEmpty()) { Text("Save") }
            }
        }
    }
}
