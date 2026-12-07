package com.luchowl.flybook.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.luchowl.flybook.util.ExchangeRates
import com.luchowl.flybook.util.Online
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luchowl.flybook.ui.FlybookViewModel
import com.luchowl.flybook.ui.PanelCard
import com.luchowl.flybook.ui.ScreenTopBar
import com.luchowl.flybook.util.Backup
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.DistanceUnit
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.ImportCheck
import com.luchowl.flybook.util.SpeedUnit
import com.luchowl.flybook.util.TimeMode
import com.luchowl.flybook.util.UnitChoice
import com.luchowl.flybook.util.Units
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.time.LocalDate

/** A CSV file waiting for the user to confirm the import and say whether its times are UTC. */
private data class PendingImport(val text: String, val count: Int, val utc: Boolean)

/** A Flybook backup waiting for the user to choose Add or Replace all; [file] is a copy in the app's cache. */
private data class PendingBackup(val file: File, val flights: Int, val tracks: Int)

/** What a picked file turned out to be. */
private sealed interface Picked {
    class Text(val text: String) : Picked
    class Archive(val pending: PendingBackup) : Picked
    class Failed(val reason: String) : Picked
}

/** Reads a picked file: a ZIP is copied to the cache and checked as a Flybook backup, anything else is read as text. */
private fun readPicked(context: Context, uri: Uri): Picked? {
    val input = context.contentResolver.openInputStream(uri) ?: return null
    BufferedInputStream(input).use { stream ->
        stream.mark(16)
        val head = ByteArray(4)
        var n = 0
        while (n < head.size) {
            val read = stream.read(head, n, head.size - n)
            if (read < 0) break
            n += read
        }
        stream.reset()
        if (!Backup.isZip(head)) return stream.bufferedReader(Charsets.UTF_8).readText().takeIf { it.isNotBlank() }?.let { Picked.Text(it) }
        val file = File(context.cacheDir, "import-backup.zip")
        file.outputStream().use { stream.copyTo(it) }
        return try {
            Backup.open(file).use { Picked.Archive(PendingBackup(file, it.flights.size, it.tracks.size)) }
        } catch (e: Backup.Invalid) {
            file.delete()
            Picked.Failed(e.message ?: "This file isn't a Flybook backup.")
        }
    }
}

