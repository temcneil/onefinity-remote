package com.toddshop.onefinity.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Updates come from this repo's releases, temcneil/onefinity-remote (forks: change `repo` below).
 * Older tags here (android-v1.1.0, windows-v1.2.1) are older than any install, so they're never offered.
 * Each release is tagged "android-vX.Y.Z" or "windows-vX.Y.Z" with the APK or MSI attached.
 * A release published as a Pre-release is ignored: Todd approves an update by un-ticking Pre-release,
 * the same way the controller firmware works.
 */
data class AvailableUpdate(
    val version: String,
    val notes: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val pageUrl: String,
)

class UpdateChecker(
    /** "android" or "windows". */
    private val platform: String,
    private val currentVersion: String,
    private val assetExtension: String,
    private val repo: String = "temcneil/onefinity-remote",
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    /** The newest approved release for this platform if it is newer than the running app, else null. */
    suspend fun check(): AvailableUpdate? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases?per_page=50")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OnefinityRemote")
            .build()
        val body = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("GitHub answered ${r.code}")
            r.body.string()
        }
        val prefix = "$platform-v"
        val best = (json.parseToJsonElement(body) as JsonArray).mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            if (o.bool("draft") || o.bool("prerelease")) return@mapNotNull null
            val tag = o.str("tag_name") ?: return@mapNotNull null
            if (!tag.startsWith(prefix)) return@mapNotNull null
            val version = tag.removePrefix(prefix)
            val asset = (o["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { it.str("name")?.endsWith(assetExtension, ignoreCase = true) == true }
                ?: return@mapNotNull null
            AvailableUpdate(
                version = version,
                notes = o.str("body") ?: "",
                assetName = asset.str("name") ?: "update$assetExtension",
                downloadUrl = asset.str("browser_download_url") ?: return@mapNotNull null,
                sizeBytes = (asset["size"] as? JsonPrimitive)?.longOrNull ?: 0L,
                pageUrl = o.str("html_url") ?: "",
            )
        }.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
        best?.takeIf { compareVersions(it.version, currentVersion) > 0 }
    }

    /** Downloads the installer to [dir], reporting progress 0..1. */
    suspend fun download(update: AvailableUpdate, dir: File, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val out = File(dir, update.assetName)
        val part = File(dir, update.assetName + ".part")
        val req = Request.Builder().url(update.downloadUrl).header("User-Agent", "OnefinityRemote").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Download failed (${r.code})")
            val total = r.body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
            r.body.byteStream().use { input ->
                part.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toDouble() / total).toFloat().coerceIn(0f, 1f))
                    }
                }
            }
        }
        if (update.sizeBytes > 0 && part.length() != update.sizeBytes) {
            part.delete()
            throw IOException("Download was incomplete")
        }
        out.delete()
        if (!part.renameTo(out)) throw IOException("Could not save the download")
        out
    }

    companion object {
        fun compareVersions(a: String, b: String): Int {
            val pa = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val pb = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(pa.size, pb.size)) {
                val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }

        private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true
    }
}
