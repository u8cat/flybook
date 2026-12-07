package com.luchowl.flybook.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.ui.PanelCard
import com.luchowl.flybook.ui.ScreenTopBar
import com.luchowl.flybook.util.FlightFields
import com.luchowl.flybook.util.FlightMerge
import com.luchowl.flybook.util.Format

/** "Dec 24, 2023 · DL389 DTW → PVG", with the flight date. */
internal fun flightLabel(f: Flight): String {
    val name = f.flightNumber.ifEmpty { f.airlineName.ifEmpty { f.airlineIata } }
    val route = "${Format.code(f.departureIata, f.departureIcao)} → ${Format.code(f.arrivalIata, f.arrivalIcao)}"
    return listOf(Format.date(f.flightDate), listOf(name, route).filter { it.isNotEmpty() }.joinToString(" ")).joinToString(" · ")
}

/** "Dec 24, 2023 15:41": the flight date and the departure in the user's time mode ("23:41−1" when that is the day before). */
internal fun whenLabel(f: Flight): String {
    val time = Format.departureShort(f)
    return Format.date(f.flightDate) + if (time == "—") "" else " $time"
}

/** A field's value as shown when comparing two versions of a flight; "—" when empty. */
internal fun fieldValue(key: FlightFields.Key, f: Flight): String {
    fun join(vararg parts: String) = parts.filter { it.isNotBlank() }.joinToString(" ")
    fun inParens(s: String) = if (s.isBlank()) "" else "($s)"
    fun info(vararg parts: Pair<String, String>) = parts.filter { it.second.isNotBlank() }.joinToString(" · ") { Format.labelled(it.first, it.second) }
    val value = when (key) {
        FlightFields.Key.DEPARTURE ->
            join(Format.date(f.flightDate), Format.timeShort(f, FlightTimes.Kind.SCHEDULED_DEPARTURE).takeIf { it != "—" }.orEmpty())
        FlightFields.Key.ARRIVAL -> Format.timeShort(f, FlightTimes.Kind.SCHEDULED_ARRIVAL).takeIf { it != "—" }.orEmpty()
        FlightFields.Key.FLIGHT_NUMBER -> f.flightNumber
        FlightFields.Key.AIRLINE -> join(f.airlineName, inParens(listOf(f.airlineIata, f.airlineIcao).filter { it.isNotEmpty() }.joinToString("/")))
        FlightFields.Key.AIRCRAFT -> join(f.aircraftName, inParens(f.aircraftType))
        FlightFields.Key.REGISTRATION -> f.registration
        FlightFields.Key.SEAT -> f.seatNumber
        FlightFields.Key.SEAT_TYPE -> f.seatType
        FlightFields.Key.CLASS -> f.cabinClass
        FlightFields.Key.REASON -> f.flightReason
        FlightFields.Key.NOTES -> f.notes
        FlightFields.Key.DURATION -> if (f.durationMinutes > 0) Format.duration(f.durationMinutes) else ""
        FlightFields.Key.ACTUAL_DEPARTURE -> Format.timeShort(f, FlightTimes.Kind.ACTUAL_DEPARTURE).takeIf { it != "—" }.orEmpty()
        FlightFields.Key.TAKEOFF -> Format.timeShort(f, FlightTimes.Kind.TAKEOFF).takeIf { it != "—" }.orEmpty()
        FlightFields.Key.LANDING -> Format.timeShort(f, FlightTimes.Kind.LANDING).takeIf { it != "—" }.orEmpty()
        FlightFields.Key.ACTUAL_ARRIVAL -> Format.timeShort(f, FlightTimes.Kind.ACTUAL_ARRIVAL).takeIf { it != "—" }.orEmpty()
        FlightFields.Key.OPERATED_BY -> join(f.operatingAirlineName.ifEmpty { f.operatingAirlineCode }, f.operatingFlightNumber)
        FlightFields.Key.DEPARTURE_INFO -> info("Terminal" to f.depTerminal, "Gate" to f.depGate, "Runway" to f.depRunway)
        FlightFields.Key.ARRIVAL_INFO -> info("Terminal" to f.arrTerminal, "Gate" to f.arrGate, "Runway" to f.arrRunway)
        FlightFields.Key.BAGGAGE_BELT -> f.baggageBelt
        FlightFields.Key.BOOKING -> f.bookingReference
        FlightFields.Key.PRICE -> Format.price(f)
        FlightFields.Key.PURCHASE_DATE -> f.purchaseDate?.let { Format.date(it) }.orEmpty()
        FlightFields.Key.STATUS -> statusText(f)
    }
    return value.ifBlank { "—" }
}

