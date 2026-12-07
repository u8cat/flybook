package com.luchowl.flybook.util

import com.luchowl.flybook.data.Airport
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import kotlin.math.abs

/**
 * Personal records. No easternmost or westernmost airport: on a sphere east and west have no end, so they would
 * only say where the date line was put.
 */
object Records {
    /** A flight's record value: km, minutes, km/h or hours of time difference. */
    data class FlightRecord(val flight: Flight, val value: Double)

    /** An airport record, with the first flight that used it. */
    data class AirportRecord(val airport: Airport, val flight: Flight)

    data class All(
        val longestDistance: FlightRecord?,
        val shortestDistance: FlightRecord?,
        val longestTime: FlightRecord?,
        val shortestTime: FlightRecord?,
        val fastest: FlightRecord?,
        val slowest: FlightRecord?,
        val northernmost: AirportRecord?,
        val southernmost: AirportRecord?,
        val mostTimeZones: FlightRecord?,
    )

    /**
     * Time difference crossed, in hours: the change in UTC offset from departure to arrival, the short way round
     * (a flight from UTC+10 to UTC−10 crosses 4 hours, not 20).
     */
    fun timeZonesCrossed(f: Flight): Double? {
        val a = f.depUtcOffset ?: return null
        val b = f.arrUtcOffset ?: return null
        var d = abs(b - a) % 1440
        if (d > 720) d = 1440 - d
        return d / 60.0
    }

    fun of(flights: List<Flight>, ref: ReferenceData?): All {
        val withDistance = flights.filter { it.distance > 0 }
        val withTime = flights.filter { it.durationMinutes > 0 }
        // Average speed only from measured takeoff and landing (an estimate would say little about the flight).
        val speeds = flights.mapNotNull { f ->
            val off = f.takeoffUtc ?: return@mapNotNull null
            val on = f.landingUtc ?: return@mapNotNull null
            if (on <= off || f.distance <= 0) null else FlightRecord(f, f.distance / ((on - off) / 3_600_000.0))
        }
        val zones = flights.mapNotNull { f -> timeZonesCrossed(f)?.takeIf { it > 0 }?.let { FlightRecord(f, it) } }
        var north: AirportRecord? = null
        var south: AirportRecord? = null
        if (ref != null) for (f in flights.sortedBy { FlightTimes.departureOrDate(it) }) {
            for ((iata, icao) in listOf(f.departureIata to f.departureIcao, f.arrivalIata to f.arrivalIcao)) {
                val code = iata.ifEmpty { icao }
                if (code.isEmpty()) continue
                val a = ref.airportOn(code, f.flightDate) ?: ref.airport(code) ?: continue
                if (a.lat == 0.0 && a.lon == 0.0) continue
                if (north == null || a.lat > north.airport.lat) north = AirportRecord(a, f)
                if (south == null || a.lat < south.airport.lat) south = AirportRecord(a, f)
            }
        }
        return All(
            longestDistance = withDistance.maxByOrNull { it.distance }?.let { FlightRecord(it, it.distance) },
            shortestDistance = withDistance.minByOrNull { it.distance }?.let { FlightRecord(it, it.distance) },
            longestTime = withTime.maxByOrNull { it.durationMinutes }?.let { FlightRecord(it, it.durationMinutes.toDouble()) },
            shortestTime = withTime.minByOrNull { it.durationMinutes }?.let { FlightRecord(it, it.durationMinutes.toDouble()) },
            fastest = speeds.maxByOrNull { it.value },
            slowest = speeds.minByOrNull { it.value },
            northernmost = north,
            southernmost = south,
            mostTimeZones = zones.maxByOrNull { it.value },
        )
    }
}
