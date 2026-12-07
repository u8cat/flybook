package com.luchowl.flybook.util

import com.luchowl.flybook.data.Enricher
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Estimates from a timed track: takeoff and landing (where it passes flying speed), gate departure and arrival, and —
 * with OpenStreetMap — the runway and gate at each end. With OpenStreetMap, each stop is checked: at a gate, stand or
 * apron it counts as the gate; on a taxiway, at a holding point or on a runway it's taxiing (a track that starts in
 * the queue for the runway has no gate departure). Without it, standing still at the very start or end of the track
 * counts as the gate. All functions are pure; [OpenStreetMap] fetches the features.
 */
object TrackAnalysis {
    /** Faster than this (about 117 kt) the aircraft is flying. */
    const val FLYING_MPS = 60.0
    /** Moving less than this from where it stood still counts as standing (GPS jitter, small adjustments). */
    const val STANDING_RADIUS_M = 30.0
    /** Standing at least this long at the start or end of the track means it was at the gate. */
    const val MIN_STAND_MS = 60_000L

    /** Times are epoch millis; points and bearings (degrees true) are where takeoff/landing and the stands happened. */
    data class Estimate(
        val gateOut: Long? = null,
        val takeoff: Long? = null,
        val landing: Long? = null,
        val gateIn: Long? = null,
        val takeoffPoint: Tracks.Point? = null,
        val takeoffBearing: Double? = null,
        val landingPoint: Tracks.Point? = null,
        val landingBearing: Double? = null,
        val startStand: Tracks.Point? = null,
        val endStand: Tracks.Point? = null,
        /** Every stop in the track, in order. */
        val stops: List<Stop> = emptyList(),
    )

    /** The aircraft stood within [STANDING_RADIUS_M] of [point] from [start] to [end] (at least [MIN_STAND_MS]). */
    data class Stop(val start: Long, val end: Long, val point: Tracks.Point)

    /** Where a stop was, judged from OpenStreetMap. */
    enum class Place { GATE, TAXIING, UNKNOWN }

    /** A runway centre line from OpenStreetMap, e.g. ref "09L/27R". */
    data class Runway(val ref: String, val nodes: List<Tracks.Point>)

    /** A gate (aeroway=gate) or aircraft stand (aeroway=parking_position) from OpenStreetMap. */
    data class Stand(val ref: String, val point: Tracks.Point, val isGate: Boolean)

    /** Estimates from the timed points of a track, or null with fewer than three of them. */
    fun analyze(track: List<Tracks.Point>): Estimate? {
        val p = track.filter { it.time != null }.sortedBy { it.time }
        if (p.size < 3) return null
        val speed = DoubleArray(p.size - 1) { i ->
            val dt = (p[i + 1].time!! - p[i].time!!) / 1000.0
            if (dt <= 0) 0.0 else metres(p[i], p[i + 1]) / dt
        }
        // Takeoff: the first of two fast segments in a row; landing: the last. A track that starts or ends in the air
        // has no takeoff or landing in it.
        val t = speed.indices.firstOrNull { i -> speed[i] >= FLYING_MPS && (i == speed.lastIndex || speed[i + 1] >= FLYING_MPS) }
        val l = speed.indices.lastOrNull { i -> speed[i] >= FLYING_MPS && (i == 0 || speed[i - 1] >= FLYING_MPS) }
        val takeoffIndex = t?.takeIf { it > 0 }
        val landingIndex = l?.takeIf { it < speed.lastIndex }?.let { it + 1 }

        // Standing at the start: until the first point that moved more than the radius away.
        val firstMove = p.indices.firstOrNull { metres(p[0], p[it]) > STANDING_RADIUS_M }
        val startStill = firstMove?.let { it - 1 }?.takeIf { it > 0 && p[it].time!! - p[0].time!! >= MIN_STAND_MS }
        val lastMove = p.indices.lastOrNull { metres(p.last(), p[it]) > STANDING_RADIUS_M }
        val endStill = lastMove?.let { it + 1 }?.takeIf { it < p.lastIndex && p.last().time!! - p[it].time!! >= MIN_STAND_MS }

        return Estimate(
            gateOut = startStill?.takeIf { takeoffIndex == null || it <= takeoffIndex }?.let { p[it].time },
            takeoff = takeoffIndex?.let { p[it].time },
            landing = landingIndex?.let { p[it].time },
            gateIn = endStill?.takeIf { landingIndex == null || it >= landingIndex }?.let { p[it].time },
            takeoffPoint = takeoffIndex?.let { p[it] },
            takeoffBearing = takeoffIndex?.let { bearing(p[it], p[it + 1]) },
            landingPoint = landingIndex?.let { p[it] },
            landingBearing = landingIndex?.let { bearing(p[it - 1], p[it]) },
            startStand = startStill?.let { p[0] },
            endStand = endStill?.let { p.last() },
            stops = stops(p),
        )
    }

