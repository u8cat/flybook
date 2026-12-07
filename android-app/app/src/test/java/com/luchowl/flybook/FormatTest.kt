package com.luchowl.flybook

import com.luchowl.flybook.util.Format
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class FormatTest {

    private lateinit var original: Locale

    @Before
    fun saveLocale() {
        original = Locale.getDefault()
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(original)
    }

    // 2026-12-05T00:00Z: flight dates are stored as UTC midnight.
    private val dec5 = 1_796_428_800_000L

    @Test
    fun date_isUtcCalendarDay() {
        Locale.setDefault(Locale.US)
        assertEquals("Dec 5, 2026", Format.date(dec5))
        assertEquals("Dec 5, 2026", Format.date(dec5 + 23 * 3_600_000L)) // still the 5th in UTC
        assertEquals("2026-12-05", Format.iso(dec5))
    }

    @Test
    fun date_followsLocaleChangesWhileRunning() {
        Locale.setDefault(Locale.US)
        val english = Format.date(dec5)
        Locale.setDefault(Locale.FRANCE)
        val french = Format.date(dec5)
        assertNotEquals("formatter must not keep the startup locale", english, french)
        Locale.setDefault(Locale.US)
        assertEquals(english, Format.date(dec5))
    }

    @Test
    fun terminals_withNamesOfTheirOwn_areShownAsTyped() {
        assertEquals("Terminal 4", Format.labelled("Terminal", "4"))
        assertEquals("Terminal North", Format.labelled("Terminal", "North"))
        assertEquals("Evans Terminal", Format.labelled("Terminal", "Evans Terminal"))
        assertEquals("Terminal 2", Format.labelled("Terminal", "Terminal 2"))
        assertEquals("T2", Format.labelled("Terminal", "T2"))
        assertEquals("第2ターミナル", Format.labelled("Terminal", "第2ターミナル"))
        assertEquals("Concourse D", Format.labelled("Terminal", "Concourse D"))
        assertEquals("Pier East", Format.labelled("Terminal", "Pier East"))
        assertEquals("Gate D10", Format.labelled("Gate", " D10 "))
        assertEquals("Stand 53A", Format.labelled("Gate", "Stand 53A"))
        assertEquals("Remote stand 805", Format.labelled("Gate", "Remote stand 805"))
        assertEquals("Runway 27L", Format.labelled("Runway", "27L"))
    }

    @Test
    fun prices_showTheCurrencyAndItsUsualDecimals() {
        Locale.setDefault(Locale.US)
        val f = com.luchowl.flybook.data.Flight(id = "x", flightDate = dec5, departureIata = "PVG", arrivalIata = "DTW")
        assertEquals("", Format.price(f))
        assertEquals("CNY 1,234.50", Format.price(f.copy(price = 1234.5, priceCurrency = "CNY")))
        assertEquals("JPY 12,000", Format.price(f.copy(price = 12000.0, priceCurrency = "JPY")))
        assertEquals("1,234.50", Format.price(f.copy(price = 1234.5)))
        Locale.setDefault(Locale.GERMANY)
        assertEquals("EUR 1.234,50", Format.price(f.copy(price = 1234.5, priceCurrency = "EUR")))
    }

    @Test
    fun prices_areReadAsTyped() {
        assertEquals(1234.5 to "", Format.parsePrice("1234.50"))
        assertEquals(1234.5 to "", Format.parsePrice("1,234.50"))
        assertEquals(1234.5 to "", Format.parsePrice("1.234,50"))
        assertEquals(12.5 to "", Format.parsePrice("12,5"))
        assertEquals(1234.0 to "", Format.parsePrice("1,234"))
        assertEquals(1234567.0 to "", Format.parsePrice("1.234.567"))
        assertEquals(899.0 to "CNY", Format.parsePrice("CNY 899"))
        assertEquals(899.0 to "CNY", Format.parsePrice("899 RMB"))
        assertEquals(36.4 to "USD", Format.parsePrice("36.40 usd"))
        assertEquals(89.0 to "EUR", Format.parsePrice("€89"))
        assertEquals(null, Format.parsePrice("free"))
        assertEquals(null, Format.parsePrice(""))
        assertEquals("1234.5", Format.plainAmount(1234.50))
        assertEquals("1200", Format.plainAmount(1200.0))
    }
}
