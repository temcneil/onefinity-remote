package com.toddshop.onefinity.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.settings.AppSettings
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Asks the controller for its hostname; proves the address works before saving it. */
private suspend fun testController(host: String): String = withContext(Dispatchers.IO) {
    try {
        val client = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url("http://$host/api/hostname").build()).execute().use { r ->
            if (r.isSuccessful) "✓ Connected to \"${r.body.string().trim('"', ' ', '\n')}\"" else "✗ HTTP ${r.code}"
        }
    } catch (e: Exception) {
        "✗ ${e.message ?: "unreachable"}"
    }
}

@Composable
fun SettingsScreen(current: AppSettings, onSave: (AppSettings) -> Unit) {
    var controller by remember(current) { mutableStateOf(current.controllerHost) }
    var camera by remember(current) { mutableStateOf(current.cameraHost) }
    var user by remember(current) { mutableStateOf(current.cameraUser) }
    var pass by remember(current) { mutableStateOf(current.cameraPassword) }
    var stream by remember(current) { mutableStateOf(current.cameraStream) }
    var transport by remember(current) { mutableStateOf(current.cameraTransport) }
    var cameraKind by remember(current) { mutableStateOf(current.cameraKind) }
    var cameraUrl by remember(current) { mutableStateOf(current.cameraUrl) }
    var accent by remember(current) { mutableStateOf(current.accent) }
    var alerts by remember(current) { mutableStateOf(current.alerts) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Notifications need Android's permission; ask when alerts are switched on.
    val askNotify = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (!granted) alerts = alerts.copy(enabled = false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Onefinity controller", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(controller, { controller = it; testResult = null }, label = { Text("Controller address") },
            supportingText = { Text("IP address (e.g. 192.168.1.50) or network name (onefinity.local)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                testResult = "Testing…"
                scope.launch { testResult = testController(controller.trim()) }
            }, enabled = controller.isNotBlank()) { Text("Test connection") }
            testResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }

        Text("Network camera", style = MaterialTheme.typography.titleMedium)
        val kinds = listOf(com.toddshop.onefinity.camera.CameraSource.TAPO to "Tapo C120", com.toddshop.onefinity.camera.CameraSource.RTSP to "Other RTSP camera")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            kinds.forEachIndexed { i, (value, label) ->
                SegmentedButton(selected = cameraKind == value, onClick = { cameraKind = value },
                    shape = SegmentedButtonDefaults.itemShape(i, kinds.size)) { Text(label) }
            }
        }
        if (cameraKind == com.toddshop.onefinity.camera.CameraSource.RTSP) {
            Text("Most IP cameras give an RTSP address in their manual or app, for example rtsp://192.168.1.60:554/live. Leave the username and password blank if the address already includes them.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(cameraUrl, { cameraUrl = it }, label = { Text("RTSP address") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        } else {
            Text("Use the camera account created in the Tapo app (Camera Settings → Advanced → Camera Account), not your TP-Link login.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(camera, { camera = it }, label = { Text("Camera address (IP or network name)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(user, { user = it }, label = { Text("Camera username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pass, { pass = it }, label = { Text("Camera password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        if (cameraKind != com.toddshop.onefinity.camera.CameraSource.RTSP) {
            Text("Stream quality", style = MaterialTheme.typography.labelLarge)
            val options = listOf("stream2" to "Low (smoother)", "stream1" to "High (2K)")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (value, label) ->
                    SegmentedButton(selected = stream == value, onClick = { stream = value },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label) }
                }
            }
        }
        Text("Stream transport", style = MaterialTheme.typography.labelLarge)
        val transports = listOf("tcp" to "TCP", "udp" to "UDP")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            transports.forEachIndexed { i, (value, label) ->
                SegmentedButton(selected = transport == value, onClick = { transport = value },
                    shape = SegmentedButtonDefaults.itemShape(i, transports.size)) { Text(label) }
            }
        }
        Text("If the camera view keeps freezing, try the other transport.", style = MaterialTheme.typography.bodySmall)
        Text("The password is stored encrypted on this phone only.", style = MaterialTheme.typography.bodySmall)

        Text("Job alerts", style = MaterialTheme.typography.titleMedium)
        com.toddshop.onefinity.sharedui.AlertPrefsEditor(
            alerts, "Notify me about jobs",
            "Keeps watching in the background, with a small \"Watching\" notification, even with the screen off.",
        ) { p ->
            if (p.enabled && !alerts.enabled && !com.toddshop.onefinity.alerts.AlertService.canNotify(ctx))
                askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            alerts = p
        }

        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Text("Accent colour", style = MaterialTheme.typography.labelLarge)
        AccentPicker(accent) { accent = it }

        Button(onClick = { onSave(AppSettings(controllerHost = controller, cameraHost = camera, cameraUser = user, cameraPassword = pass, cameraStream = stream, cameraTransport = transport, cameraKind = cameraKind, cameraUrl = cameraUrl, accent = accent, alerts = alerts)) }, modifier = Modifier.fillMaxWidth()) {
            Text("Save")
        }

        com.toddshop.onefinity.update.UpdatesSection()

        Text("About", style = MaterialTheme.typography.titleMedium)
        Text("Onefinity Remote version ${com.toddshop.onefinity.BuildConfig.VERSION_NAME} (build ${com.toddshop.onefinity.BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.bodyMedium)
    }
}

/** Row of colour swatches; the chosen one is outlined. Shared look with the Windows app. */
@Composable
internal fun AccentPicker(selected: String, onSelect: (String) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (a in com.toddshop.onefinity.theme.Accent.entries) {
            val isSel = a.key == selected
            Column(
                Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .clickable { onSelect(a.key) }
                    .then(if (isSel) Modifier.border(2.dp, a.swatch, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) else Modifier)
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                androidx.compose.foundation.layout.Box(
                    Modifier.size(36.dp).background(a.swatch, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (isSel) Text("✓", color = androidx.compose.ui.graphics.Color.Black) }
                Text(a.label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}