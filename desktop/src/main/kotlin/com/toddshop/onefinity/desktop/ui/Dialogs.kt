package com.toddshop.onefinity.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.toddshop.onefinity.cnc.MachineState
import com.toddshop.onefinity.desktop.AppModel
import com.toddshop.onefinity.desktop.AppSettings
import com.toddshop.onefinity.desktop.BuildInfo
import com.toddshop.onefinity.desktop.LeftPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Files and Settings open inside the main window (not as separate windows), so full screen is never disturbed.
 * The big Close button works on a touchscreen with no keyboard; Esc also closes.
 */
@Composable
private fun DialogFrame(title: String, size: DpSize, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            Modifier.sizeIn(maxWidth = size.width, maxHeight = size.height).fillMaxSize(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.background, tonalElevation = 6.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) { Text("Close") }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) { content() }
            }
        }
    }
}

/** Files on the controller: upload from this PC; clicking a file offers Load, Preview or Cancel. */
@Composable
fun FilesDialog(vm: AppModel, state: MachineState, connected: Boolean, onDismiss: () -> Unit) {
    val uploading by vm.uploading.collectAsState()
    var filter by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    val canChange = connected && state.isReady
    val files = state.files.filter { filter.isBlank() || it.contains(filter, ignoreCase = true) }

    DialogFrame("Files on the controller", DpSize(900.dp, 760.dp), onDismiss) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val scope = rememberCoroutineScope()
                Button(onClick = {
                    scope.launch {
                        // The Windows file picker is a separate window: step out of full screen while it is open.
                        val wasFull = vm.fullScreen
                        if (wasFull) { vm.fullScreen = false; kotlinx.coroutines.delay(350) }
                        // Show the picker as its own AWT event, never inside this click's Compose dispatch: a
                        // modal dialog opened there runs a nested event loop that redraws Compose mid-event and
                        // crashes the renderer (the 1.7.0 crash on "Upload from this PC").
                        val picked = kotlinx.coroutines.suspendCancellableCoroutine<File?> { cont ->
                            java.awt.EventQueue.invokeLater {
                                val chosenFile = try {
                                    val dlg = FileDialog(vm.window, "Upload G-code to the controller", FileDialog.LOAD)
                                    dlg.file = "*.nc;*.ngc;*.gcode;*.gc" // Windows ignores the filter below; a pattern here filters the list
                                    dlg.setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in setOf("nc", "ngc", "gcode", "gc") }
                                    dlg.isVisible = true
                                    dlg.file?.let { File(dlg.directory, it) }
                                } catch (e: Exception) {
                                    vm.cnc.notify("Couldn't open the file picker: ${e.message}")
                                    null
                                }
                                if (cont.isActive) cont.resumeWith(Result.success(chosenFile))
                            }
                        }
                        if (wasFull) vm.fullScreen = true
                        if (picked != null) vm.upload(picked)
                    }
                }, enabled = canChange && !uploading) { Text("Upload from this PC…") }
                Text("Loaded: ${state.selectedFile.ifEmpty { "none" }}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            if (uploading) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(filter, { filter = it }, label = { Text("Search files") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(
                if (canChange) "Click a file to load it or preview its toolpath."
                else "Click a file to preview its toolpath. Files can be loaded when the machine is READY.",
                style = MaterialTheme.typography.bodySmall,
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(files, key = { it }) { name ->
                    val selected = name == state.selectedFile
                    ListItem(
                        headlineContent = { Text(name, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
                        supportingContent = if (selected) ({ Text("Loaded") }) else null,
                        colors = if (selected) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ListItemDefaults.colors(),
                        modifier = Modifier.clickable { chosen = name },
                    )
                    HorizontalDivider()
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }

        chosen?.let { name ->
            val loaded = name == state.selectedFile
            AlertDialog(
                onDismissRequest = { chosen = null },
                title = { Text(name, style = MaterialTheme.typography.titleMedium) },
                text = {
                    Text(when {
                        loaded -> "This file is already loaded."
                        canChange -> "Load it as the active program, or preview its toolpath first? Loading won't start the job; it only starts when you press Start."
                        else -> "Files can be loaded when the machine is READY. You can still preview the toolpath."
                    })
                },
                confirmButton = {
                    if (!loaded) TextButton(onClick = { vm.run { selectFile(name) }; chosen = null; onDismiss() }, enabled = canChange) { Text("Load") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { chosen = null }) { Text("Cancel") }
                        TextButton(onClick = {
                            vm.previewFile = if (loaded) null else name
                            vm.leftPanel = LeftPanel.Toolpath
                            chosen = null; onDismiss()
                        }) { Text("Preview") }
                    }
                },
            )
        }
    }
}

