package com.luchowl.flybook

import com.luchowl.flybook.data.Airport
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.DistanceUnit
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.SpeedUnit
import com.luchowl.flybook.util.Stats
import com.luchowl.flybook.util.TimeMode
import com.luchowl.flybook.util.Units
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.Locale

/** Times are stored in UTC; local times wait for their airport's time zone; display follows the user's units. */
class UtcTimesTest {

    private lateinit var locale: Locale

    @Before
    fun setUp() {
        locale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        Locale.setDefault(locale)
        Units.distance = DistanceUnit.KM
        Units.speed = SpeedUnit.KMH
        Units.time = TimeMode.LOCAL
    }

    private fun day(iso: String) = Format.parseIso(iso)!!
    private fun utc(iso: String) = Instant.parse(iso).toEpochMilli()

    private val cdg = Airport("CDG", "LFPG", "Charles de Gaulle", "Paris", "France", 49.01, 2.55, "Europe/Paris")
    private val jfk = Airport("JFK", "KJFK", "John F. Kennedy", "New York", "United States", 40.64, -73.78, "America/New_York")
    private val hkg = Airport("HKG", "VHHH", "Hong Kong International", "Hong Kong", "Hong Kong", 22.31, 113.91, "Asia/Hong_Kong")
    private val nrt = Airport("NRT", "RJAA", "Narita", "Tokyo", "Japan", 35.76, 140.39, "Asia/Tokyo")
    private val hnl = Airport("HNL", "PHNL", "Honolulu", "Honolulu", "United States", 21.32, -157.92, "Pacific/Honolulu")
    private val los = Airport("LOS", "DNMM", "Murtala Muhammed", "Lagos", "Nigeria", 6.58, 3.32) // no time zone yet

    private fun ref(vararg airports: Airport) =
        ReferenceData(airports.associateBy { it.iata }, airlines = emptyMap(), planes = emptyMap())

    private val all = ref(cdg, jfk, hkg, nrt, hnl, los)

    @Test
    fun localTimesAreStoredInUtc_withEachAirportsOffset() {
        val summer = Enricher.enrich(
            Flight(id = "1", flightDate = day("2026-07-01"), departureIata = "CDG", arrivalIata = "JFK",
                depHour = 10, depMinute = 0, arrHour = 12, arrMinute = 30), all)
        assertEquals(utc("2026-07-01T08:00:00Z"), summer.depUtc)
        assertEquals(utc("2026-07-01T16:30:00Z"), summer.arrUtc)
        assertEquals(120, summer.depUtcOffset)
        assertEquals(-240, summer.arrUtcOffset)
        assertEquals(-1, summer.depHour) // nothing left waiting for conversion
        assertEquals(-1, summer.arrHour)
        assertEquals(510, summer.durationMinutes)

        val winter = Enricher.enrich(summer.copy(flightDate = day("2026-01-15"), depUtc = null, arrUtc = null,
            depHour = 10, depMinute = 0, arrHour = 12, arrMinute = 30, durationMinutes = 0), all)
        assertEquals(utc("2026-01-15T09:00:00Z"), winter.depUtc) // DST-aware: Paris is UTC+1 in January
        assertEquals(60, winter.depUtcOffset)
    }

    @Test
    fun arrivalOnTheNextDay_showsDayShiftAndOffset() {
        val f = Enricher.enrich(
            Flight(id = "1", flightDate = day("2026-01-15"), departureIata = "CDG", arrivalIata = "HKG",
                depHour = 21, depMinute = 0, arrHour = 15, arrMinute = 0), all)
        assertEquals(utc("2026-01-16T07:00:00Z"), f.arrUtc)
        assertEquals(660, f.durationMinutes)
        assertEquals("21:00 · UTC+01:00", Format.departureDetail(f))
        assertEquals("15:00+1 · UTC+08:00", Format.arrivalDetail(f))
        assertEquals("21:00", Format.departureShort(f))

        Units.time = TimeMode.UTC
        assertEquals("20:00 · UTC", Format.departureDetail(f))
        assertEquals("07:00+1 · UTC", Format.arrivalDetail(f))
        assertEquals("20:00 UTC", Format.departureShort(f))
    }

