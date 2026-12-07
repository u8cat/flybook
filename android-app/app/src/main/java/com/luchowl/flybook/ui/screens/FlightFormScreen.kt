package com.luchowl.flybook.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.ui.ScreenTopBar
import com.luchowl.flybook.util.Csv
import java.time.ZoneId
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
    onSave: (flight: Flight, connectionChosen: Boolean) -> Unit, // connectionChosen: the user changed "Connection flight"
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
        val stored = editing?.let { f -> FlightTimes.Kind.entries.mapNotNull { FlightTimes.clock(f, it, inUtc) } }
        stored?.firstOrNull { it.utc != inUtc }?.utc ?: inUtc
    }
    // One "HH:MM" text per time, in FlightTimes.Kind order.
    val times = remember {
        mutableStateListOf(*FlightTimes.Kind.entries.map { kind ->
            editing?.let { FlightTimes.clock(it, kind, timeInUtc) }?.let { Format.time(it.hour, it.minute) } ?: ""
        }.toTypedArray())
    }
    var depTerminal by remember { mutableStateOf(editing?.depTerminal ?: "") }
    var depGate by remember { mutableStateOf(editing?.depGate ?: "") }
    var depRunway by remember { mutableStateOf(editing?.depRunway ?: "") }
    var arrTerminal by remember { mutableStateOf(editing?.arrTerminal ?: "") }
    var arrGate by remember { mutableStateOf(editing?.arrGate ?: "") }
    var arrRunway by remember { mutableStateOf(editing?.arrRunway ?: "") }
    var baggageBelt by remember { mutableStateOf(editing?.baggageBelt ?: "") }
    var booking by remember { mutableStateOf(editing?.bookingReference ?: "") }
    var price by remember { mutableStateOf(editing?.price?.let { Format.plainAmount(it) } ?: "") }
    var priceCurrency by remember { mutableStateOf(editing?.priceCurrency ?: "") }
    var purchaseDate by remember { mutableStateOf(editing?.purchaseDate) }
    var cancelled by remember { mutableStateOf(editing?.cancelled ?: false) }
    var grouped by remember { mutableStateOf(editing?.grouped ?: false) }
    var groupedTouched by remember { mutableStateOf(false) }
    var estimated by remember { mutableStateOf(editing?.scheduledEstimated ?: false) }
    // Each time's date as picked (UTC-midnight millis of the date in the zone the times are typed in), in
    // FlightTimes.Kind order, or null: automatic, following the flight date and the other times (FlightTimes.formDates).
    // An existing flight starts with its stored dates, which turn automatic below where the rules give them anyway, so
    // that they move along with later changes.
    val pickedDates = remember {
        mutableStateListOf(*FlightTimes.Kind.entries.map { kind ->
            editing?.let { f -> FlightTimes.clock(f, kind, timeInUtc)?.let { f.flightDate + it.dayShift * DAY_MS } }
        }.toTypedArray())
    }
    var datesChecked by remember { mutableStateOf(editing == null) }
    var divertedTo by remember { mutableStateOf(editing?.divertedTo ?: "") }
    var operatingAirline by remember { mutableStateOf(editing?.let { it.operatingAirlineCode.ifEmpty { it.operatingAirlineName } } ?: "") }
    var operatingNumber by remember { mutableStateOf(editing?.operatingFlightNumber ?: "") }

    val airportOpts = remember(ref) { ref?.let { airportSuggestions(it) } ?: emptyList() }
    val airlineOpts = remember(ref) { ref?.let { airlineSuggestions(it) } ?: emptyList() }
    val planeOpts = remember(ref) { ref?.let { planeSuggestions(it) } ?: emptyList() }

    fun zoneOf(text: String): ZoneId? {
        val code = Csv.extractCode(text).takeIf { it.isNotEmpty() } ?: return null
        return ref?.let { r -> FlightTimes.zoneOf(r.airportOn(code, flightDate) ?: r.airport(code)) }
    }
    val scheduledDeparture = FlightTimes.Kind.SCHEDULED_DEPARTURE.ordinal

    /** Every time's date: as picked, else from the flight date and the other times (null without a time or date). */
    fun datesFor(picked: List<Long?>): List<Long?> {
        val auto = FlightTimes.formDates(flightDate, times.map { parseClock(it) }, picked, timeInUtc, zoneOf(dep), zoneOf(arr))
        return picked.mapIndexed { i, d -> d ?: auto[i] }
    }
    LaunchedEffect(ref) {
        if (!datesChecked && ref != null) {
            for (i in pickedDates.indices) {
                val stored = pickedDates[i] ?: continue
                if (datesFor(pickedDates.toMutableList().also { it[i] = null })[i] == stored) pickedDates[i] = null
            }
            datesChecked = true
        }
    }
    val shownDates = datesFor(pickedDates)
    // The flight date. Typed in UTC with a picked date, the scheduled departure gives it (its local date).
    val shownFlightDate = run {
        val day = pickedDates[scheduledDeparture]
        val clock = parseClock(times[scheduledDeparture])
        val zone = zoneOf(dep)
        if (timeInUtc && day != null && clock != null && zone != null) FlightTimes.localDateMillis(day + clock * 60_000L, zone) else flightDate
    }

    /** A new flight date moves the whole flight: picked dates move along. */
    fun setFlightDate(picked: Long) {
        val delta = picked - shownFlightDate
        for (i in pickedDates.indices) pickedDates[i] = pickedDates[i]?.plus(delta)
        flightDate = picked
    }

    fun showDatePicker(initial: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = initial }
        android.app.DatePickerDialog(
            context,
            { _, y, m, d -> onPicked(utcDateMillis(y, m, d)) },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH),
        ).show()
    }

    /** Picks a time's date. In local time the scheduled departure's date is the flight date itself. */
    fun pickDate(i: Int) = showDatePicker(shownDates[i] ?: shownFlightDate) { picked ->
        if (i == scheduledDeparture && !timeInUtc) setFlightDate(picked) else pickedDates[i] = picked
    }

    fun save() {
        val depCode = Csv.extractCode(dep)
        val arrCode = Csv.extractCode(arr)
        val airlineCode = Csv.extractCode(airline, 2) // airline IATA can be 2 chars (LH, AC, W6)
        val aircraftCode = Csv.extractCode(aircraft, 2)
        if (depCode.isBlank() || arrCode.isBlank()) return
        val paid = Format.parsePrice(price) // the amount, and a currency code if one was typed with it
        // Each time with its date: in UTC an instant now; in local time a local date and time, which the enricher
        // converts with the airport's time zone.
        val clocks = times.map { parseClock(it) } // minutes after midnight, in FlightTimes.Kind order
        fun day(kind: FlightTimes.Kind) = shownDates[kind.ordinal] ?: shownFlightDate
        fun clock(kind: FlightTimes.Kind) = clocks[kind.ordinal]
        fun utc(kind: FlightTimes.Kind) = if (timeInUtc) clock(kind)?.let { day(kind) + it * 60_000L } else null
        fun localWall(kind: FlightTimes.Kind) = if (timeInUtc) null else clock(kind)?.let { FlightTimes.wall(day(kind), it) }
        val localDep = if (timeInUtc) null else clock(FlightTimes.Kind.SCHEDULED_DEPARTURE)
        val localArr = if (timeInUtc) null else clock(FlightTimes.Kind.SCHEDULED_ARRIVAL)
        val operatingCode = Csv.extractCode(operatingAirline, 2)

        val flight = Flight(
            id = editing?.id ?: UUID.randomUUID().toString(),
            flightDate = shownFlightDate,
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
            depHour = localDep?.div(60) ?: -1, // on the flight date
            depMinute = localDep?.rem(60) ?: -1,
            arrHour = localArr?.div(60) ?: -1,
            arrMinute = localArr?.rem(60) ?: -1,
            arrLocalDate = localArr?.let { day(FlightTimes.Kind.SCHEDULED_ARRIVAL) },
            depUtc = utc(FlightTimes.Kind.SCHEDULED_DEPARTURE),
            arrUtc = utc(FlightTimes.Kind.SCHEDULED_ARRIVAL),
            actualDepUtc = utc(FlightTimes.Kind.ACTUAL_DEPARTURE),
            actualArrUtc = utc(FlightTimes.Kind.ACTUAL_ARRIVAL),
            takeoffUtc = utc(FlightTimes.Kind.TAKEOFF),
            landingUtc = utc(FlightTimes.Kind.LANDING),
            actualDepLocal = localWall(FlightTimes.Kind.ACTUAL_DEPARTURE),
            actualArrLocal = localWall(FlightTimes.Kind.ACTUAL_ARRIVAL),
            takeoffLocal = localWall(FlightTimes.Kind.TAKEOFF),
            landingLocal = localWall(FlightTimes.Kind.LANDING),
            depTerminal = depTerminal.trim(),
            depGate = depGate.trim().uppercase(Locale.ROOT),
            depRunway = depRunway.trim().uppercase(Locale.ROOT),
            arrTerminal = arrTerminal.trim(),
            arrGate = arrGate.trim().uppercase(Locale.ROOT),
            arrRunway = arrRunway.trim().uppercase(Locale.ROOT),
            baggageBelt = baggageBelt.trim(),
            bookingReference = booking.trim().uppercase(Locale.ROOT),
            price = paid?.first,
            priceCurrency = if (paid == null) "" else priceCurrency.trim().uppercase(Locale.ROOT).ifEmpty { paid.second },
            purchaseDate = purchaseDate,
            cancelled = cancelled,
            divertedTo = Csv.extractCode(divertedTo).ifEmpty { divertedTo.trim().uppercase(Locale.ROOT) },
            operatingAirlineCode = operatingCode,
            operatingAirlineName = if (operatingCode.isEmpty()) operatingAirline.trim() else "",
            operatingFlightNumber = operatingNumber.trim().uppercase(Locale.ROOT),
            confirmed = confirmed,
            trackDistance = editing?.trackDistance, // the track stays attached
            scheduledEstimated = estimated,
            grouped = grouped,
        )
        onSave(flight, groupedTouched)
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
            DateField(
                "Flight Date",
                shownFlightDate,
                onPick = { showDatePicker(shownFlightDate) { setFlightDate(it) } },
                modifier = Modifier.fillMaxWidth(),
                supporting = "Local date of the scheduled departure, as flight trackers show it",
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
                if (timeInUtc) "Dates and times in UTC" else "Local dates and times at each airport",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "A date follows the flight date and the times before it until you pick one.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (kind in listOf(
                FlightTimes.Kind.SCHEDULED_DEPARTURE, FlightTimes.Kind.SCHEDULED_ARRIVAL, FlightTimes.Kind.ACTUAL_DEPARTURE,
                FlightTimes.Kind.TAKEOFF, FlightTimes.Kind.LANDING, FlightTimes.Kind.ACTUAL_ARRIVAL,
            )) {
                val i = kind.ordinal
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    DateField(
                        kind.label,
                        shownDates[i],
                        onPick = { pickDate(i) },
                        onAutomatic = if (pickedDates[i] != null) ({ pickedDates[i] = null }) else null,
                        modifier = Modifier.weight(1.5f),
                    )
                    TimeField("Time", times[i], { times[i] = it }, Modifier.weight(1f))
                }
                if (kind == FlightTimes.Kind.SCHEDULED_ARRIVAL) {
                    CheckRow("Estimated", estimated, { estimated = it },
                        info = "The scheduled times are estimates, for example for an old flight added from memory.")
                }
            }

            Text("Departure airport", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TerminalField(depTerminal) { depTerminal = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallField("Gate", depGate, { depGate = it }, Modifier.weight(1f))
                SmallField("Runway", depRunway, { depRunway = it }, Modifier.weight(1f))
            }
            Text("Arrival airport", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TerminalField(arrTerminal) { arrTerminal = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallField("Gate", arrGate, { arrGate = it }, Modifier.weight(1f))
                SmallField("Runway", arrRunway, { arrRunway = it }, Modifier.weight(1f))
            }
            SmallField("Baggage belt", baggageBelt, { baggageBelt = it }, Modifier.fillMaxWidth())
            // A connection flight continues the trip of the flight before it, whose price and booking reference
            // cover the whole trip; values it already has are kept (and marked ⚠️).
            CheckRow(
                "Connection flight", grouped, { grouped = it; groupedTouched = true },
                info = "Part of the same trip as the flight before it. The trip's booking reference and price go on its first flight." +
                    if (editing == null) " For a new flight this is ticked automatically if it connects, unless you change it." else "",
            )
            SmallField("Booking ref.", booking, { booking = it }, Modifier.fillMaxWidth(), enabled = !grouped)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text("Price") },
                    singleLine = true,
                    enabled = !grouped,
                    isError = price.isNotBlank() && Format.parsePrice(price) == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = priceCurrency,
                    onValueChange = { priceCurrency = it.uppercase(Locale.ROOT).take(3) },
                    label = { Text("Currency") },
                    placeholder = { Text("e.g. CNY") },
                    singleLine = true,
                    enabled = !grouped,
                    isError = priceCurrency.isNotBlank() && !priceCurrency.matches(Regex("[A-Z]{3}")),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.weight(1f),
                )
            }
            DateField(
                "Purchase date",
                purchaseDate,
                onPick = { showDatePicker(purchaseDate ?: shownFlightDate) { purchaseDate = it } },
                modifier = Modifier.fillMaxWidth(),
                onAutomatic = purchaseDate?.let { { purchaseDate = null } },
                clearDescription = "Clear the purchase date",
                supporting = "When the ticket was bought",
                enabled = !grouped,
            )

            AutoCompleteField("Operating airline (codeshare)", operatingAirline, { operatingAirline = it }, airlineOpts)
            SmallField("Operating flight number", operatingNumber, { operatingNumber = it }, Modifier.fillMaxWidth())

            CheckRow("Cancelled", cancelled, { cancelled = it },
                info = "Cancelled flights stay in your list but are left out of statistics and the map.")
            AutoCompleteField("Diverted to", divertedTo, { divertedTo = it }, airportOpts)

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes") },
                modifier = Modifier.fillMaxWidth().height(100.dp),
            )

            if (hasWarnings || confirmed) {
                CheckRow("Confirm data is accurate", confirmed, { confirmed = it },
                    info = "Hides this flight's \u26A0\uFE0F warnings. Errors can't be hidden; fix the data instead.")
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

/** "10:55", "1055", "955", "10.55" or "10h55" as minutes after midnight; null when empty or not a time. */
internal fun parseClock(text: String): Int? {
    val m = Regex("""^\s*(\d{1,2})\s*[:.h]?\s*(\d{2})\s*$""").find(text) ?: return null
    val h = m.groupValues[1].toInt()
    val min = m.groupValues[2].toInt()
    return if (h in 0..23 && min in 0..59) h * 60 + min else null
}

/** A time typed as "HH:MM" (or "HHMM"); flagged when it isn't a valid time. */
@Composable
private fun TimeField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text("HH:MM") },
        singleLine = true,
        isError = value.isNotBlank() && parseClock(value) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

