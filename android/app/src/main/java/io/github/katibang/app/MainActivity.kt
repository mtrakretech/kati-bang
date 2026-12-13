package io.github.katibang.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    /** Bumped whenever settings, city or data change, so the screens read them again. */
    private var version by mutableIntStateOf(0)

    private fun changed() {
        version++
        Alarms.schedule(this)
        PrayerWidget.update(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { Prefs(this) }
            AppTheme(prefs, version) {
                AskForNotifications(prefs)
                App(version, ::changed, ::refresh, ::openAlarmSettings)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        changed()
    }

    private fun refresh(done: (Boolean) -> Unit) {
        val city = Repository.selected(this)
        val app = applicationContext
        thread {
            val ok = runCatching { Refresh.update(app, city) }.isSuccess
            runOnUiThread {
                if (ok) changed()
                done(ok)
            }
        }
    }

    private fun openAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
    }

    @Composable
    private fun AskForNotifications(prefs: Prefs) {
        val context = LocalContext.current
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changed() }
        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !prefs.asked && !Alarms.allowed(context)) {
                prefs.asked = true
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
