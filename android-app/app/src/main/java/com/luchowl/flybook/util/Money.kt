package com.luchowl.flybook.util

import com.luchowl.flybook.data.Flight
import java.util.Locale

/**
 * What the flights cost. A price belongs to a trip: connected flights ([Groups]) share their first flight's price,
 * so averages are per trip, and per km over the trip's flights. Prices in other currencies are converted into the
 * target currency at the exchange rate of their purchase date, else of the flight date; those that can't be stay out
 * of the converted figures and are listed in [Spend.unconverted].
 */
object Money {
    data class Spend(
        val byCurrency: Map<String, Double>,
        val trips: Int,
        val target: String,
        val total: Double?,
        val perTrip: Double?,
        val perKm: Double?,
        val unconverted: Set<String>,
        /** Some prices were converted from another currency (at the rate of their date). */
        val converted: Boolean,
    )

    /** The day whose exchange rate converts [f]'s price: its purchase date, else its flight date (epoch day). */
    fun rateDay(f: Flight): Long = Math.floorDiv(f.purchaseDate ?: f.flightDate, 86_400_000L)

    fun spend(flights: List<Flight>, target: String, rates: ExchangeRates.History?): Spend? {
        val byCurrency = sortedMapOf<String, Double>()
        var trips = 0
        var total = 0.0
        var km = 0.0
        var converted = 0
        var fromOther = false
        val unconverted = sortedSetOf<String>()
        val to = target.uppercase(Locale.ROOT)
        for (trip in Groups.trips(flights)) {
            val priced = trip.filter { it.price != null }
            if (priced.isEmpty()) continue
            trips++
            var tripTotal = 0.0
            var tripOk = to.isNotEmpty()
            for (f in priced) {
                val price = f.price ?: continue
                val currency = f.priceCurrency.uppercase(Locale.ROOT).ifEmpty { "?" }
                byCurrency[currency] = (byCurrency[currency] ?: 0.0) + price
                val value = when {
                    to.isEmpty() -> null
                    currency == to -> price
                    else -> rates?.convert(price, currency, to, rateDay(f))?.also { fromOther = true }
                }
                if (value == null) {
                    tripOk = false
                    if (to.isNotEmpty()) unconverted += currency
                } else tripTotal += value
            }
            if (tripOk) {
                converted++
                total += tripTotal
                km += trip.sumOf { it.distance }
            }
        }
        if (trips == 0) return null
        val hasTotal = converted > 0
        return Spend(
            byCurrency = byCurrency,
            trips = trips,
            target = to,
            total = if (hasTotal) total else null,
            perTrip = if (hasTotal) total / converted else null,
            perKm = if (hasTotal && km > 0) total / km else null,
            unconverted = unconverted,
            converted = fromOther,
        )
    }
}
