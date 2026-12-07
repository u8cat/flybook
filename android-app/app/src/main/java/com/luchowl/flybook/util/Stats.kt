package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Format

data class FlightRoute(
    val depLat: Double, val depLon: Double,
    val arrLat: Double, val arrLon: Double,
    val flight: Flight? = null,
)

data class OverallStats(
    val totalFlights: Int,
    val totalDistanceKm: Double,
    val totalDurationMinutes: Int,
    val uniqueAirlines: Int,
    val uniqueCountries: Int,
    val uniqueAirports: Int,
)

object Stats {

    fun overall(flights: List<Flight>): OverallStats {
        val airlines = HashSet<String>()
        val countries = HashSet<String>()
        val airports = HashSet<String>()
        var distance = 0.0
        var duration = 0
        for (f in flights) {
            if (f.airlineName.isNotEmpty()) airlines.add(f.airlineName)
            else if (f.airlineIata.isNotEmpty()) airlines.add(f.airlineIata)
            if (f.departureCountry.isNotEmpty()) countries.add(f.departureCountry)
            if (f.arrivalCountry.isNotEmpty()) countries.add(f.arrivalCountry)
            if (f.departureIata.isNotEmpty()) airports.add(f.departureIata)
            else if (f.departureIcao.isNotEmpty()) airports.add(f.departureIcao)
            if (f.arrivalIata.isNotEmpty()) airports.add(f.arrivalIata)
            else if (f.arrivalIcao.isNotEmpty()) airports.add(f.arrivalIcao)
            distance += f.distance
            duration += f.durationMinutes
        }
        return OverallStats(
            totalFlights = flights.size,
            totalDistanceKm = distance,
            totalDurationMinutes = duration,
            uniqueAirlines = airlines.size,
            uniqueCountries = countries.size,
            uniqueAirports = airports.size,
        )
    }

    /** 12 monthly counts for the given year (UTC). */
    fun monthlyCounts(flights: List<Flight>, year: Int): List<Int> {
        val counts = IntArray(12)
        for (f in flights) {
            if (Format.year(f.flightDate) != year) continue
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            cal.timeInMillis = f.flightDate
            counts[cal.get(java.util.Calendar.MONTH)]++
        }
        return counts.toList()
    }

    fun years(flights: List<Flight>): List<Int> =
        flights.map { Format.year(it.flightDate) }.toSet().sortedDescending()

    /** Monthly counts across ALL years (for the "All" filter). */
    fun monthlyCountsAll(flights: List<Flight>): List<Int> {
        val counts = IntArray(12)
        for (f in flights) {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            cal.timeInMillis = f.flightDate
            counts[cal.get(java.util.Calendar.MONTH)]++
        }
        return counts.toList()
    }

    /** Routes with resolved coordinates, for the map. */
    fun mapRoutes(flights: List<Flight>, ref: ReferenceData): List<FlightRoute> {
        val out = mutableListOf<FlightRoute>()
        for (f in flights) {
            val depCode = f.departureIata.ifEmpty { f.departureIcao }
            val arrCode = f.arrivalIata.ifEmpty { f.arrivalIcao }
            // Where the code pointed on the flight date (airports move but keep their codes), else today's entry.
            val dep = ref.airportOn(depCode, f.flightDate) ?: ref.airport(depCode) ?: continue
            val arr = ref.airportOn(arrCode, f.flightDate) ?: ref.airport(arrCode) ?: continue
            if (dep.lat == 0.0 && dep.lon == 0.0) continue
            if (arr.lat == 0.0 && arr.lon == 0.0) continue
            out += FlightRoute(dep.lat, dep.lon, arr.lat, arr.lon, f)
        }
        return out
    }

    // --- Rankings ---

    /** A ranked item: how many flights, and their total distance (km). Lists can be ranked by either. */
    data class Ranked(val label: String, val count: Int, val distanceKm: Double = 0.0)

    /** Ranks the labels [keys] gives each flight, most flights first. */
    private fun rank(flights: List<Flight>, keys: (Flight) -> List<String>): List<Ranked> {
        val count = HashMap<String, Int>()
        val km = HashMap<String, Double>()
        for (f in flights) for (k in keys(f).filter { it.isNotEmpty() }.distinct()) {
            count[k] = (count[k] ?: 0) + 1
            km[k] = (km[k] ?: 0.0) + f.distance
        }
        return count.entries.map { Ranked(it.key, it.value, km[it.key] ?: 0.0) }
            .sortedWith(compareByDescending<Ranked> { it.count }.thenByDescending { it.distanceKm }.thenBy { it.label })
    }

    fun topAircraft(flights: List<Flight>): List<Ranked> = rank(flights) { listOf(it.aircraftName.ifEmpty { it.aircraftType }) }

