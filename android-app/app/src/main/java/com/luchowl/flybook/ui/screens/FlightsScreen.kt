package com.luchowl.flybook.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.luchowl.flybook.util.FlightMerge
import com.luchowl.flybook.util.OpenStreetMap
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import com.luchowl.flybook.util.Tracks
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.FlightTrack
import android.provider.OpenableColumns
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import com.luchowl.flybook.R
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.ui.FlybookViewModel
import com.luchowl.flybook.ui.PanelCard
import com.luchowl.flybook.ui.ScreenTopBar
import com.luchowl.flybook.ui.SectionHeader
import com.luchowl.flybook.ui.TagChip
import com.luchowl.flybook.ui.YearChip
import com.luchowl.flybook.util.Connections
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.Stats
import com.luchowl.flybook.util.Units

private val sortOptions = listOf(
    "date" to "Date",
    "aircraft" to "Aircraft",
    "airline" to "Airline",
    "distance" to "Distance",
    "duration" to "Duration",
)

private fun sortedAndFiltered(flights: List<Flight>, sortKey: String, selectedYear: Int): List<Flight> {
    val filtered = if (selectedYear == 0) flights
    else flights.filter { Format.year(it.flightDate) == selectedYear }
    return when (sortKey) {
        "aircraft" -> filtered.sortedBy { it.aircraftName.ifEmpty { it.aircraftType }.lowercase() }
        "airline" -> filtered.sortedBy { it.airlineName.ifEmpty { it.airlineIata }.lowercase() }
        "distance" -> filtered.sortedByDescending { it.distance }
        "duration" -> filtered.sortedByDescending { it.durationMinutes }
        else -> filtered.sortedByDescending { it.flightDate }
    }
}

private fun matchesQuery(f: Flight, query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    fun m(vararg fields: String) = fields.any { it.contains(q, ignoreCase = true) }
    return m(
        f.registration,
        f.airlineName, f.airlineIata, f.airlineIcao,
        f.departureIata, f.departureIcao, f.departureName, f.departureCity, f.departureCountry,
        f.arrivalIata, f.arrivalIcao, f.arrivalName, f.arrivalCity, f.arrivalCountry,
        f.aircraftName, f.aircraftType,
        f.flightNumber,
        f.seatNumber,
    )
}

private data class FlightRowModel(
    val flight: Flight,
    val marker: Connections.Level?, // error, ⚠️ or none (see Connections.marker)
    val status: String, // "Cancelled", "Diverted to XXX" or ""
    val depCode: String,
    val arrCode: String,
    val dateStr: String,
    val subtitle: String,
    val aircraft: String,
    val registration: String,
    val timeStr: String,
    val distanceStr: String,
    val durationStr: String,
)

private fun buildFlightRowModel(f: Flight, issues: List<Connections.Issue>?): FlightRowModel {
    val aircraft = f.aircraftName.ifEmpty { f.aircraftType }
    val subtitle = buildString {
        if (f.airlineName.isNotEmpty() || f.airlineIata.isNotEmpty()) {
            append("· ").append(f.airlineName.ifEmpty { f.airlineIata })
            if (f.flightNumber.isNotEmpty()) append(" ").append(f.flightNumber)
        }
    }
    return FlightRowModel(
        flight = f,
        marker = Connections.marker(f, issues),
        status = statusText(f),
        depCode = Format.code(f.departureIata, f.departureIcao),
        arrCode = Format.code(f.arrivalIata, f.arrivalIcao),
        dateStr = Format.date(f.flightDate),
        subtitle = subtitle,
        aircraft = aircraft,
        registration = f.registration,
        timeStr = Format.departureShort(f),
        distanceStr = Format.distance(f.distance),
        durationStr = Format.flightDuration(f),
    )
}

