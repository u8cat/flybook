package com.luchowl.flybook.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Runways, gates and aircraft stands from OpenStreetMap, through public Overpass API servers: overpass-api.de, and
 * VK's maps.vk.com (formerly maps.mail.ru) when that one is busy. Only used when the user allowed it ([allowed]); a
 * request sends the coordinates it asks about, nothing else.
 */
object OpenStreetMap {
    val ENDPOINTS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://maps.vk.com/osm/tools/overpass/api/interpreter",
    )
    private const val PREFS = "online_prefs"

    /** The user's answer: true/false, null until asked. Compose state, so Settings and dialogs update. */
    var allowed by mutableStateOf<Boolean?>(null)

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        allowed = if (prefs.contains("osm")) prefs.getBoolean("osm", false) else null
    }

    fun save(context: Context, value: Boolean) {
        allowed = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("osm", value) }
    }

    data class Features(
        val runways: List<TrackAnalysis.Runway>,
        val stands: List<TrackAnalysis.Stand>,
        val taxiways: List<List<Tracks.Point>> = emptyList(),
        val holdingPoints: List<Tracks.Point> = emptyList(),
        val aprons: List<List<Tracks.Point>> = emptyList(),
    )

    /**
     * Runways within 3 km of [runwaysNear]; around each of [stopsNear] (250 m): gates, stands, holding points,
     * taxiways and aprons, to tell a stop at the gate from one while taxiing.
     */
    fun query(runwaysNear: Tracks.Point?, stopsNear: List<Tracks.Point>): String {
        fun at(p: Tracks.Point) = "%.6f,%.6f".format(Locale.US, p.lat, p.lon)
        val parts = buildList {
            runwaysNear?.let { add("way[\"aeroway\"=\"runway\"](around:3000,${at(it)});") }
            for (p in stopsNear) {
                add("node[\"aeroway\"~\"^(gate|parking_position|holding_position)$\"](around:250,${at(p)});")
                add("way[\"aeroway\"~\"^(parking_position|taxiway|taxilane|apron|runway)$\"](around:250,${at(p)});")
            }
        }
        return "[out:json][timeout:25];(${parts.joinToString("")});out geom;"
    }

    /**
     * Fetches the features around one airport; null when there is nothing to ask or every server fails. Public
     * servers are often busy (HTTP 429/50x): each is tried twice, a few seconds apart, before the next one.
     * Blocking: call off the main thread.
     */
    fun fetch(runwaysNear: Tracks.Point?, stopsNear: List<Tracks.Point>): Features? {
        if (runwaysNear == null && stopsNear.isEmpty()) return null
        val body = ("data=" + URLEncoder.encode(query(runwaysNear, stopsNear), "UTF-8")).toByteArray()
        for (endpoint in ENDPOINTS) for (pause in listOf(0L, 3_000L)) {
            Thread.sleep(pause)
            try {
                val connection = URL(endpoint).openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.doOutput = true
                connection.setRequestProperty("User-Agent", "Flybook (Android flight logbook)")
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(body) }
                when (connection.responseCode) {
                    200 -> return parse(connection.inputStream.bufferedReader().use { it.readText() })
                    429, 502, 503, 504 -> continue // busy: try again
                    else -> break // something else is wrong with this server: try the next one
                }
            } catch (e: Exception) {
                continue // network trouble: try again
            }
        }
        return null
    }

    /** Overpass JSON ("out geom") to runways and stands. */
    fun parse(json: String): Features {
        val runways = mutableListOf<TrackAnalysis.Runway>()
        val stands = mutableListOf<TrackAnalysis.Stand>()
        val taxiways = mutableListOf<List<Tracks.Point>>()
        val holdingPoints = mutableListOf<Tracks.Point>()
        val aprons = mutableListOf<List<Tracks.Point>>()
        val seen = mutableSetOf<String>() // the union can repeat elements
        val elements = JSONObject(json).optJSONArray("elements") ?: return Features(runways, stands)
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            if (!seen.add(e.optString("type") + e.optLong("id"))) continue
            val tags = e.optJSONObject("tags") ?: continue
            val ref = tags.optString("ref").trim()
            val geometry = e.optJSONArray("geometry")
            val nodes = (0 until (geometry?.length() ?: 0)).mapNotNull { j ->
                geometry!!.optJSONObject(j)?.let { Tracks.Point(it.optDouble("lat"), it.optDouble("lon")) }
            }
            when (tags.optString("aeroway")) {
                "runway" -> if (e.optString("type") == "way" && nodes.size >= 2) runways += TrackAnalysis.Runway(ref, nodes)
                "taxiway", "taxilane" -> if (nodes.size >= 2) taxiways += nodes
                "apron" -> if (nodes.size >= 3) aprons += nodes
                "holding_position" -> if (e.optString("type") == "node") holdingPoints += Tracks.Point(e.optDouble("lat"), e.optDouble("lon"))
                "gate", "parking_position" -> {
                    val point = if (e.optString("type") == "node") Tracks.Point(e.optDouble("lat"), e.optDouble("lon"))
                    else if (nodes.isNotEmpty()) Tracks.Point(nodes.map { it.lat }.average(), nodes.map { it.lon }.average())
                    else null
                    if (point != null) stands += TrackAnalysis.Stand(ref, point, isGate = tags.optString("aeroway") == "gate")
                }
            }
        }
        return Features(runways, stands, taxiways, holdingPoints, aprons)
    }
}
