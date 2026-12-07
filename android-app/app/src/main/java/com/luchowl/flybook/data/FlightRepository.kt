package com.luchowl.flybook.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/** Flights and their tracks: track positions in the database, the original track files in [files]. */
class FlightRepository(private val dao: FlightDao, private val tracks: TrackDao, private val files: TrackFiles) {

    val allFlights: Flow<List<Flight>> = dao.observeAll()

    suspend fun getAll(): List<Flight> = dao.getAll()

    suspend fun add(flight: Flight) = dao.insert(flight)

    suspend fun addAll(flights: List<Flight>) = dao.insertAll(flights)

    suspend fun update(flight: Flight) = dao.update(flight)

    suspend fun updateAll(flights: List<Flight>) = dao.updateAll(flights)

    suspend fun delete(id: String) {
        dao.delete(id)
        tracks.delete(id)
        io { files.delete(id) }
    }

    suspend fun clear() {
        dao.clear()
        tracks.clear()
        io { files.clear() }
    }

    suspend fun replaceAll(flights: List<Flight>) {
        dao.replaceAll(flights)
        tracks.clear()
        io { files.clear() }
    }

    suspend fun track(flightId: String): FlightTrack? = tracks.get(flightId)

    suspend fun trackList(): List<TrackInfo> = tracks.list()

    /** Saves a track; [original] is the file it came from, kept for backups (null: none kept). */
    suspend fun putTrack(track: FlightTrack, original: String?) {
        tracks.put(track)
        io { if (original != null) files.save(track.flightId, original) else files.delete(track.flightId) }
    }

    suspend fun deleteTrack(flightId: String) {
        tracks.delete(flightId)
        io { files.delete(flightId) }
    }

    suspend fun hasTrackFile(flightId: String): Boolean = io { files.has(flightId) }

    suspend fun trackFile(flightId: String): String? = io { files.read(flightId) }

    fun count(): Flow<Int> = dao.count()

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        @Volatile
        private var instance: FlightRepository? = null

        fun get(context: Context): FlightRepository =
            instance ?: synchronized(this) {
                instance ?: AppDatabase.get(context).let {
                    FlightRepository(it.flightDao(), it.trackDao(), TrackFiles(File(context.filesDir, "tracks")))
                }.also { instance = it }
            }
    }
}
