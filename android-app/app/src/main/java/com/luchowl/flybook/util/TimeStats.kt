package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.TaxiTimes
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Delays and time in the air.
 *
 * A flight's delay is how late it reached the gate, as the US DOT and EUROCONTROL measure it: the actual gate arrival
 * minus the scheduled arrival. When only the landing time is known, the gate arrival is estimated as landing plus the
 * airport's typical taxi-in time ([TaxiTimes]). Early arrivals count as 0 in averages and totals; a flight is on time
 * when it arrives less than [ON_TIME_MINUTES] late. Flights with estimated schedules, diverted or cancelled flights
 * have no delay.
 */
object TimeStats {
    const val ON_TIME_MINUTES = 15
    private const val MINUTE = 60_000L

    data class Delay(val flight: Flight, val minutes: Int, val estimated: Boolean) {
        /** Minutes late; early arrivals are 0. */
        val late: Int get() = max(0, minutes)
    }

    private fun arrCode(f: Flight) = f.arrivalIata.ifEmpty { f.arrivalIcao }
    private fun depCode(f: Flight) = f.departureIata.ifEmpty { f.departureIcao }
    private fun minutes(millis: Long) = (millis / MINUTE.toDouble()).roundToInt()

    fun arrivalDelay(f: Flight, taxi: TaxiTimes): Delay? {
        if (f.cancelled || f.scheduledEstimated || f.divertedTo.isNotEmpty()) return null
        val scheduled = f.arrUtc ?: return null
        f.actualArrUtc?.let { return Delay(f, minutes(it - scheduled), estimated = false) }
        val landed = f.landingUtc ?: return null
        return Delay(f, minutes(landed + taxi.inMinutes(arrCode(f)) * MINUTE - scheduled), estimated = true)
    }

    /** Delays of a set of flights (only those whose delay is known or can be estimated). */
    class Delays(val delays: List<Delay>) {
        val count get() = delays.size
        val estimatedCount get() = delays.count { it.estimated }
        val totalLateMinutes get() = delays.sumOf { it.late }
        val averageLateMinutes: Double get() = if (delays.isEmpty()) 0.0 else totalLateMinutes.toDouble() / delays.size
        val onTimeCount get() = delays.count { it.minutes < ON_TIME_MINUTES }
        val onTimeShare: Double get() = if (delays.isEmpty()) 0.0 else onTimeCount.toDouble() / delays.size
        val worst: Delay? get() = delays.maxByOrNull { it.minutes }?.takeIf { it.minutes > 0 }
        val early: List<Delay> get() = delays.filter { it.minutes < 0 }
        val earlyMinutes get() = early.sumOf { -it.minutes }
        val bestEarly: Delay? get() = early.minByOrNull { it.minutes }
        /** Most late first. */
        val mostDelayed: List<Delay> get() = delays.filter { it.minutes > 0 }.sortedByDescending { it.minutes }
    }

    fun delays(flights: List<Flight>, taxi: TaxiTimes) = Delays(flights.mapNotNull { arrivalDelay(it, taxi) })

    data class DelayGroup(val label: String, val delays: Delays)

    /** Delays per airline, route or airport ([key]), highest average first. */
    fun delaysBy(all: Delays, key: (Flight) -> String): List<DelayGroup> =
        all.delays.groupBy { key(it.flight) }.filterKeys { it.isNotBlank() }
            .map { (label, list) -> DelayGroup(label, Delays(list)) }
            .sortedWith(compareByDescending<DelayGroup> { it.delays.averageLateMinutes }.thenByDescending { it.delays.count })

    data class AirTime(val minutes: Int, val estimated: Boolean)

    /**
     * Time in the air: takeoff to landing. When one or both are missing, the gate (else scheduled) time with the
     * airport's typical taxi time instead; with only a duration, the duration less both taxi times (at least half of
     * it, for very short flights).
     */
    fun airTime(f: Flight, taxi: TaxiTimes): AirTime? {
        val off = f.takeoffUtc
        val on = f.landingUtc
        if (off != null && on != null) return if (on > off) AirTime(minutes(on - off), estimated = false) else null
        val outMin = taxi.outMinutes(depCode(f))
        val inMin = taxi.inMinutes(arrCode(f))
        val start = off ?: (f.actualDepUtc ?: f.depUtc)?.plus(outMin * MINUTE)
        val end = on ?: (f.actualArrUtc ?: f.arrUtc)?.minus(inMin * MINUTE)
        val block = when {
            start != null && end != null -> null
            f.durationMinutes > 0 -> f.durationMinutes
            else -> return null
        }
        if (block != null) return AirTime(max(block - outMin - inMin, block / 2), estimated = true)
        val gateToGate = minutes(end!! - start!!) + (if (off == null) outMin else 0) + (if (on == null) inMin else 0)
        if (gateToGate <= 0) return null
        return AirTime(max(minutes(end - start), gateToGate / 2), estimated = true)
    }

    class AirTotal(val minutes: Long, val flights: Int, val estimatedFlights: Int, val withoutTime: Int) {
        val days: Double get() = minutes / 1440.0
    }

    fun airTotal(flights: List<Flight>, taxi: TaxiTimes): AirTotal {
        var total = 0L
        var counted = 0
        var estimated = 0
        var without = 0
        for (f in flights) {
            val t = airTime(f, taxi)
            if (t == null) without++ else {
                total += t.minutes
                counted++
                if (t.estimated) estimated++
            }
        }
        return AirTotal(total, counted, estimated, without)
    }
}
