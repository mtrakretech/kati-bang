package io.github.katibang.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** First-run setup: welcome, city, permissions. */
@Composable
fun Onboarding(city: City, rev: Int, changed: () -> Unit, pickCity: () -> Unit, done: () -> Unit) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    BackHandler(step > 0) { step-- }
    fun locate() {
        message = "Finding your location…"
        Locator.apply(context) { found, error ->
            message = if (found != null) "Found: ${found.id}" else error
            if (found != null) {
                Prefs(context).autoLocation = true
                changed()
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.any { it }) locate() else message = "No problem, choose your city by hand."
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(24.dp)) {
            AnimatedContent(step, Modifier.weight(1f), label = "setup") { page ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    when (page) {
                        0 -> {
                            Image(painterResource(R.drawable.logo), null, Modifier.size(144.dp))
                            Text("کاتەکانی بانگ", style = MaterialTheme.typography.displaySmall)
                            Text("Welcome to Kati Bang", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Prayer times for Kurdistan, Iraq and the world, with alarms you design yourself.",
                                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        1 -> {
                            Text("Where are you?", style = MaterialTheme.typography.headlineMedium)
                            Box(
                                Modifier.fillMaxWidth().background(sky("fajr"), MaterialTheme.shapes.extraLarge).padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(city.kurdish, style = MaterialTheme.typography.displayMedium, color = Color.White)
                                    Text("${city.id}, ${city.country}", color = Color.White)
                                }
                            }
                            Button({ if (Locator.allowed(context)) locate() else permission.launch(LOCATION_PERMISSIONS) }, Modifier.fillMaxWidth()) {
                                Text("Use my location")
                            }
                            FilledTonalButton(pickCity, Modifier.fillMaxWidth()) { Text("Choose from the list") }
                            Text(message, color = MaterialTheme.colorScheme.primary)
                        }
                        else -> {
                            Text("Make alarms reliable", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "Allow these so your alarms ring on time. You can change them later in Settings.",
                                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { Permissions(rev, changed) }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
                repeat(3) {
                    Box(
                        Modifier.padding(4.dp).height(8.dp).width(if (it == step) 28.dp else 8.dp).background(
                            if (it == step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape,
                        ),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) TextButton({ step-- }) { Text("Back") }
                Box(Modifier.weight(1f))
                Button({ if (step < 2) step++ else done() }) { Text(if (step < 2) "Next" else "Start") }
            }
        }
    }
}
