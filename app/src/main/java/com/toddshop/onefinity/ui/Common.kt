package com.toddshop.onefinity.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.toddshop.onefinity.cnc.MachineState

val EstopRed = Color(0xFFD32F2F)

/**
 * Soft E-stop with a confirm dialog so a pocket press can't trip it.
 * When the machine is already E-stopped it becomes "Clear E-stop", also confirmed.
 */
@Composable
fun EstopButton(
    state: MachineState, onEstop: () -> Unit, onClear: () -> Unit,
    modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 64.dp,
) {
    var confirm by remember { mutableStateOf(false) }
    val estopped = state.estopped
    Button(
        onClick = { confirm = true },
        modifier = modifier.fillMaxWidth().height(height),
        colors = ButtonDefaults.buttonColors(containerColor = if (estopped) Color(0xFF616161) else EstopRed, contentColor = Color.White),
    ) {
        Text(if (estopped) "CLEAR E-STOP" else "E-STOP", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(if (estopped) "Clear the E-stop?" else "Trigger E-stop?") },
            text = {
                Text(
                    if (estopped) "Make sure the machine is safe before clearing. Axes may need re-homing."
                    else "This immediately halts the machine and the current program."
                )
            },
            confirmButton = {
                Button(
                    onClick = { confirm = false; if (estopped) onClear() else onEstop() },
                    colors = ButtonDefaults.buttonColors(containerColor = if (estopped) MaterialTheme.colorScheme.primary else EstopRed),
                ) { Text(if (estopped) "Clear" else "E-STOP") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun PositionCard(
    state: MachineState, modifier: Modifier = Modifier,
    statuses: Map<Char, com.toddshop.onefinity.cnc.AxisStatus>? = null,
) {
    val metric = state.metric
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Position (work)", style = MaterialTheme.typography.labelLarge)
                Text(if (metric) "Metric (mm)" else "Imperial (in)", style = MaterialTheme.typography.labelLarge)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (axis in listOf('x', 'y', 'z')) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(axis.uppercase(), style = MaterialTheme.typography.titleMedium)
                        Text(
                            MachineState.formatLength(state.workPositionMm(axis), metric),
                            fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        )
                        statuses?.get(axis)?.let { com.toddshop.onefinity.sharedui.AxisBadges(it, Modifier.padding(top = 4.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusLine(state: MachineState, connected: Boolean, modifier: Modifier = Modifier) {
    val label = if (!connected) "OFFLINE" else state.displayState.ifEmpty { "…" }
    val color = when {
        !connected -> Color.Gray
        state.estopped -> EstopRed
        state.isRunning -> Color(0xFF2E7D32)
        state.isHolding -> Color(0xFFF9A825)
        else -> MaterialTheme.colorScheme.primary
    }
    Text(label, modifier = modifier, color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp)
}

/** Generic confirm dialog for anything that moves the machine. */
@Composable
fun ConfirmDialog(title: String, body: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { Button(onClick = { onDismiss(); onConfirm() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Per-axis homing and travel-limit status for the loaded program. */
@Composable
fun rememberAxisStatuses(vm: com.toddshop.onefinity.MainViewModel, state: MachineState): Map<Char, com.toddshop.onefinity.cnc.AxisStatus> {
    val axes by vm.cnc.axes.collectAsState()
    val bounds by vm.cnc.programBounds.collectAsState()
    return listOf('x', 'y', 'z').associateWith { state.axisStatus(it, axes.motorFor(it), bounds) }
}