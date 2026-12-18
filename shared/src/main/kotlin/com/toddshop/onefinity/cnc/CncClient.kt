package com.toddshop.onefinity.cnc

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class ConnectionStatus { Disconnected, Connecting, Connected }

/**
 * Talks to the Onefinity (Buildbotics-derived) controller, firmware 1.6.x.
 *
 * Endpoints used (found by reading the controller's own web UI):
 *  - ws://host/websocket          live state (full dump, then deltas); text frames sent are run as MDI G-code
 *  - PUT /api/estop, /api/clear   soft E-stop and clear
 *  - PUT /api/home, /api/home/{a} homing
 *  - PUT /api/start|pause|unpause|stop
 *  - PUT /api/position/{a}        set work position (zero)
 *  - PUT /api/message/{id}/ack    acknowledge an operator message
 *  - GET/PUT /api/file/{name}     download (also selects) / upload G-code
 *  - GET /api/config/load, PUT /api/config/save
 *  - GET /api/video               MJPEG from the controller's USB camera
 */
class CncClient(private val scope: CoroutineScope) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    /** For long-lived streams such as MJPEG. */
    val streamingHttp: OkHttpClient = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _state = MutableStateFlow(MachineState())
    val state: StateFlow<MachineState> = _state.asStateFlow()

    private val _status = MutableStateFlow(ConnectionStatus.Disconnected)
    val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val _probe = MutableStateFlow(ProbeConfig(15.4, 75.0, 25.0))
    val probe: StateFlow<ProbeConfig> = _probe.asStateFlow()

    private val _axes = MutableStateFlow(MotorAxes(mapOf(0 to 'x', 1 to 'y', 2 to 'z')))
    val axes: StateFlow<MotorAxes> = _axes.asStateFlow()

    private val _events = MutableStateFlow<String?>(null)
    /** Last error or notice for a snackbar. */
    val events: StateFlow<String?> = _events.asStateFlow()
    fun consumeEvent() { _events.value = null }
    fun notify(message: String) { _events.value = message }

    data class LogLine(val seq: Long, val msg: String)
    private var logSeq = 0L
    private val _log = MutableStateFlow(LogLine(0, ""))
    /** Latest controller log line, e.g. "Switch not found" when a probe misses the block. */
    val log: StateFlow<LogLine> = _log.asStateFlow()

    @Volatile private var host: String = ""
    private var socket: WebSocket? = null
    private var loopJob: Job? = null
    private val stateMap = mutableMapOf<String, JsonElement>()

    val baseUrl: String get() = "http://$host"
    val videoUrl: String get() = "$baseUrl/api/video"

    fun connect(newHost: String) {
        if (newHost == host && loopJob?.isActive == true) return
        disconnect()
        host = newHost
        loopJob = scope.launch(Dispatchers.IO) {
            var backoff = 1000L
            while (true) {
                _status.value = ConnectionStatus.Connecting
                val closed = kotlinx.coroutines.CompletableDeferred<Unit>()
                val req = Request.Builder().url("ws://$host/websocket").build()
                socket = http.newWebSocket(req, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        _status.value = ConnectionStatus.Connected
                        backoff = 1000L
                        scope.launch(Dispatchers.IO) { refreshConfig() }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) = onStateText(text)

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(Unit)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        java.util.logging.Logger.getLogger(TAG).log(java.util.logging.Level.WARNING, "socket failure", t)
                        closed.complete(Unit)
                    }
                })
                closed.await()
                _status.value = ConnectionStatus.Disconnected
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(10_000L)
            }
        }
    }

    fun disconnect() {
        programTimeKey = null
        loopJob?.cancel()
        loopJob = null
        socket?.cancel()
        socket = null
        _status.value = ConnectionStatus.Disconnected
    }

    private fun onStateText(text: String) {
        val obj = try { json.parseToJsonElement(text) as? JsonObject } catch (e: Exception) { null } ?: return
        (obj["log"] as? JsonObject)?.get("msg")?.let { m ->
            _log.value = LogLine(++logSeq, (m as? JsonPrimitive)?.content ?: "")
        }
        synchronized(stateMap) {
            for ((k, v) in obj) {
                if (k == "heartbeat" || k == "log") continue
                stateMap[k] = v
            }
            _state.value = MachineState(stateMap.toMap())
        }
    }

    // ---------------------------------------------------------------- REST

    private suspend fun put(path: String, body: JsonElement? = null): Boolean = withContext(Dispatchers.IO) {
        val rb: RequestBody = body?.toString()?.toRequestBody(JSON_TYPE) ?: ByteArray(0).toRequestBody(null)
        val req = Request.Builder().url("$baseUrl/api/$path").put(rb).build()
        try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) _events.value = "Controller rejected $path (HTTP ${r.code})"
                r.isSuccessful
            }
        } catch (e: IOException) {
            _events.value = "Could not reach controller: ${e.message}"
            false
        }
    }

    suspend fun refreshConfig(): JsonObject? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url("$baseUrl/api/config/load").build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                val cfg = json.parseToJsonElement(r.body.string()).jsonObject
                _probe.value = cfg.probeConfig()
                _axes.value = cfg.motorAxes()
                cfg
            }
        } catch (e: IOException) { null }
    }

    suspend fun estop() = put("estop")
    suspend fun clearEstop() = put("clear")
    suspend fun homeAll() = put("home")
    suspend fun homeAxis(axis: Char) = put("home/$axis")
    suspend fun start() = put("start")
    suspend fun pause() = put("pause")
    suspend fun unpause() = put("unpause")
    suspend fun stop() = put("stop")
    suspend fun zeroAxis(axis: Char) = put("position/$axis", buildJsonObject { put("position", 0.0) })
    suspend fun ackMessage(id: Int) = put("message/$id/ack")

    // ---------------------------------------------------------------- job history and maintenance (firmware 3.3+)

    private suspend fun getJson(path: String, feature: String): JsonObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$baseUrl/api/$path").build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) throw FeatureMissing("$feature needs controller firmware 3.3 or later")
            if (!r.isSuccessful) throw IOException("The controller answered ${r.code}: ${r.body.string().take(120)}")
            json.parseToJsonElement(r.body.string()).jsonObject
        }
    }

    /** Newest first. [filter] is all, finished or stopped; [kind] job, macro or null for both. */
    suspend fun jobHistory(filter: String = "all", limit: Int = 25, offset: Int = 0, kind: String? = "job"): JobHistoryPage {
        val q = "history?filter=$filter&limit=$limit&offset=$offset" + (kind?.let { "&kind=$it" } ?: "")
        return parseHistory(getJson(q, "Job history"))
    }

    suspend fun maintenance(): MaintSummary = parseMaintenance(getJson("maintenance", "Maintenance"))

    /** Marks a maintenance task done (resets its hours and days). Never moves the machine. */
    suspend fun maintenanceDone(taskId: Int) = put("maintenance/task/$taskId/done")

    /** Hides a due task for 1, 3 or 7 days without resetting it. */
    suspend fun maintenanceSnooze(taskId: Int, days: Int) = put("maintenance/task/$taskId/snooze", buildJsonObject { put("days", days) })

    /** Send MDI G-code over the websocket, the same way the controller's UI does. */
    fun sendGcode(gcode: String): Boolean {
        val ok = socket?.send(gcode) == true
        if (!ok) _events.value = "Not connected to controller"
        return ok
    }

    /** Incremental jog. [amount] is in the machine's current display units. */
    fun jog(axis: Char, amount: Double, metric: Boolean) {
        val units = if (metric) "G21" else "G20"
        // One command per line. M70/M72 save and restore modal state so the jog doesn't leave the machine in G91.
        sendGcode("M70\nG91 $units G0 ${axis.uppercaseChar()}${fmt(amount)}\nM72\n")
    }

    /** Rapid to the work origin, the same command the controller UI's "go to zero" uses. */
    fun gotoXyOrigin() = sendGcode("G90 G0 X0 Y0\n")
    fun gotoZOrigin() = sendGcode("G90 G0 Z0\n")

    /**
     * Z-only touch-plate probe, identical to the controller UI's Z probe sequence, one command per line
     * (sent on a single line the controller only executes the last Z word, which is a slow 25 mm lift):
     * fast seek down up to 25.4 mm, back off 1 mm, slow seek, set Z to plate thickness, retract 25 mm.
     */
    fun probeGcode(cfg: ProbeConfig): String =
            listOf(
                "G21",
                "G92 Z0",
                "G38.2 Z -25.4 F${fmt(cfg.fastSeek)}",
                "G91 G1 Z 1",
                "G38.2 Z -2 F${fmt(cfg.slowSeek)}",
                "G92 Z ${fmt(cfg.plateThicknessMm)}",
                "G91 G0 Z 25",
                "M2",
            ).joinToString("\n", postfix = "\n")

    /**
     * Continuous (shuttle) jog, the controller UI's press-and-hold jog: PUT /api/jog with each axis as a
     * fraction of its max velocity (-1..1); all zeros stops. Values are re-sent by the caller while a stick is held.
     */
    suspend fun jogVelocity(x: Double, y: Double, z: Double): Boolean {
        val body = buildJsonObject {
            put("ts", System.currentTimeMillis())
            put("x", x.coerceIn(-1.0, 1.0)); put("y", y.coerceIn(-1.0, 1.0)); put("z", z.coerceIn(-1.0, 1.0))
        }
        return put("jog", body)
    }

    /** Best-effort stop for shuttle jogging that doesn't depend on a coroutine scope (used on dispose/pause). */
    fun stopJogNow() {
        CoroutineScope(Dispatchers.IO).launch { jogVelocity(0.0, 0.0, 0.0) }
    }

    // ---------------------------------------------------------------- run time estimate

    /** Total estimated run time of the loaded program in seconds, from GET /api/path/{file} (same as the web UI). */
    private val _programTime = MutableStateFlow<Double?>(null)
    val programTime: StateFlow<Double?> = _programTime.asStateFlow()
    private var programTimeKey: String? = null
    private var programTimeJob: Job? = null

    /** Extents of the loaded program, for the per-axis over/under-travel badges. */
    private val _programBounds = MutableStateFlow<PathBounds?>(null)
    val programBounds: StateFlow<PathBounds?> = _programBounds.asStateFlow()

    /** Tools named in the loaded program, for showing the current tool. */
    private val _tools = MutableStateFlow<ToolTable?>(null)
    val tools: StateFlow<ToolTable?> = _tools.asStateFlow()
    private var toolJob: Job? = null

    /** Call when the selected file (or its upload time) may have changed. */
    fun refreshProgramTime(file: String, selectedTime: Double) {
        val key = "$file@$selectedTime"
        if (key == programTimeKey) return
        programTimeKey = key
        programTimeJob?.cancel()
        toolJob?.cancel()
        _programTime.value = null
        _programBounds.value = null
        _tools.value = null
        if (file.isEmpty()) return
        toolJob = scope.launch(Dispatchers.IO) {
            // Tool names come from the program's own comments (the same file the web UI shows).
            try {
                http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
                    .newCall(Request.Builder().url(fileUrl(file)).build()).execute().use { r ->
                        if (r.isSuccessful) _tools.value = ToolTable.parse(file, r.body.charStream().buffered().lineSequence())
                    }
            } catch (e: Exception) {
                _tools.value = ToolTable.parse(file, emptySequence())
            }
        }
        programTimeJob = scope.launch(Dispatchers.IO) {
            // The controller simulates the file on first request; poll until it reports a time.
            repeat(120) {
                try {
                    http.newCall(Request.Builder().url("$baseUrl/api/path/" + encodeName(file)).build()).execute().use { r ->
                        if (r.isSuccessful) {
                            val o = json.parseToJsonElement(r.body.string()).jsonObject
                            val progress = (o["progress"] as? JsonPrimitive)?.content?.toDoubleOrNull()
                            val time = (o["time"] as? JsonPrimitive)?.content?.toDoubleOrNull()
                            if (time != null && (progress == null || progress >= 1.0)) {
                                _programBounds.value = (o["bounds"] as? JsonObject)?.let { b ->
                                    fun axes(k: String) = (b[k] as? JsonObject)?.entries
                                        ?.mapNotNull { (a, v) -> (v as? JsonPrimitive)?.content?.toDoubleOrNull()?.let { a.first() to it } }
                                        ?.toMap() ?: emptyMap()
                                    PathBounds(axes("min"), axes("max"))
                                }
                                _programTime.value = time
                                return@launch
                            }
                        }
                    }
                } catch (e: Exception) { /* retry */ }
                delay(2000)
            }
        }
    }

    // ---------------------------------------------------------------- files

    /**
     * Fetches the controller's simulated toolpath for [file] (the same data its web 3D view uses).
     * Polls while the controller computes it, reporting progress 0..1. Read-only: never moves the machine.
     */
    suspend fun loadToolpath(file: String, onProgress: (Float) -> Unit): com.toddshop.onefinity.toolpath.Toolpath =
        withContext(Dispatchers.IO) {
            val base = "$baseUrl/api/path/" + encodeName(file)
            val slow = http.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
            var meta: JsonObject? = null
            for (attempt in 0 until 600) {
                slow.newCall(Request.Builder().url(base).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("controller returned HTTP ${r.code}")
                    val o = json.parseToJsonElement(r.body.string()).jsonObject
                    val progress = (o["progress"] as? JsonPrimitive)?.content?.toDoubleOrNull()
                    if (progress == null || progress >= 1.0) meta = o else onProgress(progress.toFloat())
                }
                if (meta != null) break
                delay(500)
            }
            val m = meta ?: throw IOException("controller took too long to compute the toolpath")
            fun bytes(suffix: String): ByteArray =
                slow.newCall(Request.Builder().url("$base/$suffix").build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("controller returned HTTP ${r.code} for $suffix")
                    r.body.bytes()
                }
            com.toddshop.onefinity.toolpath.Toolpath.parse(file, m, bytes("positions"), bytes("speeds"))
        }

    private fun encodeName(name: String) =URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    private fun fileUrl(name: String) = "$baseUrl/api/file/" + URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    /** Loads an already-uploaded file as the active program (the controller selects a file when it is fetched). */
    suspend fun selectFile(name: String): Boolean = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(fileUrl(name)).build()).execute().use { r ->
                r.body.source().let { src -> while (!src.exhausted()) src.skip(64 * 1024) }
                if (!r.isSuccessful) _events.value = "Could not load $name (HTTP ${r.code})"
                r.isSuccessful
            }
        } catch (e: IOException) {
            _events.value = "Could not load $name: ${e.message}"
            false
        }
    }

    /**
     * Uploads a G-code file, then registers it in the controller's folder list the same way the
     * web UI does (non_macros_list and the "default" folder in gcode_list) so it shows up there too.
     */
    suspend fun uploadFile(name: String, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val ok = try {
            http.newCall(Request.Builder().url(fileUrl(name)).put(bytes.toRequestBody(TEXT_TYPE)).build())
                .execute().use { it.isSuccessful }
        } catch (e: IOException) {
            _events.value = "Upload failed: ${e.message}"
            return@withContext false
        }
        if (!ok) { _events.value = "Upload of $name was rejected"; return@withContext false }

        val cfg = refreshConfig()
        if (cfg != null) {
            val current = _state.value.raw
            val nonMacros = (current["non_macros_list"] as? JsonArray ?: cfg["non_macros_list"] as? JsonArray ?: JsonArray(emptyList())).toMutableList()
            if (nonMacros.none { it.fileName() == name }) nonMacros.add(fileEntry(name))

            val folders = (current["gcode_list"] as? JsonArray ?: cfg["gcode_list"] as? JsonArray ?: JsonArray(emptyList())).toMutableList()
            val idx = folders.indexOfFirst { (it as? JsonObject)?.get("name")?.jsonPrimitive?.content == "default" }
            if (idx >= 0) {
                val f = folders[idx].jsonObject
                val files = (f["files"] as? JsonArray)?.toMutableList() ?: mutableListOf()
                if (files.none { it.fileName() == name }) files.add(fileEntry(name))
                folders[idx] = JsonObject(f + ("files" to JsonArray(files)))
            } else {
                folders.add(0, buildJsonObject {
                    put("name", "default"); put("type", "folder")
                    put("files", JsonArray(listOf(fileEntry(name))))
                })
            }
            val updated = JsonObject(cfg + mapOf("non_macros_list" to JsonArray(nonMacros), "gcode_list" to JsonArray(folders)))
            put("config/save", updated)
        }
        _events.value = "Uploaded $name"
        true
    }

    private fun JsonElement.fileName() = (this as? JsonObject)?.get("file_name")?.jsonPrimitive?.content
    private fun fileEntry(name: String) = buildJsonObject { put("file_name", JsonPrimitive(name)) }

    companion object {
        private const val TAG = "CncClient"
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        private val TEXT_TYPE = "text/plain".toMediaType()
        private fun fmt(v: Double): String =
            java.math.BigDecimal(v).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }
}
