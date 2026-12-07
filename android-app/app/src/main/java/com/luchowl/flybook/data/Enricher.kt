package com.luchowl.flybook.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.asin
import kotlin.math.tan
import kotlin.math.pow
import kotlin.math.atan2
import kotlin.math.atan
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Flight enrichment: computes distance, duration and fills in names from
 * reference data. Returns a new Flight.
 */
object Enricher {

    private const val EARTH_RADIUS_KM = 6371.0

    /** Maps numeric/abbreviated cabin class codes to readable names (e.g. "1" -> "Economy"). */
    fun normalizeCabinClass(raw: String): String {
        val v = raw.trim()
        if (v.isEmpty()) return ""
        return when (v.uppercase(Locale.ROOT)) {
            "0", "1", "Y", "M", "ECON", "ECO", "ECONOMY", "TOURIST", "COACH" -> "Economy"
            "2", "B", "C", "J", "R", "BIZ", "BUSINESS", "CLUB", "PREMIER" -> "Business"
            "3", "F", "FIRST", "SUITE" -> "First"
            "4", "PE", "PY", "W", "PREMIUM", "PREMIUM ECONOMY", "PREMIUM Y", "ECONOMY+" -> "Premium Economy"
            "5", "PRIVATE" -> "Private"
            else -> v
        }
    }

    /** Flightradar24 codes 1/2/3 (0 = not set), OpenFlights W/M/A, or the names themselves. */
    fun normalizeSeatType(raw: String): String {
        val v = raw.trim()
        return when (v.uppercase(Locale.ROOT)) {
            "", "0" -> ""
            "1", "W", "WINDOW" -> "Window"
            "2", "M", "MIDDLE" -> "Middle"
            "3", "A", "AISLE" -> "Aisle"
            else -> v
        }
    }

    /** Flightradar24 codes 1/2/3/4 (0 = not set), OpenFlights L/B/C/O, or the names themselves. */
    fun normalizeFlightReason(raw: String): String {
        val v = raw.trim()
        return when (v.uppercase(Locale.ROOT)) {
            "", "0" -> ""
            "1", "L", "LEISURE" -> "Leisure"
            "2", "B", "BUSINESS" -> "Business"
            "3", "C", "CREW" -> "Crew"
            "4", "O", "OTHER" -> "Other"
            else -> v
        }
    }