    @Test
    fun crossingTheDateLine_arrivesBeforeItLeftByTheClock() {
        val f = Enricher.enrich(
            Flight(id = "1", flightDate = day("2026-03-01"), departureIata = "NRT", arrivalIata = "HNL",
                depHour = 22, depMinute = 0, arrHour = 10, arrMinute = 0), all)
        assertEquals(utc("2026-03-01T13:00:00Z"), f.depUtc)
        assertEquals(utc("2026-03-01T20:00:00Z"), f.arrUtc)
        assertEquals(420, f.durationMinutes)
        assertEquals("10:00 · UTC−10:00", Format.arrivalDetail(f))
    }

    @Test
    fun unknownTimeZone_keepsTheLocalTime_untilTheZoneIsKnown() {
        val kept = Enricher.enrich(
            Flight(id = "1", flightDate = day("2026-05-01"), departureIata = "LOS", arrivalIata = "CDG",
                depHour = 10, depMinute = 0, arrHour = 16, arrMinute = 30), all)
        assertNull(kept.depUtc)
        assertNull(kept.arrUtc) // the arrival's date depends on the departure
        assertEquals(10, kept.depHour)
        assertEquals(16, kept.arrHour)
        assertEquals("10:00 · local, UTC offset unknown", Format.departureDetail(kept))
        Units.time = TimeMode.UTC
        assertEquals("10:00 local", Format.departureShort(kept))

        val lagos = los.copy(tz = "Africa/Lagos")
        val converted = Enricher.refreshDerived(kept, ref(lagos, cdg))
        assertEquals(utc("2026-05-01T09:00:00Z"), converted.depUtc)
        assertEquals(utc("2026-05-01T14:30:00Z"), converted.arrUtc)
        assertEquals(-1, converted.depHour)
        assertEquals(330, converted.durationMinutes)
        assertEquals(converted, Enricher.refreshDerived(converted, ref(lagos, cdg))) // nothing more to do
    }

    @Test
    fun utcEntry_isExact_andTheStoredDateBecomesLocal() {
        // 15:30 UTC on 1 March is 00:30 on 2 March in Tokyo.
        val (dep, arr) = FlightTimes.utcTimes(day("2026-03-01"), 15, 30, 23, 0)
        val f = Enricher.enrich(Flight(id = "1", flightDate = day("2026-03-01"), departureIata = "NRT", arrivalIata = "HNL",
            depUtc = dep, arrUtc = arr), all)
        assertEquals(utc("2026-03-01T15:30:00Z"), f.depUtc)
        assertEquals(utc("2026-03-01T23:00:00Z"), f.arrUtc)
        assertEquals(day("2026-03-02"), f.flightDate) // stored: the local departure date
        assertEquals(450, f.durationMinutes)
        assertEquals("00:30 · UTC+09:00", Format.departureDetail(f))
        assertEquals("13:00\u22121 · UTC\u221210:00", Format.arrivalDetail(f)) // lands the day before, by the clock

        Units.time = TimeMode.UTC
        assertEquals(day("2026-03-02"), f.flightDate) // the same in UTC mode
        assertEquals("15:30\u22121 · UTC", Format.departureDetail(f)) // the day before the flight date, in UTC
        assertEquals("23:00\u22121 · UTC", Format.arrivalDetail(f))
    }

    @Test
    fun dateStatistics_stayTheSame_inBothTimeModes() {
        // 00:30 on 1 January 2026 in Tokyo is still 2025 in UTC, but the flight date is 1 January 2026 either way.
        val f = Enricher.enrich(Flight(id = "1", flightDate = day("2026-01-01"), departureIata = "NRT", arrivalIata = "HKG",
            depHour = 0, depMinute = 30), all)
        Units.time = TimeMode.LOCAL
        assertEquals(listOf(2026), Stats.years(listOf(f)))
        assertEquals("00:30", Format.departureShort(f))
        Units.time = TimeMode.UTC
        assertEquals(listOf(2026), Stats.years(listOf(f)))
        assertEquals("15:30\u22121 UTC", Format.departureShort(f))
    }

