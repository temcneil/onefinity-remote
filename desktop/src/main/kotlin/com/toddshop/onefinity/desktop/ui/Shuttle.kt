package com.toddshop.onefinity.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.desktop.AppModel
import kotlin.math.hypot

/**
 * Two spring-back sticks: XY on the left, Z on the right. Dragging a stick with the mouse sets the jog velocity;
 * letting go stops. The velocity loop itself lives in [AppModel] so keyboard jogging shares it.
 */
@Composable
fun ShuttlePad(vm: AppModel, enabled: Boolean, stickSize: Dp) {
    DisposableEffect(Unit) { onDispose { vm.releaseAllJog() } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Stick(stickSize, enabled, vertical = false) { x, y -> vm.stickX = x; vm.stickY = y }
            Text("X / Y", style = MaterialTheme.typography.labelLarge)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Stick(stickSize, enabled, vertical = true) { _, y -> vm.stickZ = y }
            Text("Z", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A spring-back analog stick. Reports x right-positive and y up-positive, each -1..1. */
@Composable
private fun Stick(size: Dp, enabled: Boolean, vertical: Boolean, onMove: (Float, Float) -> Unit) {
    var kx by remember { mutableFloatStateOf(0f) }
    var ky by remember { mutableFloatStateOf(0f) }
    val track = MaterialTheme.colorScheme.surfaceVariant
    val knobColor = if (enabled) MaterialTheme.colorScheme.primary else Color.Gray
    val outline = MaterialTheme.colorScheme.outline

    Canvas(
        Modifier.size(if (vertical) size * 0.45f else size, size).pointerInput(enabled, vertical) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val radius = if (vertical) cy * 0.8f else minOf(cx, cy) * 0.8f
                fun update(p: Offset) {
                    var dx = if (vertical) 0f else (p.x - cx)
                    var dy = p.y - cy
                    val len = hypot(dx, dy)
                    if (len > radius) { dx = dx / len * radius; dy = dy / len * radius }
                    kx = dx / radius; ky = -dy / radius
                    onMove(kx, ky)
                }
                update(down.position)
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    if (c.positionChange() != Offset.Zero) update(c.position)
                    c.consume()
                }
                kx = 0f; ky = 0f
                onMove(0f, 0f)
            }
        }
    ) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val radius = if (vertical) cy * 0.8f else minOf(cx, cy) * 0.8f
        val knob = minOf(26.dp.toPx(), radius * 0.3f)
        if (vertical) {
            drawRoundRect(
                track, topLeft = Offset(cx - knob, cy - radius - knob),
                size = Size(2 * knob, 2 * radius + 2 * knob), cornerRadius = CornerRadius(knob),
            )
        } else {
            drawCircle(track, radius + knob, Offset(cx, cy))
            drawCircle(outline, radius * 0.08f, Offset(cx, cy), style = Stroke(2f))
        }
        drawCircle(knobColor, knob, Offset(cx + kx * radius, cy - ky * radius))
    }
}
