package com.luchowl.flybook.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import com.luchowl.flybook.util.Csv
import com.luchowl.flybook.util.DistanceUnit
import com.luchowl.flybook.util.Format
import com.luchowl.flybook.util.ImportCheck
import com.luchowl.flybook.util.SpeedUnit
import com.luchowl.flybook.util.TimeMode
import com.luchowl.flybook.util.UnitChoice
import com.luchowl.flybook.util.Units
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A CSV file waiting for the user to confirm the import and say whether its times are UTC. */
private data class PendingImport(val text: String, val count: Int, val utc: Boolean)

@Composable
fun SettingsScreen(vm: FlybookViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flights by vm.flights.collectAsStateWithLifecycle()
    val conflicts by vm.importConflicts.collectAsStateWithLifecycle()
    var resolvingConflict by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    var importReport by remember { mutableStateOf<ImportCheck.Report?>(null) }
    var confirmSample by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val parsed = withContext(Dispatchers.IO) {
                val text = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                if (text.isNullOrBlank()) null
                else PendingImport(text, Csv.parseFlights(text).size, utc = Csv.declaresUtc(text))
            }
            if (parsed != null && parsed.count > 0) {
                pendingImport = parsed
            } else {
                message = "No valid flights found in file"
            }
        }
    }

    fun export(fileName: String, content: String, mime: String) {
        val dir = File(context.getExternalFilesDir(null), "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(content)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Export Flybook data"))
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
                    Text(
                        "Times are always stored in UTC. In local time, flight details also show each airport's UTC offset.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Export", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Back up or move your logbook.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { export("flybook-export.csv", Csv.serialize(flights), "text/csv") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Export as CSV")
                    }
                    OutlinedButton(onClick = { export("flybook-export.json", Csv.toJson(flights), "application/json") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Export as JSON")
                    }
                }
            }

            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Import", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Import flights from a CSV file following the my.flightradar24.com export format (also compatible with this app's own export).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { importLauncher.launch("*/*") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Import CSV")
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
                        "All data is stored locally on this device. No account or internet required.",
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
                val report = vm.importFlights(flights, replace)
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
