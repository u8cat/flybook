package com.luchowl.flybook.util

import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import kotlin.math.roundToInt

/**
 * Checks the logbook for flights and connections that can't have happened (flights not cancelled, with departure and
 * arrival known; gate times, actual when known):
 * - error (red circle with a white cross): flights that overlap; a change of airport that would need over [IMPOSSIBLE_KMH] in the gap; a flight
 *   averaging [FLIGHT_ERROR_KMH] or more (or arriving before it leaves);
 * - warning (⚠️): a gap shorter than a realistic connection — [CHECK_IN_MINUTES] plus ground travel at [GROUND_KMH]
 *   when the airports differ, [MIN_CONNECTION_MINUTES] at the same airport; a flight averaging [FLIGHT_WARNING_KMH]
 *   or more. Warnings can be silenced per flight (Flight.confirmed); errors can't. Problems found only through
 *   estimated scheduled times (Flight.scheduledEstimated) are warnings, not errors;
 * - connected flights (Flight.grouped, see [Groups]): an error when the flight before doesn't land where the connected
 *   one leaves (or there is none); a warning when a connected flight has its own price or booking reference, which
 *   belong to the trip's first flight.
 */
object Connections {
    const val IMPOSSIBLE_KMH = 200.0
    const val CHECK_IN_MINUTES = 60
    const val GROUND_KMH = 40.0
    const val MIN_CONNECTION_MINUTES = 30
    const val FLIGHT_ERROR_KMH = 2000.0
    const val FLIGHT_WARNING_KMH = 1000.0

    enum class Level { ERROR, WARNING }
    enum class Kind { FLIGHT_SPEED, OVERLAP, TOO_FAST, TOO_SHORT, TRIP_PAYMENT, TRIP_BREAK }

    /**
     * One problem. For a connection, [other] is the flight before or after it, [from] is where the earlier flight
     * lands and [to] where the later one leaves, and [neededMinutes] the realistic connection time (for
     * [Kind.TOO_SHORT]). For [Kind.FLIGHT_SPEED], [other] is null and [gapMinutes] is the flight's own duration.
     */
    data class Issue(
        val level: Level,
        val kind: Kind,
        val other: Flight?,
        val otherIsEarlier: Boolean,
        val from: String,
        val to: String,
        val gapMinutes: Long,
        val distanceKm: Double,
        val neededMinutes: Int,
    ) {
        /** Average speed in km/h, for [Kind.FLIGHT_SPEED] and [Kind.TOO_FAST]. */
        val kmh: Double get() = if (gapMinutes <= 0) Double.POSITIVE_INFINITY else distanceKm / (gapMinutes / 60.0)
    }

    /** The marker to show: error for any error, warning unless the user confirmed the flight, else null. */
    fun marker(f: Flight, issues: List<Issue>?): Level? = when {
        issues.isNullOrEmpty() -> null
        issues.any { it.level == Level.ERROR } -> Level.ERROR
        f.confirmed -> null
        else -> Level.WARNING
    }

    /** Issues per flight id; both flights of a pair get one. */
    fun check(flights: List<Flight>, ref: ReferenceData): Map<String, List<Issue>> {
        val timed = flights.filter { !it.cancelled && dep(it) != null && arr(it) != null }.sortedBy { dep(it) }
        val out = mutableMapOf<String, MutableList<Issue>>()
        for (f in timed) flightSpeedIssue(f)?.let { out.getOrPut(f.id) { mutableListOf() } += it }
        groupIssues(flights, out)
        var last: Flight? = null // the flight seen so far that lands last
        for (f in timed) {
            val l = last
            if (l != null) pairIssue(l, f, ref)?.let { (found, kind, km, needed) ->
                // Found only through estimated times: worth a look, not an error.
                val level = if (FlightTimes.arrivalEstimated(l) || FlightTimes.departureEstimated(f)) Level.WARNING else found
                val gap = (dep(f)!! - arr(l)!!) / 60_000
                val from = Format.code(l.arrivalIata, l.arrivalIcao)
                val to = Format.code(f.departureIata, f.departureIcao)
                out.getOrPut(l.id) { mutableListOf() } += Issue(level, kind, f, false, from, to, gap, km, needed)
                out.getOrPut(f.id) { mutableListOf() } += Issue(level, kind, l, true, from, to, gap, km, needed)
            }
            if (l == null || arr(f)!! > arr(l)!!) last = f
        }
        return out
    }

