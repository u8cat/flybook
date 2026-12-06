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
     * Everything in UTC: the date is the UTC departure date, times carry their UTC date ("2026-05-27 08:55"), so a
     * re-import needs no time zones. A local time still waiting for its airport's time zone is written as
     * "10:55 local" (with the local date).
     */
    fun serialize(flights: List<Flight>): String {
        val sb = StringBuilder()
        sb.appendLine("Flight Date (UTC),Flight Number,Airline,From,To,Aircraft,Seat,Class,Notes,Distance,Registration,Dep Time (UTC),Arr Time (UTC),Seat Type,Flight Reason")
        for (f in flights) {
            val row = listOf(
                Format.iso(FlightTimes.forDisplay(f, inUtc = true).flightDate),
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
                timeCell(f.depUtc, f.depHour, f.depMinute),
                timeCell(f.arrUtc, f.arrHour, f.arrMinute),
                f.seatType,
                f.flightReason,
            )
            sb.appendLine(row.joinToString(",") { field(it) })
        }
        return sb.toString()
    }

    private val UTC_DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US).withZone(ZoneOffset.UTC)

    private fun timeCell(utc: Long?, localHour: Int, localMinute: Int): String = when {
        utc != null -> UTC_DATE_TIME.format(Instant.ofEpochMilli(utc))
        localHour >= 0 -> "%02d:%02d local".format(Locale.US, localHour, localMinute.coerceAtLeast(0))
        else -> ""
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
            sb.append(",\"flightDate\":\"").append(Format.iso(FlightTimes.forDisplay(f, inUtc = true).flightDate)).append("\"")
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
            // local times still waiting for the airport's time zone
            sb.append(",\"depTimeLocal\":").append(jsonString(localClock(f.depHour, f.depMinute)))
            sb.append(",\"arrTimeLocal\":").append(jsonString(localClock(f.arrHour, f.arrMinute)))
            sb.append("}")
            if (index < flights.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("]")
        return sb.toString()
    }

    private fun jsonString(s: String?): String = if (s == null) "null" else "\"" + esc(s) + "\""

    private fun localClock(hour: Int, minute: Int): String? =
        if (hour < 0) null else "%02d:%02d".format(Locale.US, hour, minute.coerceAtLeast(0))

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
    )

    /** True when the file's time columns say they are UTC (as Flybook's own export does). */
    fun declaresUtc(text: String): Boolean {
        val header = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return false
        return parse(header).firstOrNull().orEmpty().any { HEADER_ALIASES[it.trim().lowercase()]?.endsWith("Utc") == true }
    }

    /** One time cell: a wall clock in UTC or local time, or an exact UTC instant when the cell has a date. */
    private class TimeCell(val hour: Int, val minute: Int, val utc: Boolean, val instant: Long? = null)

    private val DATE_TIME = Regex("""^(\d{4}-\d{2}-\d{2})[T ](\d{1,2}):(\d{2})(?::\d{2}(?:\.\d+)?)?Z?$""")

    /**
     * Reads a time cell. A cell ending in "local" is always local time; otherwise the cell is UTC when its column says
     * so or the user chose UTC for the file.
     */
    private fun parseTimeCell(raw: String, utc: Boolean): TimeCell? {
        val v = raw.trim()
        if (v.endsWith("local", ignoreCase = true)) {
            val (h, m) = parseTimeOfDay(v.dropLast(5)) ?: return null
            return TimeCell(h, m, utc = false)
        }
        if (utc) {
            DATE_TIME.find(v)?.let { m ->
                val day = Format.parseIso(m.groupValues[1]) ?: return null
                val h = m.groupValues[2].toInt()
                val min = m.groupValues[3].toInt()
                if (h !in 0..23 || min !in 0..59) return null
                return TimeCell(h, min, utc = true, instant = FlightTimes.utcOnFlightDate(day, h, min))
            }
        }
        val (h, m) = parseTimeOfDay(v) ?: return null
        return TimeCell(h, m, utc)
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
            // UTC clocks without a date: departure on the flight date, arrival the first such time after it.
            // Local clocks stay as they are until FlightTimes.resolve knows the airports' time zones.
            val depUtc = depTime?.takeIf { it.utc }?.let { it.instant ?: FlightTimes.utcOnFlightDate(date, it.hour, it.minute) }
            val arrUtc = arrTime?.takeIf { it.utc }?.let { it.instant ?: FlightTimes.utcArrival(date, depUtc, it.hour, it.minute) }
            val depLocal = depTime?.takeIf { !it.utc }
            val arrLocal = arrTime?.takeIf { !it.utc }
            out += Flight(
                id = UUID.randomUUID().toString(),
                flightDate = date,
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
                depUtc = depUtc,
                arrUtc = arrUtc,
            )
        }
        return out
    }
}
