package com.luchowl.flybook

import com.luchowl.flybook.util.OpenStreetMap
import com.luchowl.flybook.util.TrackAnalysis
import com.luchowl.flybook.util.Tracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.cos

class TrackAnalysisTest {

    private fun utc(iso: String) = Instant.parse(iso).toEpochMilli()
    private val t0 = utc("2026-07-01T20:30:00Z")
    private val lat0 = 49.0
    private val lon0 = 2.5

    /** A point [east] metres east and [north] metres north of the origin, [s] seconds after t0. */
    private fun at(east: Double, s: Int, north: Double = 0.0) = Tracks.Point(
        lat0 + north / 110_540.0, lon0 + east / (111_320.0 * cos(Math.toRadians(lat0))), time = t0 + s * 1000L,
    )

    /** At the gate 4 min (with jitter), taxi 6 min, take off eastwards, fly, land, taxi, at the gate 3 min. */
    private fun flight(): List<Tracks.Point> = buildList {
        for (s in 0..240 step 30) add(at(if (s % 60 == 0) 0.0 else 4.0, s))          // standing, a few metres of jitter
        var x = 0.0
        for (s in 270..600 step 30) { x += 240.0; add(at(x, s)) }                     // taxi at 8 m/s
        for ((s, v) in listOf(610 to 30.0, 620 to 50.0, 630 to 70.0, 640 to 80.0, 660 to 90.0)) { x += v * 10; add(at(x, s)) }
        for (s in 720..3600 step 60) { x += 220.0 * 60; add(at(x, s)) }               // flying
        for ((s, v) in listOf(3610 to 70.0, 3620 to 30.0, 3630 to 15.0)) { x += v * 10; add(at(x, s)) } // touchdown, braking
        for (s in 3660..3900 step 30) { x += 200.0; add(at(x, s)) }                   // taxi in
        for (s in 3930..4110 step 30) add(at(x + if (s % 60 == 0) 3.0 else 0.0, s))  // at the gate
    }

    @Test
    fun timesAreEstimatedFromSpeedAndStanding() {
        val e = TrackAnalysis.analyze(flight())!!
        assertEquals(t0 + 240_000L, e.gateOut)   // last moment standing at the gate
        assertEquals(t0 + 620_000L, e.takeoff)   // start of the first two fast segments (50 → 70 m/s)
        assertEquals(t0 + 3610_000L, e.landing)  // end of the last fast segment
        assertEquals(t0 + 3900_000L, e.gateIn)   // first moment standing at the gate
        assertEquals(90.0, e.takeoffBearing!!, 1.0)
        assertEquals(90.0, e.landingBearing!!, 1.0)
    }

    @Test
    fun trackThatStartsInTheAirOrWithoutTimes_givesLess() {
        val airborne = flight().filter { it.time!! >= t0 + 1_200_000L }
        val e = TrackAnalysis.analyze(airborne)!!
        assertNull(e.takeoff)
        assertNull(e.gateOut)
        assertEquals(t0 + 3610_000L, e.landing)
        assertNull(TrackAnalysis.analyze(flight().map { it.copy(time = null) }))
    }

    @Test
    fun runwayAndEndDesignatorFromOpenStreetMapGeometry() {
        // Two parallel east-west runways 400 m apart: 09L/27R to the north, 09R/27L to the south.
        val north = TrackAnalysis.Runway("09L/27R", listOf(at(-2000.0, 0, 200.0), at(2000.0, 0, 200.0)))
        val south = TrackAnalysis.Runway("09R/27L", listOf(at(-2000.0, 0, -200.0), at(2000.0, 0, -200.0)))
        val crossing = TrackAnalysis.Runway("18/36", listOf(at(0.0, 0, -2000.0), at(0.0, 0, 2000.0)))
        val runways = listOf(north, south, crossing)
        assertEquals("09R", TrackAnalysis.runwayFor(at(-500.0, 0, -190.0), 91.0, runways))
        assertEquals("27R", TrackAnalysis.runwayFor(at(500.0, 0, 205.0), 268.0, runways))
        assertEquals("36", TrackAnalysis.runwayFor(at(10.0, 0, 0.0), 2.0, runways))
        assertNull(TrackAnalysis.runwayFor(at(0.0, 0, 6000.0), 90.0, runways)) // nowhere near a runway
    }

    @Test
    fun gatePreferred_elseStand() {
        val stands = listOf(
            TrackAnalysis.Stand("K41", at(60.0, 0), isGate = true),
            TrackAnalysis.Stand("301", at(10.0, 0), isGate = false),
            TrackAnalysis.Stand("K43", at(400.0, 0), isGate = true),
        )
        assertEquals("K41", TrackAnalysis.gateFor(at(0.0, 0), stands))
        assertEquals("Stand 301", TrackAnalysis.gateFor(at(0.0, 0), stands.filter { !it.isGate }))
        assertNull(TrackAnalysis.gateFor(at(1000.0, 0), stands))
    }

