package com.toddshop.onefinity.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.desktop.AppModel
import com.toddshop.onefinity.desktop.BuildInfo
import com.toddshop.onefinity.desktop.video.Vlc
import com.toddshop.onefinity.update.AvailableUpdate
import com.toddshop.onefinity.update.UpdateChecker
import kotlinx.coroutines.launch
import java.io.File
import kotlin.system.exitProcess

val desktopUpdates = UpdateChecker(platform = "windows", currentVersion = BuildInfo.VERSION, assetExtension = ".msi")

/**
 * Runs the downloaded MSI (same upgrade code, so it upgrades in place and keeps settings), then reopens the app.
 * The app has to close first so its files can be replaced.
 */
private fun runInstallerAndExit(vm: AppModel, msi: File) {
    val exe = File(System.getenv("LOCALAPPDATA") ?: "", "Onefinity Remote\\Onefinity Remote.exe")
    val script = File(msi.parentFile, "update.cmd")
    script.writeText(
        "@echo off\r\n" +
            "timeout /t 2 /nobreak >nul\r\n" +
            "msiexec /i \"${msi.absolutePath}\" /passive /norestart\r\n" +
            (if (exe.exists()) "start \"\" \"${exe.absolutePath}\"\r\n" else "")
    )
    ProcessBuilder("cmd", "/c", "start", "\"\"", "/min", script.absolutePath).start()
    vm.close()
    Vlc.release()
    exitProcess(0)
}

/** Settings → Updates: check GitHub, then download and install with one click (or tap). */
@Composable
fun UpdatesSection(vm: AppModel) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var update by remember { mutableStateOf<AvailableUpdate?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Updates", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(enabled = !busy, modifier = Modifier.height(48.dp), onClick = {
                busy = true; status = "Checking GitHub…"; update = null
                scope.launch {
                    try {
                        update = desktopUpdates.check()
                        status = update?.let { "Version ${it.version} is available." } ?: "You have the latest version."
                    } catch (e: Exception) {
                        status = "Couldn't check: ${e.message}"
                    }
                    busy = false
                }
            }) { Text("Check for updates") }
            val u = update
            if (u != null) Button(enabled = !busy, modifier = Modifier.height(48.dp), onClick = {
                busy = true; status = "Downloading ${u.version}…"; progress = 0f
                scope.launch {
                    try {
                        val dir = File(System.getProperty("java.io.tmpdir"), "OnefinityRemoteUpdate")
                        val msi = desktopUpdates.download(u, dir) { p -> progress = p }
                        status = "Installing ${u.version}. The app will close and reopen."
                        runInstallerAndExit(vm, msi)
                    } catch (e: Exception) {
                        progress = null
                        status = "Update failed: ${e.message}"
                        busy = false
                    }
                }
            }) { Text("Install ${u.version}") }
        }
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodyMedium)
        update?.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