    fun topAirlines(flights: List<Flight>): List<Ranked> = rank(flights) { listOf(it.airlineName.ifEmpty { it.airlineIata }) }

    fun topRoutes(flights: List<Flight>): List<Ranked> = rank(flights) { f ->
        val dep = Format.code(f.departureIata, f.departureIcao)
        val arr = Format.code(f.arrivalIata, f.arrivalIcao)
        if (dep != "?" && arr != "?") listOf("$dep → $arr") else emptyList()
    }

    fun topAirports(flights: List<Flight>): List<Ranked> = rank(flights) { f ->
        listOf(Format.code(f.departureIata, f.departureIcao), Format.code(f.arrivalIata, f.arrivalIcao)).filter { it != "?" }
    }

    fun topRegistrations(flights: List<Flight>): List<Ranked> = rank(flights) { listOf(it.registration) }

    fun topCabinClass(flights: List<Flight>): Ranked? = cabinClasses(flights).firstOrNull()

    fun topCountries(flights: List<Flight>): List<Ranked> = rank(flights) { listOf(it.departureCountry, it.arrivalCountry) }

    // --- Breakdowns (each flight counted once) ---

    /** Window / Middle / Aisle (the seat type), in that order; flights without one are left out. */
    fun seatPositions(flights: List<Flight>): List<Ranked> {
        val order = listOf("Window", "Middle", "Aisle")
        return rank(flights) { listOf(it.seatType) }.sortedBy { order.indexOf(it.label).let { i -> if (i < 0) order.size else i } }
    }

    fun cabinClasses(flights: List<Flight>): List<Ranked> = rank(flights) { listOf(it.cabinClass) }

    fun reasons(flights: List<Flight>): List<Ranked> = rank(flights) { listOf(it.flightReason) }

    const val DOMESTIC = "Domestic"
    const val CONTINENTAL = "International, same continent"
    const val INTERCONTINENTAL = "Intercontinental"

    /** Domestic (both airports in one country), international within a continent, or intercontinental. */
    fun scope(f: Flight, ref: ReferenceData?): String {
        if (f.departureCountry.isEmpty() || f.arrivalCountry.isEmpty()) return ""
        if (f.departureCountry == f.arrivalCountry) return DOMESTIC
        val a = continent(f.departureIata, f.departureIcao, f.flightDate, ref)
        val b = continent(f.arrivalIata, f.arrivalIcao, f.flightDate, ref)
        return when {
            a == null || b == null -> "International"
            a == b -> CONTINENTAL
            else -> INTERCONTINENTAL
        }
    }

    fun scopes(flights: List<Flight>, ref: ReferenceData?): List<Ranked> = rank(flights) { listOf(scope(it, ref)) }

    private fun continent(iata: String, icao: String, date: Long, ref: ReferenceData?): String? {
        val code = iata.ifEmpty { icao }.ifEmpty { return null }
        val a = ref?.let { it.airportOn(code, date) ?: it.airport(code) } ?: return null
        return ref.continent(a)
    }

    val CONTINENT_NAMES = mapOf(
        "AF" to "Africa", "AN" to "Antarctica", "AS" to "Asia", "EU" to "Europe",
        "NA" to "North America", "OC" to "Oceania", "SA" to "South America",
    )

    /** Flights touching each continent (departure or arrival there). */
    fun continents(flights: List<Flight>, ref: ReferenceData?): List<Ranked> = rank(flights) { f ->
        listOfNotNull(
            continent(f.departureIata, f.departureIcao, f.flightDate, ref),
            continent(f.arrivalIata, f.arrivalIcao, f.flightDate, ref),
        ).map { CONTINENT_NAMES[it] ?: it }
    }

    fun flightsForContinent(flights: List<Flight>, name: String, ref: ReferenceData?): List<Flight> = flights.filter { f ->
        listOfNotNull(
            continent(f.departureIata, f.departureIcao, f.flightDate, ref),
            continent(f.arrivalIata, f.arrivalIcao, f.flightDate, ref),
        ).any { (CONTINENT_NAMES[it] ?: it) == name }
    }

    /** Flights per weekday of the (local) flight date, Monday first: 7 counts. */
    fun weekdayCounts(flights: List<Flight>): List<Int> {
        val counts = IntArray(7)
        for (f in flights) counts[java.time.LocalDate.ofEpochDay(Math.floorDiv(f.flightDate, 86_400_000L)).dayOfWeek.value - 1]++
        return counts.toList()
    }

    /** Flights per year, oldest first, every year between the first and the last (0 for years without flights). */
    fun yearCounts(flights: List<Flight>): List<Pair<Int, Int>> {
        if (flights.isEmpty()) return emptyList()
        val byYear = flights.groupingBy { Format.year(it.flightDate) }.eachCount()
        return (byYear.keys.min()..byYear.keys.max()).map { it to (byYear[it] ?: 0) }
    }

