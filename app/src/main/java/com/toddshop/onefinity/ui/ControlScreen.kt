package com.toddshop.onefinity.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.toddshop.onefinity.MainViewModel
import com.toddshop.onefinity.cnc.MachineState

private val METRIC_STEPS = listOf(0.1, 1.0, 10.0, 100.0)
private val IMPERIAL_STEPS = listOf(0.005, 0.05, 0.5, 5.0)
private const val SHUTTLE_FAST_MM_S = 100.0

private sealed interface Pending {
    data object HomeAll : Pending
    data class HomeAxis(val axis: Char) : Pending
    data object ProbeZ : Pending
    data object GotoXy : Pending
    data object GotoZ : Pending
}

// ------------------------------------------------------------------ shared pieces

@Composable
private fun ModeSelector(vm: MainViewModel) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(false to "Step jog", true to "Shuttle").forEachIndexed { i, (mode, label) ->
            SegmentedButton(
                selected = vm.shuttleMode == mode, onClick = { vm.shuttleMode = mode },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
            ) { Text(label) }
        }
    }
}

@Composable
private fun SpeedSelector(vm: MainViewModel, metric: Boolean) {
    if (vm.shuttleMode) {
        Text("Shuttle speed", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(false to "Slow", true to "Fast").forEachIndexed { i, (fast, label) ->
                SegmentedButton(
                    selected = vm.shuttleFast == fast, onClick = { vm.shuttleFast = fast },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text(label) }
            }
        }
    } else {
        val steps = if (metric) METRIC_STEPS else IMPERIAL_STEPS
        Text("Jog step (${MachineState.unitLabel(metric)})", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            steps.forEachIndexed { i, s ->
                SegmentedButton(
                    selected = i == vm.jogStepIndex, onClick = { vm.jogStepIndex = i },
                    shape = SegmentedButtonDefaults.itemShape(i, steps.size),
                ) { Text(s.toString().removeSuffix(".0")) }
            }
        }
    }
}

/** Step jog buttons or the shuttle sticks, depending on the mode. */
@Composable
private fun MotionPad(vm: MainViewModel, state: MachineState, connected: Boolean, buttonSize: Dp = 72.dp, stickSize: Dp = 170.dp) {
    val axes by vm.cnc.axes.collectAsState()
    val metric = state.metric
    val canMove = connected && state.isReady
    if (vm.shuttleMode) {
        ShuttlePad(
            vm, axes,
            // Fast = the old "100" setting (whole-table travel); Slow = half of it for positioning.
            maxSpeedMmPerSec = if (vm.shuttleFast) SHUTTLE_FAST_MM_S else SHUTTLE_FAST_MM_S / 2,
            enabled = connected && (state.isReady || state.isJogging),
            stickSize = stickSize,
        )
    } else {
        val step = (if (metric) METRIC_STEPS else IMPERIAL_STEPS)[vm.jogStepIndex]
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    JogButton("Y+", canMove, buttonSize) { vm.cnc.jog('y', step, metric) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        JogButton("X−", canMove, buttonSize) { vm.cnc.jog('x', -step, metric) }
                        Spacer(Modifier.size(buttonSize))
                        JogButton("X+", canMove, buttonSize) { vm.cnc.jog('x', step, metric) }
                    }
                    JogButton("Y−", canMove, buttonSize) { vm.cnc.jog('y', -step, metric) }
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    JogButton("Z+", canMove, buttonSize) { vm.cnc.jog('z', step, metric) }
                    Spacer(Modifier.size(buttonSize))
                    JogButton("Z−", canMove, buttonSize) { vm.cnc.jog('z', -step, metric) }
                }
            }
        }
    }
}

@Composable
private fun HomingRow(vm: MainViewModel, state: MachineState, canMove: Boolean, onPending: (Pending) -> Unit) {
    val axes by vm.cnc.axes.collectAsState()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = { onPending(Pending.HomeAll) }, enabled = canMove, modifier = Modifier.weight(1.4f)) { Text("Home all") }
        for (a in listOf('x', 'y', 'z')) {
            val homed = axes.motorFor(a)?.let { state.homed(it) } == true
            OutlinedButton(onClick = { onPending(Pending.HomeAxis(a)) }, enabled = canMove, modifier = Modifier.weight(1f)) {
                Text(a.uppercase() + if (homed) " ✓" else "")
            }
        }
    }
}

@Composable
private fun PendingDialogs(vm: MainViewModel, pending: Pending?, onDone: () -> Unit) {
    when (val p = pending) {
        Pending.HomeAll -> ConfirmDialog("Home all axes?", "The machine will move to its home switches.", "Home",
            onConfirm = { vm.run { homeAll() } }, onDismiss = onDone)
        is Pending.HomeAxis -> ConfirmDialog("Home ${p.axis.uppercase()}?", "The ${p.axis.uppercase()} axis will move to its home position.", "Home",
            onConfirm = { vm.run { homeAxis(p.axis) } }, onDismiss = onDone)
        Pending.GotoXy -> ConfirmDialog("Go to XY origin?",
            "X and Y will rapid to 0, 0 at the current Z height. Make sure the bit will clear clamps and the workpiece.", "Go",
            onConfirm = { vm.cnc.gotoXyOrigin() }, onDismiss = onDone)
        Pending.GotoZ -> ConfirmDialog("Go to Z origin?",
            "Z will rapid down to Z 0 (the top of your work as last zeroed or probed). Make sure nothing is under the bit.", "Go",
            onConfirm = { vm.cnc.gotoZOrigin() }, onDismiss = onDone)
        Pending.ProbeZ -> ProbeDialog(vm, onClose = onDone)
        null -> {}
    }
}

