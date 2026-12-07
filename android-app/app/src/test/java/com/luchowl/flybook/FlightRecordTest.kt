package com.luchowl.flybook

import com.luchowl.flybook.data.Airport
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Connections
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.FlightFields
import com.luchowl.flybook.util.FlightMerge
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.Tracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Actual times, gates, terminals, runways, belt, booking, status, codeshare, and GPX/KML tracks. */
class FlightRecordTest {

    private fun day(iso: String) = Format.parseIso(iso)!!
    private fun utc(iso: String) = Instant.parse(iso).toEpochMilli()

    private val cdg = Airport("CDG", "LFPG", "Charles de Gaulle", "Paris", "France", 49.0097, 2.5479, "Europe/Paris")
    private val jfk = Airport("JFK", "KJFK", "John F. Kennedy", "New York", "United States", 40.6398, -73.7789, "America/New_York")
    private val los = Airport("LOS", "DNMM", "Murtala Muhammed", "Lagos", "Nigeria", 6.58, 3.32) // no time zone yet
    private val ref = ReferenceData(listOf(cdg, jfk, los).associateBy { it.iata }, emptyMap(), emptyMap())

    private fun wall(iso: String, hour: Int, minute: Int) = FlightTimes.wall(day(iso), hour * 60 + minute)

    /** CDG 22:30 → JFK 00:55 local, scheduled; departs 50 min late, after midnight. Local dates and times as typed. */
    private fun lateNight() = Flight(
        id = "1", flightDate = day("2026-07-01"), departureIata = "CDG", arrivalIata = "JFK",
        depHour = 22, depMinute = 30, arrHour = 0, arrMinute = 55,
        actualDepLocal = wall("2026-07-01", 23, 20), takeoffLocal = wall("2026-07-01", 23, 41),
        landingLocal = wall("2026-07-02", 1, 32), actualArrLocal = wall("2026-07-02", 1, 44),
    )

    @Test
    fun localDatesAndTimes_convertWithTheAirportsZones_andDriveDuration() {
        val f = Enricher.enrich(lateNight(), ref)
        assertEquals(utc("2026-07-01T20:30:00Z"), f.depUtc)
        assertEquals(utc("2026-07-02T04:55:00Z"), f.arrUtc)
        assertEquals(utc("2026-07-01T21:20:00Z"), f.actualDepUtc)
        assertEquals(utc("2026-07-01T21:41:00Z"), f.takeoffUtc)
        assertEquals(utc("2026-07-02T05:32:00Z"), f.landingUtc)
        assertEquals(utc("2026-07-02T05:44:00Z"), f.actualArrUtc)
        assertNull(f.actualDepLocal)
        assertEquals(day("2026-07-01"), f.flightDate) // the scheduled departure date
        assertEquals(50, FlightTimes.delayMinutes(f, departure = true))
        assertEquals(49, FlightTimes.delayMinutes(f, departure = false))
        assertEquals(504, f.durationMinutes) // actual gate to gate: 21:20 → 05:44 UTC
        assertEquals(21, FlightTimes.span(f.actualDepUtc, f.takeoffUtc))
        assertEquals(12, FlightTimes.span(f.landingUtc, f.actualArrUtc))
        assertEquals("23:20 · UTC+02:00", Format.timeDetail(f, FlightTimes.Kind.ACTUAL_DEPARTURE))
        assertEquals("01:44+1 · UTC−04:00", Format.timeDetail(f, FlightTimes.Kind.ACTUAL_ARRIVAL))
        assertEquals("23:20", Format.departureShort(f)) // lists show the actual departure
        assertEquals("50m late", Format.delay(50))
    }

    private val paris = java.time.ZoneId.of("Europe/Paris")
    private val newYork = java.time.ZoneId.of("America/New_York")

    /** Form clocks in FlightTimes.Kind order: scheduled dep, actual dep, takeoff, landing, scheduled arr, actual arr. */
    private fun clocks(vararg hhmm: String?) = hhmm.map { it?.let { t -> t.substringBefore(':').toInt() * 60 + t.substringAfter(':').toInt() } }

