package com.toddshop.onefinity.video

import android.net.Uri
import android.util.Log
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.toddshop.onefinity.settings.AppSettings
import kotlinx.coroutines.delay
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "OnefinityVideo"

/**
 * Network camera live view using libVLC: a Tapo C120, or any camera with an RTSP address.
 * ExoPlayer kept pausing, jumping and then holding a frame forever on this camera (its RTP timestamps are irregular,
 * so frames get scheduled in the future). VLC with clock synchronisation off just shows frames as they arrive.
 * A watchdog still reconnects if playback time stops advancing for 5 s.
 */
@Composable
fun TapoVlcView(settings: AppSettings, modifier: Modifier = Modifier) {
    // Tapo (address + stream) or any other camera's full RTSP address; both play the same way.
    val url = com.toddshop.onefinity.camera.CameraSource.url(settings.cameraKind, settings.cameraHost, settings.cameraStream, settings.cameraUrl)
    if (url == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text(com.toddshop.onefinity.camera.CameraSource.notSetUp(settings.cameraKind), color = Color.White) }
        return
    }
    val context = LocalContext.current
    val key = listOf(url, settings.cameraTransport, settings.cameraUser, settings.cameraPassword)
    var attempt by remember(key) { mutableIntStateOf(0) }
    var status by remember(key) { mutableStateOf<String?>("Connecting to the camera…") }
    val lastProgress = remember(key) { AtomicLong(0L) }

    val libVlc = remember {
        LibVLC(context, arrayListOf("--no-audio", "--clock-jitter=0", "--clock-synchro=0", "--drop-late-frames", "--skip-frames"))
    }
    DisposableEffect(Unit) { onDispose { libVlc.release() } }

    val layout = remember { VLCVideoLayout(context) }

    val player = remember(key, attempt) {
        lastProgress.set(0L)
        MediaPlayer(libVlc).apply {
            val media = Media(libVlc, Uri.parse(url)).apply {
                if (settings.cameraTransport != "udp") addOption(":rtsp-tcp")
                // Blank means none: a camera may take its login inside the RTSP address instead.
                if (settings.cameraUser.isNotBlank()) addOption(":rtsp-user=${settings.cameraUser}")
                if (settings.cameraPassword.isNotEmpty()) addOption(":rtsp-pwd=${settings.cameraPassword}")
                addOption(":network-caching=300")
                addOption(":live-caching=300")
                addOption(":no-audio")
                setHWDecoderEnabled(true, false)
            }
            this.media = media
            media.release()
            setEventListener { e ->
                when (e.type) {
                    MediaPlayer.Event.Vout -> if (e.voutCount > 0) status = null
                    MediaPlayer.Event.TimeChanged, MediaPlayer.Event.PositionChanged -> lastProgress.set(System.nanoTime())
                    MediaPlayer.Event.EncounteredError -> { Log.w(TAG, "VLC error"); status = "Camera: stream error" }
                    MediaPlayer.Event.EndReached -> { Log.i(TAG, "VLC stream ended"); status = "Camera: stream ended" }
                }
            }
        }
    }

    fun reconnect(reason: String) {
        Log.i(TAG, "Camera (VLC) reconnect #${attempt + 1}: $reason")
        status = "Reconnecting… ($reason)"
        attempt++
    }

    DisposableEffect(player) {
        player.attachViews(layout, null, false, false)
        player.play()
        onDispose {
            player.setEventListener(null)
            player.stop()
            player.detachViews()
            player.release()
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(player) {
        val started = System.nanoTime()
        while (true) {
            delay(1000)
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) continue
            val now = System.nanoTime()
            val last = lastProgress.get()
            when {
                status?.startsWith("Camera:") == true && now - started > 3_000_000_000L -> { reconnect("error"); break }
                last == 0L && now - started > 15_000_000_000L -> { reconnect("no video"); break }
                last != 0L && now - last > 5_000_000_000L -> { reconnect("video froze"); break }
            }
        }
    }

    DisposableEffect(lifecycle) {
        var stopped = false
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> stopped = true
                Lifecycle.Event.ON_START -> if (stopped) { stopped = false; reconnect("resumed") }
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(factory = { layout }, modifier = Modifier.fillMaxSize())
        status?.let { Text(it, color = Color.White) }
        TextButton(onClick = { reconnect("manual") }, modifier = Modifier.align(Alignment.BottomEnd)) {
            Text("⟳ Reconnect", color = Color.White)
        }
    }
}
