package com.luchowl.flybook.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AirlineSeatReclineExtra
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.ui.FlybookViewModel
import com.luchowl.flybook.ui.PanelCard
import com.luchowl.flybook.ui.ScreenTopBar
import com.luchowl.flybook.ui.SectionHeader
import com.luchowl.flybook.ui.StatTile
import com.luchowl.flybook.ui.TagChip
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.Stats
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.luchowl.flybook.data.TaxiTimes
import com.luchowl.flybook.ui.YearChip
import com.luchowl.flybook.util.ExchangeRates
import com.luchowl.flybook.util.Money
import com.luchowl.flybook.util.Online
import com.luchowl.flybook.util.Records
import com.luchowl.flybook.util.TimeStats
import com.luchowl.flybook.util.Units

@Composable
private fun RankingRow(rank: Int, name: String, value: String, highlight: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$rank",
            modifier = Modifier.width(26.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (highlight) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun RankingPanel(
    title: String,
    items: List<Stats.Ranked>,
    byDistance: Boolean = false,
    max: Int = 6,
    onItemClick: ((Stats.Ranked) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    var showAll by remember { mutableStateOf(false) }
    val visible = if (showAll) items else items.take(max)
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            SectionHeader(title) {
                if (items.size > max) {
                    TextButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "Show less" else "See all (${items.size})")
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            visible.forEachIndexed { i, it ->
                RankingRow(i + 1, it.label, if (byDistance) Format.distance(it.distanceKm) else "${it.count}", highlight = i == 0,
                    onClick = onItemClick?.let { click -> { click(it) } })
            }
        }
    }
}

@Composable
private fun HighlightTile(
    icon: ImageVector,
    name: String,
    subtitle: String,
    tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = 0.12f))
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.width(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
            }
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CompactFlightRow(flight: Flight, onClick: () -> Unit) {
    PanelCard(onClick = onClick, contentPadding = PaddingValues(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        Format.code(flight.departureIata, flight.departureIcao),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(" → ", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        Format.code(flight.arrivalIata, flight.arrivalIcao),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Text(
                    buildString {
                        append(Format.date(flight.flightDate))
                        if (flight.airlineName.isNotEmpty() || flight.airlineIata.isNotEmpty()) {
                            append(" · ").append(flight.airlineName.ifEmpty { flight.airlineIata })
                        }
                        if (flight.flightNumber.isNotEmpty()) append(" · ").append(flight.flightNumber)
                        if (flight.registration.isNotEmpty()) append(" · ").append(flight.registration)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Format.distance(flight.distance), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                Text(Format.duration(flight.durationMinutes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RankingDetailScreen(
    title: String,
    flights: List<Flight>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onBack: () -> Unit,
    onFlightClick: (Flight) -> Unit,
) {
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = title,
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        if (flights.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text("No flights", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(pad)) {
                Text(
                    "${flights.size} flight${if (flights.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(flights, key = { it.id }) { f -> CompactFlightRow(f, onClick = { onFlightClick(f) }) }
                }
            }
        }
    }
}

/** What the flights cost: totals per currency and, with a currency chosen, converted totals and averages. */
@Composable
private fun SpendingPanel(spend: Money.Spend) {
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("Spending")
            for ((code, sum) in spend.byCurrency) InfoRow(if (code == "?") "No currency given" else code, Format.money(sum, if (code == "?") "" else code))
            if (spend.total != null) {
                val unit = Units.distance
                InfoRow("Total in ${spend.target}", Format.money(spend.total, spend.target))
                spend.perTrip?.let { InfoRow("Per trip", Format.money(it, spend.target)) }
                spend.perKm?.let { InfoRow("Per ${unit.short}", Format.money(it / unit.perKm, spend.target, decimals = 2)) }
            }
            FinePrint(buildString {
                append("${spend.trips} trip${if (spend.trips == 1) "" else "s"} with a price.")
                if (spend.converted) append(" Other currencies are converted at the exchange rate of when the ticket was bought, or of the flight date.")
                if (spend.unconverted.isNotEmpty()) {
                    append(" No exchange rate for ${spend.unconverted.joinToString()}.")
                    if (!Online.isOn(Online.Service.EXCHANGE_RATES)) append(" Turn on Exchange rates in Settings → Online services.")
                }
                if (spend.target.isEmpty()) append(" Choose a currency in Settings → Units to see totals in it.")
            })
        }
    }
}

/** Average delay per airline, route or airport, worst first. */
@Composable
private fun DelayGroupPanel(title: String, groups: List<TimeStats.DelayGroup>, onClick: (TimeStats.DelayGroup) -> Unit) {
    if (groups.size < 2) return
    var showAll by remember { mutableStateOf(false) }
    val visible = if (showAll) groups else groups.take(5)
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(title) {
                if (groups.size > 5) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "See all (${groups.size})") }
            }
            for (g in visible) {
                InfoRow(
                    g.label,
                    Format.duration(g.delays.averageLateMinutes.toInt()).let { if (it == "—") "0m" else it } + " avg",
                    note = "${g.delays.count} flight${if (g.delays.count == 1) "" else "s"} · ${Format.percent(g.delays.onTimeShare)} on time · " +
                        Format.longDuration(g.delays.totalLateMinutes.toLong()).let { if (it == "—") "0m" else it } + " in all",
                    onClick = { onClick(g) },
                )
            }
        }
    }
}

@Composable
private fun RecordsPanel(r: Records.All, onFlightClick: (Flight) -> Unit) {
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("Records")
            fun click(f: Flight): () -> Unit = { onFlightClick(f) }
            r.longestDistance?.let { InfoRow("Longest flight", Format.distance(it.value), flightLabel(it.flight), click(it.flight)) }
            r.shortestDistance?.let { InfoRow("Shortest flight", Format.distance(it.value), flightLabel(it.flight), click(it.flight)) }
            r.longestTime?.let { InfoRow("Longest in time", Format.duration(it.value.toInt()), flightLabel(it.flight), click(it.flight)) }
            r.shortestTime?.let { InfoRow("Shortest in time", Format.duration(it.value.toInt()), flightLabel(it.flight), click(it.flight)) }
            r.fastest?.let { InfoRow("Fastest", Format.speed(it.value), flightLabel(it.flight), click(it.flight)) }
            r.slowest?.let { InfoRow("Slowest", Format.speed(it.value), flightLabel(it.flight), click(it.flight)) }
            r.northernmost?.let { a ->
                InfoRow("Northernmost airport", "${Format.code(a.airport.iata, a.airport.icao)} · ${latitude(a.airport.lat)}", a.airport.city.ifEmpty { a.airport.name }, click(a.flight))
            }
            r.southernmost?.let { a ->
                InfoRow("Southernmost airport", "${Format.code(a.airport.iata, a.airport.icao)} · ${latitude(a.airport.lat)}", a.airport.city.ifEmpty { a.airport.name }, click(a.flight))
            }
            r.mostTimeZones?.let {
                val h = it.value
                InfoRow("Most time zones crossed", if (h % 1.0 == 0.0) "${h.toInt()} h" else "%.1f h".format(java.util.Locale.getDefault(), h),
                    flightLabel(it.flight), click(it.flight))
            }
        }
    }
}

