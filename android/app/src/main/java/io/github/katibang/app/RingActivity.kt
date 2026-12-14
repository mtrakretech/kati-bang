package io.github.katibang.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.json.JSONObject

/** The full-screen page of a ringing alarm, shown over the lock screen. */
class RingActivity : ComponentActivity() {
    private val done = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ContextCompat.registerReceiver(this, done, IntentFilter(RingService.DONE), ContextCompat.RECEIVER_NOT_EXPORTED)
        val rule = intent.getStringExtra("rule")?.let { Rule.fromJson(JSONObject(it)) } ?: return finish()
        val title = intent.getStringExtra("title").orEmpty()
        val body = intent.getStringExtra("body").orEmpty()
        fun send(action: String) {
            startService(Ring.intent(this, rule, title, body).setAction(action))
            finish()
        }
        setContent {
            AppTheme(Theme.Dark, false) {
                val loc = LocalLoc.current
                Column(
                    Modifier.fillMaxSize().background(sky(rule.prayer)).safeDrawingPadding().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    Text(title, style = MaterialTheme.typography.displayMedium, color = Color.White, textAlign = TextAlign.Center)
                    Text(body, style = MaterialTheme.typography.titleLarge, color = Color.White, textAlign = TextAlign.Center)
                    Button(
                        { send(Ring.SNOOZE) }, Modifier.fillMaxWidth().padding(top = 48.dp).height(72.dp),
                        colors = ButtonDefaults.buttonColors(Color.White.copy(alpha = 0.22f), Color.White),
                    ) { Text(loc.s.snoozeFor(loc.num(rule.snooze)), style = MaterialTheme.typography.titleLarge) }
                    Button(
                        { send(Ring.STOP) }, Modifier.fillMaxWidth().height(72.dp),
                        colors = ButtonDefaults.buttonColors(Color.White, Color(0xFF1A1240)),
                    ) { Text(loc.s.stop, style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(done) }
        super.onDestroy()
    }
}
