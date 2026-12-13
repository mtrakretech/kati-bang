package io.github.katibang.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun CalendarPage(city: City, rev: Int, padding: PaddingValues) {
    val context = LocalContext.current
    val twelve = remember(rev) { Prefs(context).twelveHour }
    val today = LocalDate.now(city.zone)
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var open by rememberSaveable { mutableIntStateOf(0) }
    val month = YearMonth.from(today).plusMonths(offset.toLong())
    val days = remember(city, month, rev) { (1..month.lengthOfMonth()).mapNotNull { city.day(month.atDay(it)) } }
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    LaunchedEffect(month) { list.scrollToItem(if (offset == 0) today.dayOfMonth else 0) }

    LazyColumn(state = list, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton({ offset-- }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)), style = MaterialTheme.typography.headlineSmall)
                    Text(KURDISH_MONTHS[month.monthValue - 1], color = colors.primary)
                    if (offset != 0) TextButton({ offset = 0 }) { Text("Back to today") }
                }
                FilledTonalIconButton({ offset++ }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month") }
            }
        }
        items(days, key = { it.date.toEpochDay() }) { day ->
            val current = day.date == today
            val expanded = open == day.date.dayOfMonth || current
            Card(
                onClick = { open = if (open == day.date.dayOfMonth) 0 else day.date.dayOfMonth },
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(if (current) colors.primaryContainer else colors.surfaceContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${day.date.dayOfMonth}", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.headlineSmall)
                        Text(day.weekday, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(day.hijri, style = MaterialTheme.typography.bodySmall.rtl, color = colors.onSurfaceVariant)
                    }
                    PRAYERS.chunked(3).forEach { row ->
                        // Collapsed rows show only the first three times.
                        if (expanded || row.first().id == "fajr") {
                            Row(Modifier.padding(top = 6.dp)) {
                                row.forEach { prayer ->
                                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(prayer.kurdish, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                        Text(
                                            day.times[prayer.id]?.let { formatTime(it, twelve) } ?: "—",
                                            style = MaterialTheme.typography.titleMedium.tabular, textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!expanded) Text("Tap for all times", style = MaterialTheme.typography.labelSmall, color = colors.outline)
                }
            }
        }
    }
}
