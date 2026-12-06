package com.luchowl.flybook.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/**
 * Departure and arrival times. A flight stores UTC instants (depUtc/arrUtc) plus each airport's UTC offset at that
 * instant. A local time whose airport has no known time zone is kept as entered (depHour/arrHour) and converted by
 * [resolve] once the zone is known.
 *
 * The stored flight date is the local departure date. Shown dates follow the user's time mode: [forDisplay] gives the
 * UTC departure date in UTC mode, so lists and statistics change with the setting.
 */
object FlightTimes {
    private const val MINUTE = 60_000L
    private const val DAY = 86_400_000L

    /**
     * A time as shown: wall clock, days after the flight date, and what the clock refers to. [utc] means the clock is
     * in UTC; otherwise it is local time with [offsetMinutes] (null = the airport's offset is unknown).
     */
    data class Clock(val hour: Int, val minute: Int, val dayShift: Int, val utc: Boolean, val offsetMinutes: Int?)

    fun departure(f: Flight, inUtc: Boolean): Clock? =
        clock(f.depUtc, f.depUtcOffset, f.depHour, f.depMinute, f.flightDate, inUtc)

    fun arrival(f: Flight, inUtc: Boolean): Clock? =
        clock(f.arrUtc, f.arrUtcOffset, f.arrHour, f.arrMinute, f.flightDate, inUtc)

    /** Local hour of departure (for early/night statistics), or null if unknown. */
    fun localDepartureHour(f: Flight): Int? = departure(f, inUtc = false)?.takeIf { !it.utc }?.hour

    /** Minutes from departure to arrival when both UTC instants are known. */
    fun minutesBetween(f: Flight): Int? {
        val dep = f.depUtc ?: return null
        val arr = f.arrUtc ?: return null
        return if (arr > dep) ((arr - dep) / MINUTE).toInt() else null
    }

    /**
     * The flight as shown in the user's time mode: in UTC mode its date is the UTC date of departure (when the
     * departure time is known). Clocks' day shifts are then relative to that date too.
     */
    fun forDisplay(f: Flight, inUtc: Boolean): Flight {
        val dep = f.depUtc
        return if (inUtc && dep != null) f.copy(flightDate = Math.floorDiv(dep, DAY) * DAY) else f
    }

    /**
     * Times entered as UTC wall clocks on a UTC date: the departure on that date, the arrival at the first such time
     * after the departure. [resolve] then sets the flight date to the local departure date.
     */
    fun utcTimes(flightDate: Long, depHour: Int, depMinute: Int, arrHour: Int, arrMinute: Int): Pair<Long?, Long?> {
        val dep = if (depHour in 0..23) utcOnFlightDate(flightDate, depHour, depMinute) else null
        val arr = if (arrHour in 0..23) utcArrival(flightDate, dep, arrHour, arrMinute) else null
        return dep to arr
    }

    fun utcOnFlightDate(flightDate: Long, hour: Int, minute: Int): Long =
        flightDate + (hour * 60 + minute.coerceIn(0, 59)) * MINUTE

    /** The first UTC hour:minute after [depUtc], or on the flight date when the departure time is unknown. */
    fun utcArrival(flightDate: Long, depUtc: Long?, hour: Int, minute: Int): Long {
        var t = utcOnFlightDate(flightDate, hour, minute)
        if (depUtc != null) {
            while (t <= depUtc) t += DAY
        }
        return t
    }

    /**
     * Brings a flight's times into stored form with the airports' time zones: converts kept local times to UTC once
     * the zone is known, fills in the UTC offsets, and makes the flight date the local departure date (a flight
     * entered in UTC carries its UTC date until the departure airport's zone is known).
     */
    fun resolve(f: Flight, dep: Airport?, arr: Airport?): Flight {
        val depZone = zoneOf(dep)
        val arrZone = zoneOf(arr)
        val date = LocalDate.ofEpochDay(Math.floorDiv(f.flightDate, DAY))
        var depUtc = f.depUtc
        var arrUtc = f.arrUtc
        var depLocal = f.depHour in 0..23
        var arrLocal = f.arrHour in 0..23

        if (depLocal && depZone != null) {
            depUtc = epochMillis(date, f.depHour, f.depMinute, depZone)
            depLocal = false
        }

        // A local arrival converts once the departure is in UTC (or has no time); its date follows from the departure.
        if (arrLocal && arrZone != null && !depLocal) {
            arrUtc = if (depUtc != null) firstAfter(depUtc, f.arrHour, f.arrMinute, arrZone)
            else epochMillis(date, f.arrHour, f.arrMinute, arrZone)
            arrLocal = false
        }

        val localDate = if (depUtc != null && depZone != null) Instant.ofEpochMilli(depUtc).atZone(depZone).toLocalDate() else date
        return f.copy(
            flightDate = localDate.toEpochDay() * DAY,
            depHour = if (depLocal) f.depHour else -1,
            depMinute = if (depLocal) f.depMinute else -1,
            arrHour = if (arrLocal) f.arrHour else -1,
            arrMinute = if (arrLocal) f.arrMinute else -1,
            depUtc = depUtc,
            arrUtc = arrUtc,
            depUtcOffset = depUtc?.let { u -> depZone?.let { offsetMinutes(it, u) } },
            arrUtcOffset = arrUtc?.let { u -> arrZone?.let { offsetMinutes(it, u) } },
        )
    }

    /** The airport's IANA zone (DST-aware), else its fixed UTC offset, else null. */
    fun zoneOf(a: Airport?): ZoneId? {
        if (a == null) return null
        if (a.tz.isNotEmpty()) {
            try { return ZoneId.of(a.tz) } catch (e: Exception) { /* fall back to the fixed offset */ }
        }
        return a.tzOffset?.let { ZoneOffset.ofTotalSeconds((it * 3600.0).roundToInt()) }
    }

    private fun clock(utc: Long?, offset: Int?, hour: Int, minute: Int, flightDate: Long, inUtc: Boolean): Clock? =
        when {
            utc != null && (inUtc || offset == null) -> clockAt(utc, 0, flightDate, utc = true)
            utc != null -> clockAt(utc, offset!!, flightDate, utc = false)
            hour in 0..23 -> Clock(hour, minute.coerceIn(0, 59), 0, utc = false, offsetMinutes = null)
            else -> null
        }

    private fun clockAt(instant: Long, offset: Int, flightDate: Long, utc: Boolean): Clock {
        val wall = instant + offset * MINUTE
        val minuteOfDay = (Math.floorMod(wall, DAY) / MINUTE).toInt()
        val dayShift = (Math.floorDiv(wall, DAY) - Math.floorDiv(flightDate, DAY)).toInt()
        return Clock(minuteOfDay / 60, minuteOfDay % 60, dayShift, utc, if (utc) 0 else offset)
    }

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int, zone: ZoneId): Long =
        ZonedDateTime.of(date, LocalTime.of(hour, minute.coerceIn(0, 59)), zone).toInstant().toEpochMilli()

    /** The first instant after [after] at which the clock in [zone] shows hour:minute. */
    private fun firstAfter(after: Long, hour: Int, minute: Int, zone: ZoneId): Long {
        var day = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        var t = epochMillis(day, hour, minute, zone)
        while (t <= after) {
            day = day.plusDays(1)
            t = epochMillis(day, hour, minute, zone)
        }
        return t
    }

    private fun offsetMinutes(zone: ZoneId, utc: Long): Int =
        zone.rules.getOffset(Instant.ofEpochMilli(utc)).totalSeconds / 60
}
