package com.luchowl.flybook

import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.util.Backup
import com.luchowl.flybook.util.Tracks
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class BackupTest {

    /** Scratch files go in the build folder (the system temp folder may not be writable). */
    private val scratch = File("build/tmp/backup-test").apply { mkdirs() }

    /** Every field set to something other than its default. */
    private val full = Flight(
        id = "f-1", flightDate = 1_709_424_000_000L, flightNumber = "LH400", airlineIata = "LH", airlineIcao = "DLH",
        airlineName = "Lufthansa", departureIata = "FRA", departureIcao = "EDDF", departureName = "Frankfurt",
        departureCity = "Frankfurt", departureCountry = "Germany", arrivalIata = "JFK", arrivalIcao = "KJFK",
        arrivalName = "John F. Kennedy", arrivalCity = "New York", arrivalCountry = "United States", aircraftType = "A359",
        aircraftName = "Airbus A350-900", registration = "D-AIXA", seatNumber = "32K", cabinClass = "Economy",
        seatType = "Window", flightReason = "Other", notes = "line one\nline \"two\", with a comma; 航站楼",
        depHour = 10, depMinute = 5, arrHour = 15, arrMinute = 20,
        depUtc = 1_709_478_300_000L, arrUtc = 1_709_536_800_000L, depUtcOffset = 60, arrUtcOffset = -300,
        durationMinutes = 975, distance = 11462.5, confirmed = true,
        actualDepUtc = 1_709_478_060_000L, actualArrUtc = 1_709_534_280_000L, takeoffUtc = 1_709_479_020_000L,
        landingUtc = 1_709_533_260_000L, actualDepLocal = 601, actualArrLocal = 878, takeoffLocal = 617, landingLocal = 861,
        depTerminal = "Terminal 1", depGate = "Z25", depRunway = "25C", arrTerminal = "T1", arrGate = "7",
        arrRunway = "04L", baggageBelt = "12", bookingReference = "ABC123", price = 1234.5, priceCurrency = "CNY", purchaseDate = 1_708_300_800_000L,
        cancelled = true, divertedTo = "BOS",
        operatingAirlineCode = "UA", operatingAirlineName = "United Airlines", operatingFlightNumber = "UA9001",
        trackDistance = 11500.123, scheduledEstimated = true, arrLocalDate = 1_709_510_400_000L, grouped = true,
    )

    private val gpx = """<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>""" +
        """<trkpt lat="50.03" lon="8.56"><time>2024-03-03T09:52:00Z</time></trkpt>""" +
        """<trkpt lat="50.04" lon="8.55"><time>2024-03-03T09:53:00Z</time></trkpt></trkseg></trk></gpx>"""

    @Test
    fun everyFlightField_isInTheBackup() {
        // A field added to Flight later must be added to the backup too, or this fails.
        val fields = Flight::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        assertEquals(fields, Backup.flightToJson(full).keys().asSequence().toSet())
    }

    @Test
    fun aBackup_restoresFlightsAndTrackFiles_exactly() {
        runBlocking {
            val minimal = Flight(id = "f-2", flightDate = 0L)
            val file = File.createTempFile("backup", ".zip", scratch)
            try {
                file.outputStream().use { out ->
                    Backup.write(out, listOf(full, minimal), listOf(
                        Backup.Track("f-1", "LH400 track.gpx") { gpx },
                        Backup.Track("deleted-flight", "x.gpx") { error("not written: its flight isn't in the backup") },
                    ), "test")
                }
                Backup.open(file).use { archive ->
                    assertEquals(listOf(full, minimal), archive.flights)
                    val track = archive.tracks.single()
                    assertEquals("f-1", track.flightId)
                    assertEquals("LH400 track.gpx", track.name)
                    assertEquals(gpx, track.text())
                }
                ZipFile(file).use { zip -> assertNotNull(zip.getEntry(Backup.CSV)) }
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun aTrackWithoutItsFile_isWrittenAsAGpxOfItsPoints() {
        val points = listOf(Tracks.Point(50.033345, 8.570456), Tracks.Point(50.04, 8.55, 200.0, 1_709_479_020_000L))
        assertEquals(points, Tracks.parse(Backup.gpx("FRA & JFK <track>", points)))
    }

    @Test
    fun zips_areToldFromTextFiles() {
        assertTrue(Backup.isZip("PK\u0003\u0004rest".toByteArray()))
        assertFalse(Backup.isZip("Date,Flight".toByteArray()))
        assertFalse(Backup.isZip(ByteArray(2)))
    }

    @Test
    fun otherZips_andBackupsFromANewerVersion_areRefused() {
        fun zipWith(vararg entries: Pair<String, String>): File = File.createTempFile("other", ".zip", scratch).also { f ->
            ZipOutputStream(f.outputStream()).use { zip ->
                for ((name, text) in entries) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray())
                    zip.closeEntry()
                }
            }
        }
        val cases = listOf(
            zipWith("readme.txt" to "hello") to "isn't a Flybook backup",
            zipWith(Backup.MANIFEST to """{"format":"something-else"}""") to "isn't a Flybook backup",
            zipWith(Backup.MANIFEST to """{"format":"flybook-backup","version":99,"flights":[]}""") to "newer version",
            zipWith(Backup.MANIFEST to "not json") to "damaged",
        )
        for ((file, expected) in cases) {
            try {
                val e = assertThrows(Backup.Invalid::class.java) { Backup.open(file).close() }
                assertTrue(e.message!!, e.message!!.contains(expected))
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun anOversizedTrack_isNotRead() {
        runBlocking {
            val file = File.createTempFile("big", ".zip", scratch)
            try {
                file.outputStream().use { Backup.write(it, listOf(full), listOf(Backup.Track("f-1", "big.gpx") { "x".repeat(10_000) }), "test") }
                Backup.open(file, maxEntryBytes = 5_000).use { archive ->
                    assertTrue(runCatching { archive.tracks.single().text() }.exceptionOrNull() is Backup.Invalid)
                }
            } finally {
                file.delete()
            }
        }
    }
}
