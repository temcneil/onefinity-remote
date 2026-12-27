package com.toddshop.onefinity.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import java.time.LocalTime
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.MainViewModel
import com.toddshop.onefinity.VideoSource
import com.toddshop.onefinity.cnc.MachineState
import com.toddshop.onefinity.settings.AppSettings
import com.toddshop.onefinity.video.MjpegView
import com.toddshop.onefinity.video.TapoVlcView

/**
 * Progress for the loaded program, computed like the controller's web UI:
 * elapsed = plan_time, total = /api/path time, remaining = total − elapsed, finish = now + remaining.
 */
@Composable
private fun ProgramProgress(state: MachineState, totalSec: Double?) {
    if (state.selectedFile.isEmpty()) return
    val active = state.isRunning || state.isHolding || state.state == "STOPPING"
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (totalSec == null || totalSec <= 0) {
            Text("Estimating run time…", style = MaterialTheme.typography.bodySmall)
            if (active) LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        if (!active) {
            Text("Estimated run time: ${formatDuration(totalSec)}", style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        val elapsed = state.planTime.coerceIn(0.0, totalSec)
        val remaining = (totalSec - elapsed).coerceAtLeast(0.0)
        val fraction = (elapsed / totalSec).toFloat().coerceIn(0f, 1f)
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(10.dp))
        Text("${(fraction * 100).toInt()}% complete", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Elapsed", style = MaterialTheme.typography.labelMedium)
                Text(formatDuration(elapsed), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Remaining", style = MaterialTheme.typography.labelMedium)
                Text(formatDuration(remaining), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (state.isRunning) {
            val finish = LocalTime.now().plusSeconds(remaining.toLong())
            Text("Estimated finish: ${finish.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}",
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal fun formatDuration(sec: Double): String {
    val s = sec.toLong()
    return "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
}

@Composable
internal fun VideoSourceToggle(vm: MainViewModel, video: VideoSource, cameraLabel: String, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        VideoSource.entries.forEachIndexed { i, src ->
            SegmentedButton(
                selected = video == src,
                onClick = { if (video != src) vm.toggleVideo() },
                shape = SegmentedButtonDefaults.itemShape(i, VideoSource.entries.size),
            ) { Text(if (src == VideoSource.Controller) "Controller cam" else cameraLabel) }
        }
    }
}

@Composable
internal fun VideoPanel(vm: MainViewModel, settings: AppSettings, video: VideoSource, modifier: Modifier) {
    Box(modifier.background(Color.Black)) {
        when (video) {
            VideoSource.Controller -> MjpegView(vm.cnc.videoUrl, vm.cnc.streamingHttp, Modifier.fillMaxSize())
            VideoSource.Tapo -> TapoVlcView(settings, Modifier.fillMaxSize())
        }
    }
}

/**
 * Landscape Monitor: large video on the left; on the right the loaded file, a circular progress ring with the
 * percentage in the top half, and run time / elapsed / remaining / ETA below it. No title bar or tabs.
 */
@Composable
fun MonitorLandscape(vm: MainViewModel, state: MachineState, connected: Boolean, settings: AppSettings, video: VideoSource) {
    val total by vm.cnc.programTime.collectAsState()
    val active = state.isRunning || state.isHolding || state.state == "STOPPING"
    val totalSec = total?.takeIf { it > 0 }
    val elapsed = if (active && totalSec != null) state.planTime.coerceIn(0.0, totalSec) else 0.0
    val remaining = if (totalSec != null) (totalSec - elapsed).coerceAtLeast(0.0) else null
    val fraction = if (active && totalSec != null) (elapsed / totalSec).toFloat().coerceIn(0f, 1f) else 0f

    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1.7f).fillMaxHeight()) {
            VideoPanel(vm, settings, video, Modifier.fillMaxSize())
            VideoSourceToggle(vm, video, com.toddshop.onefinity.camera.CameraSource.label(settings.cameraKind), Modifier.align(Alignment.TopStart).padding(8.dp).width(300.dp)
                .background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.RoundedCornerShape(50)))
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Loaded file", style = MaterialTheme.typography.labelLarge)
                StatusLine(state, connected)
            }
            Text(
                state.selectedFile.ifEmpty { "No file loaded" },
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val tools by vm.cnc.tools.collectAsState()
            com.toddshop.onefinity.sharedui.ToolLine(state, tools)
            // Top half: progress ring with the percentage inside.
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxHeight().aspectRatio(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 12.dp,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Text("${(fraction * 100).toInt()}%", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
            }
            // Bottom half: times.
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TimeRow("Run time", totalSec?.let { formatDuration(it) } ?: "estimating…")
                TimeRow("Elapsed", if (active) formatDuration(elapsed) else "—")
                TimeRow("Remaining", if (active && remaining != null) formatDuration(remaining) else "—")
                TimeRow(
                    "ETA",
                    if (state.isRunning && remaining != null)
                        LocalTime.now().plusSeconds(remaining.toLong()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                    else "—",
                )
                Spacer(Modifier.weight(1f))
                state.messages.lastOrNull()?.let { msg ->
                    Text(msg.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.isHolding) {
                            Button(onClick = { vm.run { unpause(); ackMessage(msg.id) } }) { Text("Continue") }
                        } else {
                            Button(onClick = { vm.run { ackMessage(msg.id) } }) { Text("OK") }
                        }
                    }
                }
                EstopButton(state, onEstop = { vm.run { estop() } }, onClear = { vm.run { clearEstop() } }, height = 48.dp)
            }
        }
    }
}

@Composable
private fun TimeRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun MonitorScreen(vm: MainViewModel, state: MachineState, connected: Boolean, settings: AppSettings, video: VideoSource) {
    var confirmStart by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var confirmResume by remember { mutableStateOf(false) }
    val programTime by vm.cnc.programTime.collectAsState()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        VideoSourceToggle(vm, video, com.toddshop.onefinity.camera.CameraSource.label(settings.cameraKind), Modifier.fillMaxWidth())
        VideoPanel(vm, settings, video, Modifier.fillMaxWidth().aspectRatio(16f / 9f))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Loaded file", style = MaterialTheme.typography.labelLarge)
                    StatusLine(state, connected)
                }
                Text(
                    state.selectedFile.ifEmpty { "No file loaded" },
                    style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                val tools by vm.cnc.tools.collectAsState()
                com.toddshop.onefinity.sharedui.ToolLine(state, tools, Modifier.padding(top = 2.dp))
                ProgramProgress(state, programTime)
                if (state.isHolding && state.pauseReason.isNotEmpty()) {
                    Text("Paused: ${state.pauseReason}", style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.isHolding) {
                        Button(onClick = { confirmResume = true }, enabled = connected, modifier = Modifier.weight(1f)) { Text("Resume") }
                    } else {
                        Button(
                            onClick = { confirmStart = true },
                            enabled = connected && state.isReady && state.selectedFile.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) { Text("Start") }
                    }
                    FilledTonalButton(
                        onClick = { vm.run { pause() } },
                        enabled = connected && state.isRunning,
                        modifier = Modifier.weight(1f),
                    ) { Text("Pause") }
                    OutlinedButton(
                        onClick = { confirmStop = true },
                        enabled = connected && (state.isRunning || state.isHolding),
                        modifier = Modifier.weight(1f),
                    ) { Text("Stop") }
                }
            }
        }

        state.messages.lastOrNull()?.let { msg ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Controller message", style = MaterialTheme.typography.labelLarge)
                    Text(msg.text, style = MaterialTheme.typography.bodyLarge)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.isHolding) {
                            Button(onClick = { vm.run { unpause(); ackMessage(msg.id) } }) { Text("Continue") }
                            OutlinedButton(onClick = { vm.run { stop(); ackMessage(msg.id) } }) { Text("Stop") }
                        } else {
                            Button(onClick = { vm.run { ackMessage(msg.id) } }) { Text("OK") }
                        }
                    }
                }
            }
        }

        PositionCard(state, statuses = rememberAxisStatuses(vm, state))
        EstopButton(state, onEstop = { vm.run { estop() } }, onClear = { vm.run { clearEstop() } })
    }

    if (confirmStart) ConfirmDialog(
        "Start program?", "Run \"${state.selectedFile}\" now? The router will move. Make sure the bit, workpiece and dust collection are ready.", "Start",
        onConfirm = { vm.run { start() } }, onDismiss = { confirmStart = false },
    )
    if (confirmResume) ConfirmDialog(
        "Resume program?", "Continue \"${state.selectedFile}\" from where it paused? The router will move.", "Resume",
        onConfirm = { vm.run { unpause() } }, onDismiss = { confirmResume = false },
    )
    if (confirmStop) ConfirmDialog(
        "Stop program?", "The current program will be stopped and can't be resumed.", "Stop",
        onConfirm = { vm.run { stop() } }, onDismiss = { confirmStop = false },
    )
}
