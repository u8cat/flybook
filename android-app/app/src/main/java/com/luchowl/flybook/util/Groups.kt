package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes

/**
 * Connected flights. A flight with [Flight.grouped] continues the trip of the flight before it: the previous flight in
 * time that isn't cancelled. The first flight of such a group carries the trip's price and booking reference.
 *
 * The flag is set by [connects] when flights are imported without it and when the database is upgraded to v6; after
 * that only the user changes it.
 */
object Groups {
    /** Longest gap between two flights that still counts as a connection, as on a ticket with a connection. */
    const val MAX_CONNECTION_HOURS = 24L

    /** What the rule needs to know about a flight (the database upgrade reads only these columns). */
    data class Leg(
        val id: String,
        val fromIata: String,
        val fromIcao: String,
        val toIata: String,
        val toIcao: String,
        val dep: Long?, // actual gate departure, else scheduled (UTC millis)
        val arr: Long?,
        val booking: String,
        val cancelled: Boolean,
        val flightDate: Long,
    )

    fun leg(f: Flight) = Leg(
        f.id, f.departureIata, f.departureIcao, f.arrivalIata, f.arrivalIcao,
        FlightTimes.effectiveDeparture(f), FlightTimes.effectiveArrival(f), f.bookingReference, f.cancelled, f.flightDate,
    )

    /**
     * Whether [next] continues the trip of [prev]: it leaves from the airport [prev] landed at, within
     * [MAX_CONNECTION_HOURS] of its arrival, doesn't fly straight back to where [prev] came from (a return trip), and the
     * two don't have different booking references (separate tickets).
     */
    fun connects(prev: Leg, next: Leg): Boolean {
        if (prev.cancelled || next.cancelled) return false
        if (!FlightMerge.sameAirport(prev.toIata, prev.toIcao, next.fromIata, next.fromIcao)) return false
        if (FlightMerge.sameAirport(next.toIata, next.toIcao, prev.fromIata, prev.fromIcao)) return false
        val arr = prev.arr ?: return false
        val dep = next.dep ?: return false
        if (dep < arr || dep - arr > MAX_CONNECTION_HOURS * 3_600_000L) return false
        val a = prev.booking.trim()
        val b = next.booking.trim()
        return a.isEmpty() || b.isEmpty() || a.equals(b, ignoreCase = true)
    }

    /** The flights that count for connections, in time order: "the flight before" means the one before in this list. */
    private fun <T> ordered(items: List<T>, leg: (T) -> Leg): List<T> =
        items.filter { !leg(it).cancelled }.sortedWith(compareBy({ leg(it).dep ?: leg(it).flightDate }, { leg(it).id }))

    /** Ids of the [legs] that [connects] to the flight before them. */
    fun connectedIds(legs: List<Leg>): Set<String> =
        ordered(legs) { it }.zipWithNext().filter { (a, b) -> connects(a, b) }.map { it.second.id }.toSet()

    /**
     * [logbook] with [Flight.grouped] set by the rule on the flights in [ids] (all when null); the others keep theirs.
     * Used when flights are imported without the flag.
     */
    fun applyRule(logbook: List<Flight>, ids: Set<String>? = null): List<Flight> {
        val connected = connectedIds(logbook.map(::leg))
        return logbook.map { f ->
            if (ids != null && f.id !in ids) f
            else (f.id in connected).let { g -> if (f.grouped == g) f else f.copy(grouped = g) }
        }
    }

    /**
     * A flight added by hand joins its neighbours by the rule: [added] gets [Flight.grouped] from the flight before it
     * (unless [keepAddedFlag]: the user ticked or unticked it), and the flight after it is judged again, as it now
     * follows [added]. Returns [added] with its flag, and the next flight if its flag changed.
     */
    fun onAdded(logbook: List<Flight>, added: Flight, keepAddedFlag: Boolean): Pair<Flight, Flight?> {
        val order = ordered(logbook.filter { it.id != added.id } + added, ::leg)
        val i = order.indexOfFirst { it.id == added.id }
        if (i < 0) return added to null // cancelled: not part of any trip
        val prev = order.getOrNull(i - 1)
        val withFlag = if (keepAddedFlag) added else added.copy(grouped = prev != null && connects(leg(prev), leg(added)))
        val next = order.getOrNull(i + 1)?.let { n ->
            val g = connects(leg(withFlag), leg(n))
            if (n.grouped != g) n.copy(grouped = g) else null
        }
        return withFlag to next
    }

    /** The flight before [f] in time, not cancelled: the one a grouped flight is connected to. */
    fun previous(f: Flight, logbook: List<Flight>): Flight? = previousOf(logbook)[f.id]

    /** For each flight that isn't cancelled, the flight before it (null for the first). */
    fun previousOf(logbook: List<Flight>): Map<String, Flight?> {
        val order = ordered(logbook, ::leg)
        return order.mapIndexed { i, f -> f.id to order.getOrNull(i - 1) }.toMap()
    }

    /**
     * The trips in [flights]: each a list of flights in time order, the first not grouped and the rest grouped to the
     * one before. Cancelled flights are left out.
     */
    fun trips(flights: List<Flight>): List<List<Flight>> {
        val out = mutableListOf<MutableList<Flight>>()
        for (f in ordered(flights, ::leg)) {
            if (f.grouped && out.isNotEmpty()) out.last() += f else out += mutableListOf(f)
        }
        return out
    }
}
