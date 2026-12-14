package io.github.katibang.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews

/** Home-screen countdown; the Chronometer ticks by itself. */
class PrayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context)
        Alarms.schedule(context)
    }

    companion object {
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val widget = ComponentName(context, PrayerWidget::class.java)
            if (manager.getAppWidgetIds(widget).isEmpty()) return
            val city = Repository.selected(context)
            val now = java.time.Instant.now()
            val next = city.next(now)
            val loc = loc(context)
            val views = RemoteViews(context.packageName, R.layout.widget)
            views.setTextViewText(R.id.city, loc.city(city))
            if (next != null) {
                views.setTextViewText(R.id.prayer, loc.prayer(next.prayer))
                views.setTextViewText(R.id.time, Loc.isolate(loc.time(next.time, Prefs(context).twelveHour)))
                val base = SystemClock.elapsedRealtime() + next.at.toEpochMilli() - now.toEpochMilli()
                views.setChronometer(R.id.countdown, base, null, true)
                views.setChronometerCountDown(R.id.countdown, true)
            }
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget, open)
            manager.updateAppWidget(widget, views)
        }
    }
}