    /** Connected flights: a price or booking reference of their own; a flight before that lands elsewhere. */
    private fun groupIssues(flights: List<Flight>, out: MutableMap<String, MutableList<Issue>>) {
        if (flights.none { it.grouped && !it.cancelled }) return
        val previous = Groups.previousOf(flights)
        for (f in flights) {
            if (!f.grouped || f.cancelled) continue
            val prev = previous[f.id]
            val from = prev?.let { Format.code(it.arrivalIata, it.arrivalIcao) }.orEmpty()
            val to = Format.code(f.departureIata, f.departureIcao)
            val gap = prev?.let { p -> arr(p)?.let { a -> dep(f)?.let { d -> (d - a) / 60_000 } } } ?: 0L
            if (f.price != null || f.bookingReference.isNotBlank()) {
                out.getOrPut(f.id) { mutableListOf() } += Issue(Level.WARNING, Kind.TRIP_PAYMENT, prev, true, from, to, gap, 0.0, 0)
            }
            if (prev == null || !FlightMerge.sameAirport(prev.arrivalIata, prev.arrivalIcao, f.departureIata, f.departureIcao)) {
                out.getOrPut(f.id) { mutableListOf() } += Issue(Level.ERROR, Kind.TRIP_BREAK, prev, true, from, to, gap, 0.0, 0)
            }
        }
    }

    private fun dep(f: Flight) = FlightTimes.effectiveDeparture(f)
    private fun arr(f: Flight) = FlightTimes.effectiveArrival(f)

    private data class Found(val level: Level, val kind: Kind, val km: Double, val needed: Int)

    /** The flight's own average speed over the great-circle distance. */
    private fun flightSpeedIssue(f: Flight): Issue? {
        if (f.distance <= 0) return null
        val minutes = (arr(f)!! - dep(f)!!) / 60_000
        val kmh = if (minutes <= 0) Double.POSITIVE_INFINITY else f.distance / (minutes / 60.0)
        val estimated = FlightTimes.departureEstimated(f) || FlightTimes.arrivalEstimated(f)
        val level = when {
            kmh >= FLIGHT_ERROR_KMH && !estimated -> Level.ERROR
            kmh >= FLIGHT_WARNING_KMH -> Level.WARNING
            else -> return null
        }
        val from = Format.code(f.departureIata, f.departureIcao)
        val to = Format.code(f.arrivalIata, f.arrivalIcao)
        return Issue(level, Kind.FLIGHT_SPEED, null, false, from, to, minutes, f.distance, 0)
    }

    private fun pairIssue(first: Flight, next: Flight, ref: ReferenceData): Found? {
        val gap = (dep(next)!! - arr(first)!!) / 60_000
        if (gap < 0) return Found(Level.ERROR, Kind.OVERLAP, 0.0, 0)
        if (FlightMerge.sameAirport(first.arrivalIata, first.arrivalIcao, next.departureIata, next.departureIcao)) {
            return if (gap < MIN_CONNECTION_MINUTES) Found(Level.WARNING, Kind.TOO_SHORT, 0.0, MIN_CONNECTION_MINUTES) else null
        }
        val a = airport(first.arrivalIata, first.arrivalIcao, first.flightDate, ref) ?: return null
        val b = airport(next.departureIata, next.departureIcao, next.flightDate, ref) ?: return null
        val km = Enricher.geodesicKm(a.lat, a.lon, b.lat, b.lon)
        if (gap == 0L || km / (gap / 60.0) > IMPOSSIBLE_KMH) return Found(Level.ERROR, Kind.TOO_FAST, km, 0)
        val needed = CHECK_IN_MINUTES + (km / GROUND_KMH * 60).roundToInt()
        return if (gap < needed) Found(Level.WARNING, Kind.TOO_SHORT, km, needed) else null
    }

    private fun airport(iata: String, icao: String, date: Long, ref: ReferenceData) =
        iata.ifEmpty { icao }.let { code -> ref.airportOn(code, date) ?: ref.airport(code) }
            ?.takeIf { it.lat != 0.0 || it.lon != 0.0 }
}
