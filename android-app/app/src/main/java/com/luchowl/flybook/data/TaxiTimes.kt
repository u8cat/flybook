package com.luchowl.flybook.data

import org.json.JSONObject
import java.util.Locale

/**
 * Typical taxi times, in minutes: from the gate to takeoff ("out") and from landing to the gate ("in"). Used to
 * estimate a gate time when only takeoff or landing is known (e.g. for delays) and the time in the air when only gate
 * or scheduled times are known.
 *
 * The bundled table (assets/taxi-times.json) holds medians per US airport from the US DOT Bureau of Transportation
 * Statistics on-time data (public domain); elsewhere [DEFAULT_OUT] and [DEFAULT_IN].
 */
class TaxiTimes(private val airports: Map<String, Pair<Int, Int>> = emptyMap()) {
    /** Minutes from the gate to takeoff at [iata]. */
    fun outMinutes(iata: String): Int = airports[iata.uppercase(Locale.ROOT)]?.first ?: DEFAULT_OUT

    /** Minutes from landing to the gate at [iata]. */
    fun inMinutes(iata: String): Int = airports[iata.uppercase(Locale.ROOT)]?.second ?: DEFAULT_IN

    /** Whether [iata] has its own figures (else the defaults apply). */
    fun known(iata: String): Boolean = iata.uppercase(Locale.ROOT) in airports

    companion object {
        /** Typical medians where an airport has no figures: BTS (US) and EUROCONTROL (Europe) put most airports near these. */
        const val DEFAULT_OUT = 15
        const val DEFAULT_IN = 7

        /** taxi-times.json: {"airports": {"JFK": [out, in], …}}. */
        fun parse(json: String): TaxiTimes {
            val o = JSONObject(json).optJSONObject("airports") ?: return TaxiTimes()
            return TaxiTimes(o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { it.getInt(0) to it.getInt(1) } })
        }
    }
}
