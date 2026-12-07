package com.luchowl.flybook.util

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * The open online services Flybook can use. Each is optional and the user decides, on the welcome screen at first
 * launch and later in Settings → Online services; with all of them off Flybook works fully offline. Each service says
 * what it sends and to whom.
 */
object Online {
    enum class Service(internal val key: String, val title: String, val description: String) {
        MAP_TILES(
            "tiles", "2D map tiles",
            "Map images for the 2D map, from OpenStreetMap, OpenTopoMap, CARTO or USGS, depending on the map style. " +
                "When off, the 2D map shows only areas you have viewed before. The 3D globe never needs the internet.",
        ),
        OSM_LOOKUPS(
            "osm", "Runways and gates from OpenStreetMap",
            "Finds the runway and gate of a flight recording you attach. Only its positions near the airports are sent, " +
                "to OpenStreetMap's servers (overpass-api.de, or maps.vk.com when that one is busy).",
        ),
        EXCHANGE_RATES(
            "rates", "Exchange rates",
            "Shows what your flights cost in one currency, with exchange rates from Frankfurter (frankfurter.dev). " +
                "Nothing about your flights is sent.",
        ),
    }

    private const val PREFS = "online_prefs"
    private val on: Map<Service, MutableState<Boolean>> = Service.entries.associateWith { mutableStateOf(false) }

    /** False until the user has made the choice on the welcome screen. Compose state. */
    var chosen by mutableStateOf(true)
        private set

    fun isOn(service: Service): Boolean = on.getValue(service).value

    val allOff: Boolean get() = Service.entries.none(::isOn)

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        for (s in Service.entries) on.getValue(s).value = prefs.getBoolean(s.key, false)
        chosen = prefs.getBoolean("chosen", false)
    }

    fun set(context: Context, service: Service, value: Boolean) {
        on.getValue(service).value = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(service.key, value) }
    }

    /** The welcome screen's answer: [services] on, the rest off. */
    fun choose(context: Context, services: Set<Service>) {
        for (s in Service.entries) set(context, s, s in services)
        chosen = true
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("chosen", true) }
    }
}
