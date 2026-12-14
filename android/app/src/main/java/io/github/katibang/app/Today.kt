package io.github.katibang.app

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate

enum class Occasion { Ramadan, EidFitr, EidAdha }

/** Ramadan or the next festival, from the tabular Hijri date. */
fun occasion(today: LocalDate): Pair<Occasion, Int>? {
    val targets = mapOf(9 to 1 to Occasion.Ramadan, 10 to 1 to Occasion.EidFitr, 12 to 10 to Occasion.EidAdha)
    for (days in 0..355) {
        val (day, month, _) = Hijri.parse(Calc.hijri(today.plusDays(days.toLong()))) ?: continue
        targets[month to day]?.let { return it to days }
    }
    return null
}

@Composable
fun TodayPage(city: City, rev: Int, padding: PaddingValues, openPrayer: (Prayer) -> Unit, openCities: () -> Unit, changed: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(rev) { Prefs(context) }
    val now = clock()
    val instant = Instant.ofEpochMilli(now)
    val today = instant.atZone(city.zone).toLocalDate()
    val day = remember(city, today, rev) { city.day(today) }
    val rules = remember(rev) { prefs.rules }
    val prayed = remember(rev, today) { prefs.prayed(today.toString()) }
    val next = city.next(instant)
    val previous = city.previous(instant)
    val colors = MaterialTheme.colorScheme
    val loc = LocalLoc.current
    val s = loc.s

    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.appTitle, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                    AssistChip(
                        openCities, { Text(loc.city(city), style = MaterialTheme.typography.titleMedium) },
                        leadingIcon = { Icon(Icons.Rounded.LocationOn, s.changeCity, Modifier.size(18.dp)) },
                    )
                }
                if (day != null) {
                    // Separate texts keep each date's own right-to-left order.
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val style = MaterialTheme.typography.bodyMedium
                        listOf(loc.weekday(today.dayOfWeek), loc.date(today), loc.hijri(day.hijri))
                            .forEachIndexed { index, text ->
                                if (index > 0) Text("·", color = colors.onSurfaceVariant)
                                Text(text, style = style, color = colors.onSurfaceVariant)
                            }
                    }
                }
            }
        }
        item {
            Box(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
                    .background(sky(next?.prayer?.id))
                    .clickable(enabled = next != null) { next?.let { openPrayer(it.prayer) } }
                    .padding(24.dp),
            ) {
                if (next == null) {
                    Text(s.noTimetable, color = Color.White)
                } else {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(s.timeUntilNext, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
                        Text(loc.prayer(next.prayer), style = MaterialTheme.typography.headlineLarge, color = Color.White)
                        Text(
                            loc.countdown(next.at.toEpochMilli() - now, prefs.seconds),
                            style = MaterialTheme.typography.displayLarge.tabular, color = Color.White,
                        )
                        Text(loc.time(next.time, prefs.twelveHour), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.9f))
                        if (previous != null) {
                            val total = (next.at.toEpochMilli() - previous.at.toEpochMilli()).coerceAtLeast(1)
                            val done = (now - previous.at.toEpochMilli()).toFloat() / total
                            LinearProgressIndicator(
                                progress = { done.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 18.dp).height(8.dp).clip(CircleShape),
                                color = Color.White, trackColor = Color.White.copy(alpha = 0.22f),
                                drawStopIndicator = {},
                            )
                        }
                    }
                }
            }
        }
        if (day != null) {
            items(PRAYERS.filter { prefs.sunrise || it.id != "sunrise" }, key = { it.id }) { prayer ->
                val time = day.times[prayer.id] ?: return@items
                val at = today.atTime(time).atZone(city.zone).toInstant()
                val isNext = next?.prayer == prayer && next.at == at
                val passed = at.isBefore(instant)
                val own = rules.filter { it.prayer == prayer.id && it.enabled }
                Card(
                    onClick = { openPrayer(prayer) },
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(if (isNext) colors.primaryContainer else colors.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(start = 6.dp, end = 18.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (prayer.id == "sunrise") {
                            Spacer(Modifier.width(48.dp))
                        } else {
                            val done = prayer.id in prayed
                            IconButton({
                                prefs.setPrayed(today.toString(), if (done) prayed - prayer.id else prayed + prayer.id)
                                changed()
                            }, enabled = passed) {
                                Icon(
                                    if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    s.markPrayed(loc.prayer(prayer)),
                                    tint = if (done) colors.tertiary else colors.outline.copy(alpha = if (passed) 1f else 0.4f),
                                )
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(loc.prayer(prayer), style = MaterialTheme.typography.titleLarge)
                            if (loc.lang == Lang.En) {
                                Text(prayer.arabic, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            }
                        }
                        Icon(
                            when {
                                own.any { it.style == Style.Alarm } -> Icons.Rounded.Alarm
                                own.isNotEmpty() -> Icons.Rounded.NotificationsActive
                                else -> Icons.Rounded.NotificationsOff
                            },
                            s.alertsCount(loc.num(own.size)), Modifier.size(18.dp), tint = if (own.isEmpty()) colors.outline else colors.primary,
                        )
                        Text(
                            loc.time(time, prefs.twelveHour), Modifier.padding(start = 12.dp),
                            style = MaterialTheme.typography.headlineSmall.tabular,
                            color = if (passed) colors.onSurfaceVariant.copy(alpha = 0.65f) else colors.onSurface,
                        )
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val upcoming = remember(today) { occasion(today) }
                    Text(
                        upcoming?.let { (what, days) ->
                            val name = when (what) {
                                Occasion.Ramadan -> s.ramadan
                                Occasion.EidFitr -> s.eidFitr
                                Occasion.EidAdha -> s.eidAdha
                            }
                            if (days == 0) s.occasionToday(name) else s.occasionIn(name, loc.num(days))
                        }.orEmpty(),
                        Modifier.weight(1f).padding(start = 8.dp), color = colors.onSurfaceVariant,
                    )
                    IconButton({
                        val text = "${loc.city(city)} · ${loc.date(today)}\n" + PRAYERS.joinToString("\n") {
                            "${loc.prayer(it)}  ${day.times[it.id]?.let { t -> loc.time(t, prefs.twelveHour) }}"
                        }
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), s.shareTimes))
                    }) { Icon(Icons.Rounded.Share, s.shareToday) }
                }
            }
        }
    }
}
