package com.toddshop.onefinity

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.toddshop.onefinity.cnc.CncClient
import com.toddshop.onefinity.settings.AppSettings
import com.toddshop.onefinity.settings.SettingsRepository
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VideoSource { Controller, Tapo }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SettingsRepository(app)
    val cnc = CncClient(viewModelScope)

    val settings: StateFlow<AppSettings?> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // The controller camera is unplugged for now, so the Tapo is the only source.
    private val _video = MutableStateFlow(VideoSource.Tapo)
    val video = _video.asStateFlow()
    fun toggleVideo() { _video.value = if (_video.value == VideoSource.Controller) VideoSource.Tapo else VideoSource.Controller }

    // Control-tab choices live here so they survive rotating between portrait and landscape.
    var shuttleMode by androidx.compose.runtime.mutableStateOf(false)
    var shuttleFast by androidx.compose.runtime.mutableStateOf(true)
    var jogStepIndex by androidx.compose.runtime.mutableIntStateOf(1)

    private val _uploading = MutableStateFlow(false)
    val uploading: StateFlow<Boolean> = _uploading.asStateFlow()

    init {
        viewModelScope.launch {
            settings.collect { s -> if (s != null) cnc.connect(s.controllerHost) }
        }
        viewModelScope.launch {
            cnc.state.collect { st -> if (st.raw.isNotEmpty()) cnc.refreshProgramTime(st.selectedFile, st.selectedTime) }
        }
    }

    fun saveSettings(s: AppSettings) = viewModelScope.launch { repo.save(s) }

    fun run(block: suspend CncClient.() -> Unit) = viewModelScope.launch { cnc.block() }

    fun upload(uri: Uri) = viewModelScope.launch {
        _uploading.value = true
        try {
            val resolver = getApplication<Application>().contentResolver
            val (name, bytes) = withContext(Dispatchers.IO) {
                val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment ?: "upload.nc"
                name to (resolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0))
            }
            val ext = name.substringAfterLast('.', "").lowercase()
            when {
                ext !in setOf("nc", "ngc", "gcode", "gc") -> cnc.notify("The controller only accepts .nc, .ngc, .gcode or .gc files")
                bytes.isEmpty() -> cnc.notify("$name is empty")
                else -> cnc.uploadFile(name, bytes)
            }
        } finally {
            _uploading.value = false
        }
    }

    override fun onCleared() {
        cnc.disconnect()
    }
}
