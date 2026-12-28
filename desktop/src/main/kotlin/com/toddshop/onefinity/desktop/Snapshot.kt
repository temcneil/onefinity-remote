package com.toddshop.onefinity.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.toddshop.onefinity.desktop.ui.Dashboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Developer check: renders the dashboard off-screen to PNGs (no window, never sends machine commands).
 * Args: output dir, width, height, density, shots, accent.
 * Each shot is a left panel, optionally with a panel opened over it: "Toolpath", "Toolpath+Files",
 * "Toolpath+Settings", "Toolpath+History".
 * System property snap.host (gradle -Psnaphost=127.0.0.1:8080): connect there with default settings instead of
 * the saved ones, and never save; use it with tools/screenshots/fake-controller.js for README screenshots.
 */
fun main(args: Array<String>): Unit = runBlocking {
    val out = File(args.getOrElse(0) { "." })
    val w = args.getOrElse(1) { "1920" }.toInt()
    val h = args.getOrElse(2) { "1080" }.toInt()
    val density = args.getOrElse(3) { "1" }.toFloat()
    val shots = args.getOrElse(4) { "Tapo,Toolpath" }.split(',')
    val demoHost = System.getProperty("snap.host")?.takeIf { it.isNotBlank() }
    withContext(Dispatchers.Main) {
        for (shot in shots) {
            val panel = LeftPanel.valueOf(shot.substringBefore('+'))
            val open = shot.substringAfter('+', "").ifEmpty { null }
            // Demo: default settings (shown as onefinity.local, no camera), connected to the fake controller.
            val vm = if (demoHost != null) AppModel(AppSettings(), connectHost = demoHost) else AppModel()
            vm.leftPanel = panel
            val scene = ImageComposeScene(w, h, Density(density)) {
                MaterialTheme(colorScheme = com.toddshop.onefinity.theme.Accent.fromKey(args.getOrNull(5)).scheme(dark = true)) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Dashboard(vm, open) }
                }
            }
            var t = 0L
            repeat(60) { // ~12 s of frames so the connection, video and toolpath can arrive
                scene.render(t * 1_000_000L)
                kotlinx.coroutines.delay(200); t += 200
            }
            val img = scene.render(t * 1_000_000L)
            val f = File(out, "snapshot-${shot.replace('+', '-')}-${w}x$h@$density.png")
            f.writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            println("wrote $f")
            scene.close()
            vm.close()
        }
    }
    kotlin.system.exitProcess(0)
}