@Composable
fun SettingsScreen(vm: FlybookViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flights by vm.flights.collectAsStateWithLifecycle()
    val conflicts by vm.importConflicts.collectAsStateWithLifecycle()
    var resolvingConflict by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    var pendingBackup by remember { mutableStateOf<PendingBackup?>(null) }
    var importReport by remember { mutableStateOf<ImportCheck.Report?>(null) }
    var confirmSample by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val picked = withContext(Dispatchers.IO) { readPicked(context, uri) }) {
                is Picked.Archive -> pendingBackup = picked.pending
                is Picked.Failed -> message = picked.reason
                is Picked.Text -> {
                    val count = withContext(Dispatchers.Default) { Csv.parseFlights(picked.text).size }
                    if (count > 0) pendingImport = PendingImport(picked.text, count, utc = Csv.declaresUtc(picked.text))
                    else message = "No valid flights found in file"
                }
                null -> message = "No valid flights found in file"
            }
        }
    }

    fun share(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Export Flybook data"))
    }

    fun exportsDir() = File(context.getExternalFilesDir(null), "exports").apply { mkdirs() }

    fun export(fileName: String, content: String, mime: String) {
        val file = File(exportsDir(), fileName)
        file.writeText(content)
        share(file, mime)
    }

    /** Writes the full backup (flights and tracks) and offers to send it. */
    fun exportBackup() {
        scope.launch {
            val file = try {
                withContext(Dispatchers.IO) {
                    val dir = exportsDir()
                    dir.listFiles { f -> f.name.startsWith("flybook-backup") }?.forEach { it.delete() } // keep only the latest here
                    File(dir, "flybook-backup-${LocalDate.now()}.zip").also { f -> f.outputStream().use { vm.writeBackup(it) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Couldn't write the backup: ${e.message}"
                return@launch
            }
            share(file, "application/zip")
        }
    }


    // "Edit Flight Info" on a conflict: compare the two versions field by field.
    val conflict = conflicts.firstOrNull()
    BackHandler(enabled = resolvingConflict && conflict != null) { resolvingConflict = false }
    if (resolvingConflict && conflict != null) {
        ConflictScreen(
            conflict = conflict,
            onSave = { keys ->
                vm.resolveConflict(conflict, keys)
                resolvingConflict = false
            },
            onCancel = { resolvingConflict = false },
        )
        return
    }

    Scaffold(
        topBar = { ScreenTopBar(title = "Settings") },
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            message?.let {
                PanelCard(contentPadding = PaddingValues(14.dp)) {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Units", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    UnitRow("Distance", DistanceUnit.entries, Units.distance) {
                        Units.distance = it
                        Units.save(context)
                    }
                    UnitRow("Speed", SpeedUnit.entries, Units.speed) {
                        Units.speed = it
                        Units.save(context)
                    }
                    UnitRow("Times", TimeMode.entries, Units.time) {
                        Units.time = it
                        Units.save(context)
                    }
                    CurrencyRow(
                        selected = Units.currency,
                        used = remember(flights) { flights.map { it.priceCurrency }.filter { it.length == 3 }.toSet() },
                    ) {
                        Units.currency = it
                        Units.save(context)
                    }
                    Text(
                        "Times are always stored in UTC. In local time, flight details also show each airport's UTC offset.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Online services", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (Online.allOff) "Flybook is fully offline. Each of these open services is optional:"
                        else "Flybook uses only the services turned on here:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    for (service in Online.Service.entries) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = Online.isOn(service),
                                    onValueChange = { Online.set(context, service, it) },
                                    role = Role.Switch,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(service.title)
                                Text(
                                    service.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = Online.isOn(service), onCheckedChange = null)
                        }
                    }
                    if (!Online.allOff) {
                        OutlinedButton(
                            onClick = { for (service in Online.Service.entries) Online.set(context, service, false) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Stay fully offline") }
                    }
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Export", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Back up or move your logbook. CSV and JSON hold your flights; the ZIP backup holds everything, attached tracks included, and restores it exactly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { export("flybook-export.csv", Csv.serialize(flights), "text/csv") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Export as CSV")
                    }
                    OutlinedButton(onClick = { export("flybook-export.json", Csv.toJson(flights), "application/json") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Export as JSON")
                    }
                    OutlinedButton(onClick = { exportBackup() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Export full backup (ZIP)")
                    }
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Import", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Import flights from a CSV file following the my.flightradar24.com export format (also compatible with this app's own export), or restore a Flybook backup (ZIP).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { importLauncher.launch("*/*") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Import CSV or ZIP")
                    }
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sample Data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Don't have any flights yet? Load a bundled set of sample flights to explore Flybook, then delete them whenever you like.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { confirmSample = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Load sample flights")
                    }
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Danger Zone", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Delete all flights", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("About", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val versionName = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
                    Text(
                        "Flybook v${versionName ?: "1.0.0"} · MIT License",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Your logbook stays on this device; there is no account. Data: emission factors from the UK government " +
                            "(contains public sector information licensed under the Open Government Licence v3.0), taxi times " +
                            "from the US Bureau of Transportation Statistics, exchange rates from Frankfurter, continents from OurAirports.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Source code",
                        modifier = Modifier
                            .clickable {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, "https://github.com/u8cat/flybook".toUri())
                                )
                            }
                            .padding(top = 4.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Delete all flights?") },
            text = { Text("This cannot be undone. Consider exporting your data first.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearAll()
                    confirmClear = false
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }

    pendingImport?.let { pending ->
        fun startImport(replace: Boolean) {
            pendingImport = null
            scope.launch {
                val flights = withContext(Dispatchers.Default) { Csv.parseFlights(pending.text, pending.utc) }
                val report = vm.importFlights(flights, replace, connectionsKnown = Csv.declaresConnections(pending.text))
                message = buildString {
                    if (replace) {
                        append("Replaced logbook with ${report.imported} flights.")
                    } else {
                        append("Imported ${report.imported} flights: ${report.added} new")
                        if (report.merged > 0) append(", ${report.merged} merged with entries you had")
                        if (report.conflicts > 0) append(", ${report.conflicts} to decide")
                        append(".")
                    }
                    if (report.marked > 0) append(" ${report.marked} are marked as possibly wrong in My Flights.")
                }
                if (report.durationMismatches.isNotEmpty()) importReport = report
            }
        }
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Import ${pending.count} flight${if (pending.count == 1) "" else "s"}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Add them to your current logbook, or replace everything with the contents of this file?")
                    Text("Times in this file are", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        for (mode in TimeMode.entries) {
                            val utc = mode == TimeMode.UTC
                            Row(
                                Modifier.selectable(
                                    selected = pending.utc == utc,
                                    onClick = { pendingImport = pending.copy(utc = utc) },
                                    role = Role.RadioButton,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = pending.utc == utc, onClick = null)
                                Text(mode.label, modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                    Text(
                        "Flybook's own exports are in UTC. For other files, check one flight you know.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { startImport(replace = false) }) { Text("Add") }
                    TextButton(onClick = { startImport(replace = true) }) { Text("Replace all") }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text("Cancel") }
            },
        )
    }

    pendingBackup?.let { backup ->
        fun dismiss() {
            pendingBackup = null
            backup.file.delete()
        }
        fun restore(replace: Boolean) {
            pendingBackup = null
            scope.launch {
                val report = try {
                    vm.restoreBackup(backup.file, replace)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = (e as? Backup.Invalid)?.message ?: "Couldn't restore the backup: ${e.message}"
                    return@launch
                }
                message = buildString {
                    if (replace) {
                        append("Restored ${report.imported} flights")
                    } else {
                        append("Imported ${report.imported} flights: ${report.added} new")
                        if (report.merged > 0) append(", ${report.merged} merged with entries you had")
                        if (report.conflicts > 0) append(", ${report.conflicts} to decide")
                        append(";")
                    }
                    append(" ${report.tracks} track${if (report.tracks == 1) "" else "s"} attached.")
                    if (report.marked > 0) append(" ${report.marked} are marked as possibly wrong in My Flights.")
                }
            }
        }
        AlertDialog(
            onDismissRequest = { dismiss() },
            title = { Text("Restore a Flybook backup?") },
            text = {
                Text(
                    "It holds ${backup.flights} flight${if (backup.flights == 1) "" else "s"} and ${backup.tracks} " +
                        "track${if (backup.tracks == 1) "" else "s"}. Replace your logbook with it, or add its flights to yours? " +
                        "When adding, matching flights are merged, and a track goes onto your flight only if it has none.",
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { restore(replace = false) }) { Text("Add") }
                    TextButton(onClick = { restore(replace = true) }) { Text("Replace all") }
                }
            },
            dismissButton = {
                TextButton(onClick = { dismiss() }) { Text("Cancel") }
            },
        )
    }

    if (conflict != null) {
        ConflictDialog(
            conflict = conflict,
            remaining = conflicts.size,
            onChoice = { vm.resolveConflict(conflict, it) },
            onEdit = { resolvingConflict = true },
        )
    } else {
        importReport?.let { report ->
            ImportReportDialog(report, onDismiss = { importReport = null })
        }
    }

    if (confirmSample) {
        AlertDialog(
            onDismissRequest = { confirmSample = false },
            title = { Text("Load sample flights?") },
            text = { Text("Caution: this will replace all your current flights with the bundled sample data. Export your logbook first if you want to keep it.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmSample = false
                    scope.launch {
                        val parsed = withContext(Dispatchers.IO) {
                            Csv.parseFlights(context.assets.open("sample-flights.csv").bufferedReader(Charsets.UTF_8).use { it.readText() })
                        }
                        if (parsed.isNotEmpty()) {
                            vm.replaceAllFlights(parsed)
                            message = "Loaded ${parsed.size} sample flights"
                        } else {
                            message = "Failed to load sample data"
                        }
                    }
                }) { Text("Replace") }
            },
            dismissButton = {
                TextButton(onClick = { confirmSample = false }) { Text("Cancel") }
            },
        )
    }
}

/** One unit preference as a row of segmented buttons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T : UnitChoice> UnitRow(title: String, options: List<T>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                ) { Text(option.short) }
            }
        }
    }
}

/**
 * The currency statistics show prices in: none (totals per currency), or one of the major currencies with exchange rates
 * ([ExchangeRates.CURRENCIES]) or one the logbook uses. Converting needs the exchange-rate service (Online services).
 */
@Composable
private fun CurrencyRow(selected: String, used: Set<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = (ExchangeRates.CURRENCIES + used).toSortedSet().toList()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Currency for prices", style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selected.ifEmpty { "None: totals in each currency" })
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("None: totals in each currency") }, onClick = { onSelect(""); open = false })
                for (code in options) DropdownMenuItem(text = { Text(code) }, onClick = { onSelect(code); open = false })
            }
        }
        if (selected.isNotEmpty() && !Online.isOn(Online.Service.EXCHANGE_RATES)) {
            Text(
                "Prices in other currencies are converted only with exchange rates: turn them on under Online services.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Entries whose Duration column disagrees with their times: worth fixing in the source and importing again. */
@Composable
private fun ImportReportDialog(report: ImportCheck.Report, onDismiss: () -> Unit) {
    val limit = 100
    val count = report.durationMismatches.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Check $count duration${if (count == 1) "" else "s"}") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("The Duration column of these flights disagrees with their times. Flybook uses the times; fix the source if they are wrong.")
                report.durationMismatches.take(limit).forEach { m ->
                    ReportItem(
                        flightLabel(m.flight),
                        "The file says ${Format.duration(m.fileMinutes)}; departure to arrival is ${Format.duration(m.timesMinutes)}.",
                    )
                }
                MoreLine(report.durationMismatches.size - limit)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
private fun ReportItem(title: String, detail: String) {
    Column {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MoreLine(more: Int) {
    if (more > 0) Text("…and $more more", style = MaterialTheme.typography.bodySmall)
}