    /** Periods of at least [MIN_STAND_MS] in which the aircraft stayed within [STANDING_RADIUS_M] of where it stopped. */
    fun stops(track: List<Tracks.Point>): List<Stop> {
        val p = track.filter { it.time != null }.sortedBy { it.time }
        val out = mutableListOf<Stop>()
        var i = 0
        while (i < p.size) {
            var j = i
            while (j + 1 < p.size && metres(p[i], p[j + 1]) <= STANDING_RADIUS_M) j++
            if (p[j].time!! - p[i].time!! >= MIN_STAND_MS) out += Stop(p[i].time!!, p[j].time!!, p[i])
            i = j + 1
        }
        return out
    }

    /**
     * Where [stop] was: on a taxiway or taxilane (35 m from its centre line), at a holding point (60 m) or on a runway
     * (60 m) it's taxiing; else next to an aircraft stand (60 m), on an apron or by a gate (150 m, gates sit at the
     * terminal building) it's at the gate. Taxiing is checked first: after pushback an aircraft stands on the taxilane
     * behind its stand to start engines, still close to the stand, while a parked one is well clear of the centre line
     * (checked against US DOT gate-out times: 1–17 m from it after pushback, 58–96 m when parked).
     */
    fun placeOf(stop: Stop, osm: OpenStreetMap.Features): Place {
        val p = stop.point
        if (osm.taxiways.any { it.size >= 2 && distanceToLine(p, it) <= 35 }) return Place.TAXIING
        if (osm.holdingPoints.any { metres(p, it) <= 60 }) return Place.TAXIING
        if (osm.runways.any { it.nodes.size >= 2 && distanceToLine(p, it.nodes) <= 60 }) return Place.TAXIING
        if (osm.stands.any { !it.isGate && metres(p, it.point) <= 60 }) return Place.GATE
        if (osm.aprons.any { inside(p, it) }) return Place.GATE
        if (osm.stands.any { it.isGate && metres(p, it.point) <= 150 }) return Place.GATE
        return Place.UNKNOWN
    }

    /** The last stop before takeoff that was at a gate: the aircraft left the gate at its end. */
    fun gateDeparture(stops: List<Stop>, takeoff: Long?, osm: OpenStreetMap.Features): Stop? =
        stops.filter { takeoff == null || it.end <= takeoff }.lastOrNull { placeOf(it, osm) == Place.GATE }

    /** The first stop after landing that was at a gate: the aircraft reached the gate at its start. */
    fun gateArrival(stops: List<Stop>, landing: Long?, osm: OpenStreetMap.Features): Stop? =
        stops.filter { landing == null || it.start >= landing }.firstOrNull { placeOf(it, osm) == Place.GATE }

    /** A recording that ends at the stand often stops seconds after the aircraft does: within this, it has arrived. */
    const val ARRIVED_RADIUS_M = 15.0

    /**
     * The gate departure when the track starts at a stand, however briefly it stood there: the last moment, before
     * takeoff, within [STANDING_RADIUS_M] of where it started (a phone's GPS drifts that much while parked). With the
     * point where it stood, for the gate number. Null when the track starts elsewhere, e.g. already taxiing.
     */
    fun departureFromStand(track: List<Tracks.Point>, takeoff: Long?, osm: OpenStreetMap.Features): Pair<Long, Tracks.Point>? {
        val p = track.filter { it.time != null }.sortedBy { it.time }
        val first = p.firstOrNull() ?: return null
        if (placeOf(Stop(first.time!!, first.time, first), osm) != Place.GATE) return null
        val left = p.indexOfLast { (takeoff == null || it.time!! <= takeoff) && metres(it, first) <= STANDING_RADIUS_M }
        if (left < 0 || left == p.lastIndex) return null // it never moved away
        return p[left].time!! to first
    }

