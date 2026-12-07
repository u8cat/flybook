package com.luchowl.flybook.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Flight::class, FlightTrack::class], version = 5, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun flightDao(): FlightDao
    abstract fun trackDao(): TrackDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** v3: seat type and flight reason. */
        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE flights ADD COLUMN seatType TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE flights ADD COLUMN flightReason TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * v4 (app 6001): times are stored in UTC. Existing local times stay in depHour/arrHour until the view model
         * converts them with the airports' time zones (see FlightTimes.resolve), which needs the reference data.
         * Also adds `confirmed`, the user's override of ⚠️ warnings.
         */
        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (column in listOf("depUtc", "arrUtc", "depUtcOffset", "arrUtcOffset")) {
                    db.execSQL("ALTER TABLE flights ADD COLUMN $column INTEGER")
                }
                db.execSQL("ALTER TABLE flights ADD COLUMN confirmed INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v5 (app 6002): actual times, gates, terminals, runways, belt, booking, price, status, codeshare, estimated scheduled
         * times, the date of a scheduled arrival still waiting for its time zone; GPX/KML tracks.
         */
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val nullableIntegers = listOf("actualDepUtc", "actualArrUtc", "takeoffUtc", "landingUtc",
                    "actualDepLocal", "actualArrLocal", "takeoffLocal", "landingLocal")
                for (column in nullableIntegers) db.execSQL("ALTER TABLE flights ADD COLUMN $column INTEGER")
                val texts = listOf("depTerminal", "depGate", "depRunway", "arrTerminal", "arrGate", "arrRunway", "baggageBelt",
                    "bookingReference", "priceCurrency", "divertedTo", "operatingAirlineCode", "operatingAirlineName",
                    "operatingFlightNumber")
                for (column in texts) db.execSQL("ALTER TABLE flights ADD COLUMN $column TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE flights ADD COLUMN cancelled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE flights ADD COLUMN scheduledEstimated INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE flights ADD COLUMN trackDistance REAL")
                db.execSQL("ALTER TABLE flights ADD COLUMN price REAL")
                db.execSQL("ALTER TABLE flights ADD COLUMN arrLocalDate INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tracks` (`flightId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`points` TEXT NOT NULL, PRIMARY KEY(`flightId`))"
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "flybook.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { instance = it }
            }
    }
}
