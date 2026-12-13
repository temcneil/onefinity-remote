package com.toddshop.onefinity.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.toddshop.onefinity.MainViewModel
import com.toddshop.onefinity.cnc.MachineState

@Composable
fun FilesScreen(vm: MainViewModel, state: MachineState, connected: Boolean) {
    val uploading by vm.uploading.collectAsState()
    var filter by remember { mutableStateOf("") }
    var toLoad by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.upload(uri)
    }
    val canChange = connected && state.isReady
    val files = state.files.filter { filter.isBlank() || it.contains(filter, ignoreCase = true) }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = canChange && !uploading, modifier = Modifier.weight(1f)) {
                Text("Upload from phone")
            }
        }
        if (uploading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Loaded: ${state.selectedFile.ifEmpty { "none" }}", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(filter, { filter = it }, label = { Text("Search files on controller") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text(
            if (canChange) "Tap a file to load it or preview its toolpath."
            else "Tap a file to preview its toolpath. Files can be loaded when the machine is READY.",
            style = MaterialTheme.typography.bodySmall,
        )
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(files, key = { it }) { name ->
                val selected = name == state.selectedFile
                ListItem(
                    headlineContent = { Text(name, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
                    supportingContent = if (selected) ({ Text("Loaded") }) else null,
                    colors = if (selected) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ListItemDefaults.colors(),
                    modifier = Modifier.clickable { toLoad = name },
                )
                HorizontalDivider()
            }
        }
    }

    // Tapping a file asks whether to load it or preview its toolpath (the preview can also load it).
    toLoad?.let { name ->
        val loaded = name == state.selectedFile
        AlertDialog(
            onDismissRequest = { toLoad = null },
            title = { Text(name, style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    when {
                        loaded -> "This file is already loaded."
                        canChange -> "Load it as the active program, or preview its toolpath first? Loading won't start the job; it only starts when you press Start."
                        else -> "Files can be loaded when the machine is READY. You can still preview the toolpath."
                    },
                )
            },
            confirmButton = {
                if (!loaded) {
                    TextButton(onClick = { vm.run { selectFile(name) }; toLoad = null }, enabled = canChange) { Text("Load") }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { toLoad = null }) { Text("Cancel") }
                    TextButton(onClick = { preview = name; toLoad = null }) { Text("Preview") }
                }
            },
        )
    }
    preview?.let { name ->
        ToolpathPreview(vm, name, state, canLoad = canChange, onDismiss = { preview = null })
    }
}
