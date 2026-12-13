package com.toddshop.onefinity.toolpath

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A program's toolpath as simulated by the controller.
 * [positions] holds x,y,z triples in mm (work coordinates); [speeds] holds one feed per vertex
 * in mm/min, NaN for rapid moves. Consecutive vertices form one continuous line strip.
 */
class Toolpath(
    val file: String,
    val positions: FloatArray,
    val speeds: FloatArray,
    val maxSpeed: Float,
    val min: FloatArray,
    val max: FloatArray,
    val timeSeconds: Double?,
    val lines: Int?,
) {
    val vertexCount: Int get() = minOf(positions.size / 3, speeds.size)

    companion object {
        fun parse(file: String, meta: JsonObject, pos: ByteArray, spd: ByteArray): Toolpath {
            fun floats(b: ByteArray): FloatArray {
                val fb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                return FloatArray(fb.remaining()).also { fb.get(it) }
            }
            fun num(o: JsonObject?, k: String) = (o?.get(k) as? JsonPrimitive)?.content?.toDoubleOrNull()
            val positions = floats(pos)
            val speeds = floats(spd)
            val bounds = meta["bounds"] as? JsonObject
            val bMin = bounds?.get("min")?.jsonObject
            val bMax = bounds?.get("max")?.jsonObject
            val min = FloatArray(3)
            val max = FloatArray(3)
            val axes = listOf("x", "y", "z")
            if (bMin != null && bMax != null) {
                axes.forEachIndexed { i, a ->
                    min[i] = (num(bMin, a) ?: 0.0).toFloat()
                    max[i] = (num(bMax, a) ?: 0.0).toFloat()
                }
            } else {
                // Fall back to the points themselves.
                for (i in 0..2) { min[i] = Float.MAX_VALUE; max[i] = -Float.MAX_VALUE }
                for (v in 0 until positions.size / 3) for (i in 0..2) {
                    val c = positions[v * 3 + i]
                    if (c < min[i]) min[i] = c
                    if (c > max[i]) max[i] = c
                }
            }
            var maxSpeed = num(meta, "maxSpeed")?.toFloat() ?: 0f
            if (maxSpeed <= 0f) maxSpeed = speeds.filter { !it.isNaN() }.maxOrNull() ?: 1f
            return Toolpath(
                file, positions, speeds, maxSpeed, min, max,
                num(meta, "time"), num(meta, "lines")?.toInt(),
            )
        }
    }
}
