package com.luchowl.flybook.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.ui.ScreenTopBar
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.TimeMode
import com.luchowl.flybook.util.Units
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoCompleteField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    suggestions: List<String>,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                onChange(it)
                expanded = it.isNotBlank()
            },
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryEditable)
                .onFocusChanged { if (!it.isFocused) expanded = false },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val options = rankedSuggestions(suggestions, value)
            if (options.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("No matches", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { expanded = false },
                )
            } else {
                options.forEach { opt ->
                    DropdownMenuItem(
                        text = { Text(opt, maxLines = 1) },
                        onClick = {
                            onChange(opt)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

/**
 * Code-first ranking for autocomplete suggestions like "FRA · Frankfurt (Germany)".
 * Exact code wins, then code prefix, then label prefix, then any-substring matches,
 * so typing a code surfaces the matching airport/airline instead of burying it
 * under countries/cities that merely contain the letters.
 */
internal fun rankedSuggestions(suggestions: List<String>, query: String, max: Int = MAX_SUGGESTIONS): List<String> {
    val q = query.trim()
    if (q.isEmpty()) return suggestions.take(max)
    val upper = q.uppercase(Locale.ROOT)
    return suggestions
        .mapNotNull { label ->
            val li = label.uppercase(Locale.ROOT)
            if (!li.contains(upper)) {
                null
            } else {
                val code = label.substringBefore(" · ").uppercase(Locale.ROOT)
                val rank = when {
                    code == upper -> 0
                    code.startsWith(upper) -> 1
                    li.startsWith(upper) -> 2
                    else -> 3
                }
                label to rank
            }
        }
        .sortedWith(compareBy({ it.second }, { it.first }))
        .take(max)
        .map { it.first }
}

private const val MAX_SUGGESTIONS = 8

/** Read-only dropdown over a fixed set of values; "—" clears the field. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    options: List<String>,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (listOf("") + options).forEach { opt ->
                DropdownMenuItem(
                    text = {
                        if (opt.isEmpty()) Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant) else Text(opt)
                    },
                    onClick = {
                        onChange(opt)
                        expanded = false
                    },
                )
            }
        }
    }
}

private fun airportSuggestions(ref: ReferenceData): List<String> =
    ref.airports.values
        .map { a -> a to a.iata.ifEmpty { a.icao } }
        .filter { (_, code) -> code.isNotEmpty() }
        .distinctBy { (_, code) -> code }
        .map { (a, code) ->
            buildString {
                append(code)
                if (a.city.isNotEmpty()) {
                    append(" · ").append(a.city)
                    if (a.country.isNotEmpty()) append(" (").append(a.country).append(")")
                } else if (a.country.isNotEmpty()) {
                    append(" · ").append(a.country)
                }
            }
        }

private fun airlineSuggestions(ref: ReferenceData): List<String> =
    ref.airlines.values
        .map { a -> a to a.iata.ifEmpty { a.icao } }
        .filter { (_, code) -> code.isNotEmpty() }
        .distinctBy { (_, code) -> code }
        .map { (a, code) -> "$code · ${a.name}" }

private fun planeSuggestions(ref: ReferenceData): List<String> =
    ref.planes.values
        .map { p -> p to p.icao.ifEmpty { p.iata } }
        .filter { (_, code) -> code.isNotEmpty() }
        .distinctBy { (_, code) -> code }
        .map { (p, code) -> "$code · ${p.name}" }

private val cabinClassOptions = listOf("Economy", "Premium Economy", "Business", "First", "Private")
private val seatTypeOptions = listOf("Window", "Middle", "Aisle")
private val flightReasonOptions = listOf("Leisure", "Business", "Crew", "Other")

private fun utcDateMillis(y: Int, m: Int, d: Int): Long =
    Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        set(y, m, d, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlightFormScreen(
    ref: ReferenceData?,
    editing: Flight?,
    onSave: (Flight) -> Unit,
    onCancel: () -> Unit,
    hasWarnings: Boolean = false, // the flight shows ⚠️, which the user may confirm away
) {
    val context = LocalContext.current
    val today = Calendar.getInstance(TimeZone.getTimeZone("UTC"))

    var flightDate by remember { mutableLongStateOf(editing?.flightDate ?: utcDateMillis(today.get(Calendar.YEAR), today.get(Calendar.MONTH), today.get(Calendar.DAY_OF_MONTH))) }
    var flightNumber by remember { mutableStateOf(editing?.flightNumber?.uppercase(Locale.ROOT) ?: "") }
    var airline by remember { mutableStateOf(editing?.let { it.airlineName.ifEmpty { it.airlineIata } } ?: "") }
    var dep by remember { mutableStateOf(editing?.let { Format.code(it.departureIata, it.departureIcao) } ?: "") }
    var arr by remember { mutableStateOf(editing?.let { Format.code(it.arrivalIata, it.arrivalIcao) } ?: "") }
    var aircraft by remember { mutableStateOf(editing?.let { it.aircraftName.ifEmpty { it.aircraftType } } ?: "") }
    var registration by remember { mutableStateOf(editing?.registration ?: "") }
    var seat by remember { mutableStateOf(editing?.seatNumber ?: "") }
    var cabinClass by remember { mutableStateOf(editing?.cabinClass ?: "") }
    var seatType by remember { mutableStateOf(editing?.seatType ?: "") }
    var flightReason by remember { mutableStateOf(editing?.flightReason ?: "") }
    var notes by remember { mutableStateOf(editing?.notes ?: "") }
    var confirmed by remember { mutableStateOf(editing?.confirmed ?: false) }
    // Times are typed in the user's time mode, unless this flight's stored times can only be shown the other way: a
    // UTC time whose airport offset is unknown, or a local time still waiting for its airport's time zone.
    val timeInUtc = remember {
        val inUtc = Units.time == TimeMode.UTC
        val stored = editing?.let { listOfNotNull(FlightTimes.departure(it, inUtc), FlightTimes.arrival(it, inUtc)) }
        stored?.firstOrNull { it.utc != inUtc }?.utc ?: inUtc
    }
    val initialDep = remember { editing?.let { FlightTimes.departure(it, timeInUtc) } }
    val initialArr = remember { editing?.let { FlightTimes.arrival(it, timeInUtc) } }
    var depHour by remember { mutableStateOf(initialDep?.hour?.toString() ?: "") }
    var depMin by remember { mutableStateOf(initialDep?.minute?.toString() ?: "") }
    var arrHour by remember { mutableStateOf(initialArr?.hour?.toString() ?: "") }
    var arrMin by remember { mutableStateOf(initialArr?.minute?.toString() ?: "") }

    val airportOpts = remember(ref) { ref?.let { airportSuggestions(it) } ?: emptyList() }
    val airlineOpts = remember(ref) { ref?.let { airlineSuggestions(it) } ?: emptyList() }
    val planeOpts = remember(ref) { ref?.let { planeSuggestions(it) } ?: emptyList() }

    val dateLabel = remember(flightDate) { Format.iso(flightDate) }

    fun showDatePicker() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = flightDate }
        android.app.DatePickerDialog(
            context,
            { _, y, m, d -> flightDate = utcDateMillis(y, m, d) },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH),
        ).show()
    }

    fun save() {
        val depCode = Csv.extractCode(dep)
        val arrCode = Csv.extractCode(arr)
        val airlineCode = Csv.extractCode(airline, 2) // airline IATA can be 2 chars (LH, AC, W6)
        val aircraftCode = Csv.extractCode(aircraft, 2)
        if (depCode.isBlank() || arrCode.isBlank()) return
        val dh = depHour.trim().toIntOrNull()?.takeIf { it in 0..23 } ?: -1
        val dm = depMin.trim().toIntOrNull()?.takeIf { it in 0..59 } ?: 0
        val ah = arrHour.trim().toIntOrNull()?.takeIf { it in 0..23 } ?: -1
        val am = arrMin.trim().toIntOrNull()?.takeIf { it in 0..59 } ?: 0
        // UTC clocks become instants here; local clocks are converted by the enricher with the airports' time zones.
        val (depUtc, arrUtc) = if (timeInUtc) FlightTimes.utcTimes(flightDate, dh, dm, ah, am) else null to null

        val flight = Flight(
            id = editing?.id ?: UUID.randomUUID().toString(),
            flightDate = flightDate,
            flightNumber = flightNumber.trim().uppercase(Locale.ROOT),
            airlineIata = airlineCode,
            airlineName = if (airlineCode.isEmpty()) airline.trim() else "",
            departureIata = depCode,
            arrivalIata = arrCode,
            aircraftType = aircraftCode,
            aircraftName = if (aircraftCode.isEmpty()) aircraft.trim() else "",
            registration = registration.trim().uppercase(),
            seatNumber = seat.trim(),
            cabinClass = cabinClass.trim(),
            seatType = seatType,
            flightReason = flightReason,
            notes = notes.trim(),
            depHour = if (timeInUtc) -1 else dh,
            depMinute = if (timeInUtc) -1 else dm,
            arrHour = if (timeInUtc) -1 else ah,
            arrMinute = if (timeInUtc) -1 else am,
            depUtc = depUtc,
            arrUtc = arrUtc,
            confirmed = confirmed,
        )
        onSave(flight)
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = if (editing == null) "Add Flight" else "Edit Flight",
                navigationIcon = {
                    IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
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
                .padding(16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = dateLabel,
                onValueChange = {},
                label = { Text(if (timeInUtc) "Flight Date (UTC)" else "Flight Date") },
                readOnly = true,
                trailingIcon = { TextButton(onClick = { showDatePicker() }) { Text("Pick") } },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = flightNumber,
                onValueChange = { flightNumber = it.uppercase(Locale.ROOT) },
                label = { Text("Flight Number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            AutoCompleteField("Airline", airline, { airline = it }, airlineOpts)
            AutoCompleteField("From", dep, { dep = it }, airportOpts)
            AutoCompleteField("To", arr, { arr = it }, airportOpts)
            AutoCompleteField("Aircraft", aircraft, { aircraft = it }, planeOpts)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = registration,
                    onValueChange = { registration = it },
                    label = { Text("Registration") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = seat,
                    onValueChange = { seat = it },
                    label = { Text("Seat") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            AutoCompleteField("Class", cabinClass, { cabinClass = Enricher.normalizeCabinClass(it) }, cabinClassOptions)

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChoiceField("Seat Type", seatType, { seatType = it }, seatTypeOptions, Modifier.weight(1f))
                ChoiceField("Flight Reason", flightReason, { flightReason = it }, flightReasonOptions, Modifier.weight(1f))
            }

            Text(
                if (timeInUtc) "Times in UTC" else "Local times at each airport",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = depHour,
                    onValueChange = { depHour = it },
                    label = { Text("Dep HH") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = depMin,
                    onValueChange = { depMin = it },
                    label = { Text("Dep MM") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = arrHour,
                    onValueChange = { arrHour = it },
                    label = { Text("Arr HH") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = arrMin,
                    onValueChange = { arrMin = it },
                    label = { Text("Arr MM") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes") },
                modifier = Modifier.fillMaxWidth().height(100.dp),
            )

            if (hasWarnings || confirmed) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = confirmed, onValueChange = { confirmed = it }, role = Role.Checkbox),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = confirmed, onCheckedChange = null)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text("Confirm data is accurate")
                        Text(
                            "Hides this flight's \u26A0\uFE0F warnings. Errors can't be hidden; fix the data instead.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Button(
                onClick = { save() },
                enabled = Csv.extractCode(dep).isNotBlank() && Csv.extractCode(arr).isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (editing == null) "Add Flight" else "Save Changes")
            }
        }
    }
}
