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

    /** Departure (actual when known) in the user's time mode, for compact lists: "10:55", "~10:55", "09:55 UTC". */
    fun departureShort(f: Flight): String =
        if (FlightTimes.clock(f, FlightTimes.Kind.ACTUAL_DEPARTURE, false) != null) timeShort(f, FlightTimes.Kind.ACTUAL_DEPARTURE)
        else timeShort(f, FlightTimes.Kind.SCHEDULED_DEPARTURE)

    /** One of the flight's times with its zone (see [clockDetail]), "· estimated" when it is; "—" when unknown. */
    fun timeDetail(f: Flight, kind: FlightTimes.Kind): String {
        val text = clockDetail(FlightTimes.clock(f, kind, Units.time == TimeMode.UTC))
        return if (text != "—" && FlightTimes.isEstimated(f, kind)) "$text · estimated" else text
    }

    /** One of the flight's times, with "~" in front when it is an estimate. */
    fun timeShort(f: Flight, kind: FlightTimes.Kind): String {
        val text = clockShort(FlightTimes.clock(f, kind, Units.time == TimeMode.UTC))
        return if (text != "—" && FlightTimes.isEstimated(f, kind)) "~$text" else text
    }

    /** The flight's duration, with "~" in front when it follows from an estimated time. */
    fun flightDuration(f: Flight): String {
        val text = duration(f.durationMinutes)
        return if (text != "—" && FlightTimes.durationEstimated(f)) "~$text" else text
    }

    /** "25m late", "10m early", "on time". */
    fun delay(minutes: Int): String = when {
        minutes > 0 -> duration(minutes) + " late"
        minutes < 0 -> duration(-minutes) + " early"
        else -> "on time"
    }

    fun arrivalShort(f: Flight): String =
        if (FlightTimes.clock(f, FlightTimes.Kind.ACTUAL_ARRIVAL, false) != null) timeShort(f, FlightTimes.Kind.ACTUAL_ARRIVAL)
        else timeShort(f, FlightTimes.Kind.SCHEDULED_ARRIVAL)

    fun departureDetail(f: Flight): String = timeDetail(f, FlightTimes.Kind.SCHEDULED_DEPARTURE)

    fun arrivalDetail(f: Flight): String = timeDetail(f, FlightTimes.Kind.SCHEDULED_ARRIVAL)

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

    /** Words that already name a terminal or a part of one: a terminal whose value contains one is shown as typed. */
    private val terminalWords = listOf(
        "terminal", "a\u00e9rogare", "aerogare", "\u822a\u7ad9\u697c", "\u822a\u53a6", "\u822a\u5ec8", "\u30bf\u30fc\u30df\u30ca\u30eb", "\ud130\ubbf8\ub110",
        "concourse", "pier", "satellite", "hall", "\u536b\u661f\u5385", "\u5ba2\u904b\u5eca",
    )
    private val terminalCode = Regex("T\\d+[A-Z]?", RegexOption.IGNORE_CASE)

    /** Words that name a parking stand rather than a gate: such a value in the gate field is shown as typed. */
    private val standWords = listOf("stand", "remote", "spot", "\u673a\u4f4d", "\u6a5f\u4f4d", "\u30b9\u30dd\u30c3\u30c8")

    /**
     * A terminal, gate, runway or belt for display: "Terminal 4", "Gate B7". A value that names itself is shown as
     * typed: terminals named after people or places ("Evans Terminal", "Marine Air Terminal"), "T2", "\u7b2c2\u30bf\u30fc\u30df\u30ca\u30eb",
     * parts of terminals ("Concourse D", "Pier East", "Satellite Hall"), and stands in the gate field ("Stand 53A").
     */
    fun labelled(label: String, value: String): String {
        val v = value.trim()
        val namesItself = v.contains(label, ignoreCase = true) ||
            label == "Terminal" && (terminalWords.any { v.contains(it, ignoreCase = true) } || terminalCode.matches(v)) ||
            label == "Gate" && standWords.any { v.contains(it, ignoreCase = true) }
        return if (namesItself) v else "$label $v"
    }

    /** "UTC+05:30", "UTC\u221203:00", "UTC+00:00". */
    fun utcOffset(minutes: Int): String {
        val sign = if (minutes < 0) "\u2212" else "+"
        val m = kotlin.math.abs(minutes)
        return "UTC%s%02d:%02d".format(Locale.US, sign, m / 60, m % 60)
    }

    fun code(iata: String, icao: String): String =
        if (iata.isNotEmpty()) iata else if (icao.isNotEmpty()) icao else "?"

    /** A flight's price as "CNY 1,234.00": the currency code, then the amount with that currency's decimals. */
    fun price(f: Flight): String = f.price?.let { money(it, f.priceCurrency) }.orEmpty()

    /** "CNY 1,234.50": [amount] with the currency's usual number of decimals ([decimals] to override). */
    fun money(amount: Double, currency: String, decimals: Int? = null): String {
        val digits = decimals ?: runCatching { java.util.Currency.getInstance(currency).defaultFractionDigits }
            .getOrNull()?.takeIf { it >= 0 } ?: 2
        val number = java.text.NumberFormat.getNumberInstance(Locale.getDefault())
            .apply { minimumFractionDigits = digits; maximumFractionDigits = digits }.format(amount)
        return if (currency.isEmpty()) number else "$currency $number"
    }

    /** A mass from kg: "850 kg", "12.4 t". */
    fun mass(kg: Double): String = when {
        kg < 1000 -> "%,d kg".format(Locale.getDefault(), Math.round(kg))
        kg < 100_000 -> "%,.1f t".format(Locale.getDefault(), kg / 1000)
        else -> "%,d t".format(Locale.getDefault(), Math.round(kg / 1000))
    }

    /** A long duration from minutes: "312h 5m" style for under 2 days, else "18.4 days". */
    fun longDuration(minutes: Long): String =
        if (minutes < 2 * 1440) duration(minutes.toInt()) else "%,.1f days".format(Locale.getDefault(), minutes / 1440.0)

    /** A share as a percentage: "37%", "0.4%", "<0.1%". */
    fun percent(share: Double): String = when {
        share <= 0.0 -> "0%"
        share < 0.001 -> "<0.1%"
        share < 0.1 -> "%.1f%%".format(Locale.getDefault(), share * 100)
        else -> "%.0f%%".format(Locale.getDefault(), share * 100)
    }

    /** How many times, or what share of the way: "×2.4", "37%". */
    fun times(ratio: Double): String = if (ratio >= 1) "×%.1f".format(Locale.getDefault(), ratio) else percent(ratio)

    /** An amount as plain text for files and fields: "1234.5", without grouping or trailing zeros. */
    fun plainAmount(amount: Double): String = java.math.BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString()

    /**
     * A price as typed or imported: "1234.50", "1,234.50", "1.234,50", "CNY 1234", "1234 usd", "€89". Gives the amount
     * and the currency code found in the text ("" if none), or null when there is no amount.
     */
    fun parsePrice(text: String): Pair<Double, String>? {
        val symbol = mapOf('€' to "EUR", '£' to "GBP")
        val code = Regex("(?<![A-Za-z])[A-Za-z]{3}(?![A-Za-z])").find(text)?.value?.uppercase(Locale.ROOT)
            ?.let { if (it == "RMB") "CNY" else it }
            ?: text.firstNotNullOfOrNull { symbol[it] }.orEmpty()
        val raw = Regex("\\d[\\d.,]*").find(text)?.value?.trimEnd('.', ',') ?: return null
        val dot = raw.lastIndexOf('.')
        val comma = raw.lastIndexOf(',')
        val decimal = when {
            dot >= 0 && comma >= 0 -> if (dot > comma) '.' else ','
            comma >= 0 -> if (raw.count { it == ',' } == 1 && raw.length - comma - 1 != 3) ',' else null // "12,5" vs "1,234"
            dot >= 0 -> if (raw.count { it == '.' } == 1) '.' else null // "12.5" vs "1.234.567"
            else -> null
        }
        val amount = raw.filter { it.isDigit() || it == decimal }.replace(',', '.').toDoubleOrNull() ?: return null
        return amount to code
    }
}