    /**
     * The gate arrival when the track ends at a stand, however soon after stopping it ends: the moment the aircraft
     * reached the spot where the track ends (and stayed within [ARRIVED_RADIUS_M] of it). With that point, for the gate
     * number. Null when the track ends elsewhere, e.g. still taxiing.
     */
    fun arrivalAtStand(track: List<Tracks.Point>, landing: Long?, osm: OpenStreetMap.Features): Pair<Long, Tracks.Point>? {
        val p = track.filter { it.time != null }.sortedBy { it.time }
        val end = p.lastOrNull() ?: return null
        if (placeOf(Stop(end.time!!, end.time, end), osm) != Place.GATE) return null
        var k = p.lastIndex
        while (k > 0 && metres(p[k - 1], end) <= ARRIVED_RADIUS_M) k--
        if (landing != null && p[k].time!! < landing) return null // it never flew: not an arrival
        return p[k].time!! to end
    }

    /** Whether [p] lies inside the polygon [ring] (ray casting on lat/lon, fine at airport scale). */
    private fun inside(p: Tracks.Point, ring: List<Tracks.Point>): Boolean {
        if (ring.size < 3) return false
        var inside = false
        var j = ring.lastIndex
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[j]
            if ((a.lat > p.lat) != (b.lat > p.lat) && p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon) inside = !inside
            j = i
        }
        return inside
    }

    /**
     * The runway end used when moving at [bearing] (degrees true) from [point]: the nearest runway (within 1.5 km)
     * whose centre line runs within 20° of it, and the designator of the end facing that way ("27R" of "09L/27R").
     */
    fun runwayFor(point: Tracks.Point, bearing: Double, runways: List<Runway>): String? {
        val best = runways.filter { it.nodes.size >= 2 && it.ref.isNotBlank() }
            .mapNotNull { r ->
                val along = bearing(r.nodes.first(), r.nodes.last())
                val off = abs(angle(bearing, along))
                if (off > 20 && off < 160) return@mapNotNull null
                val d = distanceToLine(point, r.nodes)
                if (d > 1500) null else r to d
            }
            .minByOrNull { it.second }?.first ?: return null
        val ends = best.ref.split('/', '-', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        return ends.minByOrNull { end ->
            val number = end.takeWhile { it.isDigit() }.toIntOrNull() ?: return@minByOrNull 999.0
            abs(angle(bearing, number * 10.0))
        }
    }

    /** The gate nearest [point] (within 150 m), else the aircraft stand (within 75 m) as "Stand 301". */
    fun gateFor(point: Tracks.Point, stands: List<Stand>): String? {
        val gate = stands.filter { it.isGate && it.ref.isNotBlank() }.map { it to metres(point, it.point) }
            .filter { it.second <= 150 }.minByOrNull { it.second }?.first
        if (gate != null) return gate.ref
        val stand = stands.filter { !it.isGate && it.ref.isNotBlank() }.map { it to metres(point, it.point) }
            .filter { it.second <= 75 }.minByOrNull { it.second }?.first
        return stand?.let { "Stand ${it.ref}" }
    }

    fun metres(a: Tracks.Point, b: Tracks.Point): Double = Enricher.geodesicKm(a.lat, a.lon, b.lat, b.lon) * 1000

    /** Initial bearing from [a] to [b] in degrees true, 0–360. */
    fun bearing(a: Tracks.Point, b: Tracks.Point): Double {
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(la2)
        val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** Signed difference a − b in degrees, in (−180, 180]. */
    private fun angle(a: Double, b: Double): Double {
        var d = (a - b) % 360
        if (d > 180) d -= 360
        if (d <= -180) d += 360
        return d
    }

    /** Distance in metres from [p] to the polyline [line], on a local flat projection (fine over a few km). */
    private fun distanceToLine(p: Tracks.Point, line: List<Tracks.Point>): Double {
        val kx = 111_320.0 * cos(Math.toRadians(p.lat))
        val ky = 110_540.0
        fun xy(q: Tracks.Point) = (q.lon - p.lon) * kx to (q.lat - p.lat) * ky
        return line.zipWithNext().minOf { (a, b) ->
            val (ax, ay) = xy(a)
            val (bx, by) = xy(b)
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else ((-ax) * dx + (-ay) * dy) / len2
            val tc = t.coerceIn(0.0, 1.0)
            val cx = ax + tc * dx
            val cy = ay + tc * dy
            sqrt(cx * cx + cy * cy)
        }
    }

    /** Rounds a bearing for display, e.g. 271.6 → 272. */
    fun degrees(bearing: Double): Int = bearing.roundToInt() % 360
}
