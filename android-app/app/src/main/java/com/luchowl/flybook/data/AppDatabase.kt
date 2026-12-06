package com.luchowl.flybook.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Flight::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun flightDao(): FlightDao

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

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "flybook.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
    }
}
