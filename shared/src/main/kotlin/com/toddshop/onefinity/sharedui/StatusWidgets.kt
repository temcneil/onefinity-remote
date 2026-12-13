package com.toddshop.onefinity.sharedui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.toddshop.onefinity.cnc.AxisHoming
import com.toddshop.onefinity.cnc.AxisStatus
import com.toddshop.onefinity.cnc.MachineState
import com.toddshop.onefinity.cnc.ToolTable

private val Green = Color(0xFF2E7D32)
private val Gray = Color(0xFF616161)
private val Red = Color(0xFFC62828)

@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.background(color, RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/**
 * Homing badge (green HOMED, gray UNHOMED, red FAULT) plus a red OVER / UNDER / NO FIT badge when the loaded
 * program would run past this axis's travel limits.
 */
@Composable
fun AxisBadges(status: AxisStatus, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(
            status.homing.label,
            when (status.homing) { AxisHoming.Homed -> Green; AxisHoming.Unhomed -> Gray; AxisHoming.Fault -> Red },
        )
        if (status.fitProblem) Badge(status.fit.label, Red)
    }
}

/** "Tool: …" line for the loaded program, following tool changes as the program runs. */
@Composable
fun ToolLine(state: MachineState, tools: ToolTable?, modifier: Modifier = Modifier) {
    val t = tools?.current(if (state.isRunning || state.isHolding) state.line else 0, state.tool) ?: return
    Text(
        "Tool: ${t.name}" + if (t.fromFile) "  (from file name)" else "",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

/**
 * Pops up when the program stops for the operator: a G-code (MSG, …) or tool-change prompt, or an M0/M1 pause.
 * Continue resumes the program (the router will move) and acknowledges the message; Stop ends the program.
 * "Not now" hides the dialog until the next pause.
 */
@Composable
fun OperatorPauseDialog(state: MachineState, onContinue: (messageId: Int?) -> Unit, onStop: (messageId: Int?) -> Unit) {
    val text = state.operatorPause
    val msgId = state.messages.lastOrNull()?.id
    val key = "$text#$msgId"
    var dismissedKey by remember { mutableStateOf<String?>(null) }
    if (text == null || dismissedKey == key) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Program paused") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text, style = MaterialTheme.typography.titleMedium)
                Text("Continue resumes the program, so the router will move.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { dismissedKey = key; onContinue(msgId) }) { Text("Continue") } },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { dismissedKey = key }) { Text("Not now") }
                OutlinedButton(onClick = { dismissedKey = key; onStop(msgId) }) { Text("Stop program") }
            }
        },
    )
}
