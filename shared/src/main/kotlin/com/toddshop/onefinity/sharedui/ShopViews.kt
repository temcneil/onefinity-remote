package com.toddshop.onefinity.sharedui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.alerts.AlertPrefs
import com.toddshop.onefinity.cnc.CncClient
import com.toddshop.onefinity.cnc.JobHistoryPage
import com.toddshop.onefinity.cnc.JobRecord
import com.toddshop.onefinity.cnc.MaintSummary
import com.toddshop.onefinity.cnc.MaintTask
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Green = Color(0xFF2E7D32)
private val Red = Color(0xFFC62828)
private val Amber = Color(0xFFB26A00)
private val Gray = Color(0xFF616161)

fun formatHours(seconds: Double): String {
    val m = (seconds / 60).toLong()
    return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
}

private fun formatWhen(unix: Double): String =
    SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault()).format(Date((unix * 1000).toLong()))

/** Jobs and Maintenance in one place, with a refresh button. Used by both apps. */
@Composable
fun ShopRecords(cnc: CncClient, maintDue: Int, modifier: Modifier = Modifier) {
    var page by remember { mutableIntStateOf(0) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("Job history", if (maintDue > 0) "Maintenance ($maintDue due)" else "Maintenance").forEachIndexed { i, label ->
                SegmentedButton(selected = page == i, onClick = { page = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (page == 0) JobHistoryView(cnc) else MaintenanceView(cnc, maintDue)
        }
    }
}

@Composable
private fun Loading() = Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

@Composable
fun JobHistoryView(cnc: CncClient) {
    var filter by remember { mutableStateOf("all") }
    var data by remember { mutableStateOf<JobHistoryPage?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(filter, reload) {
        error = null
        try { data = cnc.jobHistory(filter = filter, limit = 50) } catch (e: Exception) { error = e.message ?: "Couldn't load the job history" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        data?.totals?.let { t ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("This week", "${t.week.jobs} jobs", formatHours(t.week.seconds), Modifier.weight(1f))
                Stat("This month", "${t.month.jobs} jobs", formatHours(t.month.seconds), Modifier.weight(1f))
                Stat("All time", "${t.all.jobs} jobs", formatHours(t.all.seconds), Modifier.weight(1f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("all" to "All", "finished" to "Finished", "stopped" to "Stopped").forEach { (k, l) ->
                FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(l) })
            }
            TextButton(onClick = { reload++ }) { Text("Refresh") }
        }
        when {
            error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
            data == null -> Loading()
            data!!.jobs.isEmpty() -> Text("No jobs yet.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(data!!.jobs, key = { it.id }) { JobRow(it) }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, sub: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun JobRow(j: JobRecord) {
    val (label, color) = when (j.outcome) {
        "finished" -> "FINISHED" to Green
        "stopped" -> "STOPPED" to Amber
        "estop" -> "E-STOP" to Red
        "interrupted" -> "INTERRUPTED" to Red
        "running" -> "RUNNING" to MaterialTheme.colorScheme.primary
        else -> j.outcome.uppercase() to Gray
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Badge(label, color)
                Text(j.file, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            val est = j.estimate?.let { "  ·  estimated ${formatHours(it)}" } ?: ""
            val paused = if (j.paused >= 60) "  ·  paused ${formatHours(j.paused)}" else ""
            Text("${formatWhen(j.start)}  ·  ran ${formatHours(j.runTime)}$est$paused", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun MaintenanceView(cnc: CncClient, maintDue: Int) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<MaintSummary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var confirmDone by remember { mutableStateOf<MaintTask?>(null) }
    var snoozeFor by remember { mutableStateOf<MaintTask?>(null) }
    LaunchedEffect(reload, maintDue) {
        error = null
        try { data = cnc.maintenance() } catch (e: Exception) { error = e.message ?: "Couldn't load maintenance" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        data?.let { d ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Motion", "%.1f h".format(d.motionHours), "running or jogging", Modifier.weight(1f))
                Stat("Router", "%.1f h".format(d.routerHours), "router on", Modifier.weight(1f))
                Stat("Jobs", "${d.jobs}", "all time", Modifier.weight(1f))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Add or edit tasks on the controller's touchscreen.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { reload++ }) { Text("Refresh") }
        }
        when {
            error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
            data == null -> Loading()
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(data!!.tasks, key = { it.id }) { t -> TaskRow(t, onDone = { confirmDone = t }, onSnooze = { snoozeFor = t }) }
                if (data!!.log.isNotEmpty()) {
                    item { Text("Recent", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                    items(data!!.log.take(10)) { e ->
                        Text("${formatWhen(e.time)}  ·  ${e.name}  ·  ${e.action}${e.note?.let { " ($it)" } ?: ""}",
                            style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    confirmDone?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmDone = null },
            title = { Text("Mark as done?") },
            text = { Text("${t.name}\n\nThis restarts its hours and days from now.") },
            confirmButton = { Button(onClick = {
                confirmDone = null
                scope.launch { cnc.maintenanceDone(t.id); reload++ }
            }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { confirmDone = null }) { Text("Cancel") } },
        )
    }
    snoozeFor?.let { t ->
        AlertDialog(
            onDismissRequest = { snoozeFor = null },
            title = { Text("Snooze reminder") },
            text = { Text("Hide \"${t.name}\" for a while without resetting it.") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (data?.snoozeDays ?: listOf(1, 3, 7)).forEach { d ->
                        OutlinedButton(onClick = {
                            snoozeFor = null
                            scope.launch { cnc.maintenanceSnooze(t.id, d); reload++ }
                        }) { Text(if (d == 1) "1 day" else "$d days") }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { snoozeFor = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TaskRow(t: MaintTask, onDone: () -> Unit, onSnooze: () -> Unit) {
    val container = if (t.alert) CardDefaults.cardColors(containerColor = Red.copy(alpha = 0.18f)) else CardDefaults.cardColors()
    Card(Modifier.fillMaxWidth(), colors = container) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !t.enabled -> Badge("OFF", Gray)
                    t.alert -> Badge("DUE", Red)
                    t.snoozed -> Badge("SNOOZED", Amber)
                    else -> Badge("OK", Green)
                }
                Text(t.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
            LinearProgressIndicator(progress = { t.progress.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
                color = if (t.due) Red else MaterialTheme.colorScheme.primary)
            val every = listOfNotNull(
                t.hours?.let { "%.0f %s hours".format(it, t.counter) },
                t.days?.let { "%.0f days".format(it) },
            ).joinToString(" or ")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Every $every  ·  %.1f h and %.0f days since last done".format(t.usedHours, t.daysSince),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                if (t.due && t.enabled && !t.snoozed) TextButton(onClick = onSnooze) { Text("Snooze") }
                TextButton(onClick = onDone) { Text("Done") }
            }
        }
    }
}

/** Settings block for job alerts; the same choices on the phone and on Windows. */
@Composable
fun AlertPrefsEditor(prefs: AlertPrefs, enableLabel: String, enableHelp: String, onChange: (AlertPrefs) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(enableLabel, style = MaterialTheme.typography.bodyLarge)
                Text(enableHelp, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = prefs.enabled, onCheckedChange = { onChange(prefs.copy(enabled = it)) })
        }
        if (prefs.enabled) {
            CheckRow("Job finished or stopped", prefs.finished) { onChange(prefs.copy(finished = it)) }
            CheckRow("Paused for me (tool change or message)", prefs.paused) { onChange(prefs.copy(paused = it)) }
            CheckRow("Errors (E-stop, lost contact)", prefs.errors) { onChange(prefs.copy(errors = it)) }
            Text("Warn me before the end", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                AlertPrefs.LEAD_CHOICES.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = prefs.endingSoonMinutes == m, onClick = { onChange(prefs.copy(endingSoonMinutes = m)) },
                        shape = SegmentedButtonDefaults.itemShape(i, AlertPrefs.LEAD_CHOICES.size),
                    ) { Text(if (m == 0) "Off" else "$m min") }
                }
            }
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
