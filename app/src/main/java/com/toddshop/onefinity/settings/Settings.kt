package com.toddshop.onefinity.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AppSettings(
    val controllerHost: String = "onefinity.local",
    val cameraHost: String = "",
    val cameraUser: String = "",
    val cameraPassword: String = "",
    /** stream1 = full HD, stream2 = low-res (lighter on Wi-Fi). */
    val cameraStream: String = "stream2",
    /** RTSP transport: "tcp" (interleaved) or "udp". */
    val cameraTransport: String = "tcp",
    /** Camera type: CameraSource.TAPO (address + stream) or CameraSource.RTSP (full RTSP address in cameraUrl). */
    val cameraKind: String = com.toddshop.onefinity.camera.CameraSource.TAPO,
    /** Full RTSP address for any other IP camera, e.g. rtsp://192.168.1.60:554/live. */
    val cameraUrl: String = "",
    /** Accent colour key (see com.toddshop.onefinity.theme.Accent). */
    val accent: String = "lavender",
    /** Job alerts (off until Todd turns them on). */
    val alerts: com.toddshop.onefinity.alerts.AlertPrefs = com.toddshop.onefinity.alerts.AlertPrefs(),
) {
    val rtspUrl: String?
        get() {
            if (cameraHost.isBlank()) return null
            val auth = if (cameraUser.isNotBlank())
                "${android.net.Uri.encode(cameraUser)}:${android.net.Uri.encode(cameraPassword)}@" else ""
            return "rtsp://$auth$cameraHost:554/$cameraStream"
        }
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val controller = stringPreferencesKey("controller_host")
        val camera = stringPreferencesKey("camera_host")
        val user = stringPreferencesKey("camera_user")
        val pass = stringPreferencesKey("camera_pass_enc")
        val stream = stringPreferencesKey("camera_stream")
        val transport = stringPreferencesKey("camera_transport")
        val kind = stringPreferencesKey("camera_kind")
        val url = stringPreferencesKey("camera_url")
        val accent = stringPreferencesKey("accent")
        val alertsOn = booleanPreferencesKey("alerts_on")
        val alertFinished = booleanPreferencesKey("alert_finished")
        val alertPaused = booleanPreferencesKey("alert_paused")
        val alertErrors = booleanPreferencesKey("alert_errors")
        val alertLead = intPreferencesKey("alert_lead_min")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            controllerHost = (p[Keys.controller] ?: d.controllerHost),
            cameraHost = p[Keys.camera] ?: d.cameraHost,
            cameraUser = p[Keys.user] ?: d.cameraUser,
            cameraPassword = p[Keys.pass]?.let { SecretBox.decrypt(it) } ?: "",
            cameraStream = p[Keys.stream] ?: d.cameraStream,
            cameraTransport = p[Keys.transport] ?: d.cameraTransport,
            cameraKind = p[Keys.kind] ?: d.cameraKind,
            cameraUrl = p[Keys.url] ?: d.cameraUrl,
            accent = p[Keys.accent] ?: d.accent,
            alerts = com.toddshop.onefinity.alerts.AlertPrefs(
                enabled = p[Keys.alertsOn] ?: d.alerts.enabled,
                finished = p[Keys.alertFinished] ?: d.alerts.finished,
                paused = p[Keys.alertPaused] ?: d.alerts.paused,
                errors = p[Keys.alertErrors] ?: d.alerts.errors,
                endingSoonMinutes = p[Keys.alertLead] ?: d.alerts.endingSoonMinutes,
            ),
        )
    }

    suspend fun save(s: AppSettings) {
        context.dataStore.edit { p ->
            p[Keys.controller] = s.controllerHost.trim()
            p[Keys.camera] = s.cameraHost.trim()
            p[Keys.user] = s.cameraUser.trim()
            p[Keys.pass] = SecretBox.encrypt(s.cameraPassword)
            p[Keys.stream] = s.cameraStream
            p[Keys.transport] = s.cameraTransport
            p[Keys.kind] = s.cameraKind
            p[Keys.url] = s.cameraUrl.trim()
            p[Keys.accent] = s.accent
            p[Keys.alertsOn] = s.alerts.enabled
            p[Keys.alertFinished] = s.alerts.finished
            p[Keys.alertPaused] = s.alerts.paused
            p[Keys.alertErrors] = s.alerts.errors
            p[Keys.alertLead] = s.alerts.endingSoonMinutes
        }
    }
}

/** AES-GCM with a key that lives in the Android Keystore, so the camera password is never stored in clear. */
private object SecretBox {
    private const val ALIAS = "onefinity_camera_secret"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    fun decrypt(stored: String): String? = try {
        val (iv, ct) = stored.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        String(c.doFinal(ct), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