private fun latitude(lat: Double): String = "%.1f° %s".format(java.util.Locale.getDefault(), kotlin.math.abs(lat), if (lat >= 0) "N" else "S")

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

@Composable
fun StatsScreen(vm: FlybookViewModel = viewModel()) {
    val taken by vm.pastFlights.collectAsStateWithLifecycle() // flights that have left, not cancelled
    val ref by vm.refData.collectAsStateWithLifecycle()
    val issues by vm.flightIssues.collectAsStateWithLifecycle()
    val milestones by vm.milestones.collectAsStateWithLifecycle()
    var year by rememberSaveable { mutableIntStateOf(0) } // 0 = all years
    var byDistance by rememberSaveable { mutableStateOf(false) }
    val years = remember(taken) { Stats.years(taken) }
    val flights = remember(taken, year) { if (year == 0) taken else Stats.flightsForYear(taken, year) }
    val ratesOn = Online.isOn(Online.Service.EXCHANGE_RATES)
    LaunchedEffect(Units.currency, ratesOn) { vm.refreshExchangeRatesIfNeeded() }
    val taxi = ref?.taxiTimes ?: TaxiTimes()

    val aircraft = remember(flights) { Stats.topAircraft(flights) }
    val airlines = remember(flights) { Stats.topAirlines(flights) }
    val routes = remember(flights) { Stats.topRoutes(flights) }
    val airports = remember(flights) { Stats.topAirports(flights) }
    val registrations = remember(flights) { Stats.topRegistrations(flights) }
    val countries = remember(flights) { Stats.topCountries(flights) }
    val early = remember(flights) { Stats.earlyFlightList(flights) }
    val night = remember(flights) { Stats.nightFlightList(flights) }
    val wideBody = remember(flights) { Stats.wideBodyFlights(flights) }
    val avgDistance = remember(flights) { Stats.averageDistance(flights) }
    val busiestYear = remember(flights) { Stats.busiestYear(flights) }
    val delays = remember(flights, taxi) { TimeStats.delays(flights, taxi) }
    val air = remember(flights, taxi) { TimeStats.airTotal(flights, taxi) }
    val records = remember(flights, ref) { Records.of(flights, ref) }
    val seatPositions = remember(flights) { Stats.seatPositions(flights) }
    val classes = remember(flights) { Stats.cabinClasses(flights) }
    val reasons = remember(flights) { Stats.reasons(flights) }
    val scopes = remember(flights, ref) { Stats.scopes(flights, ref) }
    val continents = remember(flights, ref) { Stats.continents(flights, ref) }
    val spend = remember(flights, Units.currency, ExchangeRates.current) { Money.spend(flights, Units.currency, ExchangeRates.current) }

    var detail by remember { mutableStateOf<Pair<String, List<Flight>>?>(null) }
    var flightDetail by remember { mutableStateOf<Flight?>(null) }
    val rankingListState = rememberLazyListState()
    val scrollState = rememberScrollState()

    // System back gesture behaves like the in-app back arrow.
    BackHandler(enabled = flightDetail != null || detail != null) {
        if (flightDetail != null) flightDetail = null else detail = null
    }

    flightDetail?.let { f ->
        FlightDetailScreen(
            flight = f,
            issues = issues[f.id].orEmpty(),
            milestones = milestones.filter { it.flight.id == f.id }.map { it.text },
            onBack = { flightDetail = null },
            onDelete = {
                vm.deleteFlight(f.id)
                flightDetail = null
            },
        )
        return
    }

    detail?.let { (title, list) ->
        RankingDetailScreen(title, list, rankingListState, onBack = { detail = null }, onFlightClick = { flightDetail = it })
        return
    }

    fun ranked(items: List<Stats.Ranked>) = if (byDistance) items.sortedByDescending { it.distanceKm } else items

    Scaffold(
        topBar = { ScreenTopBar(title = "Stats") },
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (taken.isEmpty()) {
                Text("Flights you have taken show up here once they have left.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            if (years.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(0) + years) { y -> YearChip(if (y == 0) "All years" else "$y", selected = year == y, onClick = { year = y }) }
                }
            }

            // Most-flown highlights (tap to drill in)
            val topAircraft = aircraft.firstOrNull()
            val topAirline = airlines.firstOrNull()
            val topRoute = routes.firstOrNull()
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Most Flown")
                    Spacer(Modifier.height(2.dp))
                    HighlightTile(
                        Icons.Default.FlightTakeoff, topAircraft?.label ?: "—",
                        "Aircraft · ${topAircraft?.count ?: 0} flights",
                        MaterialTheme.colorScheme.primary,
                        Modifier.fillMaxWidth(),
                        onClick = if (topAircraft != null) {
                            { detail = "Aircraft · ${topAircraft.label}" to Stats.flightsForAircraft(flights, topAircraft.label) }
                        } else null,
                    )
                    HighlightTile(
                        Icons.Default.AirlineSeatReclineExtra, topAirline?.label ?: "—",
                        "Airline · ${topAirline?.count ?: 0} flights",
                        MaterialTheme.colorScheme.tertiary,
                        Modifier.fillMaxWidth(),
                        onClick = if (topAirline != null) {
                            { detail = "Airline · ${topAirline.label}" to Stats.flightsForAirline(flights, topAirline.label) }
                        } else null,
                    )
                    HighlightTile(
                        Icons.Default.Route, topRoute?.label ?: "—",
                        "Route · ${topRoute?.count ?: 0} flights",
                        MaterialTheme.colorScheme.secondary,
                        Modifier.fillMaxWidth(),
                        onClick = if (topRoute != null) {
                            { detail = "Route · ${topRoute.label}" to Stats.flightsForRoute(flights, topRoute.label) }
                        } else null,
                    )
                }
            }

            // Averages
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Averages")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile(Format.distance(avgDistance), "Avg distance", Icons.Default.Public, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                        StatTile(
                            (if (air.estimatedFlights > 0) "~" else "") + Format.duration(if (air.flights == 0) 0 else (air.minutes / air.flights).toInt()),
                            "Avg time in air", Icons.Default.Schedule, MaterialTheme.colorScheme.primary, Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("${flights.size}", "Flights", Icons.Default.Place, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                        StatTile("${airports.size}", "Airports", Icons.Default.Place, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                    }
                }
            }

            DelayPanel(delays, onFlightClick = { flightDetail = it }, detailed = true)
            if (delays.mostDelayed.isNotEmpty()) {
                PanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader("Most delayed")
                        for (d in delays.mostDelayed.take(5)) {
                            InfoRow(flightLabel(d.flight), (if (d.estimated) "~" else "") + Format.duration(d.minutes), onClick = { flightDetail = d.flight })
                        }
                    }
                }
            }
            val groupClick = { title: String -> { g: TimeStats.DelayGroup -> detail = "$title · ${g.label}" to g.delays.delays.map { it.flight } } }
            DelayGroupPanel("Delays by airline", remember(delays) { TimeStats.delaysBy(delays) { it.airlineName.ifEmpty { it.airlineIata } } }, groupClick("Delays"))
            DelayGroupPanel("Delays by route", remember(delays) { TimeStats.delaysBy(delays) { "${Format.code(it.departureIata, it.departureIcao)} → ${Format.code(it.arrivalIata, it.arrivalIcao)}" } }, groupClick("Delays"))
            DelayGroupPanel("Delays by departure airport", remember(delays) { TimeStats.delaysBy(delays) { Format.code(it.departureIata, it.departureIcao) } }, groupClick("Delays"))

            RecordsPanel(records, onFlightClick = { flightDetail = it })

            BreakdownPanel("Seat", seatPositions, onItemClick = { r -> detail = "Seat · ${r.label}" to Stats.flightsForSeatType(flights, r.label) })
            BreakdownPanel("Class", classes, onItemClick = { r -> detail = "${r.label} class" to Stats.flightsForCabinClass(flights, r.label) })
            BreakdownPanel("Reason", reasons, onItemClick = { r -> detail = "Reason · ${r.label}" to Stats.flightsForReason(flights, r.label) })
            BreakdownPanel("Domestic or international", scopes, onItemClick = { r -> detail = r.label to Stats.flightsForScope(flights, r.label, ref) })
            BreakdownPanel("Continents", continents, note = "Flights from or to each continent; a flight between two counts for both.",
                onItemClick = { r -> detail = "Continent · ${r.label}" to Stats.flightsForContinent(flights, r.label, ref) })

            if (year == 0 && years.size > 1) {
                PanelCard {
                    SectionHeader("Flights by year")
                    Spacer(Modifier.height(14.dp))
                    val counts = remember(flights) { Stats.yearCounts(flights) }
                    ColumnChart(counts.map { it.second }, counts.map { "'" + (it.first % 100).toString().padStart(2, '0') })
                }
            }
            PanelCard {
                SectionHeader("Flights by weekday")
                Spacer(Modifier.height(14.dp))
                ColumnChart(remember(flights) { Stats.weekdayCounts(flights) }, WEEKDAYS)
            }

            spend?.let { SpendingPanel(it) }

            // Highlights (early/night, wide-body, busiest year) — tap to see the flights
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Highlights")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("${early.size}", "Early (before 8am)", Icons.Default.Schedule, MaterialTheme.colorScheme.primary, Modifier.weight(1f),
                            onClick = { detail = "Early flights (before 8am)" to early })
                        StatTile("${night.size}", "Night (after 10pm)", Icons.Default.Schedule, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f),
                            onClick = { detail = "Night flights (after 10pm)" to night })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("${wideBody.size}", "Wide-body", Icons.Default.FlightTakeoff, MaterialTheme.colorScheme.secondary, Modifier.weight(1f),
                            onClick = { detail = "Wide-body flights" to wideBody })
                        busiestYear?.let { (y, count) ->
                            StatTile("$y", "Busiest year ($count flts)", Icons.Default.EmojiEvents, MaterialTheme.colorScheme.primary, Modifier.weight(1f),
                                onClick = { detail = "Flights in $y" to Stats.flightsForYear(flights, y) })
                        } ?: StatTile("—", "Busiest year", Icons.Default.EmojiEvents, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    }
                }
            }

            // Rankings, by number of flights or by distance
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Rank by", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                YearChip("Flights", selected = !byDistance, onClick = { byDistance = false })
                YearChip("Distance", selected = byDistance, onClick = { byDistance = true })
            }
            RankingPanel("Aircraft", ranked(aircraft), byDistance, onItemClick = { r -> detail = "Aircraft · ${r.label}" to Stats.flightsForAircraft(flights, r.label) })
            RankingPanel("Routes", ranked(routes), byDistance, onItemClick = { r -> detail = "Route · ${r.label}" to Stats.flightsForRoute(flights, r.label) })
            RankingPanel("Airlines", ranked(airlines), byDistance, onItemClick = { r -> detail = "Airline · ${r.label}" to Stats.flightsForAirline(flights, r.label) })
            RankingPanel("Airports", ranked(airports), byDistance, onItemClick = { r -> detail = "Airport · ${r.label}" to Stats.flightsForAirport(flights, r.label) })
            RankingPanel("Registrations (Tails)", ranked(registrations), byDistance, onItemClick = { r -> detail = "Tail · ${r.label}" to Stats.flightsForRegistration(flights, r.label) })
            RankingPanel("Countries", ranked(countries), byDistance, onItemClick = { r -> detail = "Country · ${r.label}" to Stats.flightsForCountry(flights, r.label) })
        }
    }
}
