package com.luchowl.flybook.util

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Locale

/**
 * Exchange rates from Frankfurter (frankfurter.dev, open source): reference rates of over a hundred central banks and
 * other official sources, blended into one rate per day (mid-market: the midpoint where a source publishes buying and
 * selling rates; cash and bureau tables left out). Flybook downloads the monthly averages since 1999 for
 * [CURRENCIES], about 400 KB, so a price converts at the rate of its own month; prices in other currencies stay
 * unconverted. Downloaded only when the user allowed it ([Online]); the request is the same for everyone and sends
 * nothing about the user's flights. The file is kept, so conversion works offline with it.
 */
object ExchangeRates {
    private const val BASE = "USD"
    private const val FILE = "frankfurter-monthly.csv"
    private const val PREFS = "exchange_rates"
    private const val MAX_AGE_MILLIS = 24 * 3_600_000L

    /** A month's rate may stand in for the next month's when that one is missing; older means not quoted then. */
    private const val MAX_GAP_DAYS = 62

    /** The major currencies whose history is downloaded (and offered in the currency setting). */
    val CURRENCIES = listOf(
        "AED", "ARS", "AUD", "BDT", "BRL", "CAD", "CHF", "CLP", "CNY", "COP", "CZK", "DKK", "EGP", "EUR", "GBP", "HKD",
        "HUF", "IDR", "ILS", "INR", "ISK", "JPY", "KRW", "KWD", "KZT", "MAD", "MOP", "MXN", "MYR", "NGN", "NOK", "NZD",
        "PEN", "PHP", "PKR", "PLN", "QAR", "RON", "RUB", "SAR", "SEK", "SGD", "THB", "TRY", "TWD", "UAH", "USD", "VND",
        "ZAR",
    )

    val URL_HISTORY = "https://api.frankfurter.dev/v2/rates.csv?from=1999-01-01&group=month&base=$BASE&quotes=" +
        CURRENCIES.filter { it != BASE }.joinToString(",")

    /**
     * Units of each currency per one [base] at each date of [days] (epoch days, oldest first; for monthly averages, the
     * first of each month); NaN where a currency wasn't quoted.
     */
    class History(private val base: String, private val days: IntArray, private val perBase: Map<String, DoubleArray>) {
        val firstDate: LocalDate get() = LocalDate.ofEpochDay(days.first().toLong())
        val lastDate: LocalDate get() = LocalDate.ofEpochDay(days.last().toLong())

        /** The rate for [epochDay]: of its month (the last date not after it), else the month before; null if unquoted. */
        fun rate(code: String, epochDay: Long): Double? {
            val c = code.uppercase(Locale.ROOT)
            if (c == base) return 1.0
            val values = perBase[c] ?: return null
            val day = epochDay.coerceAtMost(days.last().toLong() + 31).toInt() // after the last month: the latest rate
            var i = days.binarySearch(day)
            if (i < 0) i = -i - 2 // the last date before
            while (i >= 0 && days[i] >= day - MAX_GAP_DAYS) {
                if (!values[i].isNaN()) return values[i]
                i--
            }
            return null
        }

        /** [amount] in [from] converted to [to] at the rates for [epochDay], or null if either isn't known then. */
        fun convert(amount: Double, from: String, to: String, epochDay: Long): Double? {
            val a = rate(from, epochDay) ?: return null
            val b = rate(to, epochDay) ?: return null
            return amount / a * b
        }
    }

    /** The rates loaded, if any. Compose state, so statistics update when new ones arrive. */
    var current by mutableStateOf<History?>(null)

    /** Reads the kept file (if any). Blocking: call off the main thread. */
    fun load(context: Context) {
        if (current != null) return
        val file = File(context.filesDir, FILE)
        if (file.exists()) current = runCatching { parse(file.readText()) }.getOrNull()
    }

    fun stale(context: Context, now: Long): Boolean =
        current == null || now - context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("fetchedAt", 0L) > MAX_AGE_MILLIS

    /** Parses Frankfurter's CSV: "date,base,quote,rate", one row per date and currency. */
    fun parse(csv: String): History? {
        val lines = csv.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2 || lines[0].replace(" ", "") != "date,base,quote,rate") return null
        data class Row(val day: Int, val base: String, val quote: String, val rate: Double)
        val rows = lines.drop(1).mapNotNull { line ->
            val p = line.split(',')
            if (p.size < 4) return@mapNotNull null
            runCatching { Row(LocalDate.parse(p[0].trim()).toEpochDay().toInt(), p[1].trim().uppercase(Locale.ROOT), p[2].trim().uppercase(Locale.ROOT), p[3].trim().toDouble()) }
                .getOrNull()?.takeIf { it.rate > 0 }
        }
        val base = rows.firstOrNull()?.base ?: return null
        val days = rows.filter { it.base == base }.map { it.day }.distinct().sorted().toIntArray()
        val index = days.withIndex().associate { (i, d) -> d to i }
        val perBase = HashMap<String, DoubleArray>()
        for (r in rows) {
            if (r.base != base) continue
            perBase.getOrPut(r.quote) { DoubleArray(days.size) { Double.NaN } }[index.getValue(r.day)] = r.rate
        }
        return if (days.isEmpty()) null else History(base, days, perBase)
    }

    /** Downloads the history and keeps it; false when that failed. Blocking: call off the main thread. */
    fun refresh(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        val csv = try {
            val c = URL(URL_HISTORY).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "Flybook (Android flight logbook)")
            try {
                if (c.responseCode != 200) return false
                c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        } catch (e: java.io.IOException) {
            return false
        }
        val history = parse(csv) ?: return false
        File(context.filesDir, FILE).writeText(csv)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putLong("fetchedAt", now) }
        current = history
        return true
    }
}
