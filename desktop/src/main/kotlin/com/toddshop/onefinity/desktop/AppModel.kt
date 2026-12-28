package com.toddshop.onefinity.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.toddshop.onefinity.cnc.CncClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the big left panel shows. */
enum class LeftPanel { ControllerCam, Tapo, Toolpath }

/**
 * [demoSettings]: used instead of the saved settings and never saved (screenshots against a fake controller), so a
 * demo run can't read or change the user's own settings. [connectHost]: the controller actually used, e.g. the fake
 * controller on 127.0.0.1:8080, while the screen still shows the address from the settings.
 */
class AppModel(private val demoSettings: AppSettings? = null, private val connectHost: String? = null) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val cnc = CncClient(scope)

    private val _settings = MutableStateFlow(demoSettings ?: SettingsStore.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    var leftPanel by mutableStateOf(LeftPanel.Tapo)
    /** File shown in the 3D view; null = follow the loaded file. */
    var previewFile by mutableStateOf<String?>(null)

    var shuttleMode by mutableStateOf(false)
    var shuttleFast by mutableStateOf(true)
    var jogStepIndex by mutableIntStateOf(1)

    /** Keyboard jogging is off at every start and must be switched on deliberately. */
    var keyboardJog by mutableStateOf(false)
    /** Fullscreen (F11, the top-bar button; Esc leaves it). */
    var fullScreen by mutableStateOf(false)
    /** The main window, as the owner for native dialogs (the file picker). */
    var window: java.awt.Frame? = null

    /** True while the Files or Settings window is open, so typing there never jogs. */
    var modalOpen by mutableStateOf(false)

    fun jogStep(metric: Boolean): Double = (if (metric) METRIC_STEPS else IMPERIAL_STEPS)[jogStepIndex]

    companion object {
        val METRIC_STEPS = listOf(0.1, 1.0, 10.0, 100.0)
        val IMPERIAL_STEPS = listOf(0.005, 0.05, 0.5, 5.0)
    }

    private val _uploading = MutableStateFlow(false)
    val uploading: StateFlow<Boolean> = _uploading.asStateFlow()

    // ---------------------------------------------------------------- shuttle (velocity) jogging
    // Inputs are -1..1 from the on-screen sticks and from held keys; one loop turns them into /api/jog calls.
    @Volatile var stickX = 0f
    @Volatile var stickY = 0f
    @Volatile var stickZ = 0f
    @Volatile var keyX = 0f
    @Volatile var keyY = 0f
    @Volatile var keyZ = 0f

    /** Shuttle speed at full deflection: Fast = whole-table travel, Slow = half for positioning. */
    val shuttleMaxMmPerSec: Double get() = if (shuttleFast) 100.0 else 50.0

    private fun frac(input: Float, axis: Char): Double {
        // Gentle curve (|x|^1.3) with a small dead zone, as on the phone.
        val d = if (kotlin.math.abs(input) < 0.08f) 0.0
        else Math.copySign(Math.pow(kotlin.math.abs(input).toDouble(), 1.3), input.toDouble())
        val vmax = cnc.axes.value.maxVelocityMmPerSec[axis] ?: 100.0
        return (d * shuttleMaxMmPerSec / vmax).coerceIn(-1.0, 1.0)
    }

    fun releaseAllJog() {
        stickX = 0f; stickY = 0f; stickZ = 0f
        keyX = 0f; keyY = 0f; keyZ = 0f
        cnc.stopJogNow()
    }

    private fun startShuttleLoop() = scope.launch {
        var lastNonZero = false
        while (true) {
            val st = cnc.state.value
            val enabled = shuttleMode && cnc.status.value == com.toddshop.onefinity.cnc.ConnectionStatus.Connected &&
                (st.isReady || st.isJogging)
            val x = frac((stickX + keyX).coerceIn(-1f, 1f), 'x')
            val y = frac((stickY + keyY).coerceIn(-1f, 1f), 'y')
            val z = frac((stickZ + keyZ).coerceIn(-1f, 1f), 'z')
            val moving = enabled && (x != 0.0 || y != 0.0 || z != 0.0)
            if (moving) {
                cnc.jogVelocity(x, y, z); lastNonZero = true
            } else if (lastNonZero) {
                cnc.jogVelocity(0.0, 0.0, 0.0); lastNonZero = false
            }
            kotlinx.coroutines.delay(150)
        }
    }

    private val alerts = DesktopAlerts(this)

    init {
        startShuttleLoop()
        alerts.start()
        scope.launch { settings.collect { cnc.connect(connectHost ?: it.controllerHost) } }
        scope.launch {
            cnc.state.collect { st -> if (st.raw.isNotEmpty()) cnc.refreshProgramTime(st.selectedFile, st.selectedTime) }
        }
    }

    fun saveSettings(s: AppSettings) {
        if (demoSettings != null) { _settings.value = s; return }
        SettingsStore.save(s)
        _settings.value = SettingsStore.load()
    }

    fun run(block: suspend CncClient.() -> Unit) = scope.launch { cnc.block() }

    fun upload(file: File) = scope.launch {
        _uploading.value = true
        try {
            val ext = file.extension.lowercase()
            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
            when {
                ext !in setOf("nc", "ngc", "gcode", "gc") -> cnc.notify("The controller only accepts .nc, .ngc, .gcode or .gc files")
                bytes.isEmpty() -> cnc.notify("${file.name} is empty")
                else -> if (cnc.uploadFile(file.name, bytes)) cnc.notify("Uploaded ${file.name}")
            }
        } finally {
            _uploading.value = false
        }
    }

    fun close() {
        alerts.close()
        cnc.stopJogNow()
        cnc.disconnect()
        scope.cancel()
    }
}