    /**
     * Shortest distance in km between two points on the WGS-84 ellipsoid (geodesic, Vincenty's inverse formula:
     * accurate to well under a metre). Falls back to [haversine] for nearly antipodal points, where it does not
     * converge.
     */
    fun geodesicKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1.isNaN() || lon1.isNaN() || lat2.isNaN() || lon2.isNaN()) return 0.0
        val a = 6378137.0
        val f = 1 / 298.257223563
        val b = a * (1 - f)
        val l = Math.toRadians(lon2 - lon1)
        val u1 = atan((1 - f) * tan(Math.toRadians(lat1)))
        val u2 = atan((1 - f) * tan(Math.toRadians(lat2)))
        val sinU1 = sin(u1)
        val cosU1 = cos(u1)
        val sinU2 = sin(u2)
        val cosU2 = cos(u2)
        var lambda = l
        repeat(200) {
            val sinLambda = sin(lambda)
            val cosLambda = cos(lambda)
            val sinSigma = sqrt((cosU2 * sinLambda).pow(2) + (cosU1 * sinU2 - sinU1 * cosU2 * cosLambda).pow(2))
            if (sinSigma == 0.0) return 0.0 // same point
            val cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda
            val sigma = atan2(sinSigma, cosSigma)
            val sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma
            val cos2Alpha = 1 - sinAlpha * sinAlpha
            val cos2SigmaM = if (cos2Alpha != 0.0) cosSigma - 2 * sinU1 * sinU2 / cos2Alpha else 0.0 // along the equator
            val c = f / 16 * cos2Alpha * (4 + f * (4 - 3 * cos2Alpha))
            val previous = lambda
            lambda = l + (1 - c) * f * sinAlpha *
                (sigma + c * sinSigma * (cos2SigmaM + c * cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM)))
            if (abs(lambda) > PI) return haversine(lat1, lon1, lat2, lon2)
            if (abs(lambda - previous) < 1e-12) {
                val uSq = cos2Alpha * (a * a - b * b) / (b * b)
                val bigA = 1 + uSq / 16384 * (4096 + uSq * (-768 + uSq * (320 - 175 * uSq)))
                val bigB = uSq / 1024 * (256 + uSq * (-128 + uSq * (74 - 47 * uSq)))
                val deltaSigma = bigB * sinSigma * (cos2SigmaM + bigB / 4 * (cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM) -
                    bigB / 6 * cos2SigmaM * (-3 + 4 * sinSigma * sinSigma) * (-3 + 4 * cos2SigmaM * cos2SigmaM)))
                return b * bigA * (sigma - deltaSigma) / 1000.0
            }
        }
        return haversine(lat1, lon1, lat2, lon2)
    }

    /** The geodesic distance between two airports in km, rounded to the metre; null without both positions. */
    fun airportDistanceKm(dep: Airport?, arr: Airport?): Double? {
        if (dep == null || arr == null) return null
        if ((dep.lat == 0.0 && dep.lon == 0.0) || (arr.lat == 0.0 && arr.lon == 0.0)) return null // unknown position
        return Math.round(geodesicKm(dep.lat, dep.lon, arr.lat, arr.lon) * 1000) / 1000.0
    }

    /** Great-circle distance on a sphere (mean radius): the fallback of [geodesicKm]. */
    fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1.isNaN() || lon1.isNaN() || lat2.isNaN() || lon2.isNaN()) return 0.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * asin(sqrt(a))
        return EARTH_RADIUS_KM * c
    }

    private val CSERIES_CODES = setOf("CS1", "CS3", "BCS1", "BCS3")

    /**
     * CSeries is now Airbus A220; older data still carries the old name/codes.
     * Returns (name, icao) for the A220 equivalent, or null when not a CSeries.
     */
    private fun cseriesToA220(type: String, name: String): Pair<String, String>? {
        val t = type.uppercase(Locale.ROOT)
        val n = name.uppercase(Locale.ROOT)
        if (t !in CSERIES_CODES && "CS100" !in n && "CS300" !in n && "CSERIES" !in n) return null
        val is100 = t in setOf("CS1", "BCS1") || "CS100" in n
        return if (is100) "Airbus A220-100" to "BCS1" else "Airbus A220-300" to "BCS3"
    }

    /**
     * Flight duration in minutes, converting local dep/arr times to UTC with each
     * airport's timezone. IANA zones (Airport.tz) resolve DST per date; without zone
     * data this falls back to assuming both airports share a timezone.
     */
    fun durationMinutes(flightDate: Long, depHour: Int, depMinute: Int, arrHour: Int, arrMinute: Int,
                        dep: Airport?, arr: Airport?): Int {
        if (depHour !in 0..23 || arrHour !in 0..23 || depMinute !in 0..59 || arrMinute !in 0..59) return 0
        val depZone = FlightTimes.zoneOf(dep)
        val arrZone = FlightTimes.zoneOf(arr)
        if (depZone != null && arrZone != null) {
            val date = LocalDate.ofInstant(Instant.ofEpochMilli(flightDate), ZoneOffset.UTC)
            val depInstant = ZonedDateTime.of(date, LocalTime.of(depHour, depMinute), depZone).toInstant()
            fun arrAt(d: LocalDate): Instant =
                ZonedDateTime.of(d, LocalTime.of(arrHour, arrMinute), arrZone).toInstant()
            val arrInstant = if (arrAt(date) > depInstant) arrAt(date) else arrAt(date.plusDays(1))
            return Duration.between(depInstant, arrInstant).toMinutes().toInt()
        }
        // ponytail: no zone data — assume one shared timezone, wrap to next day if arr < dep
        val depMin = depHour * 60 + depMinute
        val arrMin = arrHour * 60 + arrMinute
        return if (arrMin >= depMin) arrMin - depMin else (24 * 60 - depMin) + arrMin
    }

    /**
     * The airline the flight's codes clearly meant on its date. When both codes are known they must agree;
     * otherwise there is no clear record and the name from the import file is kept.
     */
    private fun airlineOn(flight: Flight, ref: ReferenceData): Airline? {
        val iata = flight.airlineIata
        val icao = flight.airlineIcao
        val byIata = ref.airlineOn(iata, flight.flightDate)
        val byIcao = ref.airlineOn(icao, flight.flightDate)
        return when {
            byIata != null && (icao.isEmpty() || byIata.icao.isEmpty() || byIata.icao.equals(icao, true)) -> byIata
            byIcao != null && (iata.isEmpty() || byIcao.iata.isEmpty() || byIcao.iata.equals(iata, true)) -> byIcao
            else -> null
        } ?: ref.airlineByName(flight.airlineName)
    }

    /**
     * Only the derived values of [enrich]: converts kept local times to UTC where the airports' zones are now known,
     * and recomputes duration and distance (e.g. after a reference data update or the v4 migration), leaving names
     * and other fields alone.
     */
    fun refreshDerived(flight: Flight, ref: ReferenceData): Flight {
        val dep = datedAirport(flight.departureIata.ifEmpty { flight.departureIcao }, flight.flightDate, ref)
        val arr = datedAirport(flight.arrivalIata.ifEmpty { flight.arrivalIcao }, flight.flightDate, ref)
        val timed = FlightTimes.resolve(flight, dep, arr)
        return timed.copy(
            durationMinutes = FlightTimes.minutesBetween(timed) ?: timed.durationMinutes,
            distance = timed.trackDistance ?: airportDistanceKm(dep, arr) ?: timed.distance,
        )
    }

    private fun datedAirport(code: String, date: Long, ref: ReferenceData): Airport? =
        ref.airportOn(code, date) ?: ref.airport(code)

    /**
     * Duration from the UTC times when both are known (they are the source of truth), else the stored or imported
     * duration, else the local clocks (assuming one shared zone when a zone is unknown).
     */
    private fun durationOf(f: Flight, dep: Airport?, arr: Airport?): Int {
        FlightTimes.minutesBetween(f)?.let { return it }
        if (f.durationMinutes > 0) return f.durationMinutes
        val d = FlightTimes.departure(f, inUtc = false) ?: return 0
        val a = FlightTimes.arrival(f, inUtc = false) ?: return 0
        return durationMinutes(f.flightDate, d.hour, d.minute, a.hour, a.minute, dep.takeIf { !d.utc }, arr.takeIf { !a.utc })
    }

    fun enrich(flight: Flight, ref: ReferenceData): Flight {
        // Codes get reused, so names come only from an entry that clearly applied on the flight date (overriding the
        // often-outdated names in import files). Coordinates/timezone fall back to today's entry for the code.
        val depCode = flight.departureIata.ifEmpty { flight.departureIcao }
        val arrCode = flight.arrivalIata.ifEmpty { flight.arrivalIcao }
        val depOn = ref.airportOn(depCode, flight.flightDate)
        val arrOn = ref.airportOn(arrCode, flight.flightDate)
        val dep = depOn ?: ref.airport(depCode)
        val arr = arrOn ?: ref.airport(arrCode)
        val timed = FlightTimes.resolve(flight, dep, arr)
        val airline = airlineOn(flight, ref)
        val plane = ref.plane(flight.aircraftType.ifEmpty { flight.aircraftName })
            ?: ref.planeByName(flight.aircraftName)
        val a220 = cseriesToA220(flight.aircraftType, flight.aircraftName.ifEmpty { plane?.name.orEmpty() })

        // Distance: along an attached track, else between the airports (geodesic on WGS-84); a stored or imported
        // value only without either.
        val distance = flight.trackDistance ?: airportDistanceKm(dep, arr) ?: flight.distance
        val operating = flight.operatingAirlineCode.takeIf { it.isNotEmpty() }?.let { ref.airlineOn(it, flight.flightDate) ?: ref.airline(it) }

        var duration = durationOf(timed, dep, arr)
        // Estimate from distance at ~800 km/h when no times are available
        if (duration <= 0 && distance > 0) {
            duration = (distance / 800.0 * 60.0).roundToInt()
        }

        return timed.copy(
            departureIata = if (flight.departureIata.isEmpty()) dep?.iata ?: flight.departureIata else flight.departureIata,
            departureIcao = if (flight.departureIcao.isEmpty()) dep?.icao ?: flight.departureIcao else flight.departureIcao,
            departureName = depOn?.name ?: flight.departureName,
            departureCity = depOn?.city ?: flight.departureCity.ifEmpty { dep?.city.orEmpty() },
            departureCountry = depOn?.country ?: flight.departureCountry.ifEmpty { dep?.country.orEmpty() },
            arrivalIata = if (flight.arrivalIata.isEmpty()) arr?.iata ?: flight.arrivalIata else flight.arrivalIata,
            arrivalIcao = if (flight.arrivalIcao.isEmpty()) arr?.icao ?: flight.arrivalIcao else flight.arrivalIcao,
            arrivalName = arrOn?.name ?: flight.arrivalName,
            arrivalCity = arrOn?.city ?: flight.arrivalCity.ifEmpty { arr?.city.orEmpty() },
            arrivalCountry = arrOn?.country ?: flight.arrivalCountry.ifEmpty { arr?.country.orEmpty() },
            airlineName = airline?.name ?: flight.airlineName,
            operatingAirlineName = operating?.name ?: flight.operatingAirlineName,
            divertedTo = flight.divertedTo.trim().uppercase(Locale.ROOT),
            aircraftType = a220?.second ?: flight.aircraftType.ifEmpty { plane?.icao.orEmpty() },
            // The name the user or the imported file gave wins ("Boeing 767-300ER (B763)" stays a 767-300ER); the
            // type's default name only fills a missing one, or one that is just the code.
            aircraftName = a220?.first ?: flight.aircraftName.trim().takeUnless { n ->
                n.isEmpty() || n.equals(flight.aircraftType, ignoreCase = true) || n.equals(plane?.icao, ignoreCase = true) ||
                    n.equals(plane?.iata, ignoreCase = true)
            } ?: plane?.name ?: flight.aircraftName,
            cabinClass = normalizeCabinClass(flight.cabinClass),
            seatType = normalizeSeatType(flight.seatType),
            flightReason = normalizeFlightReason(flight.flightReason),
            distance = distance,
            durationMinutes = duration,
        )
    }
}
