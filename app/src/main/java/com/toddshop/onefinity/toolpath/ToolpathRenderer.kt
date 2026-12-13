package com.toddshop.onefinity.toolpath

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Orbit camera around [target]; angles in degrees, Z is up. */
data class OrbitCamera(
    val yaw: Float = -60f,
    val pitch: Float = 35f,
    val distance: Float = 500f,
    val target: FloatArray = floatArrayOf(0f, 0f, 0f),
) {
    fun eye(): FloatArray {
        val p = Math.toRadians(pitch.toDouble())
        val y = Math.toRadians(yaw.toDouble())
        return floatArrayOf(
            target[0] + (distance * cos(p) * cos(y)).toFloat(),
            target[1] + (distance * cos(p) * sin(y)).toFloat(),
            target[2] + (distance * sin(p)).toFloat(),
        )
    }

    /** Camera right and up unit vectors in world space, for panning. */
    fun basis(): Pair<FloatArray, FloatArray> {
        val e = eye()
        val f = normalize(floatArrayOf(target[0] - e[0], target[1] - e[1], target[2] - e[2]))
        val r = normalize(cross(f, floatArrayOf(0f, 0f, 1f)))
        val u = cross(r, f)
        return r to u
    }

    companion object {
        const val FOV_DEG = 40f

        fun fit(tp: Toolpath, yaw: Float = -60f, pitch: Float = 35f): OrbitCamera {
            val c = FloatArray(3) { (tp.min[it] + tp.max[it]) / 2f }
            var r = 0f
            for (i in 0..2) { val d = (tp.max[i] - tp.min[i]) / 2f; r += d * d }
            r = max(sqrt(r), 5f)
            val dist = r / sin(Math.toRadians(FOV_DEG / 2.0)).toFloat() * 1.05f
            return OrbitCamera(yaw, pitch, dist, c)
        }

        private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
            a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0],
        )

        private fun normalize(v: FloatArray): FloatArray {
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).takeIf { it > 1e-9f } ?: 1f
            return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }
    }
}

/**
 * Draws the toolpath as one GL line strip coloured by feed (dark blue = slow, green = fast,
 * red = rapid), plus the job's bounding box and XYZ axes at the work origin.
 */
class ToolpathRenderer : GLSurfaceView.Renderer {
    @Volatile var camera = OrbitCamera()
    @Volatile var showRapids = true
    @Volatile private var toolpath: Toolpath? = null
    @Volatile private var needsUpload = false

    var viewHeightPx = 1; private set

