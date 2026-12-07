# Flybook

<p align="center">A private, offline flight logbook for Android.</p>

<p align="center"><img src="logo.png" width="128" alt="Flybook logo"></p>

<p align="center">
  <a href="https://github.com/u8cat/flybook/actions/workflows/build.yml">
    <img src="https://github.com/u8cat/flybook/actions/workflows/build.yml/badge.svg?branch=main" alt="Build">
  </a>
  <a href="https://github.com/u8cat/flybook/releases">
    <img src="https://img.shields.io/badge/version-v1.0.5%2Bu8cat.2-blue" alt="Version">
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/u8cat/flybook" alt="License: MIT">
  </a>
  <img
    src="https://img.shields.io/badge/privacy-100%25%20local%20%E2%80%94%20no%20tracking-green"
    alt="Privacy: 100% local, no tracking"
  >
</p>


## Features

- **Log flights** — capture date, flight number, airline, departure/arrival airports, aircraft, registration, seat, seat type, cabin class, flight reason, scheduled (or estimated) and actual times with takeoff and landing, each with its own date, terminals, gates, runways, baggage belt, booking reference, price, operating airline, cancellations and diversions, distance, and notes. Attach a GPX or KML track: its length becomes the flight's distance, and a timed track fills in the actual times, plus the runways and gates via OpenStreetMap if you allow online lookups.
- **Smart auto-enrichment** — enter just the airport IATA/ICAO codes and airline, and Flybook fills in the rest from bundled reference data: airport names, cities, countries, airline names, aircraft names, and even computes the distance (geodesic on the WGS-84 ellipsoid) and estimated duration.
- **Dashboard** — at-a-glance stats (flights, distance, time in air, airlines, countries, airports) plus a monthly activity chart and a collection of unlockable achievements.
- **Your Flight Story** — a "wrapped"-style review of your flying history.
- **3D globe** — every route drawn as a great-circle arc on an interactive, fully offline globe (Natural Earth outlines bundled in the app). Spin, pinch or double-tap to zoom right into a cluster of airports, tap an airport to list the flights that used it.
- **Flight map** — optional 2D map (osmdroid) with multiple base styles (Standard, Satellite, Terrain, Minimal, Dark), geodesic route lines, and color customization.
- **Data checks** — My Flights marks impossible data (overlapping flights, connections or flight speeds no aircraft or traveller could manage) with an error marker, and doubtful connections or speeds with ⚠️, which you can confirm as accurate.
- **Stats & rankings** — drill into most-flown aircraft, airlines, routes, airports, tail registrations, seats, and countries, with averages, longest haul, and more highlights.
- **Units & time zones** — show distances in kilometres, miles or nautical miles, speeds in km/h, mph or knots, and times in local time (with each airport's UTC offset) or UTC. A flight's date is the local date of its scheduled departure, as flight trackers show it, in either mode, so statistics by date stay the same. Times are always stored in UTC.
- **Import / Export** — export your logbook as CSV (times in UTC) or JSON, or as a full ZIP backup that also holds your attached track files and restores everything exactly. Import a ZIP backup, or an existing CSV using the my.flightradar24.com export format (also compatible with Flybook's own export), choosing whether its times are local or UTC. Adding a file merges flights you already have; when details differ, you choose to keep the existing entry, override it, keep both, or compare field by field.
- **Fully offline & private** — all data is stored locally on-device (Room database). No account, no cloud, no tracking.

## Screenshots

<table>
  <tr>
    <td style="border: 1px solid #d0d7de; padding: 8px;"><img src="screenshots/screenshot-1.png" width="200" height="400" style="object-fit: contain; width: 200px; height: 400px;" alt="Screenshot 1"></td>
    <td style="border: 1px solid #d0d7de; padding: 8px;"><img src="screenshots/screenshot-2.png" width="200" height="400" style="object-fit: contain; width: 200px; height: 400px;" alt="Screenshot 2"></td>
    <td style="border: 1px solid #d0d7de; padding: 8px;"><img src="screenshots/screenshot-3.png" width="200" height="400" style="object-fit: contain; width: 200px; height: 400px;" alt="Screenshot 3"></td>
  </tr>
  <tr>
    <td style="border: 1px solid #d0d7de; padding: 8px;"><img src="screenshots/screenshot-4.png" width="200" height="400" style="object-fit: contain; width: 200px; height: 400px;" alt="Screenshot 4"></td>
    <td style="border: 1px solid #d0d7de; padding: 8px;"><img src="screenshots/screenshot-5.png" width="200" height="400" style="object-fit: contain; width: 200px; height: 400px;" alt="Screenshot 5"></td>
    <td style="border: 1px solid #d0d7de; padding: 8px;"><img src="screenshots/screenshot-6.png" width="200" height="400" style="object-fit: contain; width: 200px; height: 400px;" alt="Screenshot 6"></td>
  </tr>
</table>

## Usage

1. Tap **+** on the *My Flights* screen to add a flight, or import a CSV.
2. Enter at least a date and departure/arrival airport codes (IATA or ICAO).
3. Any other fields are optional — airline, aircraft, and distance are enriched automatically.
4. Watch your dashboard, map, and achievements grow as you log.

Want to try it with demo data? Tap **Load sample flights** in **Settings**, or import [sample-flights.csv](sample-flights.csv) from a file.

## Download

Download the APK from the [Releases page](https://github.com/u8cat/flybook/releases) on GitHub.

This is a fork of [Luchowl/flybook](https://github.com/Luchowl/flybook), which is also on [F-Droid](https://f-droid.org/en/packages/com.luchowl.flybook/).

## Getting Started

### Prerequisites

- Android Studio (with the Android SDK)
- JDK 17
- Android SDK 36 (compile/target), min SDK 26 (Android 8.0+)

### Build

```bash
cd android-app
./gradlew assembleDebug
```

The debug APK will be produced at `android-app/app/build/outputs/apk/debug/flybook-<version>-debug.apk`. It installs as **Flybook Debug** (`com.u8cat.flybook.debug`), next to the release build and with its own data.

### Run

Open `android-app/` in Android Studio, wait for the Gradle sync, and press **Run** on an emulator or connected device. Or install the built APK directly:

```bash
adb install app/build/outputs/apk/debug/flybook-*-debug.apk
```

## Privacy

Flybook is built around your privacy:

- **100% local** — your logbook lives in a local database (Room) on your device. Nothing is ever uploaded.
- **No account, no cloud, no tracking** — there is no sign-in, no analytics, and no third-party SDKs collecting your data.
- **Works offline** — the default 3D globe needs no network at all; the internet is used only for two optional features: the 2D map fetches tiles from public OpenStreetMap-based tile servers when you switch to it, and when you attach a flight track and allow online lookups, the coordinates at the airports where it takes off, lands, stops, starts and ends (only points within 6 km of an airport) are sent to an OpenStreetMap Overpass API server (overpass-api.de, or VK's maps.vk.com when that one is busy) to find runways and gates. Your logbook itself is never uploaded.
- **You own your data** — export your logbook anytime as CSV, JSON or a full ZIP backup with your tracks, and delete it all from the app whenever you like.

## Project Structure

```
android-app/
├── app/src/main/java/com/luchowl/flybook/
│   ├── MainActivity.kt          # App entry point + bottom navigation
│   ├── FlybookApp.kt            # Application class
│   ├── data/                    # Room DB, DAO, repository, reference data, enrichment
│   ├── ui/                      # Theme, shared components, ViewModel
│   ├── ui/screens/              # Dashboard, Flights, Map, Stats, Settings, Wrapped
│   ├── ui/globe/                # Offline 3D globe (projection math, rendering, world outline)
│   └── util/                    # CSV, stats, formatting helpers
└── app/src/main/assets/         # airports.json, airlines.json, planes.json
```

## License

Released under the [MIT License](LICENSE).

Bundled airport data includes airports from [OurAirports](https://ourairports.com/data/) (public domain) and time zones from [mwgg/Airports](https://github.com/mwgg/Airports) (MIT License, © 2014 mwgg). Historical airport and airline codes and airline ICAO codes come from [Wikidata](https://www.wikidata.org/) (CC0).
