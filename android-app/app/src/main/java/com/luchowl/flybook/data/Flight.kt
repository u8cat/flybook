package com.luchowl.flybook.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "flights")
data class Flight(
    @PrimaryKey val id: String,
    // The flight's date as flight trackers show it: the local date of the scheduled departure, as epoch millis of that
    // date's UTC midnight. The same in local and UTC time mode, so statistics by date don't move with the setting;
    // "+1"/"−1" day markers count from it.
    val flightDate: Long,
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
    // converts them into depUtc/arrUtc as soon as the zone is known. The scheduled departure's date is the flight
    // date; the scheduled arrival's is arrLocalDate (null: the first such time after the departure).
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
    // DB v5. depUtc/arrUtc above are the SCHEDULED times. Actual gate times and takeoff/landing work the same way:
    // UTC instants, or while the airport's time zone is unknown the local date and time (…Local: the wall clock as
    // epoch millis, written as if it were UTC); they share depUtcOffset/arrUtcOffset. Duration, statistics and checks
    // use actual times when known.
    val actualDepUtc: Long? = null,
    val actualArrUtc: Long? = null,
    val takeoffUtc: Long? = null,
    val landingUtc: Long? = null,
    val actualDepLocal: Long? = null,
    val actualArrLocal: Long? = null,
    val takeoffLocal: Long? = null,
    val landingLocal: Long? = null,
    val depTerminal: String = "",
    val depGate: String = "",
    val depRunway: String = "",
    val arrTerminal: String = "",
    val arrGate: String = "",
    val arrRunway: String = "",
    val baggageBelt: String = "",
    val bookingReference: String = "",
    val price: Double? = null,            // what this flight cost, in [priceCurrency]
    val priceCurrency: String = "",       // ISO 4217 code, e.g. "CNY"
    val purchaseDate: Long? = null,       // when it was bought (DB v6), as UTC-midnight millis like flightDate; prices convert at that date's rate
    val cancelled: Boolean = false,       // not flown: kept in the list, left out of statistics, map and checks
    val divertedTo: String = "",          // code of the airport it landed at instead
    val operatingAirlineCode: String = "", // codeshare: the carrier that flew it…
    val operatingAirlineName: String = "",
    val operatingFlightNumber: String = "", // …and its flight number
    val trackDistance: Double? = null,    // km along an attached GPX/KML track (FlightTrack); replaces the airport distance
    val scheduledEstimated: Boolean = false, // the scheduled times are estimates (e.g. old flights logged from memory)
    // Local date of the scheduled arrival while its clock (arrHour/arrMinute) waits for the airport's time zone, as
    // UTC-midnight millis like flightDate; null otherwise, or when not given (then the first such time after departure).
    val arrLocalDate: Long? = null,
    // DB v6: a connection — this flight continues the trip of the flight before it (see util/Groups); that first
    // flight carries the trip's price and booking reference.
    val grouped: Boolean = false,
)
