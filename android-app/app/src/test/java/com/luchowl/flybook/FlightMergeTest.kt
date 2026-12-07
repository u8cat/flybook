package com.luchowl.flybook

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.util.FlightFields
import com.luchowl.flybook.util.FlightMerge
import com.luchowl.flybook.util.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FlightMergeTest {

    private fun day(iso: String) = Format.parseIso(iso)!!
    private fun utc(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun dl389(id: String, date: String, dep: String, arr: String) = Flight(
        id = id, flightDate = day(date), flightNumber = "DL389", departureIata = "DTW", departureIcao = "KDTW",
        arrivalIata = "PVG", arrivalIcao = "ZSPD", depUtc = utc(dep), arrUtc = utc(arr),
    )

    private val old = dl389("a", "2023-12-25", "2023-12-25T15:41:00Z", "2023-12-26T05:45:00Z")

    @Test
    fun reimportingTheSameFlights_mergesSilently_andKeepsIds() {
        val other = Flight(id = "b", flightDate = day("2024-01-05"), departureIata = "PVG", arrivalIata = "HKG")
        val plan = FlightMerge.plan(listOf(old, other), listOf(old.copy(id = "x"), other.copy(id = "y")))
        assertEquals(listOf("a", "b"), plan.merged.map { it.id })
        assertTrue(plan.conflicts.isEmpty())
        assertTrue(plan.added.isEmpty())
        assertEquals(mapOf("x" to "a", "y" to "b"), plan.matched) // so a backup's tracks can follow their flights
    }

    @Test
    fun valuesOnlyTheImportHas_areAddedWithoutAsking() {
        val plan = FlightMerge.plan(listOf(old), listOf(old.copy(id = "x", registration = "N501DN", seatNumber = "32A")))
        assertTrue(plan.conflicts.isEmpty())
        assertEquals("N501DN", plan.merged.single().registration)
        assertEquals("32A", plan.merged.single().seatNumber)
    }

    @Test
    fun differingValues_areAConflict_settledByTheUsersChoice() {
        val existing = old.copy(registration = "N501DN", notes = "Christmas trip", confirmed = true)
        val imported = old.copy(id = "x", arrUtc = utc("2023-12-26T06:45:00Z"), registration = "N502DN", seatNumber = "32A")
        val conflict = FlightMerge.plan(listOf(existing), listOf(imported)).conflicts.single()
        assertEquals(listOf(FlightFields.Key.ARRIVAL, FlightFields.Key.REGISTRATION), conflict.fields.map { it.key })

        val kept = FlightMerge.keepExisting(existing, imported)
        assertEquals(existing.arrUtc, kept.arrUtc)
        assertEquals("N501DN", kept.registration)
        assertEquals("32A", kept.seatNumber) // only the import had it

        val overridden = FlightMerge.override(existing, imported)
        assertEquals("a", overridden.id)
        assertEquals(imported.arrUtc, overridden.arrUtc)
        assertEquals("N502DN", overridden.registration)
        assertEquals("Christmas trip", overridden.notes) // only the existing entry had it
        assertTrue(overridden.confirmed)

        val chosen = FlightMerge.choose(existing, imported, setOf(FlightFields.Key.ARRIVAL))
        assertEquals(imported.arrUtc, chosen.arrUtc)
        assertEquals("N501DN", chosen.registration)
        assertEquals("", chosen.seatNumber) // not chosen
    }

    @Test
    fun noInferredCorrections_aDifferentDateIsAnotherFlight() {
        val dayBefore = dl389("x", "2023-12-24", "2023-12-24T15:41:00Z", "2023-12-25T05:45:00Z")
        val plan = FlightMerge.plan(listOf(old), listOf(dayBefore))
        assertEquals(listOf("x"), plan.added.map { it.id })
    }

    @Test
    fun sameRouteAndDay_butNoOverlap_isAnotherFlight() {
        val shuttle = { id: String, dep: String, arr: String ->
            Flight(id = id, flightDate = day("2024-05-01"), departureIata = "LGA", arrivalIata = "BOS", depUtc = utc(dep), arrUtc = utc(arr))
        }
        val morning = shuttle("m", "2024-05-01T11:00:00Z", "2024-05-01T12:15:00Z")
        val evening = shuttle("e", "2024-05-01T22:00:00Z", "2024-05-01T23:15:00Z")
        assertEquals(listOf("e"), FlightMerge.plan(listOf(morning), listOf(evening)).added.map { it.id })
    }

    @Test
    fun withoutTimes_sameRouteAndDateMayBeTheSameFlight() {
        val noTimes = Flight(id = "a", flightDate = day("2024-05-01"), departureIata = "LGA", arrivalIata = "BOS", flightNumber = "B6 1")
        val plan = FlightMerge.plan(listOf(noTimes), listOf(noTimes.copy(id = "x", flightNumber = "DL 2")))
        assertEquals(listOf(FlightFields.Key.FLIGHT_NUMBER), plan.conflicts.single().fields.map { it.key })
    }

    @Test
    fun differentRoutes_neverMatch() {
        assertTrue(!FlightMerge.matches(old, old.copy(id = "b", arrivalIata = "PEK", arrivalIcao = "ZBAA")))
    }
}
