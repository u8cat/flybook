package com.luchowl.flybook

import com.luchowl.flybook.data.Airport
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Connections
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.Groups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Connected flights (Flight.grouped): the connection rule, CSV, and the checks. Made-up flights only. */
class GroupsTest {

    private fun utc(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun flight(id: String, from: String, to: String, dep: String, arr: String, booking: String = "") = Flight(
        id = id, flightDate = Format.parseIso(dep.take(10))!!, departureIata = from, arrivalIata = to,
        depUtc = utc(dep), arrUtc = utc(arr), bookingReference = booking,
    )

    // London → Frankfurt → Singapore, then home from Singapore four days later.
    private val first = flight("a", "LHR", "FRA", "2025-03-01T07:00:00Z", "2025-03-01T08:30:00Z", booking = "XYZ789")
    private val second = flight("b", "FRA", "SIN", "2025-03-01T11:00:00Z", "2025-03-02T04:00:00Z")
    private val home = flight("c", "SIN", "LHR", "2025-03-06T15:00:00Z", "2025-03-07T05:00:00Z")

    private fun connected(vararg flights: Flight) = Groups.connectedIds(flights.map(Groups::leg))

    @Test
    fun aFlightFromWhereTheLastOneLanded_withinADay_isAConnection() {
        assertEquals(setOf("b"), connected(first, second, home)) // home leaves 4 days later: a new trip
    }

    @Test
    fun aReturnFlight_isNotAConnection_evenTheSameDay() {
        val back = flight("r", "FRA", "LHR", "2025-03-01T18:00:00Z", "2025-03-01T18:45:00Z")
        assertEquals(emptySet<String>(), connected(first, back))
    }

    @Test
    fun differentBookingReferences_areSeparateTickets_butOneMissingStillConnects() {
        assertEquals(emptySet<String>(), connected(first, second.copy(bookingReference = "QQQ111")))
        assertEquals(setOf("b"), connected(first, second.copy(bookingReference = "xyz789"))) // same code, any case
    }

    @Test
    fun moreThan24Hours_orACancelledFlightBetween_decide() {
        val late = second.copy(depUtc = utc("2025-03-02T09:00:00Z"), arrUtc = utc("2025-03-03T02:00:00Z"))
        assertEquals(emptySet<String>(), connected(first, late)) // 24.5 h after landing
        // A cancelled flight doesn't count as "the flight before": the connection is to the one before it.
        val cancelled = flight("x", "FRA", "MUC", "2025-03-01T09:30:00Z", "2025-03-01T10:30:00Z").copy(cancelled = true)
        assertEquals(setOf("b"), connected(first, cancelled, second))
    }

    @Test
    fun theRule_setsOnlyTheFlightsAsked_andTripsFollowTheFlags() {
        val logbook = listOf(home, second, first) // any order
        val onlyNew = Groups.applyRule(logbook, ids = setOf("c"))
        assertFalse(onlyNew.single { it.id == "b" }.grouped) // not asked: kept as it was
        val all = Groups.applyRule(logbook)
        assertTrue(all.single { it.id == "b" }.grouped)
        assertEquals(listOf(listOf("a", "b"), listOf("c")), Groups.trips(all).map { trip -> trip.map { it.id } })
        assertEquals("a", Groups.previous(all.single { it.id == "b" }, all)?.id)
    }

    @Test
    fun aFlightAddedByHand_joinsTheFlightsBeforeAndAfterIt() {
        // Logged: London → Frankfurt, then (later) Singapore → London. Add the missing Frankfurt → Singapore leg.
        val (added, next) = Groups.onAdded(listOf(first, home), second, keepAddedFlag = false)
        assertTrue(added.grouped)
        assertEquals(null, next) // home leaves days later: still a new trip
        // Add the first leg after the second was logged: the second now connects to it.
        val (firstAdded, secondNow) = Groups.onAdded(listOf(second, home), first, keepAddedFlag = false)
        assertFalse(firstAdded.grouped)
        assertTrue(secondNow!!.grouped)
        // The user's own choice in the form is kept for the added flight; its neighbour still follows the rule.
        val (kept, _) = Groups.onAdded(listOf(first), second.copy(grouped = false), keepAddedFlag = true)
        assertFalse(kept.grouped)
        // Inserted between two connected flights without connecting to the later one: that one is cut loose.
        val stray = flight("s", "FRA", "MUC", "2025-03-01T09:00:00Z", "2025-03-01T10:00:00Z")
        val (_, cut) = Groups.onAdded(listOf(first, second.copy(grouped = true)), stray, keepAddedFlag = false)
        assertFalse(cut!!.grouped)
    }

    @Test
    fun csv_keepsTheFlag_andSaysWhenAFileHasIt() {
        val text = Csv.serialize(listOf(first, second.copy(grouped = true)))
        assertTrue(Csv.declaresConnections(text))
        assertEquals(listOf(false, true), Csv.parseFlights(text).map { it.grouped })
        assertFalse(Csv.declaresConnections("Date,From,To\n2025-03-01,LHR,FRA\n"))
    }

    @Test
    fun aConnectionWithItsOwnPrice_isAWarning_andOneNotFollowingItsFlight_anError() {
        val lhr = Airport("LHR", "EGLL", "Heathrow", "London", "United Kingdom", 51.47, -0.45, "Europe/London")
        val fra = Airport("FRA", "EDDF", "Frankfurt", "Frankfurt", "Germany", 50.03, 8.56, "Europe/Berlin")
        val sin = Airport("SIN", "WSSS", "Changi", "Singapore", "Singapore", 1.36, 103.99, "Asia/Singapore")
        val ref = ReferenceData(listOf(lhr, fra, sin).associateBy { it.iata }, emptyMap(), emptyMap())
        val paid = Connections.check(listOf(first, second.copy(grouped = true, price = 500.0, priceCurrency = "EUR")), ref)
        assertEquals(listOf(Connections.Kind.TRIP_PAYMENT), paid["b"].orEmpty().map { it.kind })
        assertEquals(Connections.Level.WARNING, Connections.marker(second, paid["b"]))
        val broken = Connections.check(listOf(first, home.copy(grouped = true)), ref)
        // (It also gets the usual warning that FRA → SIN can't be covered on the ground in four days.)
        val gap = broken["c"].orEmpty().single { it.kind == Connections.Kind.TRIP_BREAK }
        assertEquals(listOf("FRA", "SIN", Connections.Level.ERROR.name), listOf(gap.from, gap.to, gap.level.name))
        assertEquals(Connections.Level.ERROR, Connections.marker(home.copy(grouped = true, confirmed = true), broken["c"])) // can't be confirmed away
        assertTrue(Connections.check(listOf(first, second.copy(grouped = true)), ref).isEmpty())
    }
}
