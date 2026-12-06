package com.luchowl.flybook.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * Codes are reused over time (an airport moves but keeps its code, an airline code passes to a new carrier),
 * so reference entries may carry the period their codes applied: [validFrom] inclusive, [validTo] exclusive,
 * as UTC-midnight epoch millis like Flight.flightDate. Null means open-ended.
 */
interface Dated {
    val validFrom: Long?
    val validTo: Long?
}

fun Dated.validOn(date: Long): Boolean =
    (validFrom == null || date >= validFrom!!) && (validTo == null || date < validTo!!)

data class Airport(
    val iata: String,
    val icao: String,
    val name: String,
    val city: String,
    val country: String,
    val lat: Double,
    val lon: Double,
    val tz: String = "",
    val tzOffset: Double? = null,
    override val validFrom: Long? = null,
    override val validTo: Long? = null,
) : Dated

data class Airline(
    val iata: String,
    val icao: String,
    val name: String,
    override val validFrom: Long? = null,
    override val validTo: Long? = null,
) : Dated

data class Plane(
    val iata: String,
    val icao: String,
    val name: String,
)

class ReferenceData(
    /** Current entries (no end date), by IATA and ICAO. */
    val airports: Map<String, Airport>,
    val airlines: Map<String, Airline>,
    val planes: Map<String, Plane>,
    /** Entries whose codes stopped applying (they have a validTo), by IATA and ICAO. */
    private val airportHistory: Map<String, List<Airport>> = emptyMap(),
    private val airlineHistory: Map<String, List<Airline>> = emptyMap(),
) {
    /** Today's entry for [code], ignoring dates (or its most recent past one if the code has since moved on). */
    fun airport(code: String?): Airport? =
        code?.uppercase(Locale.ROOT)?.let { airports[it] ?: airportHistory[it]?.maxByOrNull { a -> a.validTo ?: 0L } }

    fun airline(code: String?): Airline? =
        code?.let { airlines[it.uppercase(Locale.ROOT)] }

    /** The entry [code] clearly referred to on [date] (UTC-midnight millis), or null if there is no clear record. */
    fun airportOn(code: String?, date: Long): Airport? = on(code, date, airports, airportHistory)

    fun airlineOn(code: String?, date: Long): Airline? = on(code, date, airlines, airlineHistory)

    /** Every airport, historical ones first, for matching map positions back to airports. */
    val allAirports: List<Airport> by lazy {
        (airportHistory.values.flatten() + airports.values).distinct()
    }

    private fun <T : Dated> on(code: String?, date: Long, current: Map<String, T>, history: Map<String, List<T>>): T? {
        val key = code?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT) ?: return null
        return history[key]?.firstOrNull { it.validOn(date) } ?: current[key]?.takeIf { it.validOn(date) }
    }

    fun plane(code: String?): Plane? =
        code?.let { planes[it.uppercase(Locale.ROOT)] }

    fun airlineByName(name: String?): Airline? =
        name?.takeIf { it.isNotEmpty() }?.let { n ->
            airlines.values.firstOrNull { it.name.equals(n, ignoreCase = true) }
        }

    fun planeByName(name: String?): Plane? =
        name?.takeIf { it.isNotEmpty() }?.let { n ->
            planes.values.firstOrNull { it.name.equals(n, ignoreCase = true) }
        }

    companion object {
        @Volatile
        private var instance: ReferenceData? = null

        suspend fun get(context: Context): ReferenceData =
            instance ?: withContext(Dispatchers.IO) {
                instance ?: load(context).also { instance = it }
            }

        private fun JSONObject.dateMillis(key: String): Long? =
            optString(key, "").takeIf { it.isNotEmpty() && it != "null" }
                ?.let { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }

        /** Adds [item] under its non-empty codes: to [history] if it has an end date, else to [current]. */
        private fun <T : Dated> index(item: T, codes: List<String>, current: HashMap<String, T>, history: HashMap<String, MutableList<T>>) {
            for (code in codes.filter { it.isNotEmpty() }) {
                val key = code.uppercase(Locale.ROOT)
                if (item.validTo != null) history.getOrPut(key) { mutableListOf() } += item else current[key] = item
            }
        }

        /** When past periods overlap, the one that started most recently is the more specific record. */
        private fun <T : Dated> HashMap<String, MutableList<T>>.sortedByStart() =
            mapValues { (_, list) -> list.sortedByDescending { it.validFrom ?: Long.MIN_VALUE } }

        internal fun parseAirports(json: String): Map<String, Airport> = parseAirportsWithHistory(json).first

        internal fun parseAirportsWithHistory(json: String): Pair<Map<String, Airport>, Map<String, List<Airport>>> {
            val map = HashMap<String, Airport>()
            val history = HashMap<String, MutableList<Airport>>()
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o: JSONObject = arr.getJSONObject(i)
                val iata = o.optString("iata", "")
                val icao = o.optString("icao", "")
                if (iata.isEmpty() && icao.isEmpty()) continue
                val a = Airport(
                    iata = iata,
                    icao = icao,
                    name = o.optString("name", ""),
                    city = o.optString("city", ""),
                    country = o.optString("country", ""),
                    lat = o.optDouble("latitude", 0.0),
                    lon = o.optDouble("longitude", 0.0),
                    tz = if (o.isNull("tzDatabase")) "" else o.optString("tzDatabase", ""),
                    tzOffset = if (o.isNull("timezone")) null else o.optDouble("timezone").takeIf { !it.isNaN() },
                    validFrom = o.dateMillis("validFrom"),
                    validTo = o.dateMillis("validTo"),
                )
                index(a, listOf(iata, icao), map, history)
            }
            return map to history.sortedByStart()
        }

        internal fun parseAirlines(json: String): Pair<Map<String, Airline>, Map<String, List<Airline>>> {
            val map = HashMap<String, Airline>()
            val history = HashMap<String, MutableList<Airline>>()
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o: JSONObject = arr.getJSONObject(i)
                val iata = o.optString("iata", "")
                val icao = o.optString("icao", "")
                if (iata.isEmpty() && icao.isEmpty()) continue
                val a = Airline(
                    iata = iata, icao = icao, name = o.optString("name", ""),
                    validFrom = o.dateMillis("validFrom"), validTo = o.dateMillis("validTo"),
                )
                index(a, listOf(iata, icao), map, history)
            }
            return map to history.sortedByStart()
        }

        internal fun parsePlanes(json: String): Map<String, Plane> {
            val map = HashMap<String, Plane>()
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o: JSONObject = arr.getJSONObject(i)
                val iata = o.optString("iata", "")
                val icao = o.optString("icao", "")
                if (iata.isEmpty() && icao.isEmpty()) continue
                val p = Plane(iata = iata, icao = icao, name = o.optString("name", ""))
                if (iata.isNotEmpty()) map[iata.uppercase(Locale.ROOT)] = p
                if (icao.isNotEmpty()) map[icao.uppercase(Locale.ROOT)] = p
            }
            return map
        }

        private fun load(context: Context): ReferenceData {
            val (airports, airportHistory) = parseAirportsWithHistory(readAsset(context, "airports.json"))
            val (airlines, airlineHistory) = parseAirlines(readAsset(context, "airlines.json"))
            val planes = parsePlanes(readAsset(context, "planes.json"))
            return ReferenceData(airports, airlines, planes, airportHistory, airlineHistory)
        }

        private fun readAsset(context: Context, name: String): String =
            context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