    @Test
    fun formDates_followTheFlightDateAndTheTimes() {
        val none = List<Long?>(6) { null }
        val dates = FlightTimes.formDates(day("2026-07-01"), clocks("22:30", "23:20", "23:41", "01:32", "00:55", "01:44"), none,
            inUtc = false, depZone = paris, arrZone = newYork)
        assertEquals(listOf("2026-07-01", "2026-07-01", "2026-07-01", "2026-07-02", "2026-07-02", "2026-07-02").map(::day), dates)
        // A departure just after midnight is the next day, not the day before.
        val late = FlightTimes.formDates(day("2026-07-01"), clocks("22:30", "00:15", "00:30", null, null, null), none, false, paris, newYork)
        assertEquals(listOf(day("2026-07-01"), day("2026-07-02"), day("2026-07-02"), null, null, null), late)
        // A picked date is kept, and the times after it follow it.
        val picked = FlightTimes.formDates(day("2026-07-01"), clocks("22:30", null, null, null, "00:55", "01:10"),
            listOf(null, null, null, null, day("2026-07-03"), null), false, paris, newYork)
        assertEquals(day("2026-07-03"), picked[4])
        assertEquals(day("2026-07-03"), picked[5])
    }

    @Test
    fun formDates_inUtc_putTheDepartureOnTheUtcDateOfTheLocalFlightDate() {
        // NRT 00:30 local on 2 March is 15:30 UTC on 1 March.
        val tokyo = java.time.ZoneId.of("Asia/Tokyo")
        val dates = FlightTimes.formDates(day("2026-03-02"), clocks("15:30", null, null, null, "23:00", null), List(6) { null },
            inUtc = true, depZone = tokyo, arrZone = java.time.ZoneId.of("Pacific/Honolulu"))
        assertEquals(day("2026-03-01"), dates[0])
        assertEquals(day("2026-03-01"), dates[4])
    }

    @Test
    fun utcEntry_placesAllTimesTheSameWay() {
        val placed = FlightTimes.placeUtc(day("2026-07-01"), FlightTimes.Clocks(
            schedDep = 20 * 60 + 30, schedArr = 4 * 60 + 55, actualDep = 21 * 60 + 20, actualArr = 5 * 60 + 44,
            takeoff = 21 * 60 + 41, landing = 5 * 60 + 32,
        ))
        assertEquals(utc("2026-07-02T04:55:00Z"), placed.schedArr)
        assertEquals(utc("2026-07-02T05:44:00Z"), placed.actualArr)
        assertEquals(utc("2026-07-02T05:32:00Z"), placed.landing)
    }

    @Test
    fun actualTimesWait_whileTheAirportsZoneIsUnknown() {
        val f = Enricher.enrich(Flight(id = "1", flightDate = day("2026-05-01"), departureIata = "LOS", arrivalIata = "CDG",
            depHour = 10, depMinute = 0, arrHour = 16, arrMinute = 30, actualDepLocal = wall("2026-05-01", 10, 20)), ref)
        assertNull(f.actualDepUtc)
        assertEquals(wall("2026-05-01", 10, 20), f.actualDepLocal)
        assertEquals("10:20 · local, UTC offset unknown", Format.timeDetail(f, FlightTimes.Kind.ACTUAL_DEPARTURE))
        val lagos = ReferenceData(mapOf("LOS" to los.copy(tz = "Africa/Lagos"), "CDG" to cdg), emptyMap(), emptyMap())
        val later = Enricher.refreshDerived(f, lagos)
        assertEquals(utc("2026-05-01T09:20:00Z"), later.actualDepUtc)
        assertNull(later.actualDepLocal)
    }

