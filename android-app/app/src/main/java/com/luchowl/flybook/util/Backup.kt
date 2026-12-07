package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Flybook's full backup, a ZIP holding:
 * - `flybook.json`: every flight exactly as stored (all fields, times as epoch millis), and the list of tracks;
 * - `flights.csv`: the same flights in Flybook's CSV format, for spreadsheets and other apps (not read back);
 * - `tracks/…`: each attached track file, the original GPX/KML when Flybook kept it, else a GPX of the stored
 *   positions (tracks attached before the originals were kept).
 */
object Backup {
    const val FORMAT = "flybook-backup"
    const val VERSION = 1
    const val MANIFEST = "flybook.json"
    const val CSV = "flights.csv"

    /** Largest file read from a backup, against damaged or hostile archives (a 15 h GPX track is ~10 MB). */
    const val MAX_ENTRY_BYTES = 256L shl 20

    /**
     * One attached track: [name] is its file name as shown in the app, [fileName] the name inside the ZIP. [text] is
     * read only while the track is written or restored, as track files can be large.
     */
    class Track(val flightId: String, val name: String, val fileName: String = name, val text: suspend () -> String)

    /** The file isn't a usable Flybook backup; the message says why, for the user. */
    class Invalid(message: String) : Exception(message)

    /** Whether a file starts like a ZIP archive ("PK\u0003\u0004"). */
    fun isZip(head: ByteArray): Boolean =
        head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte()

