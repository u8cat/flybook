package com.luchowl.flybook

import com.luchowl.flybook.data.Airport
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.ImportCheck
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportCheckTest {

    private val ref = ReferenceData(
        airports = listOf(
            Airport("ORD", "KORD", "O'Hare", "Chicago", "United States", 41.98, -87.90, "America/Chicago"),
            Airport("EWR", "KEWR", "Newark Liberty", "Newark", "United States", 40.69, -74.17, "America/New_York"),
        ).associateBy { it.iata },
        airlines = emptyMap(),
        planes = emptyMap(),
    )

    @Test
    fun durationColumn_thatDisagreesWithTheTimes_isReported() {
        // Times in UTC: 02:10 -> 04:27 is 2:17, but the file says 1:17 (as if they were Chicago/New York local times).
        val csv = "Date,Flight number,From,To,Dep time,Arr time,Duration\n" +
                "2025-03-31,NK283,ORD,EWR,02:10:00,04:27:00,01:17:00\n" +
                "2025-04-02,NK284,EWR,ORD,12:00:00,14:30:00,02:30:00\n"
        val parsed = Csv.parseFlights(csv, timesAreUtc = true)
        val enriched = parsed.map { Enricher.enrich(it, ref) }
        val m = ImportCheck.durationMismatches(parsed, enriched).single()
        assertEquals("NK283", m.flight.flightNumber)
        assertEquals(77, m.fileMinutes)
        assertEquals(137, m.timesMinutes)
        assertEquals(137, m.flight.durationMinutes) // the times win
    }
}
