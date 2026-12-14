package io.github.katibang.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import java.time.Instant

/** Title and text of a prayer alert, all in the chosen language. */
fun message(context: Context, event: Event, offset: Int, city: City): Pair<String, String> {
    val loc = loc(context)
    val s = loc.s
    val name = loc.prayer(event.prayer)
    val place = loc.city(city)
    // The time keeps its own direction, so "12:10 PM" never turns into "PM 12:10" in Kurdish or Arabic.
    val title = "$name · ${Loc.isolate(loc.time(event.time, Prefs(context).twelveHour))}"
    val body = when {
        offset == 0 -> s.timeFor(name, place)
        offset < 0 -> s.prayerIn(name, loc.num(-offset), place)
        else -> s.prayerAgo(name, loc.num(offset), place)
    }
    return title to body
}

fun launchIntent(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
)

/**
 * Only the next moment is set. When it fires the following one is scheduled, so there is
 * never a pile of stale alarms after a change of city, rules or settings.
 */
object Alarms {
    private const val ACTION = "io.github.katibang.app.PRAYER"

    private fun pending(context: Context, code: Int, intent: Intent) = PendingIntent.getBroadcast(
        context, code, intent.setClass(context, AlarmReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun canBeExact(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun notificationsAllowed(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun fullScreenAllowed(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun batteryUnrestricted(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    private fun set(context: Context, at: Instant, operation: PendingIntent, loud: Boolean) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val millis = at.toEpochMilli()
        when {
            // Alarm-clock alarms are never delayed by battery saving.
            canBeExact(context) && loud ->
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(millis, launchIntent(context)), operation)
            canBeExact(context) -> manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
            else -> manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
        }
    }

    fun schedule(context: Context, after: Instant = Instant.now()) {
        val prefs = Prefs(context)
        val city = Repository.selected(context)
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, 0, Intent()))
        val rules = if (prefs.notifications) prefs.rules else emptyList()
        val due = nextDue(city, rules, after) ?: return
        val intent = Intent().putExtra("at", due.at.toEpochMilli())
        set(context, due.at, pending(context, 0, intent), due.rules.isNotEmpty())
        Ongoing.update(context)
    }

    fun snooze(context: Context, rule: Rule, minutes: Int, title: String, body: String) {
        val at = Instant.now().plusSeconds(minutes * 60L)
        val intent = Intent().putExtra("snooze", rule.toJson().toString()).putExtra("title", title).putExtra("body", body)
        set(context, at, pending(context, 1, intent), true)
    }

    fun fired(context: Context, intent: Intent) {
        intent.getStringExtra("snooze")?.let {
            val rule = Rule.fromJson(org.json.JSONObject(it))
            Ring.start(context, rule, intent.getStringExtra("title").orEmpty(), intent.getStringExtra("body").orEmpty())
            return
        }
        val at = Instant.ofEpochMilli(intent.getLongExtra("at", 0))
        val prefs = Prefs(context)
        val city = Repository.selected(context)
        val due = nextDue(city, if (prefs.notifications) prefs.rules else emptyList(), at.minusMillis(1))
        // A very late alarm (the phone was off) would only be confusing.
        if (due != null && due.at == at && Instant.now().isBefore(at.plusSeconds(600))) {
            // Several rules may share a minute: a full alarm wins, then the loudest.
            val rule = due.rules.maxWithOrNull(compareBy<Rule> { it.style == Style.Alarm }.thenBy { it.volume })
            if (rule != null) {
                val (title, body) = message(context, due.event, rule.offset, city)
                Ring.start(context, rule, title, body)
            }
        }
        schedule(context, maxOf(at, Instant.now().minusSeconds(60)))
    }

    fun openSettings(context: Context, action: String) {
        val uri = Uri.parse("package:${context.packageName}")
        // Some phones lack a specific page; the app's own settings page always exists.
        runCatching { context.startActivity(Intent(action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.fired(context, intent)
        PrayerWidget.update(context)
    }
}

/** Restores the alarm after a restart, an update or a clock change, and the pinned notification. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.schedule(context)
        Ongoing.update(context)
        PrayerWidget.update(context)
    }
}
