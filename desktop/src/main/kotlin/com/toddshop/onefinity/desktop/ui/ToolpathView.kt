package com.toddshop.onefinity.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.cnc.MachineState
import com.toddshop.onefinity.desktop.AppModel
import com.toddshop.onefinity.toolpath.Toolpath
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import java.text.NumberFormat
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private const val FOV_DEG = 40.0
private const val CUT_BUCKETS = 16
private const val RAPID = CUT_BUCKETS

/** Orbit camera around [target]; angles in degrees, Z up. */
private data class Orbit(val yaw: Float = -60f, val pitch: Float = 35f, val distance: Float = 500f, val target: FloatArray = FloatArray(3)) {
    fun eye(): FloatArray {
        val p = Math.toRadians(pitch.toDouble()); val y = Math.toRadians(yaw.toDouble())
        return floatArrayOf(
            target[0] + (distance * cos(p) * cos(y)).toFloat(),
            target[1] + (distance * cos(p) * sin(y)).toFloat(),
            target[2] + (distance * sin(p)).toFloat(),
        )
    }

    /** right, up, forward unit vectors. */
    fun basis(): Triple<FloatArray, FloatArray, FloatArray> {
        val e = eye()
        val f = norm(floatArrayOf(target[0] - e[0], target[1] - e[1], target[2] - e[2]))
        val r = norm(cross(f, floatArrayOf(0f, 0f, 1f)))
        val u = cross(r, f)
        return Triple(r, u, f)
    }

    companion object {
        fun fit(tp: Toolpath, yaw: Float = -60f, pitch: Float = 35f): Orbit {
            val c = FloatArray(3) { (tp.min[it] + tp.max[it]) / 2f }
            var r = 0f
            for (i in 0..2) { val d = (tp.max[i] - tp.min[i]) / 2f; r += d * d }
            r = max(sqrt(r), 5f)
            return Orbit(yaw, pitch, r / sin(Math.toRadians(FOV_DEG / 2)).toFloat() * 1.05f, c)
        }
        private fun cross(a: FloatArray, b: FloatArray) =
            floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        private fun norm(v: FloatArray): FloatArray {
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).takeIf { it > 1e-9f } ?: 1f
            return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }
    }
}

/** Per-toolpath precomputation: colour bucket of each segment (by its end vertex) and scratch buffers. */
private class PathGeometry(val tp: Toolpath) {
    val n = tp.vertexCount
    val bucket = ByteArray(n)
    val counts = IntArray(CUT_BUCKETS + 1)
    val sx = FloatArray(n)
    val sy = FloatArray(n)
    val lines: Array<FloatArray>
    val fill = IntArray(CUT_BUCKETS + 1)

    init {
        for (i in 0 until n) {
            val s = tp.speeds[i]
            val b = if (s.isNaN()) RAPID else ((s / tp.maxSpeed).coerceIn(0f, 1f) * (CUT_BUCKETS - 1) + 0.5f).toInt()
            bucket[i] = b.toByte()
            if (i > 0) counts[b]++
        }
        lines = Array(CUT_BUCKETS + 1) { FloatArray(counts[it] * 4) }
    }

    companion object {
        fun color(b: Int): Color =
            if (b == RAPID) Color(0xFFE63C3C)
            else {
                // Slow = blue, fast = green, as in the controller's web view (brightened for a dark background).
                val k = b / (CUT_BUCKETS - 1f)
                Color(red = 40 * (1 - k) / 255f, green = (90 + 165 * k) / 255f, blue = (255 * (1 - k) + 60 * k) / 255f)
            }
    }
}

/**
 * 3D toolpath view for the left panel, from the controller's own simulation (read-only).
 * Left-drag rotates, right-drag pans, the wheel zooms.
 */
