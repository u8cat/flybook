package com.luchowl.flybook.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luchowl.flybook.ui.PanelCard
import com.luchowl.flybook.util.Online

/**
 * Shown once, before the app: what Flybook does, and whether to stay fully offline or use some open online services
 * ([Online]). [onDone] gets the services the user turned on (none = fully offline). Pre-filled from the current
 * settings, so someone updating keeps the choices they made before.
 */
@Composable
fun WelcomeScreen(onDone: (Set<Online.Service>) -> Unit) {
    var online by remember { mutableStateOf(!Online.allOff) }
    var chosen by remember {
        mutableStateOf(Online.Service.entries.filter(Online::isOn).toSet().ifEmpty { Online.Service.entries.toSet() })
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Welcome to Flybook", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "A private, offline logbook of the flights you take.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Feature(Icons.Default.FlightTakeoff, "Log every detail", "Times, gates, seats, aircraft, price, connections; airports, airlines and distances filled in for you.")
                    Feature(Icons.Default.SwapVert, "Bring your history", "Import a Flightradar24 or CSV export; back everything up as a ZIP.")
                    Feature(Icons.Default.Route, "Attach your recordings", "A GPX or KML track gives the distance flown and the actual times.")
                    Feature(Icons.Default.BarChart, "See your statistics", "Delays, time in the air, emissions, records, spending and milestones.")
                    Feature(Icons.Default.Public, "Maps", "Every route on a 3D globe or a 2D map.")
                    Feature(Icons.Default.Lock, "Yours only", "Your logbook stays on this device: no account, no cloud, no tracking.")
                }
            }

            Text("Online services", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Flybook works without the internet. A few open services can add to it; you can change this any time in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Choice("Stay fully offline", "Nothing is sent anywhere.", selected = !online) { online = false }
            Choice("Use open online services", "Only those ticked below.", selected = online) { online = true }
            if (online) {
                for (service in Online.Service.entries) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = service in chosen,
                                onValueChange = { on -> chosen = if (on) chosen + service else chosen - service },
                                role = Role.Checkbox,
                            )
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Checkbox(checked = service in chosen, onCheckedChange = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(service.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(service.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Button(onClick = { onDone(if (online) chosen else emptySet()) }, modifier = Modifier.fillMaxWidth()) { Text("Start") }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Choice(title: String, text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
