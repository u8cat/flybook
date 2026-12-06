package com.luchowl.flybook.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "flights")
data class Flight(
    @PrimaryKey val id: String,
    val flightDate: Long,          // local departure date, as epoch millis of that date's UTC midnight
    val flightNumber: String = "",
    val airlineIata: String = "",
    val airlineIcao: String = "",
    val airlineName: String = "",
    val departureIata: String = "",
    val departureIcao: String = "",
    val departureName: String = "",
    val departureCity: String = "",
    val departureCountry: String = "",
    val arrivalIata: String = "",
    val arrivalIcao: String = "",
    val arrivalName: String = "",
    val arrivalCity: String = "",
    val arrivalCountry: String = "",
    val aircraftType: String = "",
    val aircraftName: String = "",
    val registration: String = "",
    val seatNumber: String = "",
    val cabinClass: String = "",
    val seatType: String = "",     // "Window" / "Middle" / "Aisle" (added in DB v3)
    val flightReason: String = "", // "Leisure" / "Business" / "Crew" / "Other" (added in DB v3)
    val notes: String = "",
    // Local times not yet converted to UTC because the airport's time zone is unknown (-1 = none). FlightTimes.resolve
    // converts them into depUtc/arrUtc as soon as the zone is known.
    val depHour: Int = -1,
    val depMinute: Int = -1,
    val arrHour: Int = -1,
    val arrMinute: Int = -1,
    // Departure/arrival instants in UTC, epoch millis (null = unknown), and the airport's UTC offset at that instant in
    // minutes (null = time zone unknown). Added in DB v4.
    val depUtc: Long? = null,
    val arrUtc: Long? = null,
    val depUtcOffset: Int? = null,
    val arrUtcOffset: Int? = null,
    val durationMinutes: Int = 0,
    val distance: Double = 0.0,
    val confirmed: Boolean = false, // the user confirmed the data is accurate, which silences ⚠️ warnings (DB v4)
)
