package com.toddshop.onefinity.camera

/**
 * The network camera shown in both apps: a Tapo (address + stream1/stream2) or any other camera that offers an
 * RTSP address (typed in full, e.g. rtsp://192.168.1.60:554/live). Both are played by libVLC.
 */
object CameraSource {
    const val TAPO = "tapo"
    const val RTSP = "rtsp"

    /** The RTSP URL to play, or null when the camera isn't set up yet. Credentials go separately as VLC options. */
    fun url(kind: String, host: String, stream: String, customUrl: String): String? =
        if (kind == RTSP) {
            customUrl.trim().ifBlank { null }?.let { if ("://" in it) it else "rtsp://$it" }
        } else {
            host.trim().ifBlank { null }?.let { "rtsp://$it:554/$stream" }
        }

    /** Short name for buttons and status lines. */
    fun label(kind: String): String = if (kind == RTSP) "IP camera" else "Tapo C120"

    /** What to say when nothing is set up. */
    fun notSetUp(kind: String): String = if (kind == RTSP) "Set the camera's RTSP address in Settings" else "Set the Tapo camera in Settings"

}
