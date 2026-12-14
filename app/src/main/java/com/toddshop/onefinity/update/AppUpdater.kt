package com.toddshop.onefinity.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Checks GitHub for a newer approved phone release and hands the APK to Android's own installer. */
object AppUpdater {
    val checker = UpdateChecker(platform = "android", currentVersion = BuildConfig.VERSION_NAME, assetExtension = ".apk")

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    /** Opens the "Install unknown apps" switch for this app (needed once). */
    fun openInstallPermission(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Streams the APK into a PackageInstaller session; Android then shows its own Install screen. */
    suspend fun install(ctx: Context, apk: File) = withContext(Dispatchers.IO) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("onefinity.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val intent = Intent(ctx, InstallResultReceiver::class.java)
            val sender = PendingIntent.getBroadcast(ctx, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            s.commit(sender.intentSender)
        }
    }
}

/** Receives the installer's answer; when Android needs the user to confirm, it opens that screen. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> Log.w("AppUpdater", "install status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }
}

/** Settings → Updates: check, then download and install with one tap. */
@Composable
fun UpdatesSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var update by remember { mutableStateOf<AvailableUpdate?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Updates", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy, onClick = {
                busy = true; status = "Checking GitHub…"; update = null
                scope.launch {
                    try {
                        update = AppUpdater.checker.check()
                        status = update?.let { "Version ${it.version} is available." } ?: "You have the latest version."
                    } catch (e: Exception) {
                        status = "Couldn't check: ${e.message}"
                    }
                    busy = false
                }
            }) { Text("Check for updates") }
            val u = update
            if (u != null) Button(enabled = !busy, onClick = {
                if (!AppUpdater.canInstall(ctx)) {
                    status = "Allow \"Install unknown apps\" for Onefinity Remote, then tap Install again."
                    AppUpdater.openInstallPermission(ctx)
                    return@Button
                }
                busy = true; status = "Downloading ${u.version}…"; progress = 0f
                scope.launch {
                    try {
                        val apk = AppUpdater.checker.download(u, File(ctx.cacheDir, "updates")) { p -> progress = p }
                        progress = null
                        status = "Android will ask you to confirm the install."
                        AppUpdater.install(ctx, apk)
                    } catch (e: Exception) {
                        progress = null
                        status = "Update failed: ${e.message}"
                    }
                    busy = false
                }
            }) { Text("Install ${u.version}") }
        }
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodyMedium)
        update?.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