/**
 * Asks about one imported flight that matches an existing entry but disagrees with it. It can't be dismissed: the
 * user picks one of the four answers.
 */
@Composable
internal fun ConflictDialog(
    conflict: FlightMerge.Conflict,
    remaining: Int,
    onChoice: (FlightMerge.Choice) -> Unit,
    onEdit: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(if (remaining > 1) "Conflicting flight (1 of $remaining)" else "Conflicting flight") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(flightLabel(conflict.existing), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text("An imported flight has the same airports, date and time as this one, but some details differ:")
                conflict.fields.forEach { field ->
                    Column {
                        Text(field.label, style = MaterialTheme.typography.labelLarge)
                        Text("Existing: ${fieldValue(field.key, conflict.existing)}", style = MaterialTheme.typography.bodySmall)
                        Text("Imported: ${fieldValue(field.key, conflict.imported)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "Details only one of them has are combined, unless you keep both.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onChoice(FlightMerge.Choice.KEEP_EXISTING) }) { Text("Keep Existing") }
                TextButton(onClick = { onChoice(FlightMerge.Choice.OVERRIDE) }) { Text("Override") }
                TextButton(onClick = onEdit) { Text("Edit Flight Info") }
                TextButton(onClick = { onChoice(FlightMerge.Choice.KEEP_BOTH) }) { Text("Keep Both") }
            }
        },
    )
}

/**
 * Compares an existing entry with the imported version field by field; the user picks the correct value of each
 * field that differs. [onSave] gets the fields to take from the import.
 */
@Composable
internal fun ConflictScreen(
    conflict: FlightMerge.Conflict,
    onSave: (Set<FlightFields.Key>) -> Unit,
    onCancel: () -> Unit,
    otherLabel: String = "Imported", // where the other version comes from, e.g. "From track"
) {
    val existing = conflict.existing
    val imported = conflict.imported
    val fields = remember(conflict) { FlightFields.differing(existing, imported) }
    val conflicting = remember(conflict) { conflict.fields.map { it.key }.toSet() }
    // true = imported, false = existing. Where only one has a value it starts selected; real conflicts need a choice.
    val choice = remember(conflict) {
        mutableStateMapOf<FlightFields.Key, Boolean>().apply {
            fields.filter { it.key !in conflicting }.forEach { put(it.key, FlightFields.isEmpty(it, existing)) }
        }
    }
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "Resolve Conflict",
                navigationIcon = {
                    IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PanelCard {
                Text(flightLabel(existing), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Choose the correct value of each field that differs. Fields not listed are the same in both.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            fields.forEach { field ->
                PanelCard {
                    Column(Modifier.selectableGroup()) {
                        Text(
                            if (field.key in conflicting) field.label else "${field.label} · only one has it",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        ChoiceRow("Existing", fieldValue(field.key, existing), choice[field.key] == false) { choice[field.key] = false }
                        ChoiceRow(otherLabel, fieldValue(field.key, imported), choice[field.key] == true) { choice[field.key] = true }
                    }
                }
            }
            Button(
                onClick = { onSave(choice.filterValues { it }.keys.toSet()) },
                enabled = fields.all { it.key in choice },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
        }
    }
}

@Composable
private fun ChoiceRow(source: String, value: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
