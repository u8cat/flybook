package com.luchowl.flybook

import com.luchowl.flybook.data.Airport
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Connections
import com.luchowl.flybook.util.Connections.Kind
import com.luchowl.flybook.util.Connections.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ConnectionsTest {

    private fun utc(iso: String) = Instant.parse(iso).toEpochMilli()

    private val ref = ReferenceData(
        airports = listOf(
            Airport("ORD", "KORD", "O'Hare", "Chicago", "United States", 41.9786, -87.9048),
            Airport("EWR", "KEWR", "Newark Liberty", "Newark", "United States", 40.6925, -74.1687),
            Airport("JFK", "KJFK", "John F. Kennedy", "New York", "United States", 40.6398, -73.7789),
            Airport("BOS", "KBOS", "Logan", "Boston", "United States", 42.3643, -71.0052),
        ).associateBy { it.iata },
        airlines = emptyMap(),
        planes = emptyMap(),
    )

    /** A flight with a plausible average speed (about 600 km/h over [km]). */
    private fun flight(id: String, from: String, to: String, dep: String, arr: String, km: Double = 0.0) =
        Flight(id = id, flightDate = 0L, departureIata = from, arrivalIata = to, depUtc = utc(dep), arrUtc = utc(arr), distance = km)

    private fun only(issues: Map<String, List<Connections.Issue>>, id: String) = issues[id].orEmpty().single()

    @Test
    fun overlappingFlights_areErrors() {
        val a = flight("a", "ORD", "EWR", "2025-01-01T10:00:00Z", "2025-01-01T12:00:00Z")
        val b = flight("b", "EWR", "BOS", "2025-01-01T11:30:00Z", "2025-01-01T12:30:00Z")
        val issues = Connections.check(listOf(b, a), ref)
        assertEquals(Kind.OVERLAP, only(issues, "a").kind)
        assertEquals(Level.ERROR, only(issues, "b").level)
    }

    @Test
    fun changingAirportsFasterThan200kmh_isAnError() {
        // Landing at Newark, leaving Boston (about 320 km away) an hour later.
        val a = flight("a", "ORD", "EWR", "2025-01-01T10:00:00Z", "2025-01-01T12:00:00Z")
        val b = flight("b", "BOS", "ORD", "2025-01-01T13:00:00Z", "2025-01-01T15:30:00Z")
        val issue = only(Connections.check(listOf(a, b), ref), "a")
        assertEquals(Kind.TOO_FAST, issue.kind)
        assertEquals(Level.ERROR, issue.level)
        assertTrue(issue.kmh > 200)
    }

    @Test
    fun airportChangeWithoutTimeForCheckIn_isAWarning() {
        // Newark to JFK is about 33 km: 90 minutes is possible, but with an hour for check-in it is too short.
        val a = flight("a", "ORD", "EWR", "2025-01-01T10:00:00Z", "2025-01-01T12:00:00Z")
        val b = flight("b", "JFK", "BOS", "2025-01-01T13:30:00Z", "2025-01-01T14:30:00Z")
        val issue = only(Connections.check(listOf(a, b), ref), "b")
        assertEquals(Kind.TOO_SHORT, issue.kind)
        assertEquals(Level.WARNING, issue.level)
        assertTrue(issue.neededMinutes > 90)
        val later = b.copy(depUtc = utc("2025-01-01T16:00:00Z"), arrUtc = utc("2025-01-01T17:00:00Z"))
        assertTrue(Connections.check(listOf(a, later), ref).isEmpty())
    }

    @Test
    fun tooShortConnectionAtTheSameAirport_isAWarning() {
        val a = flight("a", "ORD", "EWR", "2025-01-01T10:00:00Z", "2025-01-01T12:00:00Z")
        val quick = flight("b", "EWR", "BOS", "2025-01-01T12:20:00Z", "2025-01-01T13:20:00Z")
        assertEquals(Level.WARNING, only(Connections.check(listOf(a, quick), ref), "b").level)
        val fine = quick.copy(depUtc = utc("2025-01-01T12:45:00Z"), arrUtc = utc("2025-01-01T13:45:00Z"))
        assertTrue(Connections.check(listOf(a, fine), ref).isEmpty())
    }

    @Test
    fun flightSpeed_over2000IsAnError_over1000AWarning() {
        val supersonic = flight("s", "ORD", "EWR", "2025-01-01T10:00:00Z", "2025-01-01T10:20:00Z", km = 1150.0)
        val brisk = flight("b", "ORD", "EWR", "2025-02-01T10:00:00Z", "2025-02-01T11:05:00Z", km = 1150.0) // 1062 km/h
        val normal = flight("n", "ORD", "EWR", "2025-03-01T10:00:00Z", "2025-03-01T11:20:00Z", km = 1150.0) // 863 km/h, a tailwind
        val issues = Connections.check(listOf(supersonic, brisk, normal), ref)
        assertEquals(Level.ERROR, only(issues, "s").level)
        assertEquals(Kind.FLIGHT_SPEED, only(issues, "b").kind)
        assertEquals(Level.WARNING, only(issues, "b").level)
        assertNull(issues["n"])
    }

    @Test
    fun confirmingAFlight_hidesWarningsButNotErrors() {
        val warning = listOf(Connections.Issue(Level.WARNING, Kind.FLIGHT_SPEED, null, false, "ORD", "EWR", 80, 1150.0, 0))
        val error = warning.map { it.copy(level = Level.ERROR) }
        val f = Flight(id = "f", flightDate = 0L)
        assertEquals(Level.WARNING, Connections.marker(f, warning))
        assertNull(Connections.marker(f.copy(confirmed = true), warning))
        assertEquals(Level.ERROR, Connections.marker(f.copy(confirmed = true), error))
        assertNull(Connections.marker(f, null))
    }

    @Test
    fun flightsWithoutUtcTimes_areSkipped() {
        val waiting = Flight(id = "w", flightDate = 0L, departureIata = "ORD", arrivalIata = "EWR", depHour = 10, arrHour = 12)
        val timed = flight("t", "ORD", "EWR", "1970-01-01T09:00:00Z", "1970-01-01T13:00:00Z")
        assertTrue(Connections.check(listOf(waiting, timed), ref).isEmpty())
    }
}
