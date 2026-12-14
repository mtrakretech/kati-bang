package io.github.katibang.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.time.Instant

/** The pinned notification: next prayer with a live countdown, and today's times. */
object Ongoing {
    private const val ID = 2
    private const val CHANNEL = "ongoing"

    fun update(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val prefs = Prefs(context)
        if (!prefs.ongoing || !Alarms.notificationsAllowed(context)) {
            manager.cancel(ID)
            return
        }
        val city = Repository.selected(context)
        val loc = loc(context)
        val now = Instant.now()
        val next = city.next(now) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, loc.s.channelPinned, NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        val times = city.day(now.atZone(city.zone).toLocalDate())?.let { day ->
            PRAYERS.filter { it.id != "sunrise" }.joinToString("   ") {
                "${loc.prayer(it)} ${day.times[it.id]?.let { t -> Loc.isolate(loc.time(t, prefs.twelveHour)) }}"
            }
        }.orEmpty()
        // Android 14 lets users swipe ongoing notifications away, so put it back.
        val again = PendingIntent.getBroadcast(
            context, 2, Intent(context, BootReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFFA471.toInt())
            .setContentTitle("${loc.prayer(next.prayer)} · ${Loc.isolate(loc.time(next.time, prefs.twelveHour))} · ${loc.city(city)}")
            .setContentText(times)
            .setStyle(NotificationCompat.BigTextStyle().bigText(times))
            .setWhen(next.at.toEpochMilli())
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(launchIntent(context))
            .setDeleteIntent(again)
            .build()
        manager.notify(ID, notification)
    }
}
