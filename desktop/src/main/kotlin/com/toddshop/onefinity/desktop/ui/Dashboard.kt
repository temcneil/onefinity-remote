package com.toddshop.onefinity.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.toddshop.onefinity.cnc.ConnectionStatus
import com.toddshop.onefinity.cnc.MachineState
import com.toddshop.onefinity.desktop.AppModel
import com.toddshop.onefinity.desktop.LeftPanel
import com.toddshop.onefinity.desktop.video.MjpegView
import com.toddshop.onefinity.desktop.video.TapoVlcView
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val Orange = Color(0xFFFF8A1F)

private sealed interface Pending {
    data object HomeAll : Pending
    data class HomeAxis(val axis: Char) : Pending
    data object ProbeZ : Pending
    data object GotoXy : Pending
    data object GotoZ : Pending
    data object Start : Pending
    data object Resume : Pending
    data object Stop : Pending
}

/**
 * Single-screen layout for a 1920x1080 display:
 *  - Top bar: status, keyboard-jog switch, Files, Settings and the E-stop (with its confirm dialog).
 *  - Left (about 60%): controller camera, Tapo camera or the 3D toolpath.
 *  - Right: job progress with Start/Pause/Stop, position, then jogging, origin, homing, zero and probe.
 */
@Composable
fun Dashboard(vm: AppModel, openPanel: String? = null) {
    val state by vm.cnc.state.collectAsState()
    val status by vm.cnc.status.collectAsState()
    val settings by vm.settings.collectAsState()
    val event by vm.cnc.events.collectAsState()
    val connected = status == ConnectionStatus.Connected
    var pending by remember { mutableStateOf<Pending?>(null) }
    var showFiles by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    // openPanel opens Files, Settings or History once connected (only the screenshot tool uses it).
    LaunchedEffect(connected) {
        if (connected) when (openPanel) {
            "Files" -> showFiles = true
            "Settings" -> showSettings = true
            "History" -> showHistory = true
        }
    }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(event) {
        event?.let { snackbar.showSnackbar(it); vm.cnc.consumeEvent() }
    }
    LaunchedEffect(showFiles, showSettings, showHistory) { vm.modalOpen = showFiles || showSettings || showHistory }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TopBar(vm, state, status, onFiles = { showFiles = true }, onSettings = { showSettings = true }, onHistory = { showHistory = true })
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LeftPanelView(vm, state, connected, settings, Modifier.weight(1.45f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    JobCard(vm, state, connected) { pending = it }
                    PositionStrip(vm, state)
                    ControlCard(vm, state, connected, Modifier.fillMaxWidth().weight(1f)) { pending = it }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    when (val p = pending) {
        Pending.HomeAll -> ConfirmDialog("Home all axes?", "The machine will move to its home switches.", "Home",
            onConfirm = { vm.run { homeAll() } }, onDismiss = { pending = null })
        is Pending.HomeAxis -> ConfirmDialog("Home ${p.axis.uppercase()}?", "The ${p.axis.uppercase()} axis will move to its home position.", "Home",
            onConfirm = { vm.run { homeAxis(p.axis) } }, onDismiss = { pending = null })
        Pending.GotoXy -> ConfirmDialog("Go to XY origin?",
            "X and Y will rapid to 0, 0 at the current Z height. Make sure the bit will clear clamps and the workpiece.", "Go",
            onConfirm = { vm.cnc.gotoXyOrigin() }, onDismiss = { pending = null })
        Pending.GotoZ -> ConfirmDialog("Go to Z origin?",
            "Z will rapid down to Z 0 (the top of your work as last zeroed or probed). Make sure nothing is under the bit.", "Go",
            onConfirm = { vm.cnc.gotoZOrigin() }, onDismiss = { pending = null })
        Pending.ProbeZ -> ProbeDialog(vm, onClose = { pending = null })
        Pending.Start -> ConfirmDialog("Start program?",
            "Run \"${state.selectedFile}\" now? The router will move. Make sure the bit, workpiece and dust collection are ready.", "Start",
            onConfirm = { vm.run { start() } }, onDismiss = { pending = null })
        Pending.Resume -> ConfirmDialog("Resume program?", "Continue \"${state.selectedFile}\" from where it paused? The router will move.", "Resume",
            onConfirm = { vm.run { unpause() } }, onDismiss = { pending = null })
        Pending.Stop -> ConfirmDialog("Stop program?", "The current program will be stopped and can't be resumed.", "Stop",
            onConfirm = { vm.run { stop() } }, onDismiss = { pending = null })
        null -> {}
    }

    // A G-code message, tool change or M0/M1 pause pops up over everything.
    com.toddshop.onefinity.sharedui.OperatorPauseDialog(
        state,
        onContinue = { id -> vm.run { unpause(); if (id != null) ackMessage(id) } },
        onStop = { id -> vm.run { stop(); if (id != null) ackMessage(id) } },
    )

    if (showFiles) FilesDialog(vm, state, connected, onDismiss = { showFiles = false })
    if (showSettings) SettingsDialog(vm, settings, onDismiss = { showSettings = false })
    if (showHistory) HistoryDialog(vm, state.maintDue, onDismiss = { showHistory = false })
}

@Composable
private fun TopBar(vm: AppModel, state: MachineState, status: ConnectionStatus, onFiles: () -> Unit, onSettings: () -> Unit, onHistory: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Onefinity Remote", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        StatusLine(state, status == ConnectionStatus.Connected)
        Text(
            when (status) {
                ConnectionStatus.Connected -> "Connected to ${vm.settings.value.controllerHost}"
                ConnectionStatus.Connecting -> "Connecting to ${vm.settings.value.controllerHost}…"
                ConnectionStatus.Disconnected -> "Not connected"
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        // Keyboard jog switch: off at every start; clearly highlighted while on.
        Row(
            Modifier
                .then(if (vm.keyboardJog) Modifier.border(2.dp, Orange, RoundedCornerShape(10.dp)) else Modifier)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(horizontalAlignment = Alignment.End) {
                Text(if (vm.keyboardJog) "KEYBOARD JOG ON" else "Keyboard jog", fontWeight = FontWeight.Bold,
                    color = if (vm.keyboardJog) Orange else MaterialTheme.colorScheme.onSurface)
                Text("Arrows X/Y · PgUp/PgDn Z · Esc stop", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = vm.keyboardJog, onCheckedChange = { on -> vm.keyboardJog = on; if (!on) vm.releaseAllJog() })
        }
        OutlinedButton(onClick = onFiles, modifier = Modifier.height(48.dp)) { Text("Files") }
        OutlinedButton(onClick = onHistory, modifier = Modifier.height(48.dp)) {
            Text(if (state.maintDue > 0) "History · ${state.maintDue} due" else "History")
        }
        OutlinedButton(onClick = onSettings, modifier = Modifier.height(48.dp)) { Text("Settings") }
        OutlinedButton(onClick = { vm.fullScreen = !vm.fullScreen }, modifier = Modifier.height(48.dp)) {
            Text(if (vm.fullScreen) "Exit full screen" else "Full screen")
        }
        EstopButton(state, onEstop = { vm.run { estop() } }, onClear = { vm.run { clearEstop() } },
            modifier = Modifier.width(240.dp), height = 52.dp)
    }
}

@Composable
private fun LeftPanelView(vm: AppModel, state: MachineState, connected: Boolean, settings: com.toddshop.onefinity.desktop.AppSettings, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.width(560.dp)) {
            // The Tapo is the main view; the controller camera is the alternate.
            val options = listOf(LeftPanel.Tapo to com.toddshop.onefinity.camera.CameraSource.label(settings.cameraKind), LeftPanel.ControllerCam to "Controller cam", LeftPanel.Toolpath to "3D toolpath")
            options.forEachIndexed { i, (panel, label) ->
                SegmentedButton(
                    selected = vm.leftPanel == panel, onClick = { vm.leftPanel = panel },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(label) }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black, RoundedCornerShape(8.dp))) {
            when (vm.leftPanel) {
                LeftPanel.ControllerCam -> MjpegView(vm.cnc.videoUrl, vm.cnc.streamingHttp, Modifier.fillMaxSize())
                LeftPanel.Tapo -> TapoVlcView(settings, Modifier.fillMaxSize())
                LeftPanel.Toolpath -> ToolpathView(vm, state, connected, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun JobCard(vm: AppModel, state: MachineState, connected: Boolean, onPending: (Pending) -> Unit) {
    val total by vm.cnc.programTime.collectAsState()
    val active = state.isRunning || state.isHolding || state.state == "STOPPING"
    val totalSec = total?.takeIf { it > 0 }
    val elapsed = if (active && totalSec != null) state.planTime.coerceIn(0.0, totalSec) else 0.0
    val remaining = if (totalSec != null) (totalSec - elapsed).coerceAtLeast(0.0) else null
    val fraction = if (active && totalSec != null) (elapsed / totalSec).toFloat().coerceIn(0f, 1f) else 0f

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Loaded file", style = MaterialTheme.typography.labelLarge)
                StatusLine(state, connected)
            }
            Text(state.selectedFile.ifEmpty { "No file loaded" }, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val tools by vm.cnc.tools.collectAsState()
            com.toddshop.onefinity.sharedui.ToolLine(state, tools)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { fraction }, modifier = Modifier.fillMaxSize(), strokeWidth = 11.dp,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Text("${(fraction * 100).toInt()}%", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TimeRow("Run time", totalSec?.let { formatDuration(it) } ?: if (state.selectedFile.isEmpty()) "—" else "estimating…")
                    TimeRow("Elapsed", if (active) formatDuration(elapsed) else "—")
                    TimeRow("Remaining", if (active && remaining != null) formatDuration(remaining) else "—")
                    TimeRow("ETA",
                        if (state.isRunning && remaining != null)
                            LocalTime.now().plusSeconds(remaining.toLong()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                        else "—")
                }
            }
            if (state.isHolding && state.pauseReason.isNotEmpty()) Text("Paused: ${state.pauseReason}", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.isHolding) {
                    Button(onClick = { onPending(Pending.Resume) }, enabled = connected, modifier = Modifier.weight(1f).height(44.dp)) { Text("Resume") }
                } else {
                    Button(onClick = { onPending(Pending.Start) }, enabled = connected && state.isReady && state.selectedFile.isNotEmpty(),
                        modifier = Modifier.weight(1f).height(44.dp)) { Text("Start") }
                }
                FilledTonalButton(onClick = { vm.run { pause() } }, enabled = connected && state.isRunning,
                    modifier = Modifier.weight(1f).height(44.dp)) { Text("Pause") }
                OutlinedButton(onClick = { onPending(Pending.Stop) }, enabled = connected && (state.isRunning || state.isHolding),
                    modifier = Modifier.weight(1f).height(44.dp)) { Text("Stop") }
            }
            state.messages.lastOrNull()?.let { msg ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(msg.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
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
    }
}

@Composable
private fun TimeRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ControlCard(vm: AppModel, state: MachineState, connected: Boolean, modifier: Modifier, onPending: (Pending) -> Unit) {
    val axes by vm.cnc.axes.collectAsState()
    val canMove = connected && state.isReady
    val metric = state.metric
    Card(modifier) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Motion pad: step buttons or shuttle sticks, sized to the space.
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (vm.shuttleMode) {
                        val stick = minOf(maxHeight - 28.dp, (maxWidth - 40.dp) / 1.5f)
                        ShuttlePad(vm, enabled = connected && (state.isReady || state.isJogging), stickSize = stick)
                    } else {
                        val b = minOf((maxHeight - 12.dp) / 3, (maxWidth - 40.dp) / 4, 110.dp)
                        StepPad(vm, metric, canMove, b)
                    }
                }
                // Mode, speed and the motion buttons.
                Column(Modifier.width(250.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Toggle(listOf("Step jog", "Shuttle"), if (vm.shuttleMode) 1 else 0) { vm.releaseAllJog(); vm.shuttleMode = it == 1 }
                    if (vm.shuttleMode) {
                        Text("Shuttle speed", style = MaterialTheme.typography.labelMedium)
                        Toggle(listOf("Slow", "Fast"), if (vm.shuttleFast) 1 else 0) { vm.shuttleFast = it == 1 }
                    } else {
                        val steps = if (metric) AppModel.METRIC_STEPS else AppModel.IMPERIAL_STEPS
                        Text("Jog step (${MachineState.unitLabel(metric)})", style = MaterialTheme.typography.labelMedium)
                        Toggle(steps.map { it.toString().removeSuffix(".0") }, vm.jogStepIndex) { vm.jogStepIndex = it }
                    }
                  }
                  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { onPending(Pending.GotoXy) }, enabled = canMove, modifier = Modifier.weight(1f)) { Text("Go to XY") }
                        FilledTonalButton(onClick = { onPending(Pending.GotoZ) }, enabled = canMove, modifier = Modifier.weight(1f)) { Text("Go to Z") }
                    }
                    Button(onClick = { onPending(Pending.ProbeZ) }, enabled = canMove, modifier = Modifier.fillMaxWidth()) { Text("Probe Z (touch plate)") }
                  }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Home", Modifier.width(56.dp), style = MaterialTheme.typography.labelLarge)
                Button(onClick = { onPending(Pending.HomeAll) }, enabled = canMove, modifier = Modifier.weight(1f)) { Text("All") }
                for (a in listOf('x', 'y', 'z')) {
                    val homed = axes.motorFor(a)?.let { state.homed(it) } == true
                    OutlinedButton(onClick = { onPending(Pending.HomeAxis(a)) }, enabled = canMove, modifier = Modifier.weight(1f)) {
                        Text(a.uppercase() + if (homed) " ✓" else "")
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Zero", Modifier.width(56.dp), style = MaterialTheme.typography.labelLarge)
                FilledTonalButton(onClick = { vm.run { for (a in listOf('x', 'y', 'z')) zeroAxis(a) } }, enabled = canMove, modifier = Modifier.weight(1f)) { Text("All") }
                for (a in listOf('x', 'y', 'z')) {
                    FilledTonalButton(onClick = { vm.run { zeroAxis(a) } }, enabled = canMove, modifier = Modifier.weight(1f)) { Text(a.uppercase()) }
                }
            }
        }
    }
}

@Composable
private fun StepPad(vm: AppModel, metric: Boolean, canMove: Boolean, size: Dp) {
    val step = vm.jogStep(metric)
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            JogButton("Y+", canMove, size) { vm.cnc.jog('y', step, metric) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                JogButton("X−", canMove, size) { vm.cnc.jog('x', -step, metric) }
                Spacer(Modifier.size(size))
                JogButton("X+", canMove, size) { vm.cnc.jog('x', step, metric) }
            }
            JogButton("Y−", canMove, size) { vm.cnc.jog('y', -step, metric) }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            JogButton("Z+", canMove, size) { vm.cnc.jog('z', step, metric) }
            Spacer(Modifier.size(size))
            JogButton("Z−", canMove, size) { vm.cnc.jog('z', -step, metric) }
        }
    }
}

@Composable
private fun JogButton(label: String, enabled: Boolean, size: Dp, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(size), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Text(label, fontSize = if (size > 80.dp) 22.sp else 16.sp)
    }
}

@Composable
private fun Toggle(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, label ->
            SegmentedButton(
                selected = i == selected, onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(i, labels.size), icon = {},
            ) { Text(label, maxLines = 1) }
        }
    }
}

/** One-line work position, sized to read from across the shop. */
@Composable
private fun PositionStrip(vm: AppModel, state: MachineState) {
    val metric = state.metric
    val axes by vm.cnc.axes.collectAsState()
    val bounds by vm.cnc.programBounds.collectAsState()
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(110.dp)) {
                Text("Position", style = MaterialTheme.typography.labelLarge)
                Text("work, ${MachineState.unitLabel(metric)}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for (axis in listOf('x', 'y', 'z')) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(axis.uppercase() + " ", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(MachineState.formatLength(state.workPositionMm(axis), metric),
                            fontFamily = FontFamily.Monospace, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    }
                    com.toddshop.onefinity.sharedui.AxisBadges(state.axisStatus(axis, axes.motorFor(axis), bounds))
                }
            }
        }
    }
}