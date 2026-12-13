package com.toddshop.onefinity.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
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
 * Args: output dir, width, height, density.
 */
fun main(args: Array<String>): Unit = runBlocking {
    val out = File(args.getOrElse(0) { "." })
    val w = args.getOrElse(1) { "1920" }.toInt()
    val h = args.getOrElse(2) { "1080" }.toInt()
    val density = args.getOrElse(3) { "1" }.toFloat()
    val panels = args.getOrElse(4) { "ControllerCam,Toolpath" }.split(',').map { LeftPanel.valueOf(it) }
    withContext(Dispatchers.Main) {
        val vm = AppModel()
        val scene = ImageComposeScene(w, h, Density(density)) {
            MaterialTheme(colorScheme = com.toddshop.onefinity.theme.Accent.fromKey(args.getOrNull(5)).scheme(dark = true)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Dashboard(vm) }
            }
        }
        for (panel in panels) {
            vm.leftPanel = panel
            var t = 0L
            repeat(60) { // ~12 s of frames so the connection, video and toolpath can arrive
                scene.render(t * 1_000_000L)
                kotlinx.coroutines.delay(200); t += 200
            }
            val img = scene.render(t * 1_000_000L)
            val f = File(out, "snapshot-${panel.name}-${w}x$h@$density.png")
            f.writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            println("wrote $f")
        }
        scene.close()
        vm.close()
    }
    kotlin.system.exitProcess(0)
}