/**
 * A date ("2026-12-05"), picked by tapping the field. [onAutomatic], when given, shows a button that lets the date
 * follow the other times again.
 */
@Composable
private fun DateField(
    label: String,
    date: Long?,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
    onAutomatic: (() -> Unit)? = null,
    supporting: String? = null,
    clearDescription: String = "Date from the other times",
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    LaunchedEffect(interaction, enabled) {
        interaction.interactions.collect { if (it is PressInteraction.Release && enabled) onPick() }
    }
    OutlinedTextField(
        value = date?.let { Format.iso(it) }.orEmpty(),
        onValueChange = {},
        readOnly = true,
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        supportingText = supporting?.let { { Text(it) } },
        trailingIcon = {
            if (onAutomatic != null) {
                IconButton(onClick = onAutomatic, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Close, contentDescription = clearDescription)
                }
            } else {
                Icon(Icons.Default.DateRange, contentDescription = null)
            }
        },
        interactionSource = interaction,
        modifier = modifier,
    )
}

/** A checkbox with its label; the (i) button next to it explains it in a dialog. */
@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, info: String) {
    var showInfo by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).toggleable(value = checked, onValueChange = onChange, role = Role.Checkbox),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null)
            Text(label, modifier = Modifier.padding(start = 8.dp))
        }
        IconButton(onClick = { showInfo = true }) {
            Icon(Icons.Outlined.Info, contentDescription = "About \"$label\"", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(label) },
            text = { Text(info) },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text("OK") } },
        )
    }
}

@Composable
private fun SmallField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, enabled = enabled, modifier = modifier)
}

/**
 * A terminal: a number or letter ("4", "B", shown as "Terminal 4") or a name of its own, shown as typed ("Evans
 * Terminal", "T2"). Full width, as such names are long.
 */
@Composable
private fun TerminalField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Terminal") },
        placeholder = { Text("e.g. 4, B, T2 or Evans Terminal") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = Modifier.fillMaxWidth(),
    )
}

private const val DAY_MS = 86_400_000L
