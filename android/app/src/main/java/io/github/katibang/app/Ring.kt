package io.github.katibang.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.json.JSONObject
import kotlin.random.Random

val BUILT_IN_SOUNDS = linkedMapOf(
    "chime" to R.raw.chime, "bell" to R.raw.bell, "dawn" to R.raw.dawn,
    "marimba" to R.raw.marimba, "pulse" to R.raw.pulse, "call" to R.raw.call,
)

fun soundName(context: Context, sound: String) = loc(context).sound(context, sound)

fun soundUri(context: Context, sound: String): Uri = BUILT_IN_SOUNDS[sound]
    ?.let { Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/$it") }
    ?: Uri.parse(sound)

object Ring {
    const val STOP = "stop"
    const val SNOOZE = "snooze"
    private const val ALERTS = "alerts"
    private const val RINGING = "ringing"

    private fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val s = loc(context).s
        // Sound and vibration come from the service, so each rule can choose its own.
        for ((id, name) in listOf(ALERTS to s.channelAlerts, RINGING to s.channelAlarms)) {
            val channel = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH)
            channel.setSound(null, null)
            channel.enableVibration(false)
            channel.setBypassDnd(true)
            manager.createNotificationChannel(channel)
        }
        // Channels made by 0.6 are no longer used.
        listOf("chime", "bell", "system", "silent").forEach { manager.deleteNotificationChannel("prayer_$it") }
    }

    fun notification(context: Context, rule: Rule, title: String, body: String, ringing: Boolean): Notification {
        channels(context)
        val loc = loc(context)
        val alarm = rule.style == Style.Alarm
        val builder = NotificationCompat.Builder(context, if (alarm) RINGING else ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFFA471.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(if (alarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(launchIntent(context))
            .setAutoCancel(!ringing)
        if (!ringing) {
            // Once the prayer has passed the notice is old news, so it removes itself.
            Prefs(context).clearAfter.takeIf { it > 0 }?.let { builder.setTimeoutAfter(it * 60_000L) }
        }
        if (ringing) {
            fun action(name: String, code: Int) = PendingIntent.getService(
                context, code, intent(context, rule, title, body).setAction(name),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.setOngoing(true)
                .addAction(0, loc.s.snoozeFor(loc.num(rule.snooze)), action(SNOOZE, 1))
                .addAction(0, loc.s.stop, action(STOP, 2))
                .setDeleteIntent(action(STOP, 3))
        }
        if (alarm && ringing) {
            val screen = Intent(context, RingActivity::class.java)
                .putExtra("rule", rule.toJson().toString()).putExtra("title", title).putExtra("body", body)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            builder.setFullScreenIntent(
                PendingIntent.getActivity(context, 4, screen, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
                true,
            )
        }
        return builder.build()
    }

    fun intent(context: Context, rule: Rule, title: String, body: String): Intent =
        Intent(context, RingService::class.java)
            .putExtra("rule", rule.toJson().toString()).putExtra("title", title).putExtra("body", body)

    fun start(context: Context, rule: Rule, title: String, body: String) {
        runCatching { context.startForegroundService(intent(context, rule, title, body)) }.onFailure {
            // Without exact alarms Android may refuse the service; still tell the user.
            if (Alarms.notificationsAllowed(context)) {
                context.getSystemService(NotificationManager::class.java)
                    .notify(rule.prayer.hashCode(), notification(context, rule, title, body, false))
            }
        }
    }
}

/** Plays one rule's sound. A notification plays once; a full alarm loops until stopped. */
class RingService : Service() {
    private var player: MediaPlayer? = null
    private var enhancer: LoudnessEnhancer? = null
    private var previousVolume: Pair<Int, Int>? = null
    private var lock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val rule = intent?.getStringExtra("rule")?.let { Rule.fromJson(JSONObject(it)) }
        if (rule == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val title = intent.getStringExtra("title").orEmpty()
        val body = intent.getStringExtra("body").orEmpty()
        when (intent.action) {
            Ring.STOP -> finish(rule, title, body, keep = false)
            Ring.SNOOZE -> {
                Alarms.snooze(this, rule, rule.snooze, title, body)
                finish(rule, title, body, keep = false)
            }
            else -> ring(rule, title, body)
        }
        return START_NOT_STICKY
    }

    private fun ring(rule: Rule, title: String, body: String) {
        release()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, ID, Ring.notification(this, rule, title, body, true), type)
        lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "katibang:ring").apply { acquire(LIMIT) }
        val alarm = rule.style == Style.Alarm
        val audio = getSystemService(AudioManager::class.java)
        // A notification respects silent and vibrate modes; an alarm does not.
        val silenced = !alarm && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (rule.vibrate && audio.ringerMode != AudioManager.RINGER_MODE_SILENT || rule.vibrate && alarm) {
            val pattern = longArrayOf(0, 500, 300, 500, 900)
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(pattern, if (alarm) 0 else -1))
        }
        val prefs = Prefs(this)
        val (sound, history) = pickSound(rule, prefs.history(rule.id)) { Random.nextInt(it) }
        prefs.setHistory(rule.id, history)
        val limit = Runnable { finish(rule, title, body, keep = true) }
        handler.postDelayed(limit, if (alarm) LIMIT else 60_000L)
        if (sound == null || silenced) {
            if (!alarm) handler.post(limit)
            return
        }
        val stream = if (alarm) AudioManager.STREAM_ALARM else AudioManager.STREAM_NOTIFICATION
        runCatching {
            previousVolume = stream to audio.getStreamVolume(stream)
            val wanted = (audio.getStreamMaxVolume(stream) * rule.volume / 100).coerceAtLeast(1)
            audio.setStreamVolume(stream, wanted, 0)
        }
        fun create(uri: Uri) = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
                    .build(),
            )
            setDataSource(this@RingService, uri)
            prepare()
        }
        // A deleted file of the user's must not make the alarm silent.
        val media = runCatching { create(soundUri(this, sound)) }.getOrElse { create(soundUri(this, "chime")) }
        media.isLooping = alarm
        if (!alarm) media.setOnCompletionListener { finish(rule, title, body, keep = true) }
        if (rule.boost) {
            enhancer = runCatching {
                LoudnessEnhancer(media.audioSessionId).apply {
                    setTargetGain(1200)
                    enabled = true
                }
            }.getOrNull()
        }
        if (rule.gradual) {
            var level = 0.1f
            media.setVolume(level, level)
            handler.post(object : Runnable {
                override fun run() {
                    level = (level + 0.05f).coerceAtMost(1f)
                    player?.setVolume(level, level)
                    if (level < 1f && player != null) handler.postDelayed(this, 1000)
                }
            })
        }
        player = media
        media.start()
    }

    private fun finish(rule: Rule, title: String, body: String, keep: Boolean) {
        release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (keep && Alarms.notificationsAllowed(this)) {
            getSystemService(NotificationManager::class.java)
                .notify(rule.prayer.hashCode(), Ring.notification(this, rule, title, body, false))
        }
        sendBroadcast(Intent(DONE).setPackage(packageName))
        stopSelf()
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        getSystemService(Vibrator::class.java).cancel()
        enhancer?.release()
        enhancer = null
        player?.release()
        player = null
        previousVolume?.let { (stream, volume) ->
            runCatching { getSystemService(AudioManager::class.java).setStreamVolume(stream, volume, 0) }
        }
        previousVolume = null
        lock?.takeIf { it.isHeld }?.release()
        lock = null
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    companion object {
        const val ID = 1
        const val DONE = "io.github.katibang.app.RING_DONE"
        private const val LIMIT = 5 * 60_000L
    }
}
