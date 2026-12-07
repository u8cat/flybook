package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import kotlin.math.abs

/**
 * Matches imported flights to entries already in the logbook (for "Add"). A match is the same flight in all
 * likelihood: same departure and arrival airport, same date, overlapping times. Matches that only add missing values
 * are merged silently; matches whose values disagree are conflicts for the user to decide.
 */
object FlightMerge {

    data class Conflict(val existing: Flight, val imported: Flight) {
        val fields: List<FlightFields.Field> get() = FlightFields.conflicting(existing, imported)
    }

    /** [merged]: existing entries updated with values only the import had; [added]: imported flights with no match. */
    /** [matched]: each imported flight that met an existing entry (merged or in conflict), by id, to that entry's id. */
    data class Plan(
        val merged: List<Flight>,
        val conflicts: List<Conflict>,
        val added: List<Flight>,
        val matched: Map<String, String> = emptyMap(),
    )

    enum class Choice { KEEP_EXISTING, OVERRIDE, KEEP_BOTH }

    fun matches(a: Flight, b: Flight): Boolean = sameRoute(a, b) && a.flightDate == b.flightDate && timesOverlap(a, b)

    /** Each existing entry takes at most one imported flight, the one departing closest to it. */
    fun plan(existing: List<Flight>, imported: List<Flight>): Plan {
        val taken = mutableSetOf<String>()
        val merged = mutableListOf<Flight>()
        val conflicts = mutableListOf<Conflict>()
        val added = mutableListOf<Flight>()
        val matched = mutableMapOf<String, String>()
        for (new in imported) {
            val old = existing.filter { it.id !in taken && matches(it, new) }
                .minByOrNull { abs((it.depUtc ?: 0L) - (new.depUtc ?: 0L)) }
            when {
                old == null -> added += new
                FlightFields.conflicting(old, new).isEmpty() -> merged += keepExisting(old, new).also { taken += old.id }
                else -> conflicts += Conflict(old, new).also { taken += old.id }
            }
            if (old != null) matched[new.id] = old.id
        }
        return Plan(merged, conflicts, added, matched)
    }

    /** The existing values win; values only the import has are added. */
    fun keepExisting(old: Flight, new: Flight): Flight = FlightFields.fillGaps(old, new)

    /** The imported values win; values only the existing entry has are kept. */
    fun override(old: Flight, new: Flight): Flight =
        FlightFields.fillGaps(new.copy(id = old.id, confirmed = old.confirmed, trackDistance = old.trackDistance), old)

    /** The existing entry with the fields in [fromImported] taken from the import (the user's per-field choice). */
    fun choose(old: Flight, new: Flight, fromImported: Set<FlightFields.Key>): Flight =
        FlightFields.all.fold(old) { acc, field -> if (field.key in fromImported) FlightFields.take(acc, new, field) else acc }

    /** Gate to gate (actual when known). Without both flights' times an overlap can't be ruled out. */
    private fun timesOverlap(a: Flight, b: Flight): Boolean {
        val ad = FlightTimes.effectiveDeparture(a)
        val aa = FlightTimes.effectiveArrival(a)
        val bd = FlightTimes.effectiveDeparture(b)
        val ba = FlightTimes.effectiveArrival(b)
        return if (ad != null && aa != null && bd != null && ba != null) ad < ba && bd < aa else true
    }

    private fun sameRoute(a: Flight, b: Flight) =
        sameAirport(a.departureIata, a.departureIcao, b.departureIata, b.departureIcao) &&
            sameAirport(a.arrivalIata, a.arrivalIcao, b.arrivalIata, b.arrivalIcao)

    internal fun sameAirport(aIata: String, aIcao: String, bIata: String, bIcao: String) =
        (aIata.isNotEmpty() && aIata.equals(bIata, ignoreCase = true)) ||
            (aIcao.isNotEmpty() && aIcao.equals(bIcao, ignoreCase = true))
}