    @Test
    fun csv_roundTripsEveryNewField() {
        val f = Enricher.enrich(lateNight().copy(
            depTerminal = "2E", depGate = "K41", depRunway = "26R", arrTerminal = "1", arrGate = "B22", arrRunway = "22L",
            baggageBelt = "5", bookingReference = "ABC123", divertedTo = "EWR", operatingAirlineCode = "DL",
            operatingFlightNumber = "DL8513", price = 4321.05, priceCurrency = "CNY", purchaseDate = day("2026-05-20"),
        ), ref)
        val back = Enricher.enrich(Csv.parseFlights(Csv.serialize(listOf(f))).single(), ref)
        for (kind in FlightTimes.Kind.entries) assertEquals(kind.name, FlightTimes.utc(f, kind), FlightTimes.utc(back, kind))
        assertEquals(
            listOf("2E", "K41", "26R", "1", "B22", "22L", "5", "ABC123", "EWR", "DL", "DL8513"),
            listOf(back.depTerminal, back.depGate, back.depRunway, back.arrTerminal, back.arrGate, back.arrRunway,
                back.baggageBelt, back.bookingReference, back.divertedTo, back.operatingAirlineCode, back.operatingFlightNumber),
        )
        assertEquals(4321.05, back.price!!, 0.0)
        assertEquals("CNY", back.priceCurrency)
        assertEquals(day("2026-05-20"), back.purchaseDate)
        val cancelled = Csv.parseFlights(Csv.serialize(listOf(f.copy(cancelled = true)))).single()
        assertTrue(cancelled.cancelled)
    }

    @Test
    fun import_readsPrices_withTheCurrencyInItsOwnColumnOrInTheAmount() {
        val csv = "Date,From,To,Fare,Currency\n2026-07-01,CDG,JFK,\"1,234.50\",usd\n2026-07-02,JFK,CDG,1234 EUR,\n" +
            "2026-07-03,CDG,JFK,,\n"
        val (a, b, none) = Csv.parseFlights(csv)
        assertEquals(1234.5, a.price!!, 0.0)
        assertEquals("USD", a.priceCurrency)
        assertEquals(1234.0, b.price!!, 0.0)
        assertEquals("EUR", b.priceCurrency)
        assertNull(none.price)
        assertEquals("", none.priceCurrency)
    }

    @Test
    fun prices_mergeAsAmountAndCurrencyTogether() {
        val f = lateNight()
        val priced = f.copy(price = 899.0, priceCurrency = "CNY")
        val price = FlightFields.all.single { it.key == FlightFields.Key.PRICE }
        assertTrue(price in FlightFields.conflicting(priced, f.copy(price = 899.0, priceCurrency = "USD")))
        assertTrue(price !in FlightFields.conflicting(priced, f))
        val filled = FlightFields.fillGaps(f, priced)
        assertEquals(899.0, filled.price!!, 0.0)
        assertEquals("CNY", filled.priceCurrency)
    }

    @Test
    fun import_readsFlightyStyleColumns() {
        val csv = "Date,From,To,Gate Departure (Scheduled),Gate Departure (Actual),Take off (Actual),Landing (Actual),Gate Arrival (Actual),Dep Terminal,Dep Gate,Arr Gate,PNR,Canceled\n" +
                "2026-07-01,CDG,JFK,22:30,23:20,23:41,01:32,01:44,2E,K41,B22,abc123,false\n"
        val f = Enricher.enrich(Csv.parseFlights(csv).single(), ref)
        assertEquals(utc("2026-07-01T21:20:00Z"), f.actualDepUtc)
        assertEquals(utc("2026-07-02T05:44:00Z"), f.actualArrUtc)
        assertEquals("K41", f.depGate)
        assertEquals("abc123", f.bookingReference)
        assertTrue(!f.cancelled)
    }

    @Test
    fun cancelledFlights_areNotChecked_andActualTimesAreUsed() {
        val a = Flight(id = "a", flightDate = 0L, departureIata = "CDG", arrivalIata = "JFK",
            depUtc = utc("2026-07-01T10:00:00Z"), arrUtc = utc("2026-07-01T18:00:00Z"))
        val rebooked = a.copy(id = "b", depUtc = utc("2026-07-01T12:00:00Z"), arrUtc = utc("2026-07-01T20:00:00Z"))
        assertEquals(Connections.Kind.OVERLAP, Connections.check(listOf(a, rebooked), ref)["a"]!!.single().kind)
        assertTrue(Connections.check(listOf(a.copy(cancelled = true), rebooked), ref).isEmpty())
        // Scheduled times are fine, but the delayed first flight overlaps the next one.
        val next = a.copy(id = "c", departureIata = "JFK", arrivalIata = "CDG", depUtc = utc("2026-07-01T20:00:00Z"), arrUtc = utc("2026-07-02T03:00:00Z"))
        val delayed = a.copy(actualDepUtc = utc("2026-07-01T13:00:00Z"), actualArrUtc = utc("2026-07-01T21:00:00Z"))
        assertTrue(Connections.check(listOf(a, next), ref).values.flatten().none { it.kind == Connections.Kind.OVERLAP })
        assertEquals(Connections.Kind.OVERLAP, Connections.check(listOf(delayed, next), ref)["c"]!!.single().kind)
    }

