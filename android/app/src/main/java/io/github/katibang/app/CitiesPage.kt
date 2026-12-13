package io.github.katibang.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun CitiesPage(selected: City, padding: PaddingValues, changed: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val cities = remember { Repository.cities(context) }
    val shown = remember(query, selected) {
        val q = query.trim().lowercase()
        cities.filter { q.isEmpty() || q in it.id.lowercase() || q in it.kurdish || q in it.country.lowercase() }
            .sortedByDescending { it.id == selected.id }
    }
    fun locate() {
        message = "Finding your location…"
        Locator.apply(context) { city, error ->
            message = error
            if (city != null) {
                changed()
                close()
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.any { it }) locate() else message = "Location permission was not given. Pick a city below."
    }

    LazyColumn(contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Choose your city", style = MaterialTheme.typography.headlineSmall)
            }
        }
        item {
            Button({ if (Locator.allowed(context)) locate() else permission.launch(LOCATION_PERMISSIONS) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.MyLocation, null, Modifier.padding(end = 8.dp))
                Text("Use my location")
            }
            if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
        }
        item {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth(),
                label = { Text("Search city or country") }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = MaterialTheme.shapes.large,
            )
        }
        items(shown, key = { it.country + it.id }) { city ->
            ListItem(
                headlineContent = { Text(city.id, fontWeight = if (city.id == selected.id) FontWeight.Bold else null) },
                supportingContent = { Text(city.country + if (city.calculated) " · calculated" else " · official timetable") },
                trailingContent = { Text(city.kurdish, style = MaterialTheme.typography.titleLarge) },
                colors = ListItemDefaults.colors(
                    containerColor = if (city.id == selected.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                ),
                modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable {
                    Prefs(context).apply {
                        this.city = city.id
                        // A city chosen by hand must stay chosen.
                        autoLocation = false
                    }
                    changed()
                    close()
                },
            )
        }
    }
}