    @Test
    fun csvExport_isUtc_andReimportsExactly() {
        val f = Enricher.enrich(
            Flight(id = "1", flightDate = day("2026-01-15"), departureIata = "CDG", arrivalIata = "HKG",
                depHour = 21, depMinute = 0, arrHour = 15, arrMinute = 0), all)
        val kept = Enricher.enrich(Flight(id = "2", flightDate = day("2026-05-01"), departureIata = "LOS",
            arrivalIata = "CDG", depHour = 10, depMinute = 0), all)
        val csv = Csv.serialize(listOf(f, kept))
        assertTrue(csv.lines()[0].startsWith("Flight Date,"))
        assertTrue(csv.lines()[0].contains("Scheduled Dep Time (UTC),Scheduled Arr Time (UTC)"))
        assertTrue(csv.contains("2026-01-15 20:00,2026-01-16 07:00"))
        assertTrue(csv.contains("10:00 local"))
        assertTrue(Csv.declaresUtc(csv))

        val (again, keptAgain) = Csv.parseFlights(csv).map { Enricher.enrich(it, all) }
        assertEquals(f.depUtc, again.depUtc)
        assertEquals(f.arrUtc, again.arrUtc)
        assertEquals(f.arrUtcOffset, again.arrUtcOffset)
        assertNull(keptAgain.depUtc)
        assertEquals(10, keptAgain.depHour)
    }

    @Test
    fun import_readsTimesAsLocalOrUtc_asTheUserChose() {
        val csv = "Date,Flight number,From,To,Dep time,Arr time\n2026-07-01,AF1,CDG,JFK,10:00:00,12:30:00\n"
        assertFalse(Csv.declaresUtc(csv))
        val local = Enricher.enrich(Csv.parseFlights(csv).single(), all)
        assertEquals(utc("2026-07-01T08:00:00Z"), local.depUtc)
        val asUtc = Enricher.enrich(Csv.parseFlights(csv, timesAreUtc = true).single(), all)
        assertEquals(utc("2026-07-01T10:00:00Z"), asUtc.depUtc)
        assertEquals(utc("2026-07-01T12:30:00Z"), asUtc.arrUtc)
        assertEquals("12:00 · UTC+02:00", Format.departureDetail(asUtc))
    }

    @Test
    fun earlyAndNightFlights_useTheLocalClock() {
        val early = Flight(id = "1", flightDate = day("2026-07-01"), depUtc = utc("2026-07-01T05:00:00Z"), depUtcOffset = 120)
        val evening = Flight(id = "2", flightDate = day("2026-07-01"), depUtc = utc("2026-07-01T23:00:00Z"), depUtcOffset = -240)
        val waiting = Flight(id = "3", flightDate = day("2026-07-01"), depHour = 23, depMinute = 15)
        val flights = listOf(early, evening, waiting)
        assertEquals(listOf("1"), Stats.earlyFlightList(flights).map { it.id }) // 07:00 in Paris
        assertEquals(listOf("3"), Stats.nightFlightList(flights).map { it.id }) // 19:00 in New York is not night
    }

    @Test
    fun distances_followTheChosenUnit() {
        assertEquals("1,000 km", Format.distance(1000.0))
        assertEquals("10,000+ km", Format.distance(10_000.0, plus = true))
        Units.distance = DistanceUnit.MI
        assertEquals("1,000 mi", Format.distance(1609.344))
        Units.distance = DistanceUnit.NM
        assertEquals("1,000 nm", Format.distance(1852.0))
        assertEquals("—", Format.distance(0.0))
    }

    @Test
    fun speeds_followTheChosenUnit() {
        assertEquals("900 km/h", Format.speed(900.0))
        Units.speed = SpeedUnit.MPH
        assertEquals("1,000 mph", Format.speed(1609.344))
        Units.speed = SpeedUnit.KN
        assertEquals("1,000 kn", Format.speed(1852.0))
    }

    @Test
    fun utcOffsets() {
        assertEquals("UTC+05:30", Format.utcOffset(330))
        assertEquals("UTC−03:30", Format.utcOffset(-210))
        assertEquals("UTC+00:00", Format.utcOffset(0))
    }
}
