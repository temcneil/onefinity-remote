package com.toddshop.onefinity

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.toddshop.onefinity.cnc.ConnectionStatus
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.toddshop.onefinity.ui.ControlLandscape
import com.toddshop.onefinity.ui.MonitorLandscape
import com.toddshop.onefinity.ui.ControlScreen
import com.toddshop.onefinity.ui.FilesScreen
import com.toddshop.onefinity.ui.MonitorScreen
import com.toddshop.onefinity.ui.SettingsScreen

private enum class Tab(val label: String, val glyph: String) {
    Monitor("Monitor", "◉"), Control("Control", "✥"), Files("Files", "☰"), History("History", "◷")
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Keep the screen on while watching a job.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val settings by vm.settings.collectAsState()
            val accent = com.toddshop.onefinity.theme.Accent.fromKey(settings?.accent)
            MaterialTheme(colorScheme = accent.scheme(isSystemInDarkTheme())) {
                val state by vm.cnc.state.collectAsState()
                val status by vm.cnc.status.collectAsState()
                val video by vm.video.collectAsState()
                val event by vm.cnc.events.collectAsState()
                var tab by rememberSaveable { mutableStateOf(Tab.Monitor) }
                var showSettings by rememberSaveable { mutableStateOf(false) }
                val snackbar = remember { SnackbarHostState() }
                val connected = status == ConnectionStatus.Connected

                LaunchedEffect(event) {
                    event?.let { snackbar.showSnackbar(it); vm.cnc.consumeEvent() }
                }
                BackHandler(enabled = showSettings) { showSettings = false }

                // Job alerts run in a background service while they are switched on.
                val alertsOn = settings?.alerts?.enabled
                LaunchedEffect(alertsOn) { if (alertsOn != null) com.toddshop.onefinity.alerts.AlertService.sync(this@MainActivity, alertsOn) }

                // A G-code message, tool change or M0/M1 pause pops up on any screen.
                com.toddshop.onefinity.sharedui.OperatorPauseDialog(
                    state,
                    onContinue = { id -> vm.run { unpause(); if (id != null) ackMessage(id) } },
                    onStop = { id -> vm.run { stop(); if (id != null) ackMessage(id) } },
                )

                // Landscape Monitor and Control go full screen: no title bar, no tabs, system bars hidden.
                val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                val s0 = settings
                val fullScreen = landscape && !showSettings && s0 != null && (tab == Tab.Monitor || tab == Tab.Control)
                LaunchedEffect(fullScreen) {
                    val ctl = WindowCompat.getInsetsController(window, window.decorView)
                    if (fullScreen) {
                        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        ctl.hide(WindowInsetsCompat.Type.systemBars())
                    } else {
                        ctl.show(WindowInsetsCompat.Type.systemBars())
                    }
                }
                if (fullScreen && s0 != null) {
                    // Surface supplies the theme's text colour (a bare Box left text black on the dark background).
                    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize().displayCutoutPadding()) {
                            if (tab == Tab.Monitor) MonitorLandscape(vm, state, connected, s0, video)
                            else ControlLandscape(vm, state, connected)
                            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                    return@MaterialTheme
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    if (showSettings) "Settings" else when (status) {
                                        ConnectionStatus.Connected -> "Onefinity Remote"
                                        ConnectionStatus.Connecting -> "Connecting…"
                                        ConnectionStatus.Disconnected -> "Offline"
                                    }
                                )
                            },
                            actions = {
                                TextButton(onClick = { showSettings = !showSettings }) { Text(if (showSettings) "Close" else "Settings") }
                            },
                        )
                    },
                    bottomBar = {
                        if (!showSettings) NavigationBar {
                            Tab.entries.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t, onClick = { tab = t },
                                    icon = {
                                        if (t == Tab.History && state.maintDue > 0)
                                            androidx.compose.material3.BadgedBox(badge = { androidx.compose.material3.Badge { Text("${state.maintDue}") } }) { Text(t.glyph) }
                                        else Text(t.glyph)
                                    },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                    },
                    snackbarHost = { SnackbarHost(snackbar) },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        val s = settings
                        when {
                            s == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                            showSettings -> SettingsScreen(s) { vm.saveSettings(it); showSettings = false }
                            tab == Tab.Monitor -> MonitorScreen(vm, state, connected, s, video)
                            tab == Tab.Control -> ControlScreen(vm, state, connected)
                            tab == Tab.Files -> FilesScreen(vm, state, connected)
                            tab == Tab.History -> com.toddshop.onefinity.sharedui.ShopRecords(vm.cnc, state.maintDue, Modifier.fillMaxSize().padding(androidx.compose.ui.unit.Dp(12f)))
                        }
                    }
                }
            }
        }
    }
}
