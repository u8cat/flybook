package com.luchowl.flybook.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.ui.PanelCard
import com.luchowl.flybook.ui.SectionHeader
import com.luchowl.flybook.util.Emissions
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.Milestones
import com.luchowl.flybook.util.Stats
import com.luchowl.flybook.util.TimeStats

/** Bars with the count above and a label below each (months, weekdays, years). */
@Composable
internal fun ColumnChart(counts: List<Int>, labels: List<String>, height: Dp = 128.dp) {
    val max = counts.maxOrNull()?.coerceAtLeast(1) ?: 1
    val gradient = Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
    val barSpace = height.value - 32
    Row(modifier = Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.Bottom) {
        counts.forEachIndexed { index, count ->
            val h = (count.toFloat() / max * barSpace).coerceAtLeast(if (count > 0) 6f else 3f)
            Column(
                modifier = Modifier.weight(1f).height(height),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    "$count",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (count > 0) FontWeight.SemiBold else FontWeight.Normal,
                )
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp, vertical = 3.dp)
                        .fillMaxWidth(0.75f)
                        .height(h.dp)
                        .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                        .background(gradient),
                )
                Text(labels.getOrElse(index) { "" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** A label and its value on one line, with an optional note under it; tappable when [onClick] is given. */
@Composable
internal fun InfoRow(label: String, value: String, note: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(vertical = 2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (!note.isNullOrBlank()) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Small print under a panel's figures (sources, what was estimated). */
@Composable
internal fun FinePrint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Shares of a whole: each item with its count, percentage and a bar. */
@Composable
internal fun BreakdownPanel(
    title: String,
    items: List<Stats.Ranked>,
    note: String? = null,
    max: Int = 7,
    onItemClick: ((Stats.Ranked) -> Unit)? = null,
) {
    if (items.isEmpty()) return
    var showAll by remember { mutableStateOf(false) }
    val total = items.sumOf { it.count }.coerceAtLeast(1)
    val visible = if (showAll) items else items.take(max)
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(title) {
                if (items.size > max) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "See all (${items.size})") }
            }
            for (item in visible) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = onItemClick != null) { onItemClick?.invoke(item) }
                        .padding(vertical = 2.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text(
                            "${item.count} · ${Format.percent(item.count.toDouble() / total)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(
                            Modifier.fillMaxWidth(item.count.toFloat() / total).height(5.dp)
                                .clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
            note?.let { FinePrint(it) }
        }
    }
}

/** Earth's equatorial circumference, the Moon's mean distance (NASA) and the astronomical unit (IAU 2012), in km. */
private const val SUN_KM = 149_597_870.7

/** The distance flown as laps of the Earth and the way to the Moon and the Sun. */
@Composable
internal fun DistanceComparisons(totalKm: Double) {
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("How far that is")
            InfoRow("Around the Earth", Format.times(totalKm / Milestones.EARTH_KM), note = Format.distance(Milestones.EARTH_KM))
            InfoRow("To the Moon", Format.times(totalKm / Milestones.MOON_KM), note = Format.distance(Milestones.MOON_KM))
            InfoRow("To the Sun", Format.times(totalKm / SUN_KM), note = Format.distance(SUN_KM))
        }
    }
}

/** Air time, delays: the time figures. */
@Composable
internal fun DelayPanel(delays: TimeStats.Delays, onFlightClick: ((Flight) -> Unit)? = null, detailed: Boolean = false) {
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("Delays")
            if (delays.count == 0) {
                FinePrint("Add the actual arrival or landing time to your flights to see their delays.")
                return@Column
            }
            InfoRow("Average delay", Format.duration(delays.averageLateMinutes.toInt()).let { if (it == "—") "0m" else it })
            InfoRow("Total delay", Format.longDuration(delays.totalLateMinutes.toLong()).let { if (it == "—") "0m" else it })
            InfoRow("On time", "${Format.percent(delays.onTimeShare)} (${delays.onTimeCount} of ${delays.count})",
                note = "Arrived less than ${TimeStats.ON_TIME_MINUTES} min late")
            delays.worst?.let { w ->
                InfoRow("Worst delay", "${if (w.estimated) "~" else ""}${Format.duration(w.minutes)}",
                    note = flightLabel(w.flight), onClick = onFlightClick?.let { { it(w.flight) } })
            }
            if (detailed) {
                InfoRow("Early arrivals", "${delays.early.size}", note = if (delays.early.isEmpty()) null else "${Format.longDuration(delays.earlyMinutes.toLong())} early in all")
                delays.bestEarly?.let { b ->
                    InfoRow("Most early", "${if (b.estimated) "~" else ""}${Format.duration(-b.minutes)}", note = flightLabel(b.flight),
                        onClick = onFlightClick?.let { { it(b.flight) } })
                }
            }
            FinePrint(
                "From ${delays.count} flight${if (delays.count == 1) "" else "s"}" +
                    (if (delays.estimatedCount > 0) ", ${delays.estimatedCount} of them estimated (~)" else "") +
                    ". Early arrivals count as no delay."
            )
        }
    }
}

/** The passenger's share of the flights' greenhouse gases. */
@Composable
internal fun EmissionsPanel(amount: Emissions.Amount, flights: Int) {
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("Emissions")
            if (amount.flights == 0) {
                FinePrint("No flight with a distance yet.")
                return@Column
            }
            InfoRow("Carbon dioxide (CO₂)", Format.mass(amount.co2))
            InfoRow("Methane (CH₄)", Format.mass(amount.ch4) + " CO₂e")
            InfoRow("Nitrous oxide (N₂O)", Format.mass(amount.n2o) + " CO₂e")
            InfoRow("Climate impact", Format.mass(amount.withNonCo2) + " CO₂e",
                note = "Including the warming effect of contrails and other emissions at altitude")
            FinePrint(
                "Your share as a passenger, by distance and class, estimated with the UK government's emission factors" +
                    (if (amount.flights < flights) "; ${flights - amount.flights} flights without a distance are left out" else "") + "."
            )
        }
    }
}

/** Milestones, newest first. */
@Composable
internal fun MilestoneList(items: List<Milestones.Milestone>, max: Int, onFlightClick: (Flight) -> Unit) {
    if (items.isEmpty()) return
    var showAll by remember { mutableStateOf(false) }
    val newest = items.asReversed()
    val visible = if (showAll) newest else newest.take(max)
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("Milestones") {
                if (items.size > max) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "See all (${items.size})") }
            }
            for (m in visible) InfoRow(m.text, Format.date(m.flight.flightDate), note = flightLabel(m.flight), onClick = { onFlightClick(m.flight) })
        }
    }
}

