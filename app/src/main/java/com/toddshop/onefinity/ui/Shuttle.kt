package com.toddshop.onefinity.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.toddshop.onefinity.MainViewModel
import com.toddshop.onefinity.cnc.MotorAxes
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Shuttle jogging with two on-screen sticks: XY on the left, Z on the right.
 * [maxSpeedMmPerSec] is the speed at full stick deflection. Stick travel is squared for finer control near center.
 * While a stick is held the current velocity is re-sent every 150 ms; letting go (or leaving the screen) sends a stop.
 */
@Composable
fun ShuttlePad(vm: MainViewModel, axes: MotorAxes, maxSpeedMmPerSec: Double, enabled: Boolean, stickSize: Dp = 170.dp) {
    var sx by remember { mutableFloatStateOf(0f) }
    var sy by remember { mutableFloatStateOf(0f) }
    var sz by remember { mutableFloatStateOf(0f) }
    val speed by rememberUpdatedState(maxSpeedMmPerSec)
    val isEnabled by rememberUpdatedState(enabled)

    fun frac(stick: Float, axis: Char): Double {
        // Gentle curve (|x|^1.3): responsive, still a little finer near center.
        val d = if (abs(stick) < 0.08f) 0.0 else Math.copySign(Math.pow(abs(stick).toDouble(), 1.3), stick.toDouble())
        val vmax = axes.maxVelocityMmPerSec[axis] ?: 100.0
        return (d * speed / vmax).coerceIn(-1.0, 1.0)
    }

    LaunchedEffect(Unit) {
        var lastNonZero = false
        while (true) {
            val x = frac(sx, 'x'); val y = frac(sy, 'y'); val z = frac(sz, 'z')
            val moving = isEnabled && (x != 0.0 || y != 0.0 || z != 0.0)
            if (moving) {
                vm.cnc.jogVelocity(x, y, z)
                lastNonZero = true
            } else if (lastNonZero) {
                vm.cnc.jogVelocity(0.0, 0.0, 0.0)
                lastNonZero = false
            }
            delay(150)
        }
    }

    // Always stop when leaving the screen or the app goes to the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) { sx = 0f; sy = 0f; sz = 0f; vm.cnc.stopJogNow() }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); vm.cnc.stopJogNow() }
    }

    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Stick(stickSize, enabled, vertical = false) { x, y -> sx = x; sy = y }
                Text("X / Y", style = MaterialTheme.typography.labelLarge)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Stick(stickSize, enabled, vertical = true) { _, y -> sz = y }
                Text("Z", style = MaterialTheme.typography.labelLarge)
            }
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
        if (vertical) {
            drawRoundRect(track, topLeft = Offset(cx - 22.dp.toPx(), cy - radius - 22.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(44.dp.toPx(), 2 * radius + 44.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()))
        } else {
            drawCircle(track, radius + 22.dp.toPx(), Offset(cx, cy))
            drawCircle(outline, radius * 0.08f, Offset(cx, cy), style = Stroke(2f))
        }
        drawCircle(knobColor, 22.dp.toPx(), Offset(cx + kx * radius, cy - ky * radius))
    }
}
