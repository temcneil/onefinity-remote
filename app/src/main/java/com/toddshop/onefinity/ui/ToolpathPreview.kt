package com.toddshop.onefinity.ui

import android.opengl.GLSurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.toddshop.onefinity.MainViewModel
import com.toddshop.onefinity.cnc.MachineState
import com.toddshop.onefinity.toolpath.OrbitCamera
import com.toddshop.onefinity.toolpath.Toolpath
import com.toddshop.onefinity.toolpath.ToolpathRenderer
import java.text.NumberFormat

/**
 * Full-screen 3D preview of a file's toolpath, using the controller's own simulation.
 * Viewing never moves the machine; "Load this file" only selects it (with a confirm).
 */
@Composable
fun ToolpathPreview(
    vm: MainViewModel,
    file: String,
    state: MachineState,
    canLoad: Boolean,
    onDismiss: () -> Unit,
) {
    val metric = state.metric
    var toolpath by remember(file) { mutableStateOf<Toolpath?>(null) }
    var progress by remember(file) { mutableFloatStateOf(0f) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    var attempt by remember(file) { mutableIntStateOf(0) }
    var cam by remember(file) { mutableStateOf(OrbitCamera()) }
    var showRapids by remember { mutableStateOf(true) }
    var confirmLoad by remember { mutableStateOf(false) }
    val renderer = remember(file) { ToolpathRenderer() }

    LaunchedEffect(file, attempt) {
        error = null
        try {
            val tp = vm.cnc.loadToolpath(file) { progress = it }
            renderer.setToolpath(tp)
            cam = OrbitCamera.fit(tp)
            toolpath = tp
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(file, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Close") }
                }

                Box(Modifier.fillMaxWidth().weight(1f)) {
                    AndroidView(
                        factory = { ctx ->
                            GLSurfaceView(ctx).apply {
                                setEGLContextClientVersion(3)
                                setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                                setRenderer(renderer)
                                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                            }
                        },
                        update = { view ->
                            renderer.camera = cam
                            renderer.showRapids = showRapids
                            toolpath // read so a new path triggers a redraw
                            view.requestRender()
                        },
                        onRelease = { it.onPause() },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Gesture layer: one finger orbits, two fingers pinch-zoom and pan.
                    Box(
                        Modifier.fillMaxSize().pointerInput(file) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val down = event.changes.filter { it.pressed }
                                    if (down.size == 1) {
                                        val d = down[0].positionChange()
                                        cam = cam.copy(
                                            yaw = cam.yaw - d.x * 0.35f,
                                            pitch = (cam.pitch + d.y * 0.35f).coerceIn(-89.9f, 89.9f),
                                        )
                                    } else if (down.size >= 2) {
                                        val zoom = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        val upp = renderer.unitsPerPixel(cam)
                                        val (r, u) = cam.basis()
                                        val t = FloatArray(3) { cam.target[it] - r[it] * pan.x * upp + u[it] * pan.y * upp }
                                        cam = cam.copy(
                                            distance = (cam.distance / zoom.coerceIn(0.5f, 2f)).coerceIn(1f, 20000f),
                                            target = t,
                                        )
                                    }
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    )

                    if (toolpath == null) {
                        Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            val err = error
                            if (err != null) {
                                Text("Couldn't load the toolpath: $err", color = Color.White)
                                Spacer(Modifier.size(8.dp))
                                Button(onClick = { attempt++ }) { Text("Try again") }
                            } else {
                                CircularProgressIndicator()
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    if (progress > 0f) "Controller is computing the toolpath… ${(progress * 100).toInt()}%"
                                    else "Loading toolpath…",
                                    color = Color.White,
                                )
                            }
                        }
                    } else {
                        Legend(Modifier.align(Alignment.BottomStart).padding(8.dp))
                    }
                }

                toolpath?.let { tp ->
                    val u = MachineState.unitLabel(metric)
                    fun len(mm: Float) = if (metric) "%.1f".format(mm) else "%.2f".format(mm / 25.4f)
                    val size = "${len(tp.max[0] - tp.min[0])} × ${len(tp.max[1] - tp.min[1])} × ${len(tp.max[2] - tp.min[2])} $u"
                    val parts = buildList {
                        add("Size $size")
                        tp.timeSeconds?.let { add("Run time ${formatDuration(it)}") }
                        tp.lines?.let { add("${NumberFormat.getIntegerInstance().format(it)} lines") }
                    }
                    Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val tp = toolpath
                    OutlinedButton(onClick = { tp?.let { cam = OrbitCamera.fit(it, -90f, 89.9f) } }, enabled = tp != null) { Text("Top") }
                    OutlinedButton(onClick = { tp?.let { cam = OrbitCamera.fit(it, -90f, 0f) } }, enabled = tp != null) { Text("Front") }
                    OutlinedButton(onClick = { tp?.let { cam = OrbitCamera.fit(it) } }, enabled = tp != null) { Text("3D") }
                    Spacer(Modifier.weight(1f))
                    FilterChip(selected = showRapids, onClick = { showRapids = !showRapids }, label = { Text("Rapids") })
                }

                if (file != state.selectedFile) {
                    Button(onClick = { confirmLoad = true }, enabled = canLoad, modifier = Modifier.fillMaxWidth()) {
                        Text(if (canLoad) "Load this file" else "Load this file (machine must be READY)")
                    }
                } else {
                    Text("This file is loaded.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (confirmLoad) {
            ConfirmDialog("Load file?", "Make \"$file\" the active program? It won't start until you press Start.", "Load",
                onConfirm = { vm.run { selectFile(file) } }, onDismiss = { confirmLoad = false })
        }
    }
}

@Composable
private fun Legend(modifier: Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendItem(Color(0xFF2873FF), "Slow")
        LegendItem(Color(0xFF00FF3C), "Fast")
        LegendItem(Color(0xFFE63C3C), "Rapid")
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(4.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
