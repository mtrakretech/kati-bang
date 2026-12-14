package io.github.katibang.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** Opened by tapping a time: that prayer's alerts and quick ways to add one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrayerSheet(prayer: Prayer, city: City, rev: Int, close: () -> Unit, edit: (Rule) -> Unit, changed: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val rules = remember(rev) { prefs.rules.filter { it.prayer == prayer.id }.sortedBy { it.offset } }
    val time = city.day(LocalDate.now(city.zone))?.times?.get(prayer.id)
    val loc = LocalLoc.current
    val s = loc.s
    Sheet(close) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(loc.prayer(prayer), style = MaterialTheme.typography.headlineSmall)
            if (time != null) Text(loc.time(time, prefs.twelveHour), style = MaterialTheme.typography.displayMedium.tabular)
            rules.forEach { rule ->
                Card(onClick = { edit(rule) }, colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(loc.timing(rule), style = MaterialTheme.typography.titleMedium)
                            Text(loc.style(rule.style), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(rule.enabled, { prefs.save(rule.copy(enabled = it)); changed() })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ edit(Rule(prayer = prayer.id, offset = -5)) }, Modifier.weight(1f)) { Text(s.before) }
                FilledTonalButton({ edit(Rule(prayer = prayer.id, offset = 5)) }, Modifier.weight(1f)) { Text(s.after) }
            }
            Button({ edit(Rule(prayer = prayer.id, style = Style.Alarm, sounds = listOf("dawn"))) }, Modifier.fillMaxWidth()) { Text(s.addAlarm) }
        }
    }
}
