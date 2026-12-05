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
}
