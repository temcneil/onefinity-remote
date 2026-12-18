package com.toddshop.onefinity.cnc

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A controller message, e.g. "Change tool and attach probe" from an M0 in a program. */
data class ControllerMessage(val id: Int, val text: String)

/**
 * Snapshot of the controller state. The controller pushes the full state on connect over
 * ws://<host>/websocket and then sends only changed keys, which [CncClient] merges.
 *
 * Positions from the controller (xp, yp, zp, offset_*) are always in millimetres.
 */
data class MachineState(
    val raw: Map<String, JsonElement> = emptyMap(),
) {
    private fun str(k: String) = (raw[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun dbl(k: String) = (raw[k] as? JsonPrimitive)?.doubleOrNull
    private fun bool(k: String) = (raw[k] as? JsonPrimitive)?.booleanOrNull

    /** READY, RUNNING, HOLDING, STOPPING, ESTOPPED ... */
    val state: String get() = str("xx") ?: ""
    /** idle, running, jogging, homing, mdi ... */
    val cycle: String get() = str("cycle") ?: ""
    val metric: Boolean get() = bool("metric") ?: true
    val estopped: Boolean get() = state == "ESTOPPED" || bool("es") == true
    val selectedFile: String get() = str("selected") ?: ""
    /** Seconds of the program executed so far (the controller's planner clock; stops while paused). */
    val planTime: Double get() = dbl("plan_time") ?: 0.0
    val selectedTime: Double get() = dbl("selected_time") ?: 0.0
    val line: Int get() = (raw["line"] as? JsonPrimitive)?.intOrNull ?: 0
    val pauseReason: String get() = str("pr") ?: ""
    /** Number of maintenance tasks due (firmware 3.4+; 0 on older firmware). */
    val maintDue: Int get() = (raw["maint_due"] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() } ?: 0

    /** True if [file] is one of the controller's macros (e.g. a tool-change or surfacing macro). */
    fun isMacro(file: String): Boolean = listOf("macros_list", "macros").any { k ->
        (raw[k] as? JsonArray)?.any { (it as? JsonObject)?.get("file_name")?.let { n -> (n as? JsonPrimitive)?.content } == file } == true
    }

    /** Current tool number (state.tool), if the program set one. */
    val tool: Int? get() = (raw["tool"] as? JsonPrimitive)?.intOrNull
    val feedRate: Double get() = dbl("feed") ?: 0.0
    val spindleSpeed: Double get() = dbl("speed") ?: 0.0

    val files: List<String>
        get() = (raw["files"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()

    val messages: List<ControllerMessage>
        get() = (raw["messages"] as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            ControllerMessage(id, o["text"]?.jsonPrimitive?.content ?: "")
        } ?: emptyList()

    /** Work position in mm: machine position minus the work offset, as the web UI computes it. */
    fun workPositionMm(axis: Char): Double = (dbl("${axis}p") ?: 0.0) - (dbl("offset_$axis") ?: 0.0)
    fun machinePositionMm(axis: Char): Double = dbl("${axis}p") ?: 0.0

    /** Firmware 1.6.6 reports {motor}homed as a number (1.0 / 0), older ones as a boolean. */
    fun homed(motorIndex: Int): Boolean {
        val p = raw["${motorIndex}homed"] as? JsonPrimitive ?: return false
        return p.booleanOrNull ?: ((p.doubleOrNull ?: 0.0) != 0.0)
    }

    /** Probe input: the controller UI treats pw == 0 as "bit is touching the probe block". */
    val probeContact: Boolean get() = (raw["pw"] as? JsonPrimitive)?.intOrNull == 0

    val isReady: Boolean get() = state == "READY"
    val isJogging: Boolean get() = state == "JOGGING" || cycle == "jogging"
    val isRunning: Boolean get() = state == "RUNNING"
    val isHolding: Boolean get() = state == "HOLDING"

    /**
     * Per-axis status, computed like the controller web UI's axis table (firmware 1.6.6):
     * homing from {motor}homed / driver fault {motor}df / power_shutdown, and whether the loaded program fits
     * the soft limits {motor}tn..{motor}tm once the work offset is applied.
     */
    fun axisStatus(axis: Char, motor: Int?, bounds: PathBounds?): AxisStatus {
        if (motor == null) return AxisStatus(AxisHoming.Unhomed, AxisFit.NoFile)
        val fault = ((raw["${motor}df"] as? JsonPrimitive)?.intOrNull ?: 0) and 0x1f
        val shutdown = bool("power_shutdown") == true
        val homing = when {
            fault != 0 || shutdown -> AxisHoming.Fault
            homed(motor) -> AxisHoming.Homed
            else -> AxisHoming.Unhomed
        }
        val min = dbl("${motor}tn"); val max = dbl("${motor}tm")
        val pMin = bounds?.min?.get(axis); val pMax = bounds?.max?.get(axis)
        val fit = if (min == null || max == null || pMin == null || pMax == null) AxisFit.NoFile else {
            val off = dbl("offset_$axis") ?: 0.0
            val dim = max - min
            when {
                dim > 0 && dim < pMax - pMin -> AxisFit.NoFit
                max < pMax + off -> AxisFit.Over
                pMin + off < min -> AxisFit.Under
                else -> AxisFit.Ok
            }
        }
        return AxisStatus(homing, fit)
    }

    /**
     * Why the program is waiting for the operator, or null if it isn't: a G-code (MSG, ...) / tool-change prompt,
     * or an M0/M1 program pause. A pause the user pressed themselves doesn't count.
     */
    val operatorPause: String?
        get() {
            if (!isHolding) return null
            messages.lastOrNull()?.let { return it.text }
            return when (pauseReason) {
                "Program pause" -> "The program paused (M0). Check the machine, then continue."
                "Optional pause" -> "The program paused at an optional stop (M1). Check the machine, then continue."
                else -> null
            }
        }

    /** Same label the controller's own UI shows. */
    val displayState: String
        get() = if (state != "ESTOPPED" && (cycle == "jogging" || cycle == "homing")) cycle.uppercase() else state

    companion object {
        fun formatLength(mm: Double, metric: Boolean): String =
            if (metric) "%.3f".format(mm) else "%.4f".format(mm / 25.4)

        fun unitLabel(metric: Boolean) = if (metric) "mm" else "in"
    }
}

enum class AxisHoming(val label: String) { Homed("HOMED"), Unhomed("UNHOMED"), Fault("FAULT") }
enum class AxisFit(val label: String) { Ok("OK"), Over("OVER"), Under("UNDER"), NoFit("NO FIT"), NoFile("") }
data class AxisStatus(val homing: AxisHoming, val fit: AxisFit) {
    /** The loaded program would run past this axis's travel limits. */
    val fitProblem: Boolean get() = fit == AxisFit.Over || fit == AxisFit.Under || fit == AxisFit.NoFit
}

/** Extents of the loaded program in mm (work coordinates), from GET /api/path/{file}. */
data class PathBounds(val min: Map<Char, Double>, val max: Map<Char, Double>)

/** Subset of /api/config/load we need. */
data class ProbeConfig(
    val plateThicknessMm: Double,
    val fastSeek: Double,
    val slowSeek: Double,
    /** settings.probing-prompts: when on, the controller UI asks you to test the probe contact first. */
    val prompts: Boolean = true,
)

data class MotorAxes(
    val axisForMotor: Map<Int, Char>,
    /** Max velocity per axis in mm/s (config is m/min). */
    val maxVelocityMmPerSec: Map<Char, Double> = mapOf('x' to 166.7, 'y' to 166.7, 'z' to 50.0),
) {
    fun motorFor(axis: Char): Int? = axisForMotor.entries.firstOrNull { it.value == axis }?.key
}

internal fun JsonObject.probeConfig(): ProbeConfig {
    val p = this["probe"]?.jsonObject
    val prompts = (this["settings"] as? JsonObject)?.get("probing-prompts")?.jsonPrimitive?.booleanOrNull ?: true
    return ProbeConfig(
        plateThicknessMm = p?.get("probe-zdim")?.jsonPrimitive?.doubleOrNull ?: 15.4,
        fastSeek = p?.get("probe-fast-seek")?.jsonPrimitive?.doubleOrNull ?: 75.0,
        slowSeek = p?.get("probe-slow-seek")?.jsonPrimitive?.doubleOrNull ?: 25.0,
        prompts = prompts,
    )
}

internal fun JsonObject.motorAxes(): MotorAxes {
    val motors = this["motors"] as? JsonArray ?: return MotorAxes(mapOf(0 to 'x', 1 to 'y', 2 to 'z'))
    val map = mutableMapOf<Int, Char>()
    val vmax = mutableMapOf<Char, Double>()
    motors.forEachIndexed { i, m ->
        val o = m as? JsonObject ?: return@forEachIndexed
        val axis = o["axis"]?.jsonPrimitive?.content?.lowercase()?.firstOrNull()
        val enabled = o["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        // On a dual-Y machine two motors share Y; keep the first.
        if (axis != null && enabled && axis !in map.values) {
            map[i] = axis
            o["max-velocity"]?.jsonPrimitive?.doubleOrNull?.let { vmax[axis] = it * 1000.0 / 60.0 }
        }
    }
    return MotorAxes(map, MotorAxes(emptyMap()).maxVelocityMmPerSec + vmax)
}
