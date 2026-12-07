package com.luchowl.flybook

import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import java.time.ZoneId

/** Checks the bundled reference data (assets), not a hand-made fixture. */
class ReferenceDataTest {

    private fun asset(name: String) =
        listOf("src/main/assets/$name", "app/src/main/assets/$name").map(::File).first { it.exists() }.readText()

    private val ref by lazy {
        val (airports, airportHistory) = ReferenceData.parseAirportsWithHistory(asset("airports.json"))
        val (airlines, airlineHistory) = ReferenceData.parseAirlines(asset("airlines.json"))
        ReferenceData(airports, airlines, ReferenceData.parsePlanes(asset("planes.json")), airportHistory, airlineHistory)
    }

    private fun day(iso: String) = Format.parseIso(iso)!!

    @Test
    fun recentlyOpenedAirportsResolve() {
        val nlu = ref.airport("NLU")!!
        assertEquals("MMSM", nlu.icao)
        assertEquals("Mexico", nlu.country)
        assertEquals("America/Mexico_City", nlu.tz)
        assertEquals("NLU", ref.airport("MMSM")!!.iata)
        assertNotNull(ref.airport("BER"))
        assertNotNull(ref.airport("GOX"))
    }

    @Test
    fun airportCodesResolveByFlightDate() {
        assertEquals("Kai Tak Airport", ref.airportOn("HKG", day("1995-06-01"))!!.name)
        assertEquals("Hong Kong International Airport", ref.airportOn("HKG", day("2000-06-01"))!!.name)
        assertEquals("Atatürk Airport", ref.airportOn("IST", day("2015-06-01"))!!.name)
        assertEquals("Istanbul Airport", ref.airportOn("IST", day("2020-06-01"))!!.name)
        assertEquals("Berlin-Schönefeld Airport", ref.airportOn("EDDB", day("2015-06-01"))!!.name)
        assertEquals("BER", ref.airportOn("EDDB", day("2021-06-01"))!!.iata)
        assertEquals("Qingdao Jiaodong International Airport", ref.airportOn("TAO", day("2022-06-01"))!!.name)
        assertEquals("Berlin-Tegel Airport", ref.airport("TXL")!!.name) // closed airports stay for old flights
    }

    @Test
    fun airlineCodesResolveByFlightDate() {
        assertEquals("Air Berlin", ref.airlineOn("AB", day("2015-06-01"))!!.name)
        assertEquals("Bonza", ref.airlineOn("AB", day("2024-06-01"))!!.name)
        assertEquals("Alitalia", ref.airlineOn("AZ", day("2019-06-01"))!!.name)
        assertEquals("ITA Airways", ref.airlineOn("AZ", day("2023-06-01"))!!.name)
        assertEquals("Czech Airlines", ref.airlineOn("CSA", day("2024-06-01"))!!.name)
        assertEquals("China Southern Airlines", ref.airlineOn("CSN", day("2024-06-01"))!!.name)
    }

    @Test
    fun genericBoeing737() {
        assertEquals("Boeing 737", ref.plane("B73X")!!.name)
    }

    @Test
    fun everyTimeZoneIsValid() {
        ref.allAirports.map { it.tz }.filter { it.isNotEmpty() }.distinct().forEach { ZoneId.of(it) }
    }

    @Test
    fun aTypeCodeSharedByVariants_getsTheFamilyName_notTheLastVariant() {
        assertEquals("Airbus A320", ref.plane("A320")!!.name)        // not "Airbus ACJ320"
        assertEquals("Airbus A321", ref.plane("A321")!!.name)        // not "Airbus ACJ321"
        assertEquals("Boeing 767-300", ref.plane("B763")!!.name)     // not "Boeing 767-300F"
        assertEquals("Boeing 767-300ER", ref.plane("76W")!!.name)    // the IATA code still names the variant
        assertEquals("Airbus A220-300", ref.plane("BCS3")!!.name)    // not "Bombardier CS300"
        assertEquals("Airbus A350-900", ref.plane("A359")!!.name)    // single variant: unchanged
    }

    @Test
    fun importedAircraftNames_areKept_andMissingOnesFilled() {
        val csv = "Date,Flight number,From,To,Aircraft\n" +
            "2025-04-12,XY10,JFK,LHR,Boeing 767-300ER (B763)\n" +
            "2025-05-03,XY20,LIS,EWR,Airbus A321LR (A21N)\n" +
            "2024-02-20,XY30,CDG,NCE,A320\n" +
            "2019-09-14,XY40,HKG,YVR,Airbus A330-300\n"
        val f = com.luchowl.flybook.util.Csv.parseFlights(csv).map { com.luchowl.flybook.data.Enricher.enrich(it, ref) }
        assertEquals(listOf("Boeing 767-300ER", "Airbus A321LR", "Airbus A320", "Airbus A330-300"), f.map { it.aircraftName })
        assertEquals(listOf("B763", "A21N", "A320", "A333"), f.map { it.aircraftType })
    }
}
