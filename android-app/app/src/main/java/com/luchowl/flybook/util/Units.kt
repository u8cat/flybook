package com.luchowl.flybook.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** One choice of a display unit. A new kind of value adds its own enum, a field in [Units] and a row in Settings. */
interface UnitChoice {
    val label: String  // full name, e.g. "Kilometres"
    val short: String  // segmented-button text, e.g. "km"
}

/**
 * Distances are geodesic distances on the WGS-84 ellipsoid between airport reference points. Those points are not
 * where a flight starts and ends, and flights don't fly the shortest path, so there is no metre option.
 */
enum class DistanceUnit(override val label: String, override val short: String, val perKm: Double) : UnitChoice {
    KM("Kilometres", "km", 1.0),
    MI("Miles", "mi", 1 / 1.609344),
    NM("Nautical miles", "nm", 1 / 1.852),
}

enum class SpeedUnit(override val label: String, override val short: String, val perKmh: Double) : UnitChoice {
    KMH("Kilometres per hour", "km/h", 1.0),
    MPH("Miles per hour", "mph", 1 / 1.609344),
    KN("Knots", "kn", 1 / 1.852),
}

/** How departure and arrival times are shown. Storage is always UTC. */
enum class TimeMode(override val label: String, override val short: String) : UnitChoice {
    LOCAL("Local time", "Local"),
    UTC("UTC", "UTC"),
}

/**
 * The user's display units. Backed by Compose state, so composables that read them update when they change; values
 * computed inside `remember` need the unit as a key.
 */
object Units {
    private const val PREFS = "unit_prefs"

    var distance by mutableStateOf(DistanceUnit.KM)
    var speed by mutableStateOf(SpeedUnit.KMH)
    var time by mutableStateOf(TimeMode.LOCAL)

    /** ISO 4217 code that statistics convert prices into ("" = none: totals per currency). */
    var currency by mutableStateOf("")

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        distance = DistanceUnit.entries.find { it.name == prefs.getString("distance", null) } ?: DistanceUnit.KM
        speed = SpeedUnit.entries.find { it.name == prefs.getString("speed", null) } ?: SpeedUnit.KMH
        time = TimeMode.entries.find { it.name == prefs.getString("time", null) } ?: TimeMode.LOCAL
        currency = prefs.getString("currency", null).orEmpty()
    }

    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString("distance", distance.name)
            putString("speed", speed.name)
            putString("time", time.name)
            putString("currency", currency)
        }
    }
}