// ------------------------------------------------------------------ portrait

@Composable
fun ControlScreen(vm: MainViewModel, state: MachineState, connected: Boolean) {
    var pending by remember { mutableStateOf<Pending?>(null) }
    val canMove = connected && state.isReady

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Machine", style = MaterialTheme.typography.titleMedium)
            StatusLine(state, connected)
        }
        PositionCard(state, statuses = rememberAxisStatuses(vm, state))
        ModeSelector(vm)
        SpeedSelector(vm, state.metric)
        MotionPad(vm, state, connected)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = { pending = Pending.GotoXy }, enabled = canMove, modifier = Modifier.weight(1f)) { Text("Go to XY origin") }
            FilledTonalButton(onClick = { pending = Pending.GotoZ }, enabled = canMove, modifier = Modifier.weight(1f)) { Text("Go to Z origin") }
        }

        Text("Homing", style = MaterialTheme.typography.labelLarge)
        HomingRow(vm, state, canMove) { pending = it }

        Text("Zero work position", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (a in listOf('x', 'y', 'z')) {
                FilledTonalButton(onClick = { vm.run { zeroAxis(a) } }, enabled = canMove, modifier = Modifier.weight(1f)) {
                    Text("Zero ${a.uppercase()}")
                }
            }
        }

        Button(onClick = { pending = Pending.ProbeZ }, enabled = canMove, modifier = Modifier.fillMaxWidth()) {
            Text("Probe Z (touch plate)")
        }

        EstopButton(state, onEstop = { vm.run { estop() } }, onClear = { vm.run { clearEstop() } })
    }
    PendingDialogs(vm, pending) { pending = null }
}

// ------------------------------------------------------------------ landscape

/**
 * Full-screen landscape control.
 *  - Top strip (out of the way, needs a deliberate reach): Zero all/X/Y/Z and the E-stop (with its confirm dialog).
 *  - Narrow left column: position, status and small mode/speed toggles.
 *  - The rest: jog buttons or shuttle sticks, sized to fill the space.
 */
@Composable
fun ControlLandscape(vm: MainViewModel, state: MachineState, connected: Boolean) {
    var pending by remember { mutableStateOf<Pending?>(null) }
    val canMove = connected && state.isReady
    val metric = state.metric

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Zero here:", style = MaterialTheme.typography.labelLarge)
            OutlinedButton(
                onClick = { vm.run { for (a in listOf('x', 'y', 'z')) zeroAxis(a) } },
                enabled = canMove, modifier = Modifier.fillMaxHeight(),
            ) { Text("All") }
            for (a in listOf('x', 'y', 'z')) {
                OutlinedButton(onClick = { vm.run { zeroAxis(a) } }, enabled = canMove, modifier = Modifier.fillMaxHeight()) {
                    Text(a.uppercase())
                }
            }
            Spacer(Modifier.weight(1f))
            EstopButton(
                state, onEstop = { vm.run { estop() } }, onClear = { vm.run { clearEstop() } },
                modifier = Modifier.width(200.dp), height = 44.dp,
            )
        }

        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                // Jog: 3 rows of buttons fill the height; also fit 4 columns + gaps across the width.
                val button = minOf((maxHeight - 48.dp) / 3, (maxWidth - 80.dp) / 4)
                val stick = minOf(maxHeight - 64.dp, (maxWidth - 80.dp) / 1.5f)
                MotionPad(vm, state, connected, buttonSize = button, stickSize = stick)
            }
            Column(Modifier.width(190.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusLine(state, connected)
                val statuses = rememberAxisStatuses(vm, state)
                for (axis in listOf('x', 'y', 'z')) {
                    Text(
                        "${axis.uppercase()} ${MachineState.formatLength(state.workPositionMm(axis), metric)}",
                        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 18.sp,
                    )
                    statuses[axis]?.let { com.toddshop.onefinity.sharedui.AxisBadges(it) }
                }
                Spacer(Modifier.weight(1f))
                CompactToggle(listOf("Step", "Shuttle"), if (vm.shuttleMode) 1 else 0) { vm.shuttleMode = it == 1 }
                if (vm.shuttleMode) {
                    CompactToggle(listOf("Slow", "Fast"), if (vm.shuttleFast) 1 else 0) { vm.shuttleFast = it == 1 }
                } else {
                    val steps = if (metric) METRIC_STEPS else IMPERIAL_STEPS
                    Text("Step (${MachineState.unitLabel(metric)})", style = MaterialTheme.typography.labelSmall)
                    CompactToggle(steps.map { it.toString().removeSuffix(".0") }, vm.jogStepIndex) { vm.jogStepIndex = it }
                }
            }
        }
    }
    PendingDialogs(vm, pending) { pending = null }
}

/** Small segmented toggle for the landscape side column. */
@Composable
private fun CompactToggle(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(36.dp)) {
        labels.forEachIndexed { i, label ->
            SegmentedButton(
                selected = i == selected, onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                icon = {},
            ) { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
        }
    }
}

@Composable
private fun JogButton(label: String, enabled: Boolean, size: Dp, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(size)) {
        Text(label, fontSize = if (size > 90.dp) 24.sp else 18.sp)
    }
}
