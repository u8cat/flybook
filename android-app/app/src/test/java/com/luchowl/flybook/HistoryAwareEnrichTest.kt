package com.luchowl.flybook

import com.luchowl.flybook.data.Airline
import com.luchowl.flybook.data.Airport
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Plane
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.Stats
import org.junit.Assert.assertEquals
import org.junit.Test

/** Names come from a record that clearly applied on the flight date; the import file's names are only a fallback. */
class HistoryAwareEnrichTest {

    private fun day(iso: String) = Format.parseIso(iso)!!

    private val nlu = Airport("NLU", "MMSM", "Felipe Ángeles International Airport", "Mexico City", "Mexico", 19.74, -99.02, "America/Mexico_City")
    private val mex = Airport("MEX", "MMMX", "Mexico City International Airport", "Mexico City", "Mexico", 19.44, -99.07, "America/Mexico_City")
    private val hkg = Airport("HKG", "VHHH", "Hong Kong International Airport", "Hong Kong", "Hong Kong", 22.31, 113.91, "Asia/Hong_Kong")
    private val kaiTak = Airport("HKG", "", "Kai Tak Airport", "Hong Kong", "Hong Kong", 22.32, 114.20, "Asia/Hong_Kong", validTo = day("1998-07-06"))
    private val bonza = Airline("AB", "BNZ", "Bonza", validFrom = day("2021-01-01"))
    private val airBerlin = Airline("AB", "BER", "Air Berlin", validTo = day("2017-10-28"))
    private val vivaAerobus = Airline("VB", "VIV", "Viva Aerobus")

    private fun ref(withAirBerlin: Boolean = false) = ReferenceData(
        airports = listOf(nlu, mex, hkg).flatMap { a -> listOf(a.iata to a, a.icao to a) }.toMap(),
        airlines = mapOf("AB" to bonza, "BNZ" to bonza, "VB" to vivaAerobus, "VIV" to vivaAerobus),
        planes = mapOf("B73X" to Plane("737", "B73X", "Boeing 737")),
        airportHistory = mapOf("HKG" to listOf(kaiTak)),
        airlineHistory = if (withAirBerlin) mapOf("AB" to listOf(airBerlin), "BER" to listOf(airBerlin)) else emptyMap(),
    )

    private val header = "Date,Flight number,From,To,Dep time,Arr time,Duration,Airline,Aircraft\n"

    @Test
    fun clearRecordOverridesOutdatedNamesFromTheFile() {
        val csv = header + "2024-05-01,VB1234,Reyes Acozac / Santa Lucia Air Force Base (NLU/MMSM)," +
                "Mexico City / Benito Juarez Intl (MEX/MMMX),10:00:00,11:00:00,01:00:00,Vivaaerobus (VB/VIV),Boeing 737 (B73X)\n"
        val parsed = Csv.parseFlights(csv).single()
        assertEquals("Santa Lucia Air Force Base", parsed.departureName) // kept as a fallback only
        assertEquals("MMSM", parsed.departureIcao)
        assertEquals("VIV", parsed.airlineIcao)
        val f = Enricher.enrich(parsed, ref())
        assertEquals("Felipe Ángeles International Airport", f.departureName)
        assertEquals("Mexico City", f.departureCity)
        assertEquals("Viva Aerobus", f.airlineName)
        assertEquals("Boeing 737", f.aircraftName)
    }

    @Test
    fun withoutAClearRecordTheFileNameIsKept() {
        // AB belongs to Bonza only since 2021, and the database knows nothing about AB in 2015.
        val csv = header + "2015-05-01,AB6200,Mexico City / Benito Juarez Intl (MEX/MMMX)," +
                "Mexico City / Santa Lucia (NLU/MMSM),10:00:00,11:00:00,01:00:00,Air Berlin (AB/BER),Mystery Jet (ZZZZ)\n"
        val f = Enricher.enrich(Csv.parseFlights(csv).single(), ref())
        assertEquals("Air Berlin", f.airlineName)
        assertEquals("AB", f.airlineIata)
        assertEquals("BER", f.airlineIcao)
        assertEquals("Mystery Jet", f.aircraftName)
    }

    @Test
    fun historicalAirlineRecordWinsForOldFlights() {
        val old = Enricher.enrich(Csv.parseFlights(header + "2015-05-01,AB1,MEX,NLU,,,,airberlin (AB/BER),\n").single(), ref(withAirBerlin = true))
        assertEquals("Air Berlin", old.airlineName)
        val recent = Enricher.enrich(Csv.parseFlights(header + "2024-05-01,AB1,MEX,NLU,,,,Bonza (AB/BNZ),\n").single(), ref(withAirBerlin = true))
        assertEquals("Bonza", recent.airlineName)
    }

    @Test
    fun conflictingCodesAreNotAClearRecord() {
        // IATA AB is Bonza (ICAO BNZ) in 2024, but the file says ICAO XYZ: trust neither, keep the file's name.
        val f = Enricher.enrich(Csv.parseFlights(header + "2024-05-01,AB1,MEX,NLU,,,,Some Charter (AB/XYZ),\n").single(), ref())
        assertEquals("Some Charter", f.airlineName)
    }

    @Test
    fun oldFlightsUseTheAirportOfTheirTime() {
        val f = Enricher.enrich(Csv.parseFlights(header + "1995-05-01,CX1,HKG,MEX,,,,,\n").single(), ref())
        assertEquals("Kai Tak Airport", f.departureName)
        val route = Stats.mapRoutes(listOf(f), ref()).single()
        assertEquals(kaiTak.lon, route.depLon, 1e-9)
        val modern = Enricher.enrich(Csv.parseFlights(header + "2005-05-01,CX1,HKG,MEX,,,,,\n").single(), ref())
        assertEquals("Hong Kong International Airport", modern.departureName)
        assertEquals(hkg.lon, Stats.mapRoutes(listOf(modern), ref()).single().depLon, 1e-9)
    }
}
