package io.github.katibang.app

import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private const val KAABA_LAT = 21.4225
private const val KAABA_LON = 39.8262

/** Direction to Makkah in degrees clockwise from true north. */
fun qibla(latitude: Double, longitude: Double): Double {
    val from = Math.toRadians(latitude)
    val to = Math.toRadians(KAABA_LAT)
    val delta = Math.toRadians(KAABA_LON - longitude)
    return (Math.toDegrees(atan2(sin(delta), cos(from) * tan(to) - sin(from) * cos(delta))) + 360) % 360
}

@Composable
private fun Compass(city: City) {
    val context = LocalContext.current
    val latitude = city.latitude
    val longitude = city.longitude
    val loc = LocalLoc.current
    val s = loc.s
    if (latitude == null || longitude == null) {
        Text(s.noCoordinates)
        return
    }
    var heading by remember { mutableFloatStateOf(0f) }
    var available by remember { mutableStateOf(true) }
    val bearing = remember(city) { qibla(latitude, longitude).toFloat() }
    DisposableEffect(city) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        // The compass reads magnetic north; correct it to true north.
        val declination = GeomagneticField(latitude.toFloat(), longitude.toFloat(), 0f, System.currentTimeMillis()).declination
        val listener = object : SensorEventListener {
            val matrix = FloatArray(9)
            val angles = FloatArray(3)
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, angles)
                heading = (Math.toDegrees(angles[0].toDouble()).toFloat() + declination + 360) % 360
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        available = sensor != null
        if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
    val colors = MaterialTheme.colorScheme
    val turn = (bearing - heading + 540) % 360 - 180
    val aligned = available && kotlin.math.abs(turn) < 5
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(220.dp)) {
            val radius = size.minDimension / 2 - 8.dp.toPx()
            drawCircle(if (aligned) colors.tertiary else colors.outlineVariant, radius, style = Stroke(6.dp.toPx()))
            rotate(-heading) {
                for (i in 0 until 12) rotate(i * 30f) {
                    drawLine(colors.outline, Offset(center.x, center.y - radius + 8.dp.toPx()), Offset(center.x, center.y - radius + 18.dp.toPx()), 2.dp.toPx())
                }
                // North.
                drawCircle(colors.error, 5.dp.toPx(), Offset(center.x, center.y - radius))
            }
            rotate(bearing - heading) {
                val color = if (aligned) colors.tertiary else colors.primary
                val tip = Offset(center.x, center.y - radius + 24.dp.toPx())
                drawLine(color, center, tip, 8.dp.toPx(), StrokeCap.Round)
                drawCircle(color, 12.dp.toPx(), tip)
            }
            drawCircle(colors.onSurface, 7.dp.toPx())
        }
        Text(
            when {
                !available -> s.noCompass(loc.num(bearing.roundToInt()))
                aligned -> s.facingQibla
                turn > 0 -> s.turnRight(loc.num(kotlin.math.abs(turn).roundToInt()))
                else -> s.turnLeft(loc.num(kotlin.math.abs(turn).roundToInt()))
            },
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
        )
        Text(s.holdFlat, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun Tasbih() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val haptic = LocalHapticFeedback.current
    var count by remember { mutableIntStateOf(prefs.tasbih) }
    var goal by remember { mutableIntStateOf(prefs.tasbihGoal) }
    val loc = LocalLoc.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { if (count == 0) 0f else ((count - 1) % goal + 1f) / goal },
                modifier = Modifier.size(180.dp), strokeWidth = 10.dp,
            )
            Button({
                count++
                prefs.tasbih = count
                haptic.performHapticFeedback(if (count % goal == 0) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
            }, Modifier.size(150.dp), shape = CircleShape) { Text(loc.num(count), style = MaterialTheme.typography.displayMedium) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(33, 99, 100).forEach { value -> FilterChip(goal == value, { goal = value; prefs.tasbihGoal = value }, { Text(loc.num(value)) }) }
            TextButton({ count = 0; prefs.tasbih = 0 }) { Text(loc.s.reset) }
        }
    }
}

@Composable
fun ToolsPage(city: City, rev: Int, padding: PaddingValues) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val today = LocalDate.now(city.zone)
    val week = remember(rev) { (6 downTo 0).map { today.minusDays(it.toLong()) }.map { it to prefs.prayed(it.toString()).size } }
    val colors = MaterialTheme.colorScheme
    val loc = LocalLoc.current
    val s = loc.s
    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text(s.tools, style = MaterialTheme.typography.headlineMedium) }
        item {
            Section(s.myPrayersWeek) {
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { (date, count) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(progress = { count / 5f }, modifier = Modifier.size(38.dp), color = colors.tertiary)
                                Text(loc.num(count), style = MaterialTheme.typography.labelLarge)
                            }
                            Text(loc.weekdayShort(date.dayOfWeek), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text(s.tickHint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        item { Section(s.qibla) { Compass(city) } }
        item { Section(s.tasbih) { Tasbih() } }
    }
}
