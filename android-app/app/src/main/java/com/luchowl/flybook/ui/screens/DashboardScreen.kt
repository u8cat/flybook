package com.luchowl.flybook.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.TaxiTimes
import com.luchowl.flybook.ui.FlybookViewModel
import com.luchowl.flybook.ui.PanelCard
import com.luchowl.flybook.ui.ScreenTopBar
import com.luchowl.flybook.ui.SectionHeader
import com.luchowl.flybook.ui.StatTile
import com.luchowl.flybook.ui.YearChip
import com.luchowl.flybook.util.Emissions
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.Stats
import com.luchowl.flybook.util.TimeStats

private val MONTHS = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")

/** The overview: totals, how far that is, delays, emissions, flights by month and milestones. Flights taken only. */
@Composable
fun DashboardScreen(vm: FlybookViewModel = viewModel()) {
    val flights by vm.pastFlights.collectAsStateWithLifecycle() // flights that have left, not cancelled
    val ref by vm.refData.collectAsStateWithLifecycle()
    val issues by vm.flightIssues.collectAsStateWithLifecycle()
    val milestones by vm.milestones.collectAsStateWithLifecycle()
    var selectedYear by remember { mutableIntStateOf(0) } // 0 = All
    var detail by remember { mutableStateOf<Flight?>(null) }

    BackHandler(enabled = detail != null) { detail = null }
    detail?.let { f ->
        FlightDetailScreen(
            flight = f,
            issues = issues[f.id].orEmpty(),
            milestones = milestones.filter { it.flight.id == f.id }.map { it.text },
            onBack = { detail = null },
        )
        return
    }

    val taxi = ref?.taxiTimes ?: TaxiTimes()
    val stats = remember(flights) { Stats.overall(flights) }
    val air = remember(flights, taxi) { TimeStats.airTotal(flights, taxi) }
    val delays = remember(flights, taxi) { TimeStats.delays(flights, taxi) }
    val emissions = remember(flights) { Emissions.total(flights) }
    val years = remember(flights) { Stats.years(flights) }
    val yearToUse = if (selectedYear == 0) years.firstOrNull() ?: 0 else selectedYear
    val monthly = remember(flights, selectedYear, yearToUse) {
        if (selectedYear == 0) Stats.monthlyCountsAll(flights) else Stats.monthlyCounts(flights, yearToUse)
    }

    Scaffold(
        topBar = { ScreenTopBar(title = "Flybook") },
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
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("${stats.totalFlights}", "Flights", Icons.Default.FlightTakeoff, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                StatTile(Format.distance(stats.totalDistanceKm), "Distance", Icons.Default.Timeline, MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    (if (air.estimatedFlights > 0) "~" else "") + Format.longDuration(air.minutes),
                    "Time in the air", Icons.Default.Schedule, MaterialTheme.colorScheme.secondary, Modifier.weight(1f),
                )
                StatTile("${stats.uniqueAirlines}", "Airlines", Icons.Default.Public, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("${stats.uniqueCountries}", "Countries", Icons.Default.Public, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                StatTile("${stats.uniqueAirports}", "Airports", Icons.Default.Place, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            }
            if (air.estimatedFlights > 0 || air.withoutTime > 0) {
                FinePrint(
                    listOfNotNull(
                        if (air.estimatedFlights > 0) "~ Time in the air is estimated for ${air.estimatedFlights} flights." else null,
                        if (air.withoutTime > 0) "${air.withoutTime} flights without times are left out." else null,
                    ).joinToString(" ")
                )
            }

            if (flights.isEmpty()) {
                FinePrint("Flights you have taken show up here once they have left. Add one in My Flights, or import a file in Settings.")
            } else {
                DistanceComparisons(stats.totalDistanceKm)
                DelayPanel(delays, onFlightClick = { detail = it })
                EmissionsPanel(emissions, flights.size)
            }

            PanelCard {
                SectionHeader("Flights by month") {
                    if (years.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(0) + years) { y ->
                                YearChip(if (y == 0) "All" else "$y", selected = selectedYear == y, onClick = { selectedYear = y })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                ColumnChart(monthly, MONTHS)
            }

            MilestoneList(milestones, max = 6, onFlightClick = { detail = it })
        }
    }
}
