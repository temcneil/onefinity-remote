package com.toddshop.onefinity.desktop

import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.util.Base64
import java.util.Properties

data class AppSettings(
    val controllerHost: String = "onefinity.local",
    val cameraHost: String = "",
    val cameraUser: String = "",
    val cameraPassword: String = "",
    /** stream1 = 2K, stream2 = low-res. A PC can usually handle the 2K stream. */
    val cameraStream: String = "stream1",
    /** RTSP transport: "tcp" (interleaved) or "udp". */
    val cameraTransport: String = "tcp",
    /** Camera type: CameraSource.TAPO (address + stream) or CameraSource.RTSP (full RTSP address in cameraUrl). */
    val cameraKind: String = com.toddshop.onefinity.camera.CameraSource.TAPO,
    /** Full RTSP address for any other IP camera, e.g. rtsp://192.168.1.60:554/live. */
    val cameraUrl: String = "",
    /** Accent colour key (see com.toddshop.onefinity.theme.Accent). */
    val accent: String = "lavender",
    /** Job alerts as Windows notifications (off until turned on). */
    val alerts: com.toddshop.onefinity.alerts.AlertPrefs = com.toddshop.onefinity.alerts.AlertPrefs(),
)

/**
 * Settings live in %APPDATA%\OnefinityRemote\settings.properties.
 * The camera password is encrypted with Windows DPAPI (tied to this Windows user), never stored in clear.
 */
object SettingsStore {
    private val dir: File = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "OnefinityRemote")
    private val file = File(dir, "settings.properties")

    fun load(): AppSettings {
        val d = AppSettings()
        if (!file.exists()) return d
        val p = Properties().apply { file.inputStream().use { load(it) } }
        return AppSettings(
            controllerHost = (p.getProperty("controller_host") ?: d.controllerHost),
            cameraHost = p.getProperty("camera_host") ?: d.cameraHost,
            cameraUser = p.getProperty("camera_user") ?: d.cameraUser,
            cameraPassword = p.getProperty("camera_pass_dpapi")?.let(::unprotect) ?: "",
            cameraStream = p.getProperty("camera_stream") ?: d.cameraStream,
            cameraTransport = p.getProperty("camera_transport") ?: d.cameraTransport,
            cameraKind = p.getProperty("camera_kind") ?: d.cameraKind,
            cameraUrl = p.getProperty("camera_url") ?: d.cameraUrl,
            accent = p.getProperty("accent") ?: d.accent,
            alerts = com.toddshop.onefinity.alerts.AlertPrefs(
                enabled = p.getProperty("alerts_on")?.toBoolean() ?: d.alerts.enabled,
                finished = p.getProperty("alert_finished")?.toBoolean() ?: d.alerts.finished,
                paused = p.getProperty("alert_paused")?.toBoolean() ?: d.alerts.paused,
                errors = p.getProperty("alert_errors")?.toBoolean() ?: d.alerts.errors,
                endingSoonMinutes = p.getProperty("alert_lead_min")?.toIntOrNull() ?: d.alerts.endingSoonMinutes,
            ),
        )
    }

    fun save(s: AppSettings) {
        dir.mkdirs()
        val p = Properties()
        p["controller_host"] = s.controllerHost.trim()
        p["camera_host"] = s.cameraHost.trim()
        p["camera_user"] = s.cameraUser.trim()
        p["camera_pass_dpapi"] = protect(s.cameraPassword)
        p["camera_stream"] = s.cameraStream
        p["camera_transport"] = s.cameraTransport
        p["camera_kind"] = s.cameraKind
        p["camera_url"] = s.cameraUrl.trim()
        p["accent"] = s.accent
        p["alerts_on"] = s.alerts.enabled.toString()
        p["alert_finished"] = s.alerts.finished.toString()
        p["alert_paused"] = s.alerts.paused.toString()
        p["alert_errors"] = s.alerts.errors.toString()
        p["alert_lead_min"] = s.alerts.endingSoonMinutes.toString()
        file.outputStream().use { p.store(it, "Onefinity Remote settings (camera password is DPAPI-encrypted)") }
    }

    private fun protect(plain: String): String =
        Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(plain.toByteArray(Charsets.UTF_8)))

    private fun unprotect(stored: String): String? = try {
        String(Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(stored)), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
