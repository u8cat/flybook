package com.luchowl.flybook.ui

import android.app.Application
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luchowl.flybook.data.Enricher
import com.luchowl.flybook.data.Flight
import com.luchowl.flybook.data.FlightRepository
import com.luchowl.flybook.data.FlightTimes
import com.luchowl.flybook.data.ReferenceData
import com.luchowl.flybook.util.Connections
import com.luchowl.flybook.util.FlightFields
import com.luchowl.flybook.util.FlightMerge
import com.luchowl.flybook.util.ImportCheck
import com.luchowl.flybook.util.TimeMode
import com.luchowl.flybook.util.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FlybookViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = FlightRepository.get(application)

    /**
     * Flights as shown: in UTC mode each flight's date is its UTC departure date (FlightTimes.forDisplay), so every
     * list, sort and statistic follows the time setting. Edits rebuild the flight from the form, so the shown date
     * never overwrites the stored local date by accident.
     */
    val flights: StateFlow<List<Flight>> = combine(repo.allFlights, snapshotFlow { Units.time }) { list, mode ->
        val inUtc = mode == TimeMode.UTC
        list.map { FlightTimes.forDisplay(it, inUtc) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    fun addFlight(flight: Flight) {
        viewModelScope.launch {
            repo.add(Enricher.enrich(flight, ensureRef()))
        }
    }

    fun updateFlight(flight: Flight) {
        viewModelScope.launch {
            repo.update(Enricher.enrich(flight, ensureRef()))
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

    private val _importConflicts = MutableStateFlow<List<FlightMerge.Conflict>>(emptyList())

    /** Imported flights that match an existing entry but disagree with it, waiting for the user's decision. */
    val importConflicts: StateFlow<List<FlightMerge.Conflict>> = _importConflicts

    /**
     * Adds the flights read from a file, or with [replace] replaces the logbook with them. When adding, a flight that
     * matches an existing entry is merged if it only adds missing values, and queued in [importConflicts] if the values
     * disagree (see [FlightMerge]). Runs in the view model's scope, so the import completes even if the screen goes
     * away.
     */
    suspend fun importFlights(parsed: List<Flight>, replace: Boolean): ImportCheck.Report =
        viewModelScope.async {
            val ref = ensureRef()
            val enriched = withContext(Dispatchers.Default) { parsed.map { Enricher.enrich(it, ref) } }
            val existing = if (replace) emptyList() else repo.getAll()
            val plan = withContext(Dispatchers.Default) {
                if (replace) FlightMerge.Plan(emptyList(), emptyList(), enriched)
                else FlightMerge.plan(existing, enriched).let { p -> p.copy(merged = p.merged.map { Enricher.enrich(it, ref) }) }
            }
            if (replace) {
                repo.replaceAll(plan.added)
                _importConflicts.value = emptyList()
            } else {
                repo.updateAll(plan.merged)
                repo.addAll(plan.added)
                _importConflicts.update { it + plan.conflicts }
            }
            withContext(Dispatchers.Default) {
                val mergedIds = plan.merged.map { it.id }.toSet()
                val logbook = existing.filter { it.id !in mergedIds } + plan.merged + plan.added
                val issues = Connections.check(logbook, ref)
                val touched = mergedIds + plan.added.map { it.id } + plan.conflicts.map { it.existing.id }
                val marked = logbook.count { it.id in touched && Connections.marker(it, issues[it.id]) != null }
                ImportCheck.Report(enriched.size, plan.merged.size, plan.conflicts.size,
                    ImportCheck.durationMismatches(parsed, enriched), marked)
            }
        }.await()

    /** Settles a queued conflict with one of the dialog's buttons. */
    fun resolveConflict(conflict: FlightMerge.Conflict, choice: FlightMerge.Choice) {
        _importConflicts.update { it - conflict }
        viewModelScope.launch {
            when (choice) {
                FlightMerge.Choice.KEEP_EXISTING -> saveResolved(FlightMerge.keepExisting(conflict.existing, conflict.imported))
                FlightMerge.Choice.OVERRIDE -> saveResolved(FlightMerge.override(conflict.existing, conflict.imported))
                FlightMerge.Choice.KEEP_BOTH -> repo.add(conflict.imported)
            }
        }
    }

    /** Settles a queued conflict with the user's per-field choice from the conflict screen. */
    fun resolveConflict(conflict: FlightMerge.Conflict, fromImported: Set<FlightFields.Key>) {
        _importConflicts.update { it - conflict }
        viewModelScope.launch { saveResolved(FlightMerge.choose(conflict.existing, conflict.imported, fromImported)) }
    }

    private suspend fun saveResolved(flight: Flight) = repo.update(Enricher.enrich(flight, ensureRef()))

    fun replaceAllFlights(flights: List<Flight>) {
        viewModelScope.launch {
            val ref = ensureRef()
            val enriched = withContext(Dispatchers.Default) {
                flights.map { Enricher.enrich(it, ref) }
            }
            repo.replaceAll(enriched)
        }
    }
}
