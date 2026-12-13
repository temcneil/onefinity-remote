package com.toddshop.onefinity.video

import android.graphics.BitmapFactory
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import android.util.Log
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.exoplayer.DefaultLoadControl
import java.util.concurrent.atomic.AtomicLong
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Shows the controller's /api/video MJPEG stream by pulling JPEG frames out of the multipart body. */
@Composable
fun MjpegView(url: String, client: OkHttpClient, modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(url) {
        withContext(Dispatchers.IO) {
            while (isActive) {
                try {
                    client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                        error = null
                        readJpegFrames(r.body.byteStream()) { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { frame = it.asImageBitmap() }
                            isActive
                        }
                    }
                } catch (e: Exception) {
                    if (!isActive) break
                    error = "Controller camera: ${e.message ?: "no signal"}"
                }
                delay(2000)
            }
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        frame?.let { Image(it, contentDescription = "Controller camera", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        if (frame == null || error != null) Text(error ?: "Connecting to controller camera…", color = Color.White)
    }
}

/** Splits a byte stream on JPEG SOI (FFD8) / EOI (FFD9) markers. [onFrame] returns false to stop. */
private fun readJpegFrames(input: InputStream, onFrame: (ByteArray) -> Boolean) {
    val buf = ByteArrayOutputStream(256 * 1024)
    var inFrame = false
    var prev = -1
    val chunk = ByteArray(16 * 1024)
    while (true) {
        val n = input.read(chunk)
        if (n < 0) return
        for (i in 0 until n) {
            val b = chunk[i].toInt() and 0xFF
            if (!inFrame) {
                if (prev == 0xFF && b == 0xD8) {
                    inFrame = true
                    buf.reset(); buf.write(0xFF); buf.write(0xD8)
                }
            } else {
                buf.write(b)
                if (prev == 0xFF && b == 0xD9) {
                    inFrame = false
                    if (!onFrame(buf.toByteArray())) return
                }
            }
            prev = b
        }
    }
}

/** Plays the Tapo camera's RTSP stream with Media3. */
@OptIn(UnstableApi::class)
@Composable
fun RtspView(url: String?, forceTcp: Boolean, modifier: Modifier = Modifier) {
    if (url == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text("Set the Tapo camera in Settings", color = Color.White) }
        return
    }
    val context = LocalContext.current
    // Each reconnect builds a brand-new player and RTSP session; re-preparing an old one can resume a dead session.
    var attempt by remember(url, forceTcp) { mutableIntStateOf(0) }
    var status by remember(url, forceTcp) { mutableStateOf<String?>("Connecting to Tapo camera…") }
    val lastFrameNs = remember(url, forceTcp) { AtomicLong(0L) }

    val player = remember(url, forceTcp, attempt) {
        lastFrameNs.set(0L)
        ExoPlayer.Builder(context)
            // Live view: keep the buffer tiny so latency can't build up and a stall shows quickly.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(1000, 3000, 500, 500)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
            .build().apply {
                val source = RtspMediaSource.Factory()
                    .setForceUseRtpTcp(forceTcp)
                    .setTimeoutMs(8000)
                    .createMediaSource(MediaItem.fromUri(url))
                setMediaSource(source)
                // Drop the camera's G.711 audio track. The player syncs video to the audio clock, and the Tapo's
                // audio timestamps drift, which shows up as the picture pausing and jumping and then stalling.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
                setVideoFrameMetadataListener { _, _, _, _ -> lastFrameNs.set(System.nanoTime()) }
                playWhenReady = true
                prepare()
            }
    }

    fun reconnect(reason: String) {
        Log.i(TAG, "Tapo reconnect #${attempt + 1}: $reason")
        status = "Reconnecting… ($reason)"
        attempt++
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                Log.w(TAG, "Tapo player error ${e.errorCodeName}", e)
                status = "Tapo camera: ${e.errorCodeName}"
            }
            override fun onRenderedFirstFrame() { status = null }
            override fun onPlaybackStateChanged(s: Int) {
                Log.i(TAG, "Tapo state=$s (1 idle,2 buffering,3 ready,4 ended) buffered=${player.totalBufferedDuration}ms tcp=$forceTcp")
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }

    // Watchdog: errors retry after 3 s; a picture that stops updating for 5 s (no error at all, the usual
    // "freeze") or a first frame that never arrives within 15 s triggers a fresh connection.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(player) {
        val started = System.nanoTime()
        while (true) {
            delay(1000)
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) continue
            val now = System.nanoTime()
            val last = lastFrameNs.get()
            when {
                player.playerError != null && now - started > 3_000_000_000L -> { reconnect("error"); break }
                last == 0L && now - started > 15_000_000_000L -> { reconnect("no video"); break }
                last != 0L && now - last > 5_000_000_000L -> { reconnect("video froze"); break }
            }
        }
    }

    // Coming back from the background or a screen-off: the old RTSP session is usually dead, start fresh.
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
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    this.player = player
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        status?.let { Text(it, color = Color.White) }
        TextButton(
            onClick = { reconnect("manual") },
            modifier = Modifier.align(Alignment.BottomEnd),
        ) { Text("⟳ Reconnect", color = Color.White) }
    }
}

private const val TAG = "OnefinityVideo"