@Composable
private fun FlightRow(model: FlightRowModel, onClick: () -> Unit, onDelete: () -> Unit) {
    PanelCard(
        onClick = onClick,
        contentPadding = PaddingValues(0.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(
                        MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                    )
            )
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        model.depCode,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text("  →  ", style = MaterialTheme.typography.titleMedium)
                    Text(
                        model.arrCode,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    model.marker?.let {
                        Spacer(Modifier.width(8.dp))
                        IssueMarker(it)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        model.dateStr,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (model.subtitle.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            model.subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (model.status.isNotEmpty() || model.aircraft.isNotEmpty() || model.registration.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (model.status.isNotEmpty()) {
                            TagChip(model.status, MaterialTheme.colorScheme.error)
                        }
                        if (model.aircraft.isNotEmpty()) {
                            TagChip(model.aircraft, MaterialTheme.colorScheme.tertiary)
                        }
                        if (model.registration.isNotEmpty()) {
                            TagChip(model.registration, MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(model.timeStr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(model.distanceStr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(model.durationStr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            modifier = Modifier.width(120.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun FlightDetailScreen(
    flight: Flight,
    onBack: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    issues: List<Connections.Issue> = emptyList(),
    track: FlightTrack? = null,
    onAttachTrack: (() -> Unit)? = null,
    onRemoveTrack: (() -> Unit)? = null,
    milestones: List<String> = emptyList(),
) {
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "Flight Details",
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (onEdit != null) {
                        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
                    }
                    if (onDelete != null) {
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error) }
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
        ) {
            // Route header
            PanelCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Format.code(flight.departureIata, flight.departureIcao),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("  →  ", style = MaterialTheme.typography.titleLarge)
                        Text(
                            Format.code(flight.arrivalIata, flight.arrivalIcao),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        buildString {
                            append(Format.date(flight.flightDate))
                            if (flight.airlineName.isNotEmpty() || flight.airlineIata.isNotEmpty()) {
                                append(" · ").append(flight.airlineName.ifEmpty { flight.airlineIata })
                            }
                            if (flight.flightNumber.isNotEmpty()) append(" · ").append(flight.flightNumber)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (issues.isNotEmpty()) {
                PanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        issues.forEach { issue ->
                            Row(verticalAlignment = Alignment.Top) {
                                IssueMarker(issue.level, Modifier.padding(top = 1.dp), size = 16.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(issueText(issue), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (flight.confirmed && issues.any { it.level == Connections.Level.WARNING }) {
                            Text(
                                "You confirmed this flight's data is accurate, so My Flights doesn't show its \u26A0\uFE0F.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // Departure / Arrival
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader("Route")
                    Spacer(Modifier.height(2.dp))
                    Text("DEPARTURE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        buildString {
                            append(flight.departureName.ifEmpty { Format.code(flight.departureIata, flight.departureIcao) })
                            if (flight.departureCity.isNotEmpty()) append(", ").append(flight.departureCity)
                            if (flight.departureCountry.isNotEmpty()) append(", ").append(flight.departureCountry)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "${Format.code(flight.departureIata, flight.departureIcao)}${if (flight.departureIcao.isNotEmpty()) " / ${flight.departureIcao}" else ""} · ${Format.departureShort(flight)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    airportInfo("Terminal" to flight.depTerminal, "Gate" to flight.depGate, "Runway" to flight.depRunway)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Text("ARRIVAL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        buildString {
                            append(flight.arrivalName.ifEmpty { Format.code(flight.arrivalIata, flight.arrivalIcao) })
                            if (flight.arrivalCity.isNotEmpty()) append(", ").append(flight.arrivalCity)
                            if (flight.arrivalCountry.isNotEmpty()) append(", ").append(flight.arrivalCountry)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "${Format.code(flight.arrivalIata, flight.arrivalIcao)}${if (flight.arrivalIcao.isNotEmpty()) " / ${flight.arrivalIcao}" else ""} · ${Format.arrivalShort(flight)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    airportInfo(
                        "Terminal" to flight.arrTerminal, "Gate" to flight.arrGate, "Runway" to flight.arrRunway,
                        "Belt" to flight.baggageBelt,
                    )?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Details
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Details")
                    Spacer(Modifier.height(2.dp))
                    DetailRow("Status", statusText(flight))
                    if (flight.grouped) DetailRow("Trip", "Connection flight: continues the trip of the flight before it")
                    DetailRow("Airline", flight.airlineName.ifEmpty { flight.airlineIata })
                    DetailRow("Flight No.", flight.flightNumber)
                    DetailRow(
                        "Operated by",
                        listOf(flight.operatingAirlineName.ifEmpty { flight.operatingAirlineCode }, flight.operatingFlightNumber)
                            .filter { it.isNotBlank() }.joinToString(" "),
                    )
                    DetailRow("Aircraft", flight.aircraftName.ifEmpty { flight.aircraftType })
                    DetailRow("Registration", flight.registration)
                    DetailRow("Flight date", Format.date(flight.flightDate))
                    TimeRow("Scheduled dep.", flight, FlightTimes.Kind.SCHEDULED_DEPARTURE)
                    TimeRow("Actual dep.", flight, FlightTimes.Kind.ACTUAL_DEPARTURE, FlightTimes.delayMinutes(flight, departure = true))
                    TimeRow("Takeoff", flight, FlightTimes.Kind.TAKEOFF)
                    TimeRow("Landing", flight, FlightTimes.Kind.LANDING)
                    TimeRow("Scheduled arr.", flight, FlightTimes.Kind.SCHEDULED_ARRIVAL)
                    TimeRow("Actual arr.", flight, FlightTimes.Kind.ACTUAL_ARRIVAL, FlightTimes.delayMinutes(flight, departure = false))
                    FlightTimes.span(flight.actualDepUtc, flight.takeoffUtc)?.let { DetailRow("Taxi out", Format.duration(it)) }
                    FlightTimes.span(flight.takeoffUtc, flight.landingUtc)?.let { DetailRow("Air time", Format.duration(it)) }
                    FlightTimes.span(flight.landingUtc, flight.actualArrUtc)?.let { DetailRow("Taxi in", Format.duration(it)) }
                    DetailRow("Duration", Format.flightDuration(flight))
                    DetailRow("Distance", Format.distance(flight.distance) + if (flight.trackDistance != null) " (track)" else "")
                    DetailRow("Seat", flight.seatNumber)
                    DetailRow("Seat Type", flight.seatType)
                    DetailRow("Class", flight.cabinClass)
                    DetailRow("Reason", flight.flightReason)
                    DetailRow("Booking ref.", flight.bookingReference)
                    DetailRow("Price", Format.price(flight))
                    DetailRow("Purchased", flight.purchaseDate?.let { Format.date(it) }.orEmpty())
                    if (flight.notes.isNotBlank()) {
                        DetailRow("Notes", flight.notes)
                    }
                    DetailRow("Milestones", milestones.joinToString("\n"))
                }
            }

            if (onAttachTrack != null) {
                Spacer(Modifier.height(12.dp))
                PanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader("Track")
                        val points = remember(track) { track?.let { Tracks.decode(it.points).size } ?: 0 }
                        Text(
                            if (track == null) "Attach a GPX or KML recording of this flight; its length becomes the flight's distance."
                            else "${track.name} · $points points · ${Format.distance(flight.trackDistance ?: 0.0)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onAttachTrack) { Text(if (track == null) "Attach GPX/KML" else "Replace") }
                            if (track != null && onRemoveTrack != null) {
                                OutlinedButton(onClick = onRemoveTrack) { Text("Remove") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FlightsScreen(vm: FlybookViewModel = viewModel()) {
    val flights by vm.flights.collectAsStateWithLifecycle()
    val ref by vm.refData.collectAsStateWithLifecycle()
    val issues by vm.flightIssues.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Flight?>(null) }
    var detail by remember { mutableStateOf<Flight?>(null) }
    var sortKey by remember { mutableStateOf("date") }
    var selectedYear by remember { mutableIntStateOf(0) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchVisible by remember { mutableStateOf(true) }
    var searchFocused by remember { mutableStateOf(false) }

    val now by vm.now.collectAsStateWithLifecycle()
    val milestones by vm.milestones.collectAsStateWithLifecycle()
    val years = remember(flights) { Stats.years(flights) }
    val display = remember(flights, sortKey, selectedYear, query) {
        sortedAndFiltered(flights, sortKey, selectedYear).filter { matchesQuery(it, query) }
    }
    // Upcoming flights (not yet left) are listed first and apart, soonest first when sorted by date.
    val (upcoming, past) = remember(display, now, sortKey) {
        display.partition { !FlightTimes.departedBy(it, now) }.let { (u, p) -> (if (sortKey == "date") u.reversed() else u) to p }
    }
    val upcomingModels = remember(upcoming, issues, Units.distance, Units.time) { upcoming.map { buildFlightRowModel(it, issues[it.id]) } }
    val displayModels = remember(past, issues, Units.distance, Units.time) { past.map { buildFlightRowModel(it, issues[it.id]) } }
    val listState = rememberLazyListState()
    val searchScrollThreshold = with(LocalDensity.current) { 12.dp.toPx() }
    val keepSearchVisible = searchFocused || query.isNotEmpty()
    val searchScrollConnection = remember(searchScrollThreshold, keepSearchVisible) {
        object : NestedScrollConnection {
            private var accumulatedScroll = 0f

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (keepSearchVisible) return Offset.Zero

                val delta = if (searchVisible) consumed.y else consumed.y + available.y
                if (delta == 0f) return Offset.Zero

                if (accumulatedScroll != 0f && (delta > 0f) != (accumulatedScroll > 0f)) {
                    accumulatedScroll = 0f
                }
                accumulatedScroll += delta

                if (accumulatedScroll <= -searchScrollThreshold && searchVisible) {
                    searchVisible = false
                    accumulatedScroll = 0f
                } else if (accumulatedScroll >= searchScrollThreshold && !searchVisible) {
                    searchVisible = true
                    accumulatedScroll = 0f
                }
                return Offset.Zero
            }
        }
    }

    // Jump to the top so the new order is immediately visible
    LaunchedEffect(sortKey, selectedYear, query, flights) {
        listState.scrollToItem(0)
        searchVisible = true
    }

    LaunchedEffect(keepSearchVisible) {
        if (keepSearchVisible) searchVisible = true
    }

    // System back gesture behaves like the in-app back arrow.
    BackHandler(enabled = showForm || detail != null) {
        if (showForm) {
            showForm = false
            editing = null
        } else {
            detail = null
        }
    }

    if (showForm) {
        FlightFormScreen(
            ref = ref,
            editing = editing,
            hasWarnings = issues[editing?.id].orEmpty().any { it.level == Connections.Level.WARNING },
            onSave = { f, connectionChosen ->
                if (editing == null) vm.addFlight(f, connectionChosen) else vm.updateFlight(f)
                showForm = false
                editing = null
                detail = null
            },
            onCancel = {
                showForm = false
                editing = null
            },
        )
        return
    }

    detail?.let { shown ->
        val flight = flights.find { it.id == shown.id } ?: shown // stays current after an edit or a track change
        var track by remember(flight.id) { mutableStateOf<FlightTrack?>(null) }
        LaunchedEffect(flight.id, flight.trackDistance) { track = vm.track(flight.id) }
        var trackResult by remember(flight.id) { mutableStateOf<FlybookViewModel.TrackResult?>(null) }
        var trackReview by remember(flight.id) { mutableStateOf<FlightMerge.Conflict?>(null) }
        fun attach(name: String, text: String) {
            scope.launch {
                val result = vm.attachTrack(flight.id, name, text, online = OpenStreetMap.allowed)
                trackReview = result.review // values that differ from the user's: decide them first
                trackResult = result
            }
        }
        // The track disagrees with values already in the flight: compare and choose, field by field.
        BackHandler(enabled = trackReview != null) { trackReview = null }
        trackReview?.let { review ->
            ConflictScreen(
                conflict = review,
                otherLabel = "From track",
                onSave = { keys ->
                    vm.resolveConflict(review, keys)
                    trackReview = null
                },
                onCancel = { trackReview = null },
            )
            return
        }
        val trackPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val (name, text) = withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "track"
                    name to context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
                attach(name, text)
            }
        }
        trackResult?.let { r ->
            AlertDialog(
                onDismissRequest = { trackResult = null },
                title = { Text(if (r.points == 0) "No track found" else "Track attached") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (r.points == 0) {
                            Text("The file has no GPX or KML track points.")
                        } else {
                            Text("${r.points} points. The track's length is now the flight's distance.")
                            if (r.filled.isNotEmpty()) {
                                Text("Filled in from the track", style = MaterialTheme.typography.labelLarge)
                                r.filled.forEach { (label, value) -> Text("$label: $value", style = MaterialTheme.typography.bodySmall) }
                            }
                            if (r.review != null) {
                                Text(
                                    "Values that differed from yours: " + r.review.fields.joinToString { it.label.lowercase() } + ".",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            r.notes.forEach {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { trackResult = null }) { Text("OK") } },
            )
        }
        FlightDetailScreen(
            flight = flight,
            issues = issues[flight.id].orEmpty(),
            milestones = milestones.filter { it.flight.id == flight.id }.map { it.text },
            track = track,
            onAttachTrack = { trackPicker.launch("*/*") },
            onRemoveTrack = { vm.removeTrack(flight.id) },
            onBack = { detail = null },
            onEdit = {
                editing = flight
                showForm = true
            },
            onDelete = {
                vm.deleteFlight(flight.id)
                detail = null
            },
        )
        return
    }

    Scaffold(
        topBar = { ScreenTopBar(title = "My Flights") },
        contentWindowInsets = WindowInsets(0),
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = null
                detail = null
                showForm = true
            }) {
                Icon(Icons.Default.Add, contentDescription = "Add flight")
            }
        },
    ) { pad ->
        if (flights.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.FlightTakeoff, contentDescription = null, modifier = Modifier.height(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("No flights yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Tap + to add your first flight", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(pad)) {
                AnimatedVisibility(
                    visible = searchVisible || keepSearchVisible,
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search reg, airline, airport…") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear") }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .onFocusChanged {
                                searchFocused = it.isFocused
                                if (it.isFocused) searchVisible = true
                            },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box {
                        YearChip(
                            label = "Sort: ${sortOptions.first { it.first == sortKey }.second}",
                            selected = false,
                            onClick = { sortMenuOpen = true },
                        )
                        DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                            sortOptions.forEach { (key, label) ->
                                DropdownMenuItem(
                                    text = { Text(if (key == sortKey) "✓ $label" else label) },
                                    onClick = {
                                        sortKey = key
                                        sortMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                    if (years.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(0) + years) { y ->
                                YearChip(if (y == 0) "All" else "$y", selected = selectedYear == y, onClick = { selectedYear = y })
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                Text(
                    "${display.size} of ${flights.size} flights",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )

                if (display.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "No matches for \"${query.trim()}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(searchScrollConnection),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 90.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (upcomingModels.isNotEmpty()) {
                            item(key = "header-upcoming", contentType = "header") { ListSectionHeader("Upcoming · ${upcomingModels.size}") }
                            items(upcomingModels, key = { it.flight.id }, contentType = { "flight" }) { model ->
                                FlightRow(
                                    model = model,
                                    onClick = { detail = model.flight },
                                    onDelete = { vm.deleteFlight(model.flight.id) },
                                )
                            }
                            if (displayModels.isNotEmpty()) {
                                item(key = "header-past", contentType = "header") { ListSectionHeader("Past · ${displayModels.size}") }
                            }
                        }
                        items(displayModels, key = { it.flight.id }, contentType = { "flight" }) { model ->
                            FlightRow(
                                model = model,
                                onClick = { detail = model.flight },
                                onDelete = { vm.deleteFlight(model.flight.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "Upcoming · 3" / "Past · 72" above the parts of the flight list. */
@Composable
private fun ListSectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
    )
}

/** The error marker (red circle with a white cross) or ⚠️. */
@Composable
internal fun IssueMarker(level: Connections.Level, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    if (level == Connections.Level.ERROR) {
        Icon(painterResource(R.drawable.ic_error_marker), contentDescription = "Error", tint = Color.Unspecified, modifier = modifier.size(size))
    } else {
        Text("\u26A0\uFE0F", modifier = modifier, fontSize = (size.value * 0.8f).sp)
    }
}

/** One line about a flight problem, e.g. "Overlaps with Dec 24, 2023 · DL388 PVG → DTW." */
internal fun issueText(i: Connections.Issue): String {
    val gap = if (i.gapMinutes <= 0) "no time" else Format.duration(i.gapMinutes.toInt())
    val speed = Format.speed(i.kmh)
    val other = i.other?.let { (if (i.otherIsEarlier) "after " else "before ") + flightLabel(it) }.orEmpty()
    val text = when (i.kind) {
        Connections.Kind.FLIGHT_SPEED ->
            if (i.gapMinutes <= 0) "Arrives no later than it departs."
            else "Averages $speed: ${Format.distance(i.distanceKm)} in $gap."
        Connections.Kind.OVERLAP -> "Overlaps with ${i.other?.let(::flightLabel).orEmpty()}."
        Connections.Kind.TOO_FAST ->
            "Connection $other: ${Format.distance(i.distanceKm)} from ${i.from} to ${i.to} in $gap would need $speed."
        Connections.Kind.TOO_SHORT ->
            if (i.distanceKm <= 0) "Only $gap to connect at ${i.from} ($other); allow at least ${Format.duration(i.neededMinutes)}."
            else "Only $gap to get from ${i.from} to ${i.to} (${Format.distance(i.distanceKm)}, $other); with check-in it takes about ${Format.duration(i.neededMinutes)}."
        Connections.Kind.TRIP_PAYMENT ->
            "A connection flight with its own price or booking reference: these belong to the trip's first flight."
        Connections.Kind.TRIP_BREAK ->
            if (i.other == null) "Marked as a connection flight, but there is no flight before it."
            else "Marked as a connection flight, but the flight before it (${flightLabel(i.other)}) lands at ${i.from}, not ${i.to}."
    }
    return text
}

/** "Cancelled", "Diverted to MAN", or "". */
internal fun statusText(f: Flight): String = when {
    f.cancelled -> "Cancelled"
    f.divertedTo.isNotEmpty() -> "Diverted to ${f.divertedTo}"
    else -> ""
}

/** "Terminal 1 · Gate A12 · Runway 27L" (or "Evans Terminal · Gate D10"), or null when none is known. */
private fun airportInfo(vararg parts: Pair<String, String>): String? =
    parts.filter { it.second.isNotBlank() }.joinToString(" · ") { Format.labelled(it.first, it.second) }.ifEmpty { null }

/** One of the flight's times, with how late or early it was when [delay] is given; nothing when unknown. */
@Composable
private fun TimeRow(label: String, flight: Flight, kind: FlightTimes.Kind, delay: Int? = null) {
    val text = Format.timeDetail(flight, kind)
    if (text == "—") return
    DetailRow(label, if (delay != null) "$text · ${Format.delay(delay)}" else text)
}
