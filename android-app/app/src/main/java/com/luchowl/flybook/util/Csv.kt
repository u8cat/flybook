package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Minimal RFC-4180-ish CSV reader/writer for import/export.
 */
object Csv {

    /**
     * The flight date (the local date of the scheduled departure, as flight trackers show it), and every time in UTC
     * with its UTC date ("2026-05-27 08:55"), so a re-import needs no time zones. A local time still waiting for its
     * airport's time zone is written with its local date as "2026-05-27 10:55 local".
     */
    fun serialize(flights: List<Flight>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "Flight Date,Flight Number,Airline,From,To,Aircraft,Seat,Class,Notes,Distance,Registration," +
                "Scheduled Dep Time (UTC),Scheduled Arr Time (UTC),Seat Type,Flight Reason," +
                "Actual Dep Time (UTC),Actual Arr Time (UTC),Takeoff Time (UTC),Landing Time (UTC)," +
                "Dep Terminal,Dep Gate,Dep Runway,Arr Terminal,Arr Gate,Arr Runway,Baggage Belt," +
                "Booking Reference,Price,Price Currency,Purchase Date,Cancelled,Diverted To,Operating Airline,Operating Flight Number," +
                "Scheduled Times Estimated,Connection Flight"
        )
        for (f in flights) {
            val row = listOf(
                Format.iso(f.flightDate),
                f.flightNumber,
                f.airlineName.ifEmpty { f.airlineIata },
                Format.code(f.departureIata, f.departureIcao),
                Format.code(f.arrivalIata, f.arrivalIcao),
                f.aircraftName.ifEmpty { f.aircraftType },
                f.seatNumber,
                f.cabinClass,
                f.notes,
                Math.round(f.distance).toString(),
                f.registration,
                timeCell(f, FlightTimes.Kind.SCHEDULED_DEPARTURE),
                timeCell(f, FlightTimes.Kind.SCHEDULED_ARRIVAL),
                f.seatType,
                f.flightReason,
                timeCell(f, FlightTimes.Kind.ACTUAL_DEPARTURE),
                timeCell(f, FlightTimes.Kind.ACTUAL_ARRIVAL),
                timeCell(f, FlightTimes.Kind.TAKEOFF),
                timeCell(f, FlightTimes.Kind.LANDING),
                f.depTerminal,
                f.depGate,
                f.depRunway,
                f.arrTerminal,
                f.arrGate,
                f.arrRunway,
                f.baggageBelt,
                f.bookingReference,
                f.price?.let { Format.plainAmount(it) }.orEmpty(),
                f.priceCurrency,
                f.purchaseDate?.let { Format.iso(it) }.orEmpty(),
                if (f.cancelled) "yes" else "",
                f.divertedTo,
                f.operatingAirlineCode.ifEmpty { f.operatingAirlineName },
                f.operatingFlightNumber,
                if (f.scheduledEstimated) "yes" else "",
                if (f.grouped) "yes" else "",
            )
            sb.appendLine(row.joinToString(",") { field(it) })
        }
        return sb.toString()
    }

    private val UTC_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US).withZone(ZoneOffset.UTC)

    /** A time in UTC with its UTC date, or a local time still waiting for its zone with its local date and "local". */
    private fun timeCell(f: Flight, kind: FlightTimes.Kind): String {
        FlightTimes.utc(f, kind)?.let { return UTC_DATE_TIME.format(Instant.ofEpochMilli(it)) }
        return FlightTimes.localWall(f, kind)?.let { UTC_DATE_TIME.format(Instant.ofEpochMilli(it)) + " local" }.orEmpty()
    }

    private fun field(value: String): String {
        if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            return "\"" + value.replace("\"", "\"\"") + "\""
        }
        return value
    }

    /**
     * Parses CSV text into a list of [StringArray]. Handles quoted fields.
     */
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val current = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes -> {
                    when {
                        c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                            sb.append('"'); i++
                        }
                        c == '"' -> inQuotes = false
                        else -> sb.append(c)
                    }
                }
                c == '"' -> inQuotes = true
                c == ',' -> {
                    current.add(sb.toString()); sb.setLength(0)
                }
                c == '\n' || c == '\r' -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    current.add(sb.toString()); sb.setLength(0)
                    if (current.any { it.isNotEmpty() }) rows.add(current.toList())
                    current.clear()
                }
                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty() || current.isNotEmpty()) {
            current.add(sb.toString())
            if (current.any { it.isNotEmpty() }) rows.add(current.toList())
        }
        return rows
    }

    fun toJson(flights: List<Flight>): String {
        val sb = StringBuilder()
        sb.append("[\n")
        flights.forEachIndexed { index, f ->
            sb.append("  {")
            sb.append("\"id\":\"").append(esc(f.id)).append("\"")
            sb.append(",\"flightDate\":\"").append(Format.iso(f.flightDate)).append("\"")
            sb.append(",\"flightNumber\":\"").append(esc(f.flightNumber)).append("\"")
            sb.append(",\"airlineIata\":\"").append(esc(f.airlineIata)).append("\"")
            sb.append(",\"airlineName\":\"").append(esc(f.airlineName)).append("\"")
            sb.append(",\"departureIata\":\"").append(esc(f.departureIata)).append("\"")
            sb.append(",\"arrivalIata\":\"").append(esc(f.arrivalIata)).append("\"")
            sb.append(",\"aircraftType\":\"").append(esc(f.aircraftType)).append("\"")
            sb.append(",\"seatNumber\":\"").append(esc(f.seatNumber)).append("\"")
            sb.append(",\"cabinClass\":\"").append(esc(f.cabinClass)).append("\"")
            sb.append(",\"seatType\":\"").append(esc(f.seatType)).append("\"")
            sb.append(",\"flightReason\":\"").append(esc(f.flightReason)).append("\"")
            sb.append(",\"notes\":\"").append(esc(f.notes)).append("\"")
            sb.append(",\"distance\":").append(f.distance)
            sb.append(",\"depTimeUtc\":").append(jsonString(f.depUtc?.let { Instant.ofEpochMilli(it).toString() }))
            sb.append(",\"arrTimeUtc\":").append(jsonString(f.arrUtc?.let { Instant.ofEpochMilli(it).toString() }))
            // local dates and times still waiting for the airport's time zone
            fun local(kind: FlightTimes.Kind) = jsonString(FlightTimes.localWall(f, kind)?.let { UTC_DATE_TIME.format(Instant.ofEpochMilli(it)) })
            sb.append(",\"depTimeLocal\":").append(local(FlightTimes.Kind.SCHEDULED_DEPARTURE))
            sb.append(",\"arrTimeLocal\":").append(local(FlightTimes.Kind.SCHEDULED_ARRIVAL))
            fun iso(u: Long?) = jsonString(u?.let { Instant.ofEpochMilli(it).toString() })
            sb.append(",\"actualDepTimeUtc\":").append(iso(f.actualDepUtc))
            sb.append(",\"actualArrTimeUtc\":").append(iso(f.actualArrUtc))
            sb.append(",\"takeoffTimeUtc\":").append(iso(f.takeoffUtc))
            sb.append(",\"landingTimeUtc\":").append(iso(f.landingUtc))
            for ((key, value) in listOf(
                "depTerminal" to f.depTerminal, "depGate" to f.depGate, "depRunway" to f.depRunway,
                "arrTerminal" to f.arrTerminal, "arrGate" to f.arrGate, "arrRunway" to f.arrRunway,
                "baggageBelt" to f.baggageBelt, "bookingReference" to f.bookingReference, "divertedTo" to f.divertedTo,
                "operatingAirline" to f.operatingAirlineCode.ifEmpty { f.operatingAirlineName },
                "operatingFlightNumber" to f.operatingFlightNumber,
            )) sb.append(",\"").append(key).append("\":\"").append(esc(value)).append("\"")
            sb.append(",\"price\":").append(f.price?.let { Format.plainAmount(it) } ?: "null")
            sb.append(",\"priceCurrency\":\"").append(esc(f.priceCurrency)).append("\"")
            sb.append(",\"purchaseDate\":").append(jsonString(f.purchaseDate?.let { Format.iso(it) }))
            sb.append(",\"cancelled\":").append(f.cancelled)
            sb.append(",\"scheduledTimesEstimated\":").append(f.scheduledEstimated)
            sb.append(",\"connectionFlight\":").append(f.grouped)
            sb.append("}")
            if (index < flights.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("]")
        return sb.toString()
    }

    private fun jsonString(s: String?): String = if (s == null) "null" else "\"" + esc(s) + "\""

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")

    /**
     * Exports the serialized CSV to a file and returns the File.
     */
    fun writeToFile(dir: File, name: String, content: String): File {
        val file = File(dir, name)
        file.writeText(content)
        return file
    }

    /**
     * Extracts a code from a variety of formats:
     *   "LYS", "GKA/AYGA", "Name (LYS/LFLL)", "LYON / LYON SAINT-EXUPERY (LYS/LFLL)",
     *   "LYS · Lyon (France)", "Montreal (YUL)", "A21N", "AC", "W6"
     * @param minLen minimum code length (airlines use 2, airports/aircraft use 3)
     */
    fun extractCode(value: String, minLen: Int = 3): String {
        val v = value.trim()
        if (v.isEmpty()) return ""
        val isCode = { s: String -> s.length in minLen..4 && s.all { it.isLetterOrDigit() } }

        // 1. bare code
        if (isCode(v)) return v.uppercase()

        // 2. parenthesized code groups, e.g. "Name (LYS/LFLL)" or "Name (221)"
        for (m in Regex("\\(([^)]*)\\)").findAll(v)) {
            val inner = m.groupValues[1].trim()
            for (part in inner.split('/', '·')) {
                val code = part.trim()
                if (isCode(code)) return code.uppercase()
            }
        }

        // 3. leading code before a separator, e.g. "LYS · Lyon" or "LYS/LFLL"
        val head = v.split(Regex("\\s*(/|·)\\s*")).firstOrNull()?.trim()
        if (head != null && isCode(head)) return head.uppercase()

        // 4. first token of a slash pair, e.g. "GKA/AYGA"
        val slashed = v.split('/').firstOrNull()?.trim()
        if (slashed != null && isCode(slashed)) return slashed.uppercase()

        return ""
    }

    /**
     * Parses a duration value into minutes. Accepts "2:30", "2:30:00", "2h 30m", or a bare number (minutes).
     */
    fun parseDurationMinutes(value: String): Int {
        val v = value.trim().lowercase()
        if (v.isEmpty()) return 0
        val hm = Regex("(\\d+):(\\d{1,2})").find(v)
        if (hm != null) {
            val h = hm.groupValues[1].toInt()
            val m = hm.groupValues[2].toInt()
            return h * 60 + m
        }
        val hours = Regex("(\\d+)\\s*h").find(v)
        val mins = Regex("(\\d+)\\s*m").find(v)
        if (hours != null || mins != null) {
            return (hours?.groupValues?.get(1)?.toInt() ?: 0) * 60 + (mins?.groupValues?.get(1)?.toInt() ?: 0)
        }
        return v.toDoubleOrNull()?.toInt() ?: 0
    }

    /**
     * Parses a time-of-day "HH:MM" or "HH:MM:SS" into (hour, minute), or null.
     */
    fun parseTimeOfDay(value: String): Pair<Int, Int>? {
        val m = Regex("(\\d{1,2}):(\\d{1,2})").find(value.trim())
        if (m == null) return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h in 0..23 && min in 0..59) return h to min
        return null
    }

    /** Flightradar24 airline cell: "Air Berlin (AB/BER)", or "Inselflieger (/LFH)" without an IATA code. */
    private val FR24_AIRLINE = Regex("""^(.*?)\s*\(([0-9A-Z]{0,2})/([A-Z]{3})\)$""")

    /** Trailing "(IATA/ICAO)" of a Flightradar24 airport cell. */
    private val AIRPORT_CODES = Regex("""\(([A-Z0-9]{3})/([A-Z0-9]{4})\)\s*$""")

    /**
     * The name written before the "(code…)" group, e.g. "Boeing 737" from "Boeing 737 (B73X)"; "" when [raw] is just
     * codes. Kept only as a fallback: Enricher prefers the reference data's name for the flight's date, since
     * exported names are often outdated.
     */
    private fun nameBeforeCode(raw: String, code: String): String {
        val v = raw.trim()
        if (code.isEmpty()) return v
        val i = v.indexOf("($code", ignoreCase = true)
        return if (i > 0) v.substring(0, i).trim() else ""
    }

    /** Flightradar24 exports a missing airline as "(/)" and a missing aircraft as "()". */
    private fun missingIfPlaceholder(value: String): String =
        if (value.any { it.isLetterOrDigit() }) value else ""

    private val HEADER_ALIASES = mapOf(
        "date" to "date",
        "flight date" to "date",
        "flight date (utc)" to "date",
        "departure date" to "date",
        "departure date (utc)" to "date",
        "origin" to "from",
        "destination" to "to",
        "departure_time" to "depTime",
        "arrival_time" to "arrTime",
        "flight number" to "flightNumber",
        "number" to "flightNumber",
        "airline" to "airline",
        "from" to "from",
        "departure" to "from",
        "to" to "to",
        "arrival" to "to",
        "aircraft" to "aircraft",
        "aircraft type" to "aircraft",
        "type" to "aircraft",
        "registration" to "registration",
        "reg" to "registration",
        "seat" to "seat",
        "seat number" to "seat",
        "class" to "cabinClass",
        "cabin class" to "cabinClass",
        "flight class" to "cabinClass",
        "seat type" to "seatType",
        "flight reason" to "flightReason",
        "reason" to "flightReason",
        "notes" to "notes",
        "note" to "notes",
        "distance" to "distance",
        "duration" to "duration",
        "flight time" to "duration",
        "duration (min)" to "duration",
        "dep time" to "depTime",
        "departure time" to "depTime",
        "time out" to "depTime",
        "arr time" to "arrTime",
        "arrival time" to "arrTime",
        "time in" to "arrTime",
        "dep time (utc)" to "depTimeUtc",
        "departure time (utc)" to "depTimeUtc",
        "arr time (utc)" to "arrTimeUtc",
        "arrival time (utc)" to "arrTimeUtc",
        "scheduled dep time (utc)" to "depTimeUtc",
        "scheduled arr time (utc)" to "arrTimeUtc",
        "scheduled dep time" to "depTime",
        "scheduled arr time" to "arrTime",
        "gate departure (scheduled)" to "depTime",
        "gate arrival (scheduled)" to "arrTime",
        "actual dep time (utc)" to "actualDepTimeUtc",
        "actual arr time (utc)" to "actualArrTimeUtc",
        "takeoff time (utc)" to "takeoffTimeUtc",
        "landing time (utc)" to "landingTimeUtc",
        "actual dep time" to "actualDepTime",
        "actual departure" to "actualDepTime",
        "gate departure (actual)" to "actualDepTime",
        "actual arr time" to "actualArrTime",
        "actual arrival" to "actualArrTime",
        "gate arrival (actual)" to "actualArrTime",
        "takeoff time" to "takeoffTime",
        "takeoff" to "takeoffTime",
        "take off (actual)" to "takeoffTime",
        "landing time" to "landingTime",
        "landing" to "landingTime",
        "landing (actual)" to "landingTime",
        "dep terminal" to "depTerminal",
        "departure terminal" to "depTerminal",
        "dep gate" to "depGate",
        "departure gate" to "depGate",
        "dep runway" to "depRunway",
        "departure runway" to "depRunway",
        "arr terminal" to "arrTerminal",
        "arrival terminal" to "arrTerminal",
        "arr gate" to "arrGate",
        "arrival gate" to "arrGate",
        "arr runway" to "arrRunway",
        "arrival runway" to "arrRunway",
        "baggage belt" to "baggageBelt",
        "baggage claim" to "baggageBelt",
        "booking reference" to "booking",
        "booking code" to "booking",
        "pnr" to "booking",
        "price" to "price",
        "ticket price" to "price",
        "fare" to "price",
        "cost" to "price",
        "price currency" to "currency",
        "currency" to "currency",
        "purchase date" to "purchaseDate",
        "purchased" to "purchaseDate",
        "booking date" to "purchaseDate",
        "booked on" to "purchaseDate",
        "date booked" to "purchaseDate",
        "cancelled" to "cancelled",
        "canceled" to "cancelled",
        "diverted to" to "divertedTo",
        "operating airline" to "operatingAirline",
        "operated by" to "operatingAirline",
        "operating flight number" to "operatingFlightNumber",
        "arrival date" to "arrDate",
        "arr date" to "arrDate",
        "arrival_date" to "arrDate",
        "arrival date (utc)" to "arrDate",
        "scheduled times estimated" to "estimated",
        "times estimated" to "estimated",
        "estimated" to "estimated",
        "connection flight" to "connection",
        "connecting flight" to "connection",
        "connection" to "connection",
        "grouped" to "connection",
    )

    private fun truthy(value: String) = value.trim().lowercase(Locale.ROOT) in setOf("yes", "y", "true", "1", "x", "cancelled", "canceled")

    /**
     * True when the file has a column saying which flights are connections (Flybook's own export does). Otherwise the
     * importer sets [Flight.grouped] by the connection rule (see [Groups]).
     */
    fun declaresConnections(text: String): Boolean {
        val header = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return false
        return parse(header).firstOrNull().orEmpty().any { HEADER_ALIASES[it.trim().lowercase()] == "connection" }
    }

    /** True when the file's time columns say they are UTC (as Flybook's own export does). */
    fun declaresUtc(text: String): Boolean {
        val header = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return false
        return parse(header).firstOrNull().orEmpty().any { HEADER_ALIASES[it.trim().lowercase()]?.endsWith("Utc") == true }
    }

    /**
     * One time cell: a wall clock in UTC or local time; an exact UTC instant when a UTC cell has a date; a local cell's
     * date (UTC-midnight millis) when it has one.
     */
    private class TimeCell(val hour: Int, val minute: Int, val utc: Boolean, val instant: Long? = null, val date: Long? = null)

    private val DATE_TIME = Regex("""^(\d{4}-\d{2}-\d{2})[T ](\d{1,2}):(\d{2})(?::\d{2}(?:\.\d+)?)?Z?$""")

    /**
     * Reads a time cell. A cell ending in "local" is always local time, one ending in "Z" always UTC; otherwise the
     * cell is UTC when its column says so or the user chose UTC for the file. A date in the cell is kept.
     */
    private fun parseTimeCell(raw: String, utc: Boolean): TimeCell? {
        var v = raw.trim()
        val local = v.endsWith("local", ignoreCase = true)
        if (local) v = v.dropLast(5).trim()
        DATE_TIME.find(v)?.let { m ->
            val day = Format.parseIso(m.groupValues[1]) ?: return null
            val h = m.groupValues[2].toInt()
            val min = m.groupValues[3].toInt()
            if (h !in 0..23 || min !in 0..59) return null
            val inUtc = !local && (utc || v.endsWith("Z"))
            return if (inUtc) TimeCell(h, min, utc = true, instant = FlightTimes.utcOnFlightDate(day, h, min))
            else TimeCell(h, min, utc = false, date = day)
        }
        val (h, m) = parseTimeOfDay(v) ?: return null
        return TimeCell(h, m, utc && !local)
    }

    /**
     * Parses CSV text into Flight objects. Header-aware (matches our export format
     * and the web app's export), falling back to positional columns when needed.
     */
    fun parseFlights(text: String, timesAreUtc: Boolean = false): List<Flight> {
        val rows = parse(text)
        if (rows.isEmpty()) return emptyList()

        var start = 0
        var colDate = 0
        var colNumber = 1
        var colAirline = 2
        var colFrom = 3
        var colTo = 4
        var colAircraft = 5
        var colSeat = 6
        var colClass = 7
        var colNotes = 8
        var colDistance = 9
        var colDuration = -1
        var colDepTime = -1
        var colArrTime = -1
        var depTimeIsUtc = timesAreUtc
        var arrTimeIsUtc = timesAreUtc
        var colRegistration = -1
        var colSeatType = -1
        var colReason = -1
        // actual departure, actual arrival, takeoff, landing: column and whether it holds UTC
        val colExtraTime = IntArray(4) { -1 }
        val extraTimeIsUtc = BooleanArray(4) { timesAreUtc }
        val extra = mutableMapOf<String, Int>()

        // Detect header row
        if (rows[0].any { HEADER_ALIASES.containsKey(it.trim().lowercase()) }) {
            start = 1
            val map = mutableMapOf<String, Int>()
            rows[0].forEachIndexed { i, h -> map[HEADER_ALIASES[h.trim().lowercase()] ?: ""] = i }
            fun col(name: String) = map[name] ?: -1
            val g = { name: String, fallback: Int -> if (col(name) >= 0) col(name) else fallback }
            colDate = g("date", colDate)
            colNumber = g("flightNumber", colNumber)
            colAirline = g("airline", colAirline)
            colFrom = g("from", colFrom)
            colTo = g("to", colTo)
            colAircraft = g("aircraft", colAircraft)
            colSeat = g("seat", colSeat)
            colClass = g("cabinClass", colClass)
            colNotes = g("notes", colNotes)
            colDistance = g("distance", colDistance)
            colDuration = col("duration")
            colDepTime = col("depTime")
            colArrTime = col("arrTime")
            if (col("depTimeUtc") >= 0) {
                colDepTime = col("depTimeUtc")
                depTimeIsUtc = true
            }
            if (col("arrTimeUtc") >= 0) {
                colArrTime = col("arrTimeUtc")
                arrTimeIsUtc = true
            }
            colRegistration = col("registration")
            colSeatType = col("seatType")
            colReason = col("flightReason")
            listOf("actualDepTime", "actualArrTime", "takeoffTime", "landingTime").forEachIndexed { k, key ->
                colExtraTime[k] = col(key)
                if (col(key + "Utc") >= 0) {
                    colExtraTime[k] = col(key + "Utc")
                    extraTimeIsUtc[k] = true
                }
            }
            for (key in listOf("depTerminal", "depGate", "depRunway", "arrTerminal", "arrGate", "arrRunway", "baggageBelt",
                "booking", "price", "currency", "purchaseDate", "cancelled", "divertedTo", "operatingAirline", "operatingFlightNumber",
                "estimated", "arrDate", "connection")) {
                extra[key] = col(key)
            }
        }

        val out = mutableListOf<Flight>()
        for (i in start until rows.size) {
            val r = rows[i]
            if (r.size < 2) continue
            val get = { idx: Int -> if (idx in 0 until r.size) r[idx].trim() else "" }
            val date = Format.parseIso(get(colDate)) ?: continue
            val fromRaw = get(colFrom)
            val toRaw = get(colTo)
            val dep = extractCode(fromRaw)
            val arr = extractCode(toRaw)
            if (dep.isEmpty() || arr.isEmpty()) continue
            // "City / Airport name (IATA/ICAO)" in Flightradar24 exports
            fun icaoOf(raw: String, iata: String) =
                AIRPORT_CODES.find(raw)?.takeIf { it.groupValues[1] == iata }?.groupValues?.get(2) ?: ""
            fun cityOf(label: String) = if (" / " in label) label.substringBefore(" / ").trim() else ""
            fun nameOf(label: String) = if (" / " in label) label.substringAfter(" / ").trim() else label
            val depLabel = nameBeforeCode(fromRaw, dep)
            val arrLabel = nameBeforeCode(toRaw, arr)
            val airlineRaw = missingIfPlaceholder(get(colAirline))
            val aircraftRaw = missingIfPlaceholder(get(colAircraft))
            val fr24Airline = FR24_AIRLINE.find(airlineRaw.trim())
            val airlineCode = fr24Airline?.groupValues?.get(2) ?: extractCode(airlineRaw, 2) // IATA can be 2 chars (AC, W6)
            val airlineIcao = fr24Airline?.groupValues?.get(3) ?: ""
            val airlineName = fr24Airline?.groupValues?.get(1)?.trim() ?: nameBeforeCode(airlineRaw, airlineCode)
            val aircraftCode = extractCode(aircraftRaw, 2)
            val durationMinutes = if (colDuration >= 0) parseDurationMinutes(get(colDuration)) else 0
            val depTime = if (colDepTime >= 0) parseTimeCell(get(colDepTime), depTimeIsUtc) else null
            val arrTime = if (colArrTime >= 0) parseTimeCell(get(colArrTime), arrTimeIsUtc) else null
            val extraTimes = (0 until 4).map { k -> if (colExtraTime[k] >= 0) parseTimeCell(get(colExtraTime[k]), extraTimeIsUtc[k]) else null }
            val cells = listOf(depTime, arrTime) + extraTimes // in FlightTimes.Clocks/Instants order
            // UTC cells with a date are exact; UTC clocks are placed relative to each other and the flight date
            // (FlightTimes.place). Local clocks wait until FlightTimes.resolve knows the airports' time zones.
            fun exact(i: Int) = cells[i]?.instant
            fun utcClock(i: Int) = cells[i]?.takeIf { it.utc && it.instant == null }?.let { it.hour * 60 + it.minute }
            fun extraField(key: String) = extra[key]?.takeIf { it >= 0 }?.let { get(it) }.orEmpty()
            val arrDate = Format.parseIso(extraField("arrDate")) // older files: the arrival's date, for times without one
            val placed = FlightTimes.placeUtc(
                date,
                FlightTimes.Clocks(utcClock(0), utcClock(1), utcClock(2), utcClock(3), utcClock(4), utcClock(5),
                    arrDate?.let { ((it - date) / 86_400_000L).toInt() }),
                FlightTimes.Instants(exact(0), exact(1), exact(2), exact(3), exact(4), exact(5)),
            )
            val depLocal = depTime?.takeIf { !it.utc }
            val arrLocal = arrTime?.takeIf { !it.utc }
            // The flight date is the local date of the scheduled departure: a local departure cell's own date wins.
            val flightDate = depLocal?.date ?: date
            // Local actual times and takeoff/landing keep their date; one without a date gets it from the local
            // scheduled times and the flight date by the usual rules, reckoned in wall-clock time.
            fun localWall(i: Int) = cells[i]?.takeIf { !it.utc && it.date != null }?.let { FlightTimes.wall(it.date!!, it.hour * 60 + it.minute) }
            fun localUndated(i: Int) = cells[i]?.takeIf { !it.utc && it.date == null }?.let { it.hour * 60 + it.minute }
            val walls = FlightTimes.placeUtc(
                flightDate,
                FlightTimes.Clocks(localUndated(0), localUndated(1), localUndated(2), localUndated(3), localUndated(4), localUndated(5),
                    arrDate?.let { ((it - flightDate) / 86_400_000L).toInt() }),
                FlightTimes.Instants(localWall(0), localWall(1), localWall(2), localWall(3), localWall(4), localWall(5)),
            )
            val operatingRaw = missingIfPlaceholder(extraField("operatingAirline"))
            val price = Format.parsePrice(extraField("price"))
            val operatingFr24 = FR24_AIRLINE.find(operatingRaw)
            val operatingCode = operatingFr24?.groupValues?.get(2)?.ifEmpty { operatingFr24.groupValues[3] } ?: extractCode(operatingRaw, 2)
            out += Flight(
                id = UUID.randomUUID().toString(),
                flightDate = flightDate,
                flightNumber = get(colNumber),
                airlineIata = airlineCode,
                airlineIcao = airlineIcao,
                airlineName = airlineName,
                departureIata = dep,
                departureIcao = icaoOf(fromRaw, dep),
                departureName = nameOf(depLabel),
                departureCity = cityOf(depLabel),
                arrivalIata = arr,
                arrivalIcao = icaoOf(toRaw, arr),
                arrivalName = nameOf(arrLabel),
                arrivalCity = cityOf(arrLabel),
                aircraftType = aircraftCode,
                aircraftName = nameBeforeCode(aircraftRaw, aircraftCode),
                registration = get(colRegistration),
                seatNumber = get(colSeat),
                cabinClass = get(colClass),
                seatType = get(colSeatType),
                flightReason = get(colReason),
                notes = get(colNotes),
                distance = get(colDistance).toDoubleOrNull() ?: 0.0,
                durationMinutes = durationMinutes,
                depHour = depLocal?.hour ?: -1,
                depMinute = depLocal?.minute ?: 0,
                arrHour = arrLocal?.hour ?: -1,
                arrMinute = arrLocal?.minute ?: 0,
                depUtc = placed.schedDep,
                arrUtc = placed.schedArr,
                actualDepUtc = placed.actualDep,
                actualArrUtc = placed.actualArr,
                takeoffUtc = placed.takeoff,
                landingUtc = placed.landing,
                actualDepLocal = walls.actualDep,
                actualArrLocal = walls.actualArr,
                takeoffLocal = walls.takeoff,
                landingLocal = walls.landing,
                depTerminal = extraField("depTerminal"),
                depGate = extraField("depGate"),
                depRunway = extraField("depRunway"),
                arrTerminal = extraField("arrTerminal"),
                arrGate = extraField("arrGate"),
                arrRunway = extraField("arrRunway"),
                baggageBelt = extraField("baggageBelt"),
                bookingReference = extraField("booking"),
                price = price?.first,
                priceCurrency = extraField("currency").trim().uppercase(Locale.ROOT).ifEmpty { price?.second.orEmpty() },
                purchaseDate = Format.parseIso(extraField("purchaseDate").trim().take(10)),
                cancelled = truthy(extraField("cancelled")),
                divertedTo = extractCode(extraField("divertedTo")).ifEmpty { extraField("divertedTo") },
                operatingAirlineCode = operatingCode,
                operatingAirlineName = operatingFr24?.groupValues?.get(1)?.trim() ?: if (operatingCode.isEmpty()) operatingRaw else nameBeforeCode(operatingRaw, operatingCode),
                operatingFlightNumber = extraField("operatingFlightNumber"),
                scheduledEstimated = truthy(extraField("estimated")),
                arrLocalDate = arrLocal?.let { it.date ?: arrDate },
                grouped = truthy(extraField("connection")),
            )
        }
        return out
    }
}
