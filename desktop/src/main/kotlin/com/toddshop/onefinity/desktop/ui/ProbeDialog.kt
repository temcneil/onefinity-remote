package com.toddshop.onefinity.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.desktop.AppModel
import kotlinx.coroutines.flow.first

private enum class ProbeStep(val title: String) {
    CheckProbe("Check probe"),
    PlaceProbeBlock("Place probe block"),
    Probe("Probe"),
    Done("Done"),
    Failed("Probe failed"),
}

/**
 * Z probe workflow, mirroring the controller web UI's probe dialog:
 *  1. Check probe: attach the magnet and touch the block to the bit; continues by itself once contact is seen.
 *  2. Place probe block under the bit (tip less than 1 in / 25.4 mm above it).
 *  3. Probe: runs the controller's Z probe G-code and waits for it to finish.
 *  4. Done: reminder to put the probe away.
 * Cancelling during the probe stops the machine.
 */
@Composable
fun ProbeDialog(vm: AppModel, onClose: () -> Unit) {
    val cnc = vm.cnc
    val probe by cnc.probe.collectAsState()
    val state by cnc.state.collectAsState()
    var step by remember { mutableStateOf(if (probe.prompts) ProbeStep.CheckProbe else ProbeStep.PlaceProbeBlock) }
    var failure by remember { mutableStateOf("") }
    val metric = state.metric

    // Step 1: wait for the probe input to close.
    LaunchedEffect(step) {
        if (step == ProbeStep.CheckProbe) {
            cnc.state.first { it.probeContact }
            step = ProbeStep.PlaceProbeBlock
        }
    }

    // Step 3: run the probe and wait for the cycle to leave idle and come back.
    LaunchedEffect(step) {
        if (step != ProbeStep.Probe) return@LaunchedEffect
        val startLog = cnc.log.value.seq
        if (!cnc.sendGcode(cnc.probeGcode(probe))) {
            failure = "Not connected to the controller."; step = ProbeStep.Failed; return@LaunchedEffect
        }
        cnc.state.first { it.cycle != "idle" || it.estopped }
        val end = cnc.state.first { it.cycle == "idle" || it.estopped }
        val log = cnc.log.value
        when {
            end.estopped -> { failure = "Emergency Stop!"; step = ProbeStep.Failed }
            log.seq > startLog && log.msg == "Switch not found" -> {
                failure = "Could not find the probe block during probing!"; step = ProbeStep.Failed
            }
            else -> step = ProbeStep.Done
        }
    }

    fun cancel() {
        if (step == ProbeStep.Probe) vm.run { stop() }
        onClose()
    }

    AlertDialog(
        onDismissRequest = {}, // only the buttons close it
        title = { Text("Probe Z — ${step.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (step) {
                    ProbeStep.CheckProbe -> {
                        Text("Attach the probe magnet to the collet, then touch the probe block to the bit.")
                        Text(
                            if (state.probeContact) "Contact detected ✓" else "Waiting for contact…",
                            fontWeight = FontWeight.SemiBold,
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    ProbeStep.PlaceProbeBlock -> {
                        Text("Place the probe block flat under the bit.")
                        Text("Make sure the tip of the bit is less than ${if (metric) "25.4 mm" else "1 in"} above the probe block.")
                        Text("Plate thickness: ${"%.2f".format(probe.plateThicknessMm)} mm", style = MaterialTheme.typography.bodySmall)
                    }
                    ProbeStep.Probe -> {
                        Text("Watch your hands!", color = EstopRed, fontWeight = FontWeight.Bold)
                        Text("Probing Z…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    ProbeStep.Done -> {
                        Text("Probing complete", fontWeight = FontWeight.Bold)
                        Text("Don't forget to put away the probe!")
                    }
                    ProbeStep.Failed -> Text(failure, color = EstopRed, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            when (step) {
                ProbeStep.CheckProbe -> Button(onClick = {}, enabled = false) { Text("Next") }
                ProbeStep.PlaceProbeBlock -> Button(onClick = { step = ProbeStep.Probe }) { Text("Next") }
                ProbeStep.Probe -> Button(onClick = {}, enabled = false) { Text("Next") }
                ProbeStep.Done, ProbeStep.Failed -> Button(onClick = onClose) { Text("Done") }
            }
        },
        dismissButton = {
            if (step != ProbeStep.Done && step != ProbeStep.Failed) {
                TextButton(onClick = ::cancel) { Text(if (step == ProbeStep.Probe) "Cancel (stop)" else "Cancel", color = Color.Unspecified) }
            }
        },
    )
}