    @Test
    fun timedTracksAreReadFromGpxAndKml() {
        val gpx = """<gpx><trk><trkseg>
            <trkpt lat="49.0" lon="2.5"><ele>119</ele><time>2026-07-01T20:30:00Z</time></trkpt>
            <trkpt lat="49.001" lon="2.5"><time>2026-07-01T20:30:30.500+00:00</time></trkpt></trkseg></trk></gpx>"""
        val g = Tracks.parse(gpx)
        assertEquals(119.0, g[0].alt!!, 0.0)
        assertEquals(t0, g[0].time)
        assertEquals(t0 + 30_500L, g[1].time)

        val gx = """<kml xmlns:gx="http://www.google.com/kml/ext/2.2"><Placemark><gx:Track>
            <when>2026-07-01T20:30:00Z</when><when>2026-07-01T20:31:00Z</when>
            <gx:coord>2.5 49.0 120</gx:coord><gx:coord>2.51 49.0 300</gx:coord></gx:Track></Placemark></kml>"""
        val k = Tracks.parse(gx)
        assertEquals(listOf(t0, t0 + 60_000L), k.map { it.time })
        assertEquals(300.0, k[1].alt!!, 0.0)

        // Flightradar24-style: one placemark per point, each with its own time.
        val fr24 = """<kml><Document>
            <Placemark><TimeStamp><when>2026-07-01T20:30:00Z</when></TimeStamp><Point><coordinates>2.5,49.0,120</coordinates></Point></Placemark>
            <Placemark><Point><coordinates>2.51,49.0,300</coordinates></Point><TimeStamp><when>2026-07-01T20:31:00Z</when></TimeStamp></Placemark>
            </Document></kml>"""
        assertEquals(listOf(t0, t0 + 60_000L), Tracks.parse(fr24).map { it.time })
    }

    @Test
    fun overpassResponseIsParsed_andQueriesOnlyWhatIsNeeded() {
        val json = """{"elements":[
            {"type":"way","id":1,"tags":{"aeroway":"runway","ref":"09L/27R"},"geometry":[{"lat":49.0,"lon":2.4},{"lat":49.0,"lon":2.6}]},
            {"type":"node","id":2,"lat":49.01,"lon":2.55,"tags":{"aeroway":"gate","ref":"K41"}},
            {"type":"way","id":3,"tags":{"aeroway":"parking_position","ref":"301"},"geometry":[{"lat":49.02,"lon":2.5},{"lat":49.0202,"lon":2.5002}]},
            {"type":"node","id":4,"lat":49.03,"lon":2.5,"tags":{"aeroway":"holding_position"}}]}"""
        val f = OpenStreetMap.parse(json)
        assertEquals(listOf("09L/27R"), f.runways.map { it.ref })
        assertEquals(listOf("K41" to true, "301" to false), f.stands.map { it.ref to it.isGate })
        assertEquals(49.0201, f.stands[1].point.lat, 1e-9)

        val q = OpenStreetMap.query(at(0.0, 0), emptyList())
        assertTrue(q.contains("way[\"aeroway\"=\"runway\"](around:3000,49.000000,2.500000)"))
        assertTrue(!q.contains("gate"))
        assertTrue(OpenStreetMap.query(null, listOf(at(0.0, 0))).contains("taxiway"))
    }

    /** OSM around a small apron: stand 301 at the origin, a taxiway running east 300 m north, a holding point. */
    private val airside = OpenStreetMap.Features(
        runways = listOf(TrackAnalysis.Runway("09/27", listOf(at(-3000.0, 0, 1500.0), at(3000.0, 0, 1500.0)))),
        stands = listOf(TrackAnalysis.Stand("301", at(0.0, 0), isGate = false), TrackAnalysis.Stand("B7", at(0.0, 0, -90.0), isGate = true)),
        taxiways = listOf(listOf(at(-2000.0, 0, 300.0), at(2000.0, 0, 300.0))),
        holdingPoints = listOf(at(1000.0, 0, 1400.0)),
        aprons = listOf(listOf(at(-500.0, 0, -200.0), at(500.0, 0, -200.0), at(500.0, 0, 150.0), at(-500.0, 0, 150.0))),
    )

    private fun stopAt(east: Double, north: Double, s: Int) = TrackAnalysis.Stop(t0 + s * 1000L, t0 + (s + 120) * 1000L, at(east, s, north))

    @Test
    fun stopsAreTold_atTheGate_fromTaxiing() {
        assertEquals(TrackAnalysis.Place.GATE, TrackAnalysis.placeOf(stopAt(20.0, 10.0, 0), airside))       // at stand 301
        assertEquals(TrackAnalysis.Place.GATE, TrackAnalysis.placeOf(stopAt(-400.0, 0.0, 0), airside))      // elsewhere on the apron
        assertEquals(TrackAnalysis.Place.TAXIING, TrackAnalysis.placeOf(stopAt(800.0, 310.0, 0), airside))  // on the taxiway
        assertEquals(TrackAnalysis.Place.TAXIING, TrackAnalysis.placeOf(stopAt(1010.0, 1390.0, 0), airside)) // holding point
        assertEquals(TrackAnalysis.Place.UNKNOWN, TrackAnalysis.placeOf(stopAt(5000.0, -5000.0, 0), airside))
    }

    @Test
    fun aTrackStartingOrEndingAtAStand_givesGateTimes_evenWithoutAMinutesStop() {
        // Stand 12 at the origin, its taxilane 50 m north.
        val apron = OpenStreetMap.Features(
            runways = emptyList(),
            stands = listOf(TrackAnalysis.Stand("12", at(0.0, 0), isGate = false)),
            taxiways = listOf(listOf(at(-500.0, 0, 50.0), at(500.0, 0, 50.0))),
        )
        // Parked 20 s (GPS drifting a few metres), pushed back onto the taxilane, then taxiing away east.
        val departing = listOf(at(0.0, 0, 5.0), at(2.0, 10, 4.0), at(1.0, 20, 6.0), at(0.0, 30, 20.0), at(0.0, 40, 40.0),
            at(0.0, 50, 50.0), at(50.0, 60, 50.0), at(150.0, 70, 50.0), at(300.0, 80, 50.0))
        val out = TrackAnalysis.departureFromStand(departing, takeoff = null, apron)!!
        assertEquals(t0 + 30_000L, out.first) // the last moment within 30 m of where it was parked
        assertEquals("Stand 12", TrackAnalysis.gateFor(out.second, apron.stands))
        // Taxiing in along the taxilane, turning onto the stand, stopping; the recording ends 10 s later.
        val arriving = listOf(at(300.0, 0, 50.0), at(150.0, 10, 50.0), at(50.0, 20, 50.0), at(5.0, 30, 45.0), at(2.0, 40, 25.0),
            at(0.0, 50, 6.0), at(1.0, 55, 5.0), at(0.0, 60, 6.0))
        assertEquals(t0 + 50_000L, TrackAnalysis.arrivalAtStand(arriving, landing = null, apron)!!.first)
        // Starting on the taxilane (already pushed back), or ending there (still taxiing): nothing to tell.
        assertNull(TrackAnalysis.departureFromStand(departing.drop(5), takeoff = null, apron))
        assertNull(TrackAnalysis.arrivalAtStand(arriving.take(3), landing = null, apron))
    }

    @Test
    fun theEngineStartStopAfterPushback_isTaxiing_thoughNextToTheStand() {
        // Stand 12 with its taxilane 50 m behind it: parked, the aircraft is clear of the centre line; pushed back,
        // it stands on the line, still within 60 m of the stand.
        val apron = OpenStreetMap.Features(
            runways = emptyList(),
            stands = listOf(TrackAnalysis.Stand("12", at(0.0, 0), isGate = false)),
            taxiways = listOf(listOf(at(-500.0, 0, 50.0), at(500.0, 0, 50.0))),
        )
        assertEquals(TrackAnalysis.Place.GATE, TrackAnalysis.placeOf(stopAt(0.0, 8.0, 0), apron))
        assertEquals(TrackAnalysis.Place.TAXIING, TrackAnalysis.placeOf(stopAt(-15.0, 47.0, 300), apron))
    }

    @Test
    fun gateDeparture_isTheLastGateStopBeforeTakeoff_notAQueueStop() {
        val atGate = stopAt(10.0, 0.0, 0)
        val queue1 = stopAt(600.0, 300.0, 1200)
        val queue2 = stopAt(1000.0, 1400.0, 1800)
        val takeoff = t0 + 2400_000L
        assertEquals(atGate, TrackAnalysis.gateDeparture(listOf(atGate, queue1, queue2), takeoff, airside))
        // A track that starts in the queue (like a Flightradar24 track after pushback) has no gate departure.
        assertNull(TrackAnalysis.gateDeparture(listOf(queue1, queue2), takeoff, airside))
        // On arrival: the first stop at a gate after landing, past a stop on the taxiway.
        val landing = t0 + 3000_000L
        val waitOnTaxiway = stopAt(800.0, 300.0, 3100)
        val arrived = stopAt(-10.0, 5.0, 3400)
        assertEquals(arrived, TrackAnalysis.gateArrival(listOf(waitOnTaxiway, arrived), landing, airside))
        assertEquals("B7", TrackAnalysis.gateFor(arrived.point, airside.stands)) // the gate serving stand 301
    }

    @Test
    fun stopsAreFoundInATrack() {
        val stops = TrackAnalysis.stops(flight())
        assertEquals(t0, stops.first().start)          // standing at the gate from the start
        assertEquals(t0 + 240_000L, stops.first().end)
        assertTrue(stops.last().end == t0 + 4110_000L) // and at the end
    }
}
