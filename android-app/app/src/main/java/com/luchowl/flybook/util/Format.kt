package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightTimes
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Format {

    private val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    @Volatile
    private var dateFmt: Pair<Locale, DateTimeFormatter>? = null

    /** Display formatter for the *current* locale, rebuilt only when the user switches language. */
    private fun dateFormatter(): DateTimeFormatter {
        val locale = Locale.getDefault()
        dateFmt?.let { (cachedLocale, fmt) -> if (cachedLocale == locale) return fmt }
        return DateTimeFormatter.ofPattern("MMM d, yyyy", locale).also { dateFmt = locale to it }
    }

    fun date(millis: Long): String = dateFormatter().format(Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC))

    fun iso(millis: Long): String = isoFmt.format(Date(millis))

    fun parseIso(dateStr: String): Long? = try {
        isoFmt.parse(dateStr)?.time
    } catch (e: Exception) {
        null
    }

    fun year(millis: Long): Int =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
            .get(Calendar.YEAR)

    fun month(millis: Long): Int =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
            .get(Calendar.MONTH)

    /** A distance in the user's unit (see [Units]), from kilometres; [plus] gives "10,000+ km". */
    fun distance(km: Double, plus: Boolean = false): String {
        if (km <= 0) return "—"
        val unit = Units.distance
        return "%,d%s %s".format(Locale.getDefault(), Math.round(km * unit.perKm), if (plus) "+" else "", unit.short)
    }

    /** A speed in the user's unit (see [Units]), from km/h. */
    fun speed(kmh: Double): String {
        if (kmh <= 0 || kmh.isNaN()) return "—"
        if (kmh.isInfinite()) return "\u221E ${Units.speed.short}"
        val unit = Units.speed
        return "%,d %s".format(Locale.getDefault(), Math.round(kmh * unit.perKmh), unit.short)
    }

    fun duration(minutes: Int): String {
        if (minutes <= 0) return "—"
        val h = minutes / 60
        val m = minutes % 60
        return if (h == 0) "${m}m" else if (m == 0) "${h}h" else "${h}h ${m}m"
    }

    fun time(hour: Int, minute: Int): String =
        if (hour < 0) "—" else "%02d:%02d".format(Locale.US, hour, minute)

    /** Departure in the user's time mode, for compact lists: "10:55", "09:55 UTC", "10:55 local". */
    fun departureShort(f: Flight): String = clockShort(FlightTimes.departure(f, Units.time == TimeMode.UTC))

    fun arrivalShort(f: Flight): String = clockShort(FlightTimes.arrival(f, Units.time == TimeMode.UTC))

    fun departureDetail(f: Flight): String = clockDetail(FlightTimes.departure(f, Units.time == TimeMode.UTC))

    fun arrivalDetail(f: Flight): String = clockDetail(FlightTimes.arrival(f, Units.time == TimeMode.UTC))

    /** "07:15+1": the clock, plus the days after the flight date. */
    fun clock(c: FlightTimes.Clock): String {
        val shift = when {
            c.dayShift > 0 -> "+${c.dayShift}"
            c.dayShift < 0 -> "\u2212${-c.dayShift}"
            else -> ""
        }
        return time(c.hour, c.minute) + shift
    }

    /** UTC clocks say so; local ones only when the user asked for UTC. */
    private fun clockShort(c: FlightTimes.Clock?): String = when {
        c == null -> "—"
        c.utc -> clock(c) + " UTC"
        Units.time == TimeMode.UTC -> clock(c) + " local" // the airport's offset is unknown
        else -> clock(c)
    }

    /** With the zone: "10:55 · UTC+01:00", "07:15+1 · UTC", "10:55 · local, UTC offset unknown". */
    private fun clockDetail(c: FlightTimes.Clock?): String = when {
        c == null -> "—"
        c.utc -> clock(c) + " · UTC"
        c.offsetMinutes == null -> clock(c) + " · local, UTC offset unknown"
        else -> clock(c) + " · " + utcOffset(c.offsetMinutes)
    }

    /** "UTC+05:30", "UTC\u221203:00", "UTC+00:00". */
    fun utcOffset(minutes: Int): String {
        val sign = if (minutes < 0) "\u2212" else "+"
        val m = kotlin.math.abs(minutes)
        return "UTC%s%02d:%02d".format(Locale.US, sign, m / 60, m % 60)
    }

    fun code(iata: String, icao: String): String =
        if (iata.isNotEmpty()) iata else if (icao.isNotEmpty()) icao else "?"
}
