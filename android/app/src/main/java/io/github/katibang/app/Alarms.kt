package io.github.katibang.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

fun formatTime(time: java.time.LocalTime, twelve: Boolean): String =
    time.format(DateTimeFormatter.ofPattern(if (twelve) "hh:mm a" else "HH:mm", Locale.US))

/**
 * Only the next alarm is set. When it fires, the following one is scheduled, so there is
 * never a pile of stale alarms after a change of city or settings.
 */
object Alarms {
    private const val ACTION = "io.github.katibang.app.PRAYER"

    private data class Due(val at: Instant, val event: Event, val before: Int)

    private fun pending(context: Context, intent: Intent) = PendingIntent.getBroadcast(
        context, 0, intent.setClass(context, AlarmReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun canBeExact(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun schedule(context: Context, after: Instant = Instant.now()) {
        val prefs = Prefs(context)
        val city = Repository.selected(context)
        val manager = context.getSystemService(AlarmManager::class.java)
        manager.cancel(pending(context, Intent()))

        // Every moment something should happen: notifications, plus each prayer for the widget.
        val due = city.events(after).flatMap { event ->
            val alert = prefs.alert(event.prayer.id)
            listOfNotNull(
                Due(event.at, event, 0),
                alert.before.takeIf { it > 0 }?.let { Due(event.at.minusSeconds(it * 60L), event, it) },
            )
        }.filter { it.at.isAfter(after) }.minByOrNull { it.at } ?: return

        val intent = Intent()
            .putExtra("prayer", due.event.prayer.id)
            .putExtra("before", due.before)
            .putExtra("time", due.event.time.toString())
            .putExtra("at", due.at.toEpochMilli())
        val operation = pending(context, intent)
        val millis = due.at.toEpochMilli()
        if (canBeExact(context)) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
        }
    }

    private fun channel(context: Context, tone: Tone): String {
        val id = "prayer_${tone.name.lowercase()}"
        val channel = NotificationChannel(id, "Prayer times · ${tone.label}", NotificationManager.IMPORTANCE_HIGH)
        val sound = when (tone) {
            Tone.Chime -> R.raw.chime
            Tone.Bell -> R.raw.bell
            else -> null
        }
        if (sound != null) {
            val uri = Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/$sound")
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
            channel.setSound(uri, attributes)
        } else if (tone == Tone.Silent) {
            channel.setSound(null, null)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return id
    }

    fun allowed(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notify(context: Context, prayer: Prayer, time: String, before: Int) {
        if (!allowed(context)) return
        val city = Repository.selected(context)
        val prefs = Prefs(context)
        val body = if (before == 0) "It is time for ${prayer.english} in ${city.id}."
        else "${prayer.english} in $before minutes in ${city.id}."
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel(context, prefs.tone))
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFFA471.toInt())
            .setContentTitle("${prayer.kurdish} · $time")
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(PRAYERS.indexOf(prayer) * 2 + if (before > 0) 1 else 0, notification)
    }

    fun fired(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        val prayer = PRAYERS.firstOrNull { it.id == intent.getStringExtra("prayer") } ?: return
        val before = intent.getIntExtra("before", 0)
        val at = Instant.ofEpochMilli(intent.getLongExtra("at", 0))
        val time = java.time.LocalTime.parse(intent.getStringExtra("time") ?: return)
        val wanted = if (before > 0) true else prefs.alert(prayer.id).atTime
        // A very late alarm (phone was off) would only be confusing.
        if (prefs.notifications && wanted && Instant.now().isBefore(at.plusSeconds(600))) {
            notify(context, prayer, formatTime(time, prefs.twelveHour), before)
        }
        // Two things can share a minute, so continue from this alarm's own time.
        schedule(context, maxOf(at, Instant.now().minusSeconds(60)))
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.fired(context, intent)
        PrayerWidget.update(context)
    }
}

/** Restores the alarm after a restart, an update or a clock change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.schedule(context)
        PrayerWidget.update(context)
    }
}
