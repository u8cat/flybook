package com.luchowl.flybook.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * A recorded track attached to a flight (from a GPX or KML file), kept apart from the flights table so the flight
 * list doesn't load it. [points] is "lat,lon;lat,lon;…" (see util/Tracks); the flight stores the length as
 * Flight.trackDistance.
 */
@Entity(tableName = "tracks")
data class FlightTrack(
    @PrimaryKey val flightId: String,
    val name: String,
    val points: String,
)

/** A track's flight and file name, without its points. */
data class TrackInfo(val flightId: String, val name: String)

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE flightId = :flightId")
    suspend fun get(flightId: String): FlightTrack?

    @Query("SELECT flightId, name FROM tracks")
    suspend fun list(): List<TrackInfo>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(track: FlightTrack)

    @Query("DELETE FROM tracks WHERE flightId = :flightId")
    suspend fun delete(flightId: String)

    @Query("DELETE FROM tracks")
    suspend fun clear()
}
