package com.toddshop.onefinity.desktop.video

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.toddshop.onefinity.desktop.AppSettings
import kotlinx.coroutines.delay
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.factory.discovery.strategy.NativeDiscoveryStrategy
import uk.co.caprica.vlcj.factory.discovery.strategy.WindowsNativeDiscoveryStrategy
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Logger

private val log = Logger.getLogger("OnefinityVideo")

/** Uses the VLC runtime bundled with the installer, falling back to an installed VLC. */
private class BundledVlcStrategy : NativeDiscoveryStrategy {
    private val dir: String? = System.getProperty("compose.application.resources.dir")
        ?.let { File(it, "vlc") }?.takeIf { File(it, "libvlc.dll").exists() }?.absolutePath

    override fun supported() = dir != null
    override fun discover(): String? = dir
    override fun onFound(path: String?) = true
    // libvlc on Windows finds its "plugins" folder next to libvlccore.dll by itself.
    override fun onSetPluginPath(path: String?) = true
}

/** One VLC instance for the whole app; null if no VLC runtime could be found. */
object Vlc {
    private val lazyFactory = lazy { create() }
    val factory: MediaPlayerFactory? get() = lazyFactory.value

    fun release() {
        if (lazyFactory.isInitialized()) try { lazyFactory.value?.release() } catch (_: Throwable) {}
    }

    private fun create(): MediaPlayerFactory? =
        try {
            val discovery = NativeDiscovery(BundledVlcStrategy(), WindowsNativeDiscoveryStrategy())
            if (!discovery.discover()) {
                log.warning("No VLC runtime found"); null
            } else {
                log.info("VLC found at ${discovery.discoveredPath()}")
                MediaPlayerFactory(
                    discovery,
                    "--no-audio", "--clock-jitter=0", "--clock-synchro=0", "--drop-late-frames", "--skip-frames", "--quiet",
                )
            }
        } catch (t: Throwable) {
            log.warning("VLC failed to start: $t"); null
        }
}

/**
 * Network camera (Tapo C120 or any RTSP camera) live view through libVLC, rendered into a Compose image.
 * Clock synchronisation is off (the camera's RTP timestamps are irregular), and a watchdog reconnects
 * if frames stop arriving for 5 s, as on the phone.
 */
@Composable
fun TapoVlcView(settings: AppSettings, modifier: Modifier = Modifier) {
    // Tapo (address + stream) or any other camera's full RTSP address; both play the same way.
    val url = com.toddshop.onefinity.camera.CameraSource.url(settings.cameraKind, settings.cameraHost, settings.cameraStream, settings.cameraUrl)
    if (url == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text(com.toddshop.onefinity.camera.CameraSource.notSetUp(settings.cameraKind), color = Color.White) }
        return
    }
    val factory = Vlc.factory
    if (factory == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("VLC isn't available, so the camera view can't play. Reinstall Onefinity Remote or install VLC.", color = Color.White)
        }
        return
    }

    val key = listOf(url, settings.cameraTransport, settings.cameraUser, settings.cameraPassword)
    var attempt by remember(key) { mutableIntStateOf(0) }
    var status by remember(key) { mutableStateOf<String?>("Connecting to the camera…") }
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    val lastFrame = remember(key) { AtomicLong(0L) }

    fun reconnect(reason: String) {
        log.info("Camera (VLC) reconnect #${attempt + 1}: $reason")
        status = "Reconnecting… ($reason)"
        attempt++
    }

    DisposableEffect(key, attempt) {
        lastFrame.set(0L)
        var width = 0
        var height = 0
        val player = factory.mediaPlayers().newEmbeddedMediaPlayer()
        val formatCallback = object : BufferFormatCallback {
            override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                width = sourceWidth; height = sourceHeight
                return RV32BufferFormat(sourceWidth, sourceHeight)
            }
            override fun newFormatSize(bufferWidth: Int, bufferHeight: Int, displayWidth: Int, displayHeight: Int) {}
            override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
        }
        val renderCallback = object : RenderCallback {
            private var bytes = ByteArray(0)
            override fun lock(mediaPlayer: MediaPlayer?) {}
            override fun display(mediaPlayer: MediaPlayer?, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat?, displayWidth: Int, displayHeight: Int) {
                val w = width; val h = height
                if (w <= 0 || h <= 0) return
                val src = nativeBuffers[0]
                val n = w * h * 4
                if (bytes.size != n) bytes = ByteArray(n)
                src.rewind(); src.get(bytes, 0, minOf(n, src.remaining()))
                val img = org.jetbrains.skia.Image.makeRaster(
                    ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, w * 4,
                )
                frame = img.toComposeImageBitmap()
                lastFrame.set(System.nanoTime())
                if (status != null) status = null
            }
            override fun unlock(mediaPlayer: MediaPlayer?) {}
        }
        player.videoSurface().set(factory.videoSurfaces().newVideoSurface(formatCallback, renderCallback, true))
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun error(mediaPlayer: MediaPlayer?) { log.warning("VLC error"); status = "Camera: stream error" }
            override fun finished(mediaPlayer: MediaPlayer?) { log.info("VLC stream ended"); status = "Camera: stream ended" }
        })
        val options = buildList {
            if (settings.cameraTransport != "udp") add(":rtsp-tcp")
            // Blank means none: a camera may take its login inside the RTSP address instead.
            if (settings.cameraUser.isNotBlank()) add(":rtsp-user=${settings.cameraUser}")
            if (settings.cameraPassword.isNotEmpty()) add(":rtsp-pwd=${settings.cameraPassword}")
            add(":network-caching=300")
            add(":live-caching=300")
            add(":no-audio")
        }
        player.media().play(url, *options.toTypedArray())
        onDispose {
            Thread {
                try { player.controls().stop(); player.release() } catch (_: Throwable) {}
            }.start()
        }
    }

    // Watchdog: error retry after 3 s, no first frame in 15 s, or frames stopped for 5 s.
    LaunchedEffect(key, attempt) {
        val started = System.nanoTime()
        while (true) {
            delay(1000)
            val now = System.nanoTime()
            val last = lastFrame.get()
            when {
                status?.startsWith("Camera:") == true && now - started > 3_000_000_000L -> { reconnect("error"); break }
                last == 0L && now - started > 15_000_000_000L -> { reconnect("no video"); break }
                last != 0L && now - last > 5_000_000_000L -> { reconnect("video froze"); break }
            }
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        frame?.let { Image(it, contentDescription = "Camera", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        status?.let { Text(it, color = Color.White) }
        TextButton(onClick = { reconnect("manual") }, modifier = Modifier.align(Alignment.BottomEnd)) {
            Text("⟳ Reconnect", color = Color.White)
        }
    }
}
