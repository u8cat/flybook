package com.luchowl.flybook.ui

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightRepository
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.FlightTrack
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Backup
import com.luchowl.flybook.util.Connections
import com.luchowl.flybook.util.FlightFields
import com.luchowl.flybook.util.FlightMerge
import com.luchowl.flybook.util.ExchangeRates
import com.luchowl.flybook.util.Groups
import com.luchowl.flybook.util.Milestones
import com.luchowl.flybook.util.Online
import com.luchowl.flybook.util.Units
import com.luchowl.flybook.util.ImportCheck
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.OpenStreetMap
import com.luchowl.flybook.util.TrackAnalysis
import com.luchowl.flybook.util.Tracks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.UUID

class FlybookViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = FlightRepository.get(application)

    /**
     * All flights. Their date is the flight date (local date of the scheduled departure) in either time mode, so
     * lists, sorting and statistics by date stay the same when the user switches between local time and UTC.
     */
    val flights: StateFlow<List<Flight>> = repo.allFlights
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Flights that took place: cancelled ones stay in My Flights but are left out of statistics and the map. */
    val flownFlights: StateFlow<List<Flight>> = flights.map { list -> list.filter { !it.cancelled } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** The current time, updated every minute, so flights move from upcoming to past while the app is open. */
    val now: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), System.currentTimeMillis())

    /**
     * Flights that have left ([FlightTimes.departedBy]) and weren't cancelled: what the dashboard and statistics count.
     * Upcoming flights are listed apart in My Flights.
     */
    val pastFlights: StateFlow<List<Flight>> = combine(flownFlights, now) { list, t -> list.filter { FlightTimes.departedBy(it, t) } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _refData = MutableStateFlow<ReferenceData?>(null)
    val refData: StateFlow<ReferenceData?> = _refData

    init {
        viewModelScope.launch {
            val ref = ReferenceData.get(application)
            _refData.value = ref
            resolvePendingTimes(ref)
        }
    }

    /**
     * Converts local times kept while an airport's time zone was unknown (and all times after the v4 migration) to
     * UTC, now that the reference data may know the zone, and brings distances up to date (WGS-84 geodesic since
     * app 6001). A no-op for flights that are already up to date.
     */
    private suspend fun resolvePendingTimes(ref: ReferenceData) {
        val changed = withContext(Dispatchers.Default) {
            repo.getAll().mapNotNull { f -> Enricher.refreshDerived(f, ref).takeIf { it != f } }
        }
        if (changed.isNotEmpty()) repo.updateAll(changed)
    }

    private suspend fun ensureRef(): ReferenceData =
        _refData.value ?: ReferenceData.get(getApplication())

    /**
     * Adds a flight typed in by hand, connected to its neighbours by the connection rule ([Groups.onAdded]); with
     * [connectionChosen] the user set its "Connection flight" box, which is kept.
     */
    fun addFlight(flight: Flight, connectionChosen: Boolean = false) {
        viewModelScope.launch {
            val f = Enricher.enrich(flight, ensureRef())
            val (added, next) = withContext(Dispatchers.Default) { Groups.onAdded(repo.getAll(), f, keepAddedFlag = connectionChosen) }
            repo.add(added)
            next?.let { repo.update(it) }
        }
    }

    fun updateFlight(flight: Flight) {
        viewModelScope.launch {
            repo.update(Enricher.enrich(flight, ensureRef()))
        }
    }

    /** The track attached to a flight, if any. */
    suspend fun track(flightId: String): FlightTrack? = repo.track(flightId)

    /**
     * What attaching a track did: its points, the empty fields it filled in (label to value), notes on what it
     * couldn't do, and [review]: the saved flight against the track's values where they differ from the user's.
     */
    data class TrackResult(
        val points: Int,
        val filled: List<Pair<String, String>> = emptyList(),
        val notes: List<String> = emptyList(),
        val review: FlightMerge.Conflict? = null,
    )

    /**
     * Attaches a GPX/KML track to a flight: its length becomes the flight's distance, and from a timed track the
     * actual times are estimated ([TrackAnalysis]); with [online], also the runways and gates from OpenStreetMap.
     * Empty fields are filled in; values that differ from what the user entered come back as [TrackResult.review]
     * for the user to decide. 0 points (nothing saved) when the file has fewer than two.
     */
    suspend fun attachTrack(flightId: String, fileName: String, text: String, online: Boolean): TrackResult = viewModelScope.async {
        val points = withContext(Dispatchers.Default) { Tracks.parse(text) }
        if (points.size < 2) return@async TrackResult(0)
        val stored = repo.getAll().find { it.id == flightId } ?: return@async TrackResult(0)
        repo.putTrack(FlightTrack(flightId, fileName, Tracks.encode(points)), text)
        val ref = ensureRef()
        val km = withContext(Dispatchers.Default) { Tracks.lengthKm(points) }
        var f = stored.copy(trackDistance = Math.round(km * 1000) / 1000.0)
        var proposed = f // f plus the track's values where they differ from the user's
        val notes = mutableListOf<String>()
        val filledKinds = mutableListOf<Pair<String, FlightTimes.Kind>>()
        val filledText = mutableListOf<Pair<String, String>>()
        val estimate = withContext(Dispatchers.Default) { TrackAnalysis.analyze(points) }
        if (estimate == null) {
            notes += "The track has no times, so only its distance is used."
        } else {
            // A track from another day or another flight would give nonsense: check it fits the schedule.
            val scheduled = f.depUtc ?: (f.flightDate + 12 * 3_600_000L)
            val fits = (estimate.takeoff ?: estimate.stops.firstOrNull()?.end)?.let { kotlin.math.abs(it - scheduled) < 18 * 3_600_000L } ?: true
            if (!fits) notes += "The track's times don't match this flight's date, so nothing was taken from it but its distance."
            // The stops around each airport: the last few before takeoff and the first few after landing.
            val depStops = estimate.stops.filter { s -> estimate.takeoff.let { it == null || s.end <= it } }.takeLast(6)
            val arrStops = estimate.stops.filter { s -> estimate.landing.let { it == null || s.start >= it } }.take(6)
            // Where the track starts and ends: often at the stand, even when it stood there less than a minute.
            val timed = points.filter { it.time != null }.sortedBy { it.time }
            val trackStart = timed.firstOrNull()
            val trackEnd = timed.lastOrNull()
            var depFeatures: OpenStreetMap.Features? = null
            var arrFeatures: OpenStreetMap.Features? = null
            if (online && fits) {
                val dep = ref.airportOn(f.departureIata.ifEmpty { f.departureIcao }, f.flightDate) ?: ref.airport(f.departureIata.ifEmpty { f.departureIcao })
                val arr = ref.airportOn(f.arrivalIata.ifEmpty { f.arrivalIcao }, f.flightDate) ?: ref.airport(f.arrivalIata.ifEmpty { f.arrivalIcao })
                fun near(p: Tracks.Point?, a: com.luchowl.flybook.data.Airport?) =
                    p != null && (a == null || TrackAnalysis.metres(p, Tracks.Point(a.lat, a.lon)) < 15_000)
                val depPoint = estimate.takeoffPoint ?: depStops.lastOrNull()?.point
                val arrPoint = estimate.landingPoint ?: arrStops.firstOrNull()?.point
                val depOk = near(depPoint, dep)
                val arrOk = near(arrPoint, arr)
                if (!depOk && depPoint != null) notes += "The track doesn't start at the departure airport."
                if (!arrOk && arrPoint != null) notes += "The track doesn't end at the arrival airport."
                withContext(Dispatchers.IO) {
                    // Only points at the airport are sent: a recording may start or end somewhere private.
                    fun atAirport(points: List<Tracks.Point>, a: com.luchowl.flybook.data.Airport?) =
                        if (a == null) emptyList() else points.filter { TrackAnalysis.metres(it, Tracks.Point(a.lat, a.lon)) < 6_000 }
                    if (depOk) depFeatures = OpenStreetMap.fetch(estimate.takeoffPoint, atAirport(depStops.map { it.point } + listOfNotNull(trackStart), dep))
                    if (arrOk) arrFeatures = OpenStreetMap.fetch(estimate.landingPoint, atAirport(arrStops.map { it.point } + listOfNotNull(trackEnd), arr))
                }
                if ((depOk && depFeatures == null) || (arrOk && arrFeatures == null)) {
                    notes += "OpenStreetMap was busy or unreachable, so some runways and gates are missing. Attach the track again later to retry."
                }
            }
            if (fits) {
                // Gate times: with OpenStreetMap, from the stops that were at a gate (not in a taxi queue), else from a
                // track that starts or ends at a stand however short the stop; without it, from standing still at the
                // very start or end of the track.
                val depGateStop = depFeatures?.let { TrackAnalysis.gateDeparture(depStops, estimate.takeoff, it) }
                val arrGateStop = arrFeatures?.let { TrackAnalysis.gateArrival(arrStops, estimate.landing, it) }
                val depAtStand = depFeatures?.takeIf { depGateStop == null }?.let { TrackAnalysis.departureFromStand(timed, estimate.takeoff, it) }
                val arrAtStand = arrFeatures?.takeIf { arrGateStop == null }?.let { TrackAnalysis.arrivalAtStand(timed, estimate.landing, it) }
                val gateOut = if (depFeatures != null) depGateStop?.end ?: depAtStand?.first else estimate.gateOut
                val gateIn = if (arrFeatures != null) arrGateStop?.start ?: arrAtStand?.first else estimate.gateIn
                val depStand = depGateStop?.point ?: depAtStand?.second
                val arrStand = arrGateStop?.point ?: arrAtStand?.second

                // Empty: filled in. Set and more than 3 minutes off: proposed for the user to decide.
                fun take(label: String, kind: FlightTimes.Kind, current: Long?, waiting: Long?, value: Long?, set: Flight.(Long) -> Flight) {
                    if (value == null || waiting != null) return
                    if (current == null) {
                        f = f.set(value)
                        proposed = proposed.set(value)
                        filledKinds += label to kind
                    } else if (kotlin.math.abs(current - value) > 3 * 60_000L) {
                        proposed = proposed.set(value)
                    }
                }
                take("Actual departure", FlightTimes.Kind.ACTUAL_DEPARTURE, f.actualDepUtc, f.actualDepLocal, gateOut) { copy(actualDepUtc = it) }
                take("Takeoff", FlightTimes.Kind.TAKEOFF, f.takeoffUtc, f.takeoffLocal, estimate.takeoff) { copy(takeoffUtc = it) }
                take("Landing", FlightTimes.Kind.LANDING, f.landingUtc, f.landingLocal, estimate.landing) { copy(landingUtc = it) }
                take("Actual arrival", FlightTimes.Kind.ACTUAL_ARRIVAL, f.actualArrUtc, f.actualArrLocal, gateIn) { copy(actualArrUtc = it) }
                if (gateOut == null && gateIn == null) {
                    notes += if (depFeatures != null || arrFeatures != null)
                        "The track starts after the aircraft left its stand and ends before it reached one, so gate times couldn't be estimated."
                    else "The track doesn't start or end standing still, so gate times couldn't be estimated."
                }

                fun fill(label: String, current: String, value: String?, set: Flight.(String) -> Flight) {
                    if (value.isNullOrBlank()) return
                    if (current.isBlank()) {
                        f = f.set(value)
                        proposed = proposed.set(value)
                        filledText += label to value
                    } else if (!current.trim().equals(value, ignoreCase = true)) {
                        proposed = proposed.set(value)
                    }
                }
                depFeatures?.let { osm ->
                    val runway = estimate.takeoffPoint?.let { p -> TrackAnalysis.runwayFor(p, estimate.takeoffBearing!!, osm.runways) }
                    fill("Departure runway", f.depRunway, runway) { copy(depRunway = it) }
                    fill("Departure gate", f.depGate, depStand?.let { TrackAnalysis.gateFor(it, osm.stands) }) { copy(depGate = it) }
                }
                arrFeatures?.let { osm ->
                    val runway = estimate.landingPoint?.let { p -> TrackAnalysis.runwayFor(p, estimate.landingBearing!!, osm.runways) }
                    fill("Arrival runway", f.arrRunway, runway) { copy(arrRunway = it) }
                    fill("Arrival gate", f.arrGate, arrStand?.let { TrackAnalysis.gateFor(it, osm.stands) }) { copy(arrGate = it) }
                }
            }
        }
        val saved = Enricher.enrich(f, ref)
        repo.update(saved)
        val times = filledKinds.map { (label, kind) -> label to Format.timeDetail(saved, kind) }
        val review = if (proposed != f) FlightMerge.Conflict(saved, Enricher.enrich(proposed, ref)) else null
        TrackResult(points.size, times + filledText, notes, review)
    }.await()

    /** Removes a flight's track; the distance goes back to the one between the airports. */
    fun removeTrack(flightId: String) {
        viewModelScope.launch {
            repo.deleteTrack(flightId)
            val flight = repo.getAll().find { it.id == flightId } ?: return@launch
            repo.update(Enricher.enrich(flight.copy(trackDistance = null), ensureRef()))
        }
    }

    fun deleteFlight(id: String) {
        viewModelScope.launch { repo.delete(id) }
    }

    fun clearAll() {
        viewModelScope.launch { repo.clear() }
    }

    /**
     * Flight problems shown as markers (error/⚠️) in My Flights: overlaps, impossible connections and flight speeds
     * (see [Connections]), recomputed whenever the logbook or the reference data change.
     */
    val flightIssues: StateFlow<Map<String, List<Connections.Issue>>> = combine(flights, refData) { list, ref ->
        if (ref == null) emptyMap() else Connections.check(list, ref)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** Milestones of the flights taken, oldest first (see [Milestones]). */
    val milestones: StateFlow<List<Milestones.Milestone>> = combine(pastFlights, refData) { list, ref -> Milestones.of(list, ref) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Loads the kept exchange rates when prices are converted, and downloads new ones when the service is on and the
     * last download is old.
     */
    fun refreshExchangeRatesIfNeeded() {
        if (Units.currency.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            ExchangeRates.load(app)
            if (Online.isOn(Online.Service.EXCHANGE_RATES) && ExchangeRates.stale(app, System.currentTimeMillis())) ExchangeRates.refresh(app)
        }
    }

    private val _importConflicts = MutableStateFlow<List<FlightMerge.Conflict>>(emptyList())

    /** Imported flights that match an existing entry but disagree with it, waiting for the user's decision. */
    val importConflicts: StateFlow<List<FlightMerge.Conflict>> = _importConflicts

    /**
     * Adds the flights read from a file, or with [replace] replaces the logbook with them. When adding, a flight that
     * matches an existing entry is merged if it only adds missing values, and queued in [importConflicts] if the values
     * disagree (see [FlightMerge]). Runs in the view model's scope, so the import completes even if the screen goes
     * away.
     */
    suspend fun importFlights(parsed: List<Flight>, replace: Boolean, connectionsKnown: Boolean = false): ImportCheck.Report =
        viewModelScope.async { importNow(parsed, replace, ensureRef(), connectionsKnown).first }.await()

    /**
     * [importFlights], also giving the merge plan (for a backup's tracks). Call in the view model's scope. Unless the
     * file says which flights are connections ([connectionsKnown]), the added flights get [Flight.grouped] by the
     * connection rule ([Groups]), judged against the whole logbook; flights already logged keep theirs.
     */
    private suspend fun importNow(
        parsed: List<Flight>, replace: Boolean, ref: ReferenceData, connectionsKnown: Boolean,
    ): Pair<ImportCheck.Report, FlightMerge.Plan> {
        val enriched = withContext(Dispatchers.Default) { parsed.map { Enricher.enrich(it, ref) } }
        val existing = if (replace) emptyList() else repo.getAll()
        val plan = withContext(Dispatchers.Default) {
            val p = if (replace) FlightMerge.Plan(emptyList(), emptyList(), enriched)
            else FlightMerge.plan(existing, enriched).let { p -> p.copy(merged = p.merged.map { Enricher.enrich(it, ref) }) }
            if (connectionsKnown) p
            else {
                val mergedIds = p.merged.map { it.id }.toSet()
                val addedIds = p.added.map { it.id }.toSet()
                val logbook = Groups.applyRule(existing.filter { it.id !in mergedIds } + p.merged + p.added, addedIds)
                p.copy(added = logbook.filter { it.id in addedIds })
            }
        }
        if (replace) {
            repo.replaceAll(plan.added)
            _importConflicts.value = emptyList()
        } else {
            repo.updateAll(plan.merged)
            repo.addAll(plan.added)
            _importConflicts.update { it + plan.conflicts }
        }
        return withContext(Dispatchers.Default) {
            val mergedIds = plan.merged.map { it.id }.toSet()
            val logbook = existing.filter { it.id !in mergedIds } + plan.merged + plan.added
            val issues = Connections.check(logbook, ref)
            val touched = mergedIds + plan.added.map { it.id } + plan.conflicts.map { it.existing.id }
            val marked = logbook.count { it.id in touched && Connections.marker(it, issues[it.id]) != null }
            ImportCheck.Report(enriched.size, plan.merged.size, plan.conflicts.size,
                ImportCheck.durationMismatches(parsed, enriched), marked) to plan
        }
    }

    /** Track files from a backup whose flight is in a queued conflict: imported flight id to (name, file text). */
    private val pendingTracks = mutableMapOf<String, Pair<String, String>>()

    /** Writes a full backup to [out] (see [Backup]): every flight exactly as stored, and every attached track. */
    suspend fun writeBackup(out: OutputStream) {
        val app = getApplication<Application>()
        val info = if (Build.VERSION.SDK_INT >= 33) app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") app.packageManager.getPackageInfo(app.packageName, 0)
        val flights = repo.getAll()
        val tracks = repo.trackList().map { t ->
            // The original file when it was kept; tracks attached before that have only their positions.
            if (repo.hasTrackFile(t.flightId)) Backup.Track(t.flightId, t.name) { repo.trackFile(t.flightId).orEmpty() }
            else Backup.Track(t.flightId, t.name, t.name.substringBeforeLast('.') + ".gpx") {
                Backup.gpx(t.name, repo.track(t.flightId)?.points?.let(Tracks::decode).orEmpty())
            }
        }
        withContext(Dispatchers.IO) { Backup.write(out, flights, tracks, info.versionName.orEmpty()) }
    }

    /**
     * Restores a backup. With [replace], the logbook becomes exactly the backup's flights and tracks. Otherwise its
     * flights are added like a CSV import ([importFlights]) and each track follows its flight: onto a matching existing
     * entry only if that has no track, and for a flight in conflict once the user decides.
     */
    suspend fun restoreBackup(file: File, replace: Boolean): ImportCheck.Report = viewModelScope.async {
        // Opened, read and deleted here, so leaving the screen midway doesn't close the file under the restore.
        try {
            withContext(Dispatchers.IO) { Backup.open(file) }.use { restore(it, replace) }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { file.delete() }
        }
    }.await()

    private suspend fun restore(archive: Backup.Archive, replace: Boolean): ImportCheck.Report {
        val ref = ensureRef()
        if (replace) {
            val flights = if (archive.connectionsKnown) archive.flights else Groups.applyRule(archive.flights)
            repo.replaceAll(flights)
            _importConflicts.value = emptyList()
            pendingTracks.clear()
            var restored = 0
            for (t in archive.tracks) if (restoreTrack(t.flightId, t.name, read(t), onlyIfNone = false, ref)) restored++
            val issues = withContext(Dispatchers.Default) { Connections.check(flights, ref) }
            val marked = flights.count { Connections.marker(it, issues[it.id]) != null }
            return ImportCheck.Report(flights.size, 0, 0, emptyList(), marked, restored)
        }
        // The backup's ids may be in use already (restored before, or the flight edited since): those get new ones.
        val used = repo.getAll().map { it.id }.toSet()
        val newIds = archive.flights.associate { it.id to if (it.id in used) UUID.randomUUID().toString() else it.id }
        val (report, plan) = importNow(archive.flights.map { it.copy(id = newIds.getValue(it.id)) }, replace = false, ref,
            archive.connectionsKnown)
        val conflicted = plan.conflicts.map { it.imported.id }.toSet()
        var restored = 0
        for (t in archive.tracks) {
            val id = newIds.getValue(t.flightId)
            val text = read(t) ?: continue
            when (id) {
                in conflicted -> pendingTracks[id] = t.name to text
                in plan.matched -> if (restoreTrack(plan.matched.getValue(id), t.name, text, onlyIfNone = true, ref)) restored++
                else -> if (restoreTrack(id, t.name, text, onlyIfNone = false, ref)) restored++
            }
        }
        return report.copy(tracks = restored)
    }

    /** A track file's text from a backup, or null when it can't be read (damaged or too large). */
    private suspend fun read(t: Backup.Track): String? =
        try {
            withContext(Dispatchers.IO) { t.text() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    /**
     * Saves a track file onto a flight, its length becoming the flight's distance if it had none; with [onlyIfNone],
     * not over a track the flight already has. False when nothing was saved.
     */
    private suspend fun restoreTrack(flightId: String, name: String, text: String?, onlyIfNone: Boolean, ref: ReferenceData): Boolean {
        if (text == null || (onlyIfNone && repo.track(flightId) != null)) return false
        val points = withContext(Dispatchers.Default) { Tracks.parse(text) }
        if (points.size < 2) return false
        repo.putTrack(FlightTrack(flightId, name, Tracks.encode(points)), text)
        val flight = repo.getAll().find { it.id == flightId } ?: return true
        if (flight.trackDistance == null) {
            val km = withContext(Dispatchers.Default) { Tracks.lengthKm(points) }
            repo.update(Enricher.enrich(flight.copy(trackDistance = Math.round(km * 1000) / 1000.0), ref))
        }
        return true
    }

    /** Settles a queued conflict with one of the dialog's buttons. */
    fun resolveConflict(conflict: FlightMerge.Conflict, choice: FlightMerge.Choice) {
        _importConflicts.update { it - conflict }
        viewModelScope.launch {
            when (choice) {
                FlightMerge.Choice.KEEP_EXISTING -> saveResolved(FlightMerge.keepExisting(conflict.existing, conflict.imported))
                FlightMerge.Choice.OVERRIDE -> saveResolved(FlightMerge.override(conflict.existing, conflict.imported))
                FlightMerge.Choice.KEEP_BOTH -> repo.add(conflict.imported)
            }
            // A backup's track for this flight goes with the imported entry if both are kept, else onto the existing one.
            pendingTracks.remove(conflict.imported.id)?.let { (name, text) ->
                val target = if (choice == FlightMerge.Choice.KEEP_BOTH) conflict.imported.id else conflict.existing.id
                restoreTrack(target, name, text, onlyIfNone = true, ensureRef())
            }
        }
    }

    /** Settles a queued conflict with the user's per-field choice from the conflict screen. */
    fun resolveConflict(conflict: FlightMerge.Conflict, fromImported: Set<FlightFields.Key>) {
        _importConflicts.update { it - conflict }
        viewModelScope.launch {
            saveResolved(FlightMerge.choose(conflict.existing, conflict.imported, fromImported))
            pendingTracks.remove(conflict.imported.id)?.let { (name, text) ->
                restoreTrack(conflict.existing.id, name, text, onlyIfNone = true, ensureRef())
            }
        }
    }

    private suspend fun saveResolved(flight: Flight) = repo.update(Enricher.enrich(flight, ensureRef()))

    fun replaceAllFlights(flights: List<Flight>) {
        viewModelScope.launch {
            val ref = ensureRef()
            val enriched = withContext(Dispatchers.Default) {
                Groups.applyRule(flights.map { Enricher.enrich(it, ref) })
            }
            repo.replaceAll(enriched)
        }
    }
}