    private var program = 0
    private var uMvp = 0
    private var uShowRapids = 0
    private val vbo = IntArray(4) // path pos, path color, overlay pos, overlay color
    private var pathCount = 0
    private var overlayCount = 0
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)
    private var aspect = 1f

    fun setToolpath(tp: Toolpath) {
        toolpath = tp
        needsUpload = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.07f, 0.08f, 0.10f, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        program = buildProgram()
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uShowRapids = GLES30.glGetUniformLocation(program, "uShowRapids")
        GLES30.glGenBuffers(4, vbo, 0)
        needsUpload = toolpath != null
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        aspect = width.toFloat() / max(height, 1)
        viewHeightPx = max(height, 1)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (needsUpload) {
            needsUpload = false
            toolpath?.let { upload(it) }
        }
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (pathCount == 0 && overlayCount == 0) return

        val cam = camera
        val e = cam.eye()
        Matrix.setLookAtM(view, 0, e[0], e[1], e[2], cam.target[0], cam.target[1], cam.target[2], 0f, 0f, 1f)
        Matrix.perspectiveM(proj, 0, OrbitCamera.FOV_DEG, aspect, cam.distance * 0.01f, cam.distance * 20f)
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)

        GLES30.glUniform1f(uShowRapids, 1f)
        GLES30.glLineWidth(1f)
        draw(vbo[2], vbo[3], GLES30.GL_LINES, overlayCount)

        GLES30.glUniform1f(uShowRapids, if (showRapids) 1f else 0f)
        GLES30.glLineWidth(1.5f)
        draw(vbo[0], vbo[1], GLES30.GL_LINE_STRIP, pathCount)
    }

    private fun draw(posBuf: Int, colBuf: Int, mode: Int, count: Int) {
        if (count == 0) return
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, posBuf)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, colBuf)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_UNSIGNED_BYTE, true, 0, 0)
        GLES30.glDrawArrays(mode, 0, count)
    }

    private fun upload(tp: Toolpath) {
        val n = tp.vertexCount
        // Path
        val pos = floatBuffer(n * 3).apply { put(tp.positions, 0, n * 3); position(0) }
        val col = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until n) {
            val s = tp.speeds[i]
            if (s.isNaN()) {
                col.put(230.toByte()).put(60.toByte()).put(60.toByte()).put(255.toByte())
            } else {
                val k = (s / tp.maxSpeed).coerceIn(0f, 1f)
                // Slow = blue, fast = green (as in the controller's web view, brightened for a dark background).
                col.put((40 * (1 - k)).toInt().toByte())
                    .put((90 + 165 * k).toInt().toByte())
                    .put((255 * (1 - k) + 60 * k).toInt().toByte())
                    .put(0)
            }
        }
        col.position(0)
        bufferData(vbo[0], pos, n * 12)
        bufferData(vbo[1], col, n * 4)
        pathCount = n

        // Overlay: bounding box (12 edges) + axes at origin.
        val lo = tp.min; val hi = tp.max
        val corners = Array(8) { i ->
            floatArrayOf(if (i and 1 == 0) lo[0] else hi[0], if (i and 2 == 0) lo[1] else hi[1], if (i and 4 == 0) lo[2] else hi[2])
        }
        val edges = listOf(0 to 1, 2 to 3, 4 to 5, 6 to 7, 0 to 2, 1 to 3, 4 to 6, 5 to 7, 0 to 4, 1 to 5, 2 to 6, 3 to 7)
        val axisLen = max(max(hi[0] - lo[0], hi[1] - lo[1]), 10f) * 0.15f
        val oPos = ArrayList<Float>()
        val oCol = ArrayList<Byte>()
        fun line(a: FloatArray, b: FloatArray, r: Int, g: Int, bl: Int) {
            oPos.addAll(a.toList()); oPos.addAll(b.toList())
            repeat(2) { oCol.add(r.toByte()); oCol.add(g.toByte()); oCol.add(bl.toByte()); oCol.add(0) }
        }
        for ((a, b) in edges) line(corners[a], corners[b], 90, 95, 110)
        val o = floatArrayOf(0f, 0f, 0f)
        line(o, floatArrayOf(axisLen, 0f, 0f), 255, 80, 80)
        line(o, floatArrayOf(0f, axisLen, 0f), 80, 230, 80)
        line(o, floatArrayOf(0f, 0f, axisLen), 90, 140, 255)
        val ob = floatBuffer(oPos.size).apply { put(oPos.toFloatArray()); position(0) }
        val oc = ByteBuffer.allocateDirect(oCol.size).order(ByteOrder.nativeOrder()).apply { put(oCol.toByteArray()); position(0) }
        bufferData(vbo[2], ob, oPos.size * 4)
        bufferData(vbo[3], oc, oCol.size)
        overlayCount = oPos.size / 3
    }

    private fun floatBuffer(n: Int) =
        ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun bufferData(id: Int, data: java.nio.Buffer, bytes: Int) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, bytes, data, GLES30.GL_STATIC_DRAW)
    }

    private fun buildProgram(): Int {
        val vs = """
            #version 300 es
            uniform mat4 uMvp;
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec4 aColor;
            flat out vec4 vColor;
            void main() { gl_Position = uMvp * vec4(aPos, 1.0); vColor = aColor; }
        """.trimIndent()
        // Flat shading takes the colour of a segment's end vertex, i.e. the move that produced it.
        val fs = """
            #version 300 es
            precision mediump float;
            uniform float uShowRapids;
            flat in vec4 vColor;
            out vec4 outColor;
            void main() {
                if (vColor.a > 0.5 && uShowRapids < 0.5) discard;
                outColor = vec4(vColor.rgb, 1.0);
            }
        """.trimIndent()
        fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Log.e("OnefinityToolpath", "shader: " + GLES30.glGetShaderInfoLog(s))
            return s
        }
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.e("OnefinityToolpath", "link: " + GLES30.glGetProgramInfoLog(p))
        return p
    }

    /** World units per screen pixel at the orbit target, for panning. */
    fun unitsPerPixel(cam: OrbitCamera): Float =
        2f * cam.distance * tan(Math.toRadians(OrbitCamera.FOV_DEG / 2.0)).toFloat() / viewHeightPx
}