@Composable
fun ToolpathView(vm: AppModel, state: MachineState, connected: Boolean, modifier: Modifier = Modifier) {
    val file = vm.previewFile ?: state.selectedFile
    val metric = state.metric
    var toolpath by remember(file) { mutableStateOf<Toolpath?>(null) }
    var geometry by remember(file) { mutableStateOf<PathGeometry?>(null) }
    var progress by remember(file) { mutableFloatStateOf(0f) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    var attempt by remember(file) { mutableIntStateOf(0) }
    var cam by remember(file) { mutableStateOf(Orbit()) }
    var showRapids by remember { mutableStateOf(true) }
    var confirmLoad by remember { mutableStateOf(false) }

    LaunchedEffect(file, attempt, connected) {
        if (file.isEmpty() || !connected) return@LaunchedEffect
        error = null
        try {
            val tp = vm.cnc.loadToolpath(file) { progress = it }
            geometry = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { PathGeometry(tp) }
            cam = Orbit.fit(tp)
            toolpath = tp
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }

    Column(modifier.background(Color(0xFF12141A))) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            val geo = geometry
            if (geo != null) {
                val wx = state.workPositionMm('x').toFloat()
                val wy = state.workPositionMm('y').toFloat()
                val wz = state.workPositionMm('z').toFloat()
                Canvas(
                    Modifier.fillMaxSize().pointerInput(file) {
                        awaitPointerEventScope {
                            var last: Offset? = null
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.first()
                                when (ev.type) {
                                    PointerEventType.Scroll -> {
                                        val f = if (ch.scrollDelta.y > 0) 1.15f else 1f / 1.15f
                                        cam = cam.copy(distance = (cam.distance * f).coerceIn(1f, 50000f))
                                        ch.consume()
                                    }
                                    PointerEventType.Press -> last = ch.position
                                    PointerEventType.Release -> last = null
                                    PointerEventType.Move -> {
                                        val l = last
                                        if (l != null) {
                                            val d = ch.position - l
                                            last = ch.position
                                            if (ev.buttons.isSecondaryPressed) {
                                                val upp = (2f * cam.distance * tan(Math.toRadians(FOV_DEG / 2)).toFloat()) / size.height
                                                val (r, u, _) = cam.basis()
                                                cam = cam.copy(target = FloatArray(3) { cam.target[it] - r[it] * d.x * upp + u[it] * d.y * upp })
                                            } else if (ev.buttons.isPrimaryPressed) {
                                                cam = cam.copy(
                                                    yaw = cam.yaw - d.x * 0.35f,
                                                    pitch = (cam.pitch + d.y * 0.35f).coerceIn(-89.9f, 89.9f),
                                                )
                                            }
                                            ch.consume()
                                        }
                                    }
                                    else -> {}
                                }
                            }
                        }
                    }
                ) {
                    val c = cam
                    val (r, u, f) = c.basis()
                    val e = c.eye()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val focal = (size.height / 2f) / tan(Math.toRadians(FOV_DEG / 2)).toFloat()
                    val near = c.distance * 0.01f

                    // Project a world point; returns false if behind the camera.
                    val out = FloatArray(2)
                    fun project(x: Float, y: Float, z: Float): Boolean {
                        val vx = x - e[0]; val vy = y - e[1]; val vz = z - e[2]
                        val zc = vx * f[0] + vy * f[1] + vz * f[2]
                        if (zc < near) return false
                        out[0] = cx + focal * (vx * r[0] + vy * r[1] + vz * r[2]) / zc
                        out[1] = cy - focal * (vx * u[0] + vy * u[1] + vz * u[2]) / zc
                        return true
                    }

                    val tp = geo.tp
                    val pos = tp.positions
                    for (i in 0 until geo.n) {
                        if (project(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])) { geo.sx[i] = out[0]; geo.sy[i] = out[1] }
                        else { geo.sx[i] = Float.NaN; geo.sy[i] = Float.NaN }
                    }
                    java.util.Arrays.fill(geo.fill, 0)
                    for (i in 1 until geo.n) {
                        val b = geo.bucket[i].toInt()
                        if (b == RAPID && !showRapids) continue
                        val x0 = geo.sx[i - 1]; val x1 = geo.sx[i]
                        if (x0.isNaN() || x1.isNaN()) continue
                        val arr = geo.lines[b]; var k = geo.fill[b]
                        arr[k++] = x0; arr[k++] = geo.sy[i - 1]; arr[k++] = x1; arr[k++] = geo.sy[i]
                        geo.fill[b] = k
                    }

                    drawIntoCanvas { canvas ->
                        val nc = canvas.nativeCanvas
                        val paint = Paint().apply { isAntiAlias = true; strokeWidth = 1.3f; mode = PaintMode.STROKE }
                        // Bounding box and axes first.
                        val lo = tp.min; val hi = tp.max
                        val corners = Array(8) { i ->
                            floatArrayOf(if (i and 1 == 0) lo[0] else hi[0], if (i and 2 == 0) lo[1] else hi[1], if (i and 4 == 0) lo[2] else hi[2])
                        }
                        fun seg(a: FloatArray, b: FloatArray, color: Color) {
                            if (!project(a[0], a[1], a[2])) return
                            val ax = out[0]; val ay = out[1]
                            if (!project(b[0], b[1], b[2])) return
                            paint.color = color.toArgb()
                            nc.drawLine(ax, ay, out[0], out[1], paint)
                        }
                        val edges = listOf(0 to 1, 2 to 3, 4 to 5, 6 to 7, 0 to 2, 1 to 3, 4 to 6, 5 to 7, 0 to 4, 1 to 5, 2 to 6, 3 to 7)
                        for ((a, b) in edges) seg(corners[a], corners[b], Color(0xFF5A5F6E))
                        val axisLen = max(max(hi[0] - lo[0], hi[1] - lo[1]), 10f) * 0.15f
                        val o = floatArrayOf(0f, 0f, 0f)
                        seg(o, floatArrayOf(axisLen, 0f, 0f), Color(0xFFFF5050))
                        seg(o, floatArrayOf(0f, axisLen, 0f), Color(0xFF50E650))
                        seg(o, floatArrayOf(0f, 0f, axisLen), Color(0xFF5A8CFF))

                        for (b in 0..CUT_BUCKETS) {
                            val k = geo.fill[b]
                            if (k == 0) continue
                            paint.color = PathGeometry.color(b).toArgb()
                            val arr = geo.lines[b]
                            nc.drawLines(if (k == arr.size) arr else arr.copyOf(k), paint)
                        }
                        paint.close()
                    }
                    // Current tool position.
                    if (project(wx, wy, wz)) {
                        drawCircle(Color(0xFFFF8A1F), 6.dp.toPx(), Offset(out[0], out[1]))
                    }
                }
                Legend(Modifier.align(Alignment.BottomStart).padding(8.dp))
            } else {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val err = error
                    when {
                        file.isEmpty() -> Text("No file loaded. Pick one in Files to preview it.", color = Color.White)
                        !connected -> Text("Waiting for the controller…", color = Color.White)
                        err != null -> {
                            Text("Couldn't load the toolpath: $err", color = Color.White)
                            Spacer(Modifier.size(8.dp))
                            Button(onClick = { attempt++ }) { Text("Try again") }
                        }
                        else -> {
                            CircularProgressIndicator()
                            Spacer(Modifier.size(8.dp))
                            Text(
                                if (progress > 0f) "Controller is computing the toolpath… ${(progress * 100).toInt()}%" else "Loading toolpath…",
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }

        // Info and view controls.
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val tp = toolpath
            Column(Modifier.weight(1f)) {
                Text(
                    (if (vm.previewFile != null && vm.previewFile != state.selectedFile) "Preview: " else "Loaded: ") + file.ifEmpty { "none" },
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (tp != null) {
                    val unit = MachineState.unitLabel(metric)
                    fun len(mm: Float) = if (metric) "%.1f".format(mm) else "%.2f".format(mm / 25.4f)
                    val parts = buildList {
                        add("Size ${len(tp.max[0] - tp.min[0])} × ${len(tp.max[1] - tp.min[1])} × ${len(tp.max[2] - tp.min[2])} $unit")
                        tp.timeSeconds?.let { add("Run time ${formatDuration(it)}") }
                        tp.lines?.let { add("${NumberFormat.getIntegerInstance().format(it)} lines") }
                    }
                    Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall)
                }
            }
            OutlinedButton(onClick = { tp?.let { cam = Orbit.fit(it, -90f, 89.9f) } }, enabled = tp != null) { Text("Top") }
            OutlinedButton(onClick = { tp?.let { cam = Orbit.fit(it, -90f, 0f) } }, enabled = tp != null) { Text("Front") }
            OutlinedButton(onClick = { tp?.let { cam = Orbit.fit(it) } }, enabled = tp != null) { Text("3D") }
            FilterChip(selected = showRapids, onClick = { showRapids = !showRapids }, label = { Text("Rapids") })
            val previewing = vm.previewFile
            if (previewing != null && previewing != state.selectedFile) {
                Button(onClick = { confirmLoad = true }, enabled = connected && state.isReady) { Text("Load this file") }
                OutlinedButton(onClick = { vm.previewFile = null }) { Text("Show loaded file") }
            }
        }
    }

    if (confirmLoad) {
        val name = vm.previewFile ?: ""
        ConfirmDialog(
            "Load file?", "Make \"$name\" the active program? It won't start until you press Start.", "Load",
            onConfirm = { vm.run { selectFile(name) }; vm.previewFile = null }, onDismiss = { confirmLoad = false },
        )
    }
}

@Composable
private fun Legend(modifier: Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendItem(PathGeometry.color(0), "Slow")
        LegendItem(PathGeometry.color(CUT_BUCKETS - 1), "Fast")
        LegendItem(PathGeometry.color(RAPID), "Rapid")
        LegendItem(Color(0xFFFF8A1F), "Tool")
        Text("Drag: rotate · Right-drag: pan · Wheel: zoom", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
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
