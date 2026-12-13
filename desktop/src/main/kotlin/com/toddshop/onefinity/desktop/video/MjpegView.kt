package com.toddshop.onefinity.desktop.video

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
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
                            try {
                                frame = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                            } catch (_: Exception) { /* skip a corrupt frame */ }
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