    /** Writes the backup to [out] (and closes it). Tracks of flights not in [flights] are left out. */
    suspend fun write(out: OutputStream, flights: List<Flight>, tracks: List<Track>, appVersion: String, now: Long = System.currentTimeMillis()) {
        val ids = flights.map { it.id }.toSet()
        val kept = tracks.filter { it.flightId in ids }
        val paths = kept.mapIndexed { i, t -> "tracks/${i + 1}-${safeName(t.fileName)}" }
        val manifest = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("app", appVersion)
            .put("exported", Instant.ofEpochMilli(now).toString())
            .put("flights", JSONArray().apply { flights.forEach { put(flightToJson(it)) } })
            .put("tracks", JSONArray().apply {
                kept.forEachIndexed { i, t -> put(JSONObject().put("flightId", t.flightId).put("name", t.name).put("file", paths[i])) }
            })
        ZipOutputStream(out.buffered()).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry(MANIFEST, manifest.toString(1))
            entry(CSV, Csv.serialize(flights))
            kept.forEachIndexed { i, t -> entry(paths[i], t.text()) }
        }
    }

    /** An opened backup: its flights, and its tracks to read while it is open. */
    class Archive internal constructor(
        private val zip: ZipFile,
        val flights: List<Flight>,
        val tracks: List<Track>,
        /** The backup says which flights are connections (made by app 6003 or later); else the importer sets them. */
        val connectionsKnown: Boolean = true,
    ) : Closeable {
        override fun close() = zip.close()
    }

    /** Opens a backup ZIP, checking it is one this version understands. */
    fun open(file: File, maxEntryBytes: Long = MAX_ENTRY_BYTES): Archive {
        val zip = try {
            ZipFile(file)
        } catch (e: Exception) {
            throw Invalid("This file isn't a readable ZIP archive.")
        }
        try {
            val entry = zip.getEntry(MANIFEST) ?: throw Invalid("This ZIP isn't a Flybook backup.")
            val json = try {
                JSONObject(read(zip, entry, maxEntryBytes))
            } catch (e: org.json.JSONException) {
                throw Invalid("This backup is damaged: its $MANIFEST can't be read.")
            }
            if (json.optString("format") != FORMAT) throw Invalid("This ZIP isn't a Flybook backup.")
            val version = json.optInt("version", 0)
            if (version > VERSION) throw Invalid("This backup was made by a newer version of Flybook. Update the app to restore it.")
            if (version < 1) throw Invalid("This backup is damaged: it has no valid version.")
            val flightsJson = json.optJSONArray("flights") ?: JSONArray()
            val flights = (0 until flightsJson.length()).map { flightFromJson(flightsJson.getJSONObject(it)) }
            val ids = flights.map { it.id }.toSet()
            val tracksJson = json.optJSONArray("tracks") ?: JSONArray()
            val tracks = (0 until tracksJson.length()).mapNotNull { i ->
                val t = tracksJson.getJSONObject(i)
                val flightId = t.optString("flightId")
                val path = t.optString("file")
                val trackEntry = zip.getEntry(path)?.takeIf { !it.isDirectory }
                if (flightId !in ids || trackEntry == null) return@mapNotNull null
                val name = t.optString("name").ifBlank { path.substringAfterLast('/') }
                Track(flightId, name, path.substringAfterLast('/')) { read(zip, trackEntry, maxEntryBytes) }
            }
            val connectionsKnown = (0 until flightsJson.length()).all { flightsJson.getJSONObject(it).has("grouped") }
            return Archive(zip, flights, tracks, connectionsKnown)
        } catch (e: Exception) {
            zip.close()
            throw e as? Invalid ?: Invalid("This backup is damaged: ${e.message}")
        }
    }

    /** An entry's text, refusing more than [max] bytes whatever the archive claims. */
    private fun read(zip: ZipFile, entry: ZipEntry, max: Long): String =
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > max) throw Invalid("A file in this backup is too large: ${entry.name}")
                out.write(buffer, 0, n)
            }
            out.toString("UTF-8")
        }

    /** A file name safe on any system: no folders, no characters Windows refuses. */
    private fun safeName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[:*?\"<>|\\p{Cntrl}]"), "_")
            .trim().take(100).ifBlank { "track.gpx" }

    /** A GPX track of [points], for a track whose original file wasn't kept. */
    fun gpx(name: String, points: List<Tracks.Point>): String = buildString {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"Flybook\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("<trk><name>").append(esc(name)).append("</name><trkseg>\n")
        for (p in points) {
            append("<trkpt lat=\"%.6f\" lon=\"%.6f\">".format(Locale.US, p.lat, p.lon))
            p.alt?.let { append("<ele>%.1f</ele>".format(Locale.US, it)) }
            p.time?.let { append("<time>").append(Instant.ofEpochMilli(it)).append("</time>") }
            append("</trkpt>\n")
        }
        append("</trkseg></trk>\n</gpx>\n")
    }

    /** Every field of [f]; unknown values (null) are left out. */
    fun flightToJson(f: Flight): JSONObject = JSONObject().apply {
        fun putIfKnown(key: String, value: Any?) {
            if (value != null) put(key, value)
        }
        put("id", f.id)
        put("flightDate", f.flightDate)
        put("flightNumber", f.flightNumber)
        put("airlineIata", f.airlineIata)
        put("airlineIcao", f.airlineIcao)
        put("airlineName", f.airlineName)
        put("departureIata", f.departureIata)
        put("departureIcao", f.departureIcao)
        put("departureName", f.departureName)
        put("departureCity", f.departureCity)
        put("departureCountry", f.departureCountry)
        put("arrivalIata", f.arrivalIata)
        put("arrivalIcao", f.arrivalIcao)
        put("arrivalName", f.arrivalName)
        put("arrivalCity", f.arrivalCity)
        put("arrivalCountry", f.arrivalCountry)
        put("aircraftType", f.aircraftType)
        put("aircraftName", f.aircraftName)
        put("registration", f.registration)
        put("seatNumber", f.seatNumber)
        put("cabinClass", f.cabinClass)
        put("seatType", f.seatType)
        put("flightReason", f.flightReason)
        put("notes", f.notes)
        put("depHour", f.depHour)
        put("depMinute", f.depMinute)
        put("arrHour", f.arrHour)
        put("arrMinute", f.arrMinute)
        putIfKnown("depUtc", f.depUtc)
        putIfKnown("arrUtc", f.arrUtc)
        putIfKnown("depUtcOffset", f.depUtcOffset)
        putIfKnown("arrUtcOffset", f.arrUtcOffset)
        put("durationMinutes", f.durationMinutes)
        put("distance", f.distance)
        put("confirmed", f.confirmed)
        putIfKnown("actualDepUtc", f.actualDepUtc)
        putIfKnown("actualArrUtc", f.actualArrUtc)
        putIfKnown("takeoffUtc", f.takeoffUtc)
        putIfKnown("landingUtc", f.landingUtc)
        putIfKnown("actualDepLocal", f.actualDepLocal)
        putIfKnown("actualArrLocal", f.actualArrLocal)
        putIfKnown("takeoffLocal", f.takeoffLocal)
        putIfKnown("landingLocal", f.landingLocal)
        put("depTerminal", f.depTerminal)
        put("depGate", f.depGate)
        put("depRunway", f.depRunway)
        put("arrTerminal", f.arrTerminal)
        put("arrGate", f.arrGate)
        put("arrRunway", f.arrRunway)
        put("baggageBelt", f.baggageBelt)
        put("bookingReference", f.bookingReference)
        putIfKnown("price", f.price)
        put("priceCurrency", f.priceCurrency)
        putIfKnown("purchaseDate", f.purchaseDate)
        put("cancelled", f.cancelled)
        put("divertedTo", f.divertedTo)
        put("operatingAirlineCode", f.operatingAirlineCode)
        put("operatingAirlineName", f.operatingAirlineName)
        put("operatingFlightNumber", f.operatingFlightNumber)
        putIfKnown("trackDistance", f.trackDistance)
        put("scheduledEstimated", f.scheduledEstimated)
        put("grouped", f.grouped)
        putIfKnown("arrLocalDate", f.arrLocalDate)
    }

    /** The flight [flightToJson] wrote; fields missing from the file get the defaults. */
    fun flightFromJson(o: JSONObject): Flight {
        fun str(key: String) = if (o.has(key) && !o.isNull(key)) o.getString(key) else ""
        fun long(key: String) = if (o.has(key) && !o.isNull(key)) o.getLong(key) else null
        fun int(key: String) = if (o.has(key) && !o.isNull(key)) o.getInt(key) else null
        fun double(key: String) = if (o.has(key) && !o.isNull(key)) o.getDouble(key) else null
        return Flight(
            id = o.getString("id"),
            flightDate = o.getLong("flightDate"),
            flightNumber = str("flightNumber"),
            airlineIata = str("airlineIata"),
            airlineIcao = str("airlineIcao"),
            airlineName = str("airlineName"),
            departureIata = str("departureIata"),
            departureIcao = str("departureIcao"),
            departureName = str("departureName"),
            departureCity = str("departureCity"),
            departureCountry = str("departureCountry"),
            arrivalIata = str("arrivalIata"),
            arrivalIcao = str("arrivalIcao"),
            arrivalName = str("arrivalName"),
            arrivalCity = str("arrivalCity"),
            arrivalCountry = str("arrivalCountry"),
            aircraftType = str("aircraftType"),
            aircraftName = str("aircraftName"),
            registration = str("registration"),
            seatNumber = str("seatNumber"),
            cabinClass = str("cabinClass"),
            seatType = str("seatType"),
            flightReason = str("flightReason"),
            notes = str("notes"),
            depHour = int("depHour") ?: -1,
            depMinute = int("depMinute") ?: -1,
            arrHour = int("arrHour") ?: -1,
            arrMinute = int("arrMinute") ?: -1,
            depUtc = long("depUtc"),
            arrUtc = long("arrUtc"),
            depUtcOffset = int("depUtcOffset"),
            arrUtcOffset = int("arrUtcOffset"),
            durationMinutes = int("durationMinutes") ?: 0,
            distance = double("distance") ?: 0.0,
            confirmed = o.optBoolean("confirmed"),
            actualDepUtc = long("actualDepUtc"),
            actualArrUtc = long("actualArrUtc"),
            takeoffUtc = long("takeoffUtc"),
            landingUtc = long("landingUtc"),
            actualDepLocal = long("actualDepLocal"),
            actualArrLocal = long("actualArrLocal"),
            takeoffLocal = long("takeoffLocal"),
            landingLocal = long("landingLocal"),
            depTerminal = str("depTerminal"),
            depGate = str("depGate"),
            depRunway = str("depRunway"),
            arrTerminal = str("arrTerminal"),
            arrGate = str("arrGate"),
            arrRunway = str("arrRunway"),
            baggageBelt = str("baggageBelt"),
            bookingReference = str("bookingReference"),
            price = double("price"),
            priceCurrency = str("priceCurrency"),
            purchaseDate = long("purchaseDate"),
            cancelled = o.optBoolean("cancelled"),
            divertedTo = str("divertedTo"),
            operatingAirlineCode = str("operatingAirlineCode"),
            operatingAirlineName = str("operatingAirlineName"),
            operatingFlightNumber = str("operatingFlightNumber"),
            trackDistance = double("trackDistance"),
            scheduledEstimated = o.optBoolean("scheduledEstimated"),
            arrLocalDate = long("arrLocalDate"),
            grouped = o.optBoolean("grouped"),
        )
    }
}
