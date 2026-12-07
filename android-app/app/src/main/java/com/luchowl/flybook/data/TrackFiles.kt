package com.luchowl.flybook.data

import java.io.File
import java.security.MessageDigest

/**
 * The original GPX/KML file of each attached track, kept in app storage so a backup can include it as it was. The
 * database keeps only the positions ([FlightTrack]), which is what the map and the distance need. Blocking I/O: call
 * off the main thread.
 */
class TrackFiles(private val dir: File) {
    /** One file per flight, named by a hash of the flight's id (ids from a backup can hold any characters). */
    private fun file(flightId: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(flightId.toByteArray(Charsets.UTF_8))
        return File(dir, hash.joinToString("") { "%02x".format(it) })
    }

    fun save(flightId: String, text: String) {
        dir.mkdirs()
        file(flightId).writeText(text, Charsets.UTF_8)
    }

    fun has(flightId: String): Boolean = file(flightId).isFile

    fun read(flightId: String): String? = file(flightId).takeIf { it.isFile }?.readText(Charsets.UTF_8)

    fun delete(flightId: String) {
        file(flightId).delete()
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }
}