    @Test
    fun newFields_takePartInMergeConflicts() {
        val old = Flight(id = "a", flightDate = day("2026-07-01"), departureIata = "CDG", arrivalIata = "JFK",
            depUtc = utc("2026-07-01T20:30:00Z"), depGate = "K41", trackDistance = 5900.0)
        val new = old.copy(id = "x", depGate = "K43", baggageBelt = "5")
        val conflict = FlightMerge.plan(listOf(old), listOf(new)).conflicts.single()
        assertEquals(listOf(FlightFields.Key.DEPARTURE_INFO), conflict.fields.map { it.key })
        assertEquals("5", FlightMerge.keepExisting(old, new).baggageBelt)
        assertEquals(5900.0, FlightMerge.override(old, new).trackDistance!!, 0.0) // the track stays with the entry
    }

    @Test
    fun gpxAndKmlTracks_areRead_andTheirLengthBecomesTheDistance() {
        val gpx = """<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
            <trkpt lat="49.0097" lon="2.5479"><ele>119</ele></trkpt><trkpt lat="51.0" lon="-20.0"/><trkpt lat="40.6398" lon="-73.7789"/>
            </trkseg></trk></gpx>"""
        val points = Tracks.parse(gpx)
        assertEquals(3, points.size)
        val km = Tracks.lengthKm(points)
        val direct = Enricher.geodesicKm(cdg.lat, cdg.lon, jfk.lat, jfk.lon)
        assertTrue(km > direct)

        val kml = """<kml xmlns="http://www.opengis.net/kml/2.2"><Document><Placemark><Point><coordinates>2.5,49.0,0</coordinates></Point></Placemark>
            <Placemark><LineString><coordinates>2.5479,49.0097,0 -20.0,51.0,10000
            -73.7789,40.6398,0</coordinates></LineString></Placemark></Document></kml>"""
        assertEquals(points.map { it.lat to it.lon }, Tracks.parse(kml).map { it.lat to it.lon }) // the LineString wins over the lone Point
        val gx = """<kml xmlns:gx="http://www.google.com/kml/ext/2.2"><gx:Track><gx:coord>2.5479 49.0097 0</gx:coord><gx:coord>-73.7789 40.6398 0</gx:coord></gx:Track></kml>"""
        assertEquals(2, Tracks.parse(gx).size)
        val placemarks = """<kml><Placemark><Point><coordinates>2.5,49.0</coordinates></Point></Placemark><Placemark><Point><coordinates>-73.7,40.6</coordinates></Point></Placemark></kml>"""
        assertEquals(2, Tracks.parse(placemarks).size)
        assertTrue(Tracks.parse("not a track").isEmpty())
        assertTrue(Tracks.parse("""<?xml version="1.0"?><!DOCTYPE gpx [<!ENTITY x SYSTEM "file:///etc/passwd">]><gpx><trk><trkpt lat="1" lon="&x;"/></trk></gpx>""").isEmpty())
        assertEquals(points.map { it.lat to it.lon }, Tracks.decode(Tracks.encode(points)).map { it.lat to it.lon })

        val tracked = Enricher.enrich(Flight(id = "1", flightDate = 0L, departureIata = "CDG", arrivalIata = "JFK", trackDistance = km), ref)
        assertEquals(km, tracked.distance, 1e-9)
        val untracked = Enricher.enrich(tracked.copy(trackDistance = null), ref)
        assertEquals(direct, untracked.distance, 0.001)
    }

