package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import java.util.Locale

/**
 * The fields compared when an imported flight meets an existing entry, and how to copy them. Airports and distance
 * are left out: matching flights share the route, and the distance follows from it.
 */
object FlightFields {
    enum class Key { DEPARTURE, ARRIVAL, FLIGHT_NUMBER, AIRLINE, AIRCRAFT, REGISTRATION, SEAT, SEAT_TYPE, CLASS, REASON, NOTES, DURATION }

    /** A value that is compared and copied as a unit; [read] gives its comparable form, "" when empty. */
    class Part(val read: (Flight) -> String, val copy: (to: Flight, from: Flight) -> Flight)

    class Field(val key: Key, val label: String, val parts: List<Part>)

    private fun code(s: String) = s.replace(" ", "").uppercase(Locale.ROOT)
    private fun name(s: String) = s.trim().lowercase(Locale.ROOT)

    private fun text(get: (Flight) -> String, set: Flight.(String) -> Flight, normalize: (String) -> String = ::name) =
        Part({ normalize(get(it)) }, { to, from -> to.set(get(from)) })

    private fun departure(f: Flight): String =
        f.depUtc?.toString() ?: if (f.depHour >= 0) "local ${f.flightDate} ${f.depHour}:${f.depMinute}" else ""

    private fun arrival(f: Flight): String =
        f.arrUtc?.toString() ?: if (f.arrHour >= 0) "local ${f.arrHour}:${f.arrMinute}" else ""

    /** With both UTC times the duration follows from them, so it is not compared on its own. */
    private fun duration(f: Flight): String =
        if (f.depUtc != null && f.arrUtc != null) "" else f.durationMinutes.takeIf { it > 0 }?.toString() ?: ""

    val all: List<Field> = listOf(
        Field(Key.DEPARTURE, "Departure", listOf(Part(::departure) { to, from ->
            to.copy(flightDate = from.flightDate, depHour = from.depHour, depMinute = from.depMinute,
                depUtc = from.depUtc, depUtcOffset = from.depUtcOffset)
        })),
        Field(Key.ARRIVAL, "Arrival", listOf(Part(::arrival) { to, from ->
            to.copy(arrHour = from.arrHour, arrMinute = from.arrMinute, arrUtc = from.arrUtc, arrUtcOffset = from.arrUtcOffset)
        })),
        Field(Key.FLIGHT_NUMBER, "Flight number", listOf(text(Flight::flightNumber, { copy(flightNumber = it) }, ::code))),
        Field(Key.AIRLINE, "Airline", listOf(
            text(Flight::airlineIata, { copy(airlineIata = it) }, ::code),
            text(Flight::airlineIcao, { copy(airlineIcao = it) }, ::code),
            text(Flight::airlineName, { copy(airlineName = it) }),
        )),
        Field(Key.AIRCRAFT, "Aircraft", listOf(
            text(Flight::aircraftType, { copy(aircraftType = it) }, ::code),
            text(Flight::aircraftName, { copy(aircraftName = it) }),
        )),
        Field(Key.REGISTRATION, "Registration", listOf(text(Flight::registration, { copy(registration = it) }, ::code))),
        Field(Key.SEAT, "Seat", listOf(text(Flight::seatNumber, { copy(seatNumber = it) }, ::code))),
        Field(Key.SEAT_TYPE, "Seat type", listOf(text(Flight::seatType, { copy(seatType = it) }))),
        Field(Key.CLASS, "Class", listOf(text(Flight::cabinClass, { copy(cabinClass = it) }))),
        Field(Key.REASON, "Reason", listOf(text(Flight::flightReason, { copy(flightReason = it) }))),
        Field(Key.NOTES, "Notes", listOf(text(Flight::notes, { copy(notes = it) }, String::trim))),
        Field(Key.DURATION, "Duration", listOf(Part(::duration) { to, from -> to.copy(durationMinutes = from.durationMinutes) })),
    )

    /** Fields where the two flights differ at all, including where only one of them has a value. */
    fun differing(a: Flight, b: Flight): List<Field> = all.filter { f -> f.parts.any { it.read(a) != it.read(b) } }

    /** Fields where both flights have a value and the values differ. */
    fun conflicting(a: Flight, b: Flight): List<Field> = all.filter { f ->
        f.parts.any { p ->
            val x = p.read(a)
            val y = p.read(b)
            x.isNotEmpty() && y.isNotEmpty() && x != y
        }
    }

    fun isEmpty(field: Field, f: Flight): Boolean = field.parts.all { it.read(f).isEmpty() }

    /** [base] with each empty part filled from [other]. */
    fun fillGaps(base: Flight, other: Flight): Flight = all.flatMap { it.parts }.fold(base) { acc, p ->
        if (p.read(acc).isEmpty() && p.read(other).isNotEmpty()) p.copy(acc, other) else acc
    }

    /** [base] with all of [field] taken from [from]. */
    fun take(base: Flight, from: Flight, field: Field): Flight = field.parts.fold(base) { acc, p -> p.copy(acc, from) }
}