    fun longestFlight(flights: List<Flight>): Flight? = flights.maxByOrNull { it.distance }

    /** Local hour of departure, -1 if unknown. Early/night statistics are about the clock at the airport. */
    private fun localHour(f: Flight): Int = FlightTimes.localDepartureHour(f) ?: -1

    fun earlyFlightList(flights: List<Flight>): List<Flight> = flights.filter { localHour(it) in 0..7 }

    fun earlyFlights(flights: List<Flight>): Int = earlyFlightList(flights).size

    fun nightFlightList(flights: List<Flight>): List<Flight> = flights.filter { localHour(it) >= 22 }

    fun nightFlights(flights: List<Flight>): Int = nightFlightList(flights).size

    private val WIDE_BODY_MARKERS = listOf(
        "A30", "A33", "A34", "A35", "A38", "A310",  // Airbus wide-bodies (names/ICAO)
        "B74", "B76", "B77", "B78",                 // Boeing wide-bodies (names/ICAO)
        "747", "767", "777", "787",                 // Boeing wide-bodies (names)
        "DC10", "MD11", "L101", "IL86", "IL96",
    )

    private val WIDE_BODY_IATA = setOf(
        "300", "310",
        "330", "331", "332", "333", "338", "339", "30A", "30B",
        "342", "343", "345", "346",
        "351", "359",
        "388",
        "741", "742", "743", "744", "748",
        "762", "763", "764",
        "772", "773", "778", "779", "77E", "77F", "77L", "77W", "77X",
        "781", "787", "788", "789", "78J", "78X",
        "D10", "DC1", "M11", "MD1", "IL8", "IL9",
    )

    private fun isWideBody(f: Flight): Boolean {
        val type = f.aircraftType.uppercase()
        val name = f.aircraftName.uppercase()
        return WIDE_BODY_MARKERS.any { type.contains(it) || name.contains(it) } || type in WIDE_BODY_IATA
    }

    fun wideBodyFlights(flights: List<Flight>): List<Flight> = flights.filter { isWideBody(it) }

    fun wideBodyCount(flights: List<Flight>): Int = wideBodyFlights(flights).size

    fun averageDistance(flights: List<Flight>): Double =
        if (flights.isEmpty()) 0.0 else flights.sumOf { it.distance } / flights.size

    fun averageDurationMinutes(flights: List<Flight>): Int =
        if (flights.isEmpty()) 0 else flights.sumOf { it.durationMinutes } / flights.size

    fun busiestYear(flights: List<Flight>): Pair<Int, Int>? {
        val m = HashMap<Int, Int>()
        for (f in flights) {
            val y = Format.year(f.flightDate)
            m[y] = (m[y] ?: 0) + 1
        }
        return m.entries.maxByOrNull { it.value }?.let { it.key to it.value }
    }

    // --- Drill-down filters (used by the ranking detail view) ---

    fun flightsForAircraft(flights: List<Flight>, label: String): List<Flight> =
        flights.filter { it.aircraftName.ifEmpty { it.aircraftType } == label }

    fun flightsForAirline(flights: List<Flight>, label: String): List<Flight> =
        flights.filter { it.airlineName.ifEmpty { it.airlineIata } == label }

    fun flightsForRoute(flights: List<Flight>, label: String): List<Flight> {
        val parts = label.split(" → ")
        if (parts.size != 2) return emptyList()
        return flights.filter {
            Format.code(it.departureIata, it.departureIcao) == parts[0] &&
                Format.code(it.arrivalIata, it.arrivalIcao) == parts[1]
        }
    }

    fun flightsForAirport(flights: List<Flight>, code: String): List<Flight> =
        flights.filter {
            Format.code(it.departureIata, it.departureIcao) == code ||
                Format.code(it.arrivalIata, it.arrivalIcao) == code
        }

    fun flightsForRegistration(flights: List<Flight>, reg: String): List<Flight> =
        flights.filter { it.registration == reg }

    fun flightsForSeatType(flights: List<Flight>, seatType: String): List<Flight> =
        flights.filter { it.seatType == seatType }

    fun flightsForReason(flights: List<Flight>, reason: String): List<Flight> =
        flights.filter { it.flightReason == reason }

    fun flightsForScope(flights: List<Flight>, scope: String, ref: ReferenceData?): List<Flight> =
        flights.filter { scope(it, ref) == scope }

    fun flightsForCountry(flights: List<Flight>, country: String): List<Flight> =
        flights.filter { it.departureCountry == country || it.arrivalCountry == country }

    fun flightsForCabinClass(flights: List<Flight>, cabinClass: String): List<Flight> =
        flights.filter { it.cabinClass == cabinClass }

    fun flightsForYear(flights: List<Flight>, year: Int): List<Flight> =
        flights.filter { Format.year(it.flightDate) == year }
}