@Composable
fun SettingsDialog(vm: AppModel, current: AppSettings, onDismiss: () -> Unit) {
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
    var testResult by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    DialogFrame("Settings", DpSize(640.dp, 820.dp), onDismiss) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Onefinity controller", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(controller, { controller = it; testResult = null }, label = { Text("Controller address") },
                supportingText = { Text("IP address (e.g. 192.168.1.50) or network name (onefinity.local)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = {
                    testResult = "Testing…"
                    scope.launch { testResult = testController(controller.trim()) }
                }, enabled = controller.isNotBlank()) { Text("Test connection") }
                testResult?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }

            Text("Network camera", style = MaterialTheme.typography.titleMedium)
            Segments(listOf(com.toddshop.onefinity.camera.CameraSource.TAPO to "Tapo C120", com.toddshop.onefinity.camera.CameraSource.RTSP to "Other RTSP camera"), cameraKind) { cameraKind = it }
            if (cameraKind == com.toddshop.onefinity.camera.CameraSource.RTSP) {
                Text("Most IP cameras give an RTSP address in their manual or app, for example rtsp://192.168.1.60:554/live. Leave the username and password blank if the address already includes them.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(cameraUrl, { cameraUrl = it }, label = { Text("RTSP address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                Text("Use the camera account created in the Tapo app (Camera Settings → Advanced → Camera Account), not your TP-Link login.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(camera, { camera = it }, label = { Text("Camera address (IP or network name)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            OutlinedTextField(user, { user = it }, label = { Text("Camera username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pass, { pass = it }, label = { Text("Camera password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            if (cameraKind != com.toddshop.onefinity.camera.CameraSource.RTSP) {
                Text("Stream quality", style = MaterialTheme.typography.labelLarge)
                Segments(listOf("stream2" to "Low", "stream1" to "High (2K)"), stream) { stream = it }
            }
            Text("Stream transport", style = MaterialTheme.typography.labelLarge)
            Segments(listOf("tcp" to "TCP", "udp" to "UDP"), transport) { transport = it }
            Text("If the camera view keeps freezing, try the other transport.", style = MaterialTheme.typography.bodySmall)
            Text("The password is stored encrypted for your Windows account only.", style = MaterialTheme.typography.bodySmall)

            Text("Job alerts", style = MaterialTheme.typography.titleMedium)

            com.toddshop.onefinity.sharedui.AlertPrefsEditor(alerts, "Notify me about jobs", "Windows notifications while this app is open (it can be minimised).") { alerts = it }


            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            Text("Accent colour", style = MaterialTheme.typography.labelLarge)
            AccentPicker(accent) { accent = it }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    vm.saveSettings(AppSettings(controllerHost = controller, cameraHost = camera, cameraUser = user, cameraPassword = pass, cameraStream = stream, cameraTransport = transport, cameraKind = cameraKind, cameraUrl = cameraUrl, accent = accent, alerts = alerts)); onDismiss()
                }, modifier = Modifier.weight(1f)) { Text("Save") }
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
            }
            Spacer(Modifier.padding(4.dp))
            UpdatesSection(vm)

            Text("About", style = MaterialTheme.typography.titleMedium)
            Text("Onefinity Remote for Windows, version ${BuildInfo.VERSION}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Segments(options: List<Pair<String, String>>, value: String, onSelect: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (v, label) ->
            SegmentedButton(selected = value == v, onClick = { onSelect(v) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label) }
        }
    }
}

private suspend fun testController(host: String): String = withContext(Dispatchers.IO) {
    try {
        val client = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url("http://$host/api/hostname").build()).execute().use { r ->
            if (r.isSuccessful) "Connected ✓ (${r.body.string().trim().trim('"')})" else "Reached $host but got HTTP ${r.code}"
        }
    } catch (e: Exception) {
        "Couldn't reach $host: ${e.message}"
    }
}

/** Row of colour swatches; the chosen one is outlined. Same look as the phone app. */
@Composable
private fun AccentPicker(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (a in com.toddshop.onefinity.theme.Accent.entries) {
            val isSel = a.key == selected
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
            Column(
                Modifier.clip(shape).clickable { onSelect(a.key) }
                    .then(if (isSel) Modifier.border(2.dp, a.swatch, shape) else Modifier)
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
/** Job history and maintenance from the controller (firmware 3.3+), inside the main window like Files. */
@Composable
fun HistoryDialog(vm: AppModel, maintDue: Int, onDismiss: () -> Unit) {
    DialogFrame("History and maintenance", DpSize(1000.dp, 820.dp), onDismiss) {
        com.toddshop.onefinity.sharedui.ShopRecords(vm.cnc, maintDue, Modifier.fillMaxSize().padding(16.dp))
    }
}