    @Test
    fun parseClock_acceptsCommonForms() {
        val parse = com.luchowl.flybook.ui.screens.parseClock("10:55")
        assertEquals(655, parse)
        assertEquals(655, com.luchowl.flybook.ui.screens.parseClock("1055"))
        assertEquals(595, com.luchowl.flybook.ui.screens.parseClock("955"))
        assertNull(com.luchowl.flybook.ui.screens.parseClock("25:00"))
        assertNull(com.luchowl.flybook.ui.screens.parseClock(""))
    }

    @Test
    fun estimatedSchedule_isMarked_hasNoDelay_andOnlyWarns() {
        val f = Enricher.enrich(lateNight().copy(scheduledEstimated = true, actualDepLocal = null, takeoffLocal = null,
            landingLocal = null, actualArrLocal = null), ref)
        assertEquals("~22:30", Format.departureShort(f))
        assertEquals("22:30 · UTC+02:00 · estimated", Format.timeDetail(f, FlightTimes.Kind.SCHEDULED_DEPARTURE))
        assertTrue(Format.flightDuration(f).startsWith("~"))
        val actual = Enricher.enrich(lateNight().copy(scheduledEstimated = true), ref)
        assertNull(FlightTimes.delayMinutes(actual, departure = true)) // no delay against a guessed schedule
        assertEquals("23:20", Format.departureShort(actual))           // the actual time isn't an estimate
        // Overlapping only by estimated times: a warning, not an error.
        val next = Flight(id = "n", flightDate = day("2026-07-02"), departureIata = "JFK", arrivalIata = "CDG",
            depUtc = utc("2026-07-02T04:00:00Z"), arrUtc = utc("2026-07-02T11:00:00Z"))
        val issue = Connections.check(listOf(f, next), ref)["n"]!!.single()
        assertEquals(Connections.Kind.OVERLAP, issue.kind)
        assertEquals(Connections.Level.WARNING, issue.level)
        assertEquals(Connections.Level.ERROR, Connections.check(listOf(f.copy(scheduledEstimated = false), next), ref)["n"]!!.single().level)
        assertTrue(Csv.parseFlights(Csv.serialize(listOf(f))).single().scheduledEstimated)
    }

    @Test
    fun anExplicitArrivalDate_allowsFlightsLongerThanADay() {
        val auto = Enricher.enrich(Flight(id = "1", flightDate = day("2026-07-01"), departureIata = "CDG", arrivalIata = "JFK",
            depHour = 10, depMinute = 0, arrHour = 18, arrMinute = 0), ref)
        assertEquals(utc("2026-07-01T22:00:00Z"), auto.arrUtc)
        val long = Enricher.enrich(auto.copy(depUtc = null, arrUtc = null, depHour = 10, depMinute = 0, arrHour = 18, arrMinute = 0,
            arrLocalDate = day("2026-07-02"), durationMinutes = 0), ref)
        assertEquals(utc("2026-07-02T22:00:00Z"), long.arrUtc)
        assertEquals(38 * 60, long.durationMinutes)
        assertNull(long.arrLocalDate) // the arrival is in UTC now
        assertEquals("18:00+1 · UTC\u221204:00", Format.timeDetail(long, FlightTimes.Kind.SCHEDULED_ARRIVAL))
        // UTC entry and CSV files with an arrival date column work the same way.
        val utcPlaced = FlightTimes.placeUtc(day("2026-07-01"), FlightTimes.Clocks(schedDep = 8 * 60, schedArr = 22 * 60, schedArrDays = 1))
        assertEquals(utc("2026-07-02T22:00:00Z"), utcPlaced.schedArr)
        val csv = "date,origin,destination,departure_time,arrival_time,arrival_date\n2026-07-01,CDG,JFK,10:00,18:00,2026-07-02\n"
        assertEquals(utc("2026-07-02T22:00:00Z"), Enricher.enrich(Csv.parseFlights(csv).single(), ref).arrUtc)
    }

    @Test
    fun aChosenArrivalDate_waitsWithItsClock_whileTheZoneIsUnknown() {
        val f = Enricher.enrich(Flight(id = "1", flightDate = day("2026-05-01"), departureIata = "CDG", arrivalIata = "LOS",
            depHour = 22, depMinute = 0, arrHour = 6, arrMinute = 0, arrLocalDate = day("2026-05-03")), ref)
        assertNull(f.arrUtc)
        assertEquals(day("2026-05-03"), f.arrLocalDate)
        assertEquals("06:00+2 · local, UTC offset unknown", Format.timeDetail(f, FlightTimes.Kind.SCHEDULED_ARRIVAL))
        val lagos = ReferenceData(mapOf("LOS" to los.copy(tz = "Africa/Lagos"), "CDG" to cdg), emptyMap(), emptyMap())
        assertEquals(utc("2026-05-03T05:00:00Z"), Enricher.refreshDerived(f, lagos).arrUtc)
    }

    @Test
    fun theFlightDate_isTheSameInBothTimeModes_andDayMarkersCountFromIt() {
        // CDG 00:30 local on 2 July is 22:30 UTC on 1 July: the flight date stays 2 July.
        val f = Enricher.enrich(Flight(id = "1", flightDate = day("2026-07-02"), departureIata = "CDG", arrivalIata = "JFK",
            depHour = 0, depMinute = 30, arrHour = 2, arrMinute = 55), ref)
        assertEquals(day("2026-07-02"), f.flightDate)
        assertEquals("00:30 · UTC+02:00", Format.timeDetail(f, FlightTimes.Kind.SCHEDULED_DEPARTURE))
        val inUtc = FlightTimes.clock(f, FlightTimes.Kind.SCHEDULED_DEPARTURE, inUtc = true)!!
        assertEquals(22 to 30, inUtc.hour to inUtc.minute)
        assertEquals(-1, inUtc.dayShift) // the day before the flight date
        assertEquals("22:30\u22121", Format.clock(inUtc))
    }

    @Test
    fun localTimesWaitingForAZone_keepTheirDates_throughCsv() {
        val f = Enricher.enrich(Flight(id = "1", flightDate = day("2026-05-01"), departureIata = "LOS", arrivalIata = "CDG",
            depHour = 23, depMinute = 50, actualDepLocal = wall("2026-05-02", 0, 40)), ref)
        val csv = Csv.serialize(listOf(f))
        assertTrue(csv, csv.contains("2026-05-02 00:40 local"))
        assertTrue(csv, csv.contains("2026-05-01 23:50 local"))
        val back = Enricher.enrich(Csv.parseFlights(csv, timesAreUtc = true).single(), ref)
        assertEquals(wall("2026-05-02", 0, 40), back.actualDepLocal)
        assertEquals(day("2026-05-01"), back.flightDate)
        assertEquals("00:40+1 · local, UTC offset unknown", Format.timeDetail(back, FlightTimes.Kind.ACTUAL_DEPARTURE))
    }

    @Test
    fun localDateTimeCells_keepTheirDate_onImport() {
        // A local departure cell's own date is the flight date; other local cells keep theirs.
        val csv = "Date,From,To,Gate Departure (Scheduled),Gate Arrival (Scheduled),Gate Arrival (Actual)\n" +
            "2026-07-01,CDG,JFK,2026-07-02T00:30,2026-07-02T02:55,2026-07-03T01:10\n"
        val f = Enricher.enrich(Csv.parseFlights(csv).single(), ref)
        assertEquals(day("2026-07-02"), f.flightDate)
        assertEquals(utc("2026-07-01T22:30:00Z"), f.depUtc)
        assertEquals(utc("2026-07-02T06:55:00Z"), f.arrUtc)
        assertEquals(utc("2026-07-03T05:10:00Z"), f.actualArrUtc) // a day late, as dated
    }

    @Test
    fun terminals_areComparedByName_howeverWritten() {
        val a = Flight(id = "a", flightDate = 0L, departureIata = "DTW", arrivalIata = "LGA",
            depTerminal = "Terminal 4", arrTerminal = "Evans Terminal")
        val sameNames = a.copy(id = "b", depTerminal = "T4", arrTerminal = "evans terminal")
        assertEquals(emptyList<FlightFields.Key>(), FlightFields.differing(a, sameNames).map { it.key })
        // Another name for the same terminal is still another value: the app can't know they're one place.
        val renamed = a.copy(id = "c", depTerminal = "4", arrTerminal = "North Terminal")
        assertEquals(listOf(FlightFields.Key.ARRIVAL_INFO), FlightFields.differing(a, renamed).map { it.key })
    }
}
