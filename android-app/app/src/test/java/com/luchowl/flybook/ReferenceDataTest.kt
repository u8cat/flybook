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
}
