package com.luchowl.flybook.util

import com.luchowl.flybook.data.Enricher
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import javax.xml.parsers.SAXParserFactory

/** Recorded flight tracks from GPX or KML files: reading, length, and the compact form stored with a flight. */
object Tracks {

    /** A track point in degrees, with altitude in metres and time (epoch millis) when the file has them. */
    data class Point(val lat: Double, val lon: Double, val alt: Double? = null, val time: Long? = null)

    /**
     * The points of a GPX (track or route points) or KML file (gx:Track, else LineStrings, else the Point placemarks
     * in order), with times from GPX <time> or KML <when>. Empty when the file has none or isn't GPX/KML.
     */
    fun parse(text: String): List<Point> {
        val handler = Handler()
        try {
            val factory = SAXParserFactory.newInstance()
            // Never fetch or expand anything the file refers to.
            for ((feature, on) in listOf(
                "http://xml.org/sax/features/external-general-entities" to false,
                "http://xml.org/sax/features/external-parameter-entities" to false,
                "http://apache.org/xml/features/disallow-doctype-decl" to true,
            )) {
                try { factory.setFeature(feature, on) } catch (e: Exception) { /* not supported by this parser */ }
            }
            factory.newSAXParser().parse(InputSource(StringReader(text)), handler)
        } catch (e: Exception) {
            return emptyList()
        }
        val best = when {
            handler.trackPoints.isNotEmpty() -> handler.trackPoints
            handler.routePoints.isNotEmpty() -> handler.routePoints
            handler.gxPoints.isNotEmpty() -> handler.gxPoints
            handler.linePoints.isNotEmpty() -> handler.linePoints
            else -> handler.placemarkPoints
        }
        return best.filterIndexed { i, p -> i == 0 || p.lat != best[i - 1].lat || p.lon != best[i - 1].lon }
    }

    /** Length in km along the points, as geodesics on the WGS-84 ellipsoid. */
    fun lengthKm(points: List<Point>): Double =
        points.zipWithNext { a, b -> Enricher.geodesicKm(a.lat, a.lon, b.lat, b.lon) }.sum()

    /** The stored form: positions only. */
    fun encode(points: List<Point>): String =
        points.joinToString(";") { "%.6f,%.6f".format(Locale.US, it.lat, it.lon) }

    fun decode(text: String): List<Point> = text.split(';').mapNotNull { pair ->
        val (lat, lon) = pair.split(',').takeIf { it.size == 2 } ?: return@mapNotNull null
        Point(lat.toDoubleOrNull() ?: return@mapNotNull null, lon.toDoubleOrNull() ?: return@mapNotNull null)
    }

    /** "2024-03-01T10:55:12Z", with or without fractions or an offset; null if it isn't a date-time. */
    internal fun parseTime(s: String): Long? {
        val v = s.trim()
        return try { Instant.parse(v).toEpochMilli() } catch (e: Exception) {
            try { OffsetDateTime.parse(v).toInstant().toEpochMilli() } catch (e: Exception) { null }
        }
    }

    private class Handler : DefaultHandler() {
        val trackPoints = mutableListOf<Point>()     // GPX trkpt
        val routePoints = mutableListOf<Point>()     // GPX rtept
        val gxPoints = mutableListOf<Point>()        // KML gx:Track (gx:coord with <when>)
        val linePoints = mutableListOf<Point>()      // KML LineString coordinates
        val placemarkPoints = mutableListOf<Point>() // KML Point coordinates (with the placemark's <when>)
        private val path = ArrayDeque<String>()
        private val text = StringBuilder()

        private var gpxPoint: Point? = null          // the trkpt/rtept being read
        private val gxWhens = mutableListOf<Long?>()
        private val gxCoords = mutableListOf<Point>()
        private val placemarkCoords = mutableListOf<Point>()
        private var placemarkWhen: Long? = null

        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
            val name = qName.substringAfter(':')
            path.addLast(name)
            text.setLength(0)
            when (name) {
                "trkpt", "rtept" -> {
                    val lat = attributes.getValue("lat")?.toDoubleOrNull()
                    val lon = attributes.getValue("lon")?.toDoubleOrNull()
                    gpxPoint = if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) Point(lat, lon) else null
                }
                "Track" -> { gxWhens.clear(); gxCoords.clear() }
                "Placemark" -> { placemarkCoords.clear(); placemarkWhen = null }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            val name = qName.substringAfter(':')
            val value = text.toString().trim()
            when {
                name == "ele" && gpxPoint != null -> gpxPoint = gpxPoint?.copy(alt = value.toDoubleOrNull())
                name == "time" && gpxPoint != null -> gpxPoint = gpxPoint?.copy(time = parseTime(value))
                name == "trkpt" -> gpxPoint?.let { trackPoints += it }.also { gpxPoint = null }
                name == "rtept" -> gpxPoint?.let { routePoints += it }.also { gpxPoint = null }
                qName == "gx:coord" -> value.split(Regex("\\s+")).let { p -> point(p.getOrNull(1), p.getOrNull(0), p.getOrNull(2))?.let { gxCoords += it } }
                name == "when" && "Track" in path -> gxWhens += parseTime(value)
                name == "when" -> placemarkWhen = parseTime(value)
                name == "Track" -> {
                    gxPoints += gxCoords.mapIndexed { i, p -> p.copy(time = gxWhens.getOrNull(i)) }
                }
                name == "coordinates" -> {
                    val inLine = "LineString" in path || "LinearRing" in path
                    value.split(Regex("\\s+")).forEach { tuple ->
                        val p = tuple.split(',')
                        point(p.getOrNull(1), p.getOrNull(0), p.getOrNull(2))?.let { if (inLine) linePoints += it else placemarkCoords += it }
                    }
                }
                name == "Placemark" -> placemarkPoints += placemarkCoords.map { it.copy(time = placemarkWhen) }
            }
            path.removeLastOrNull()
            text.setLength(0)
        }

        private fun point(lat: String?, lon: String?, alt: String?): Point? {
            val la = lat?.toDoubleOrNull() ?: return null
            val lo = lon?.toDoubleOrNull() ?: return null
            return if (la in -90.0..90.0 && lo in -180.0..180.0) Point(la, lo, alt?.toDoubleOrNull()) else null
        }
    }
}
