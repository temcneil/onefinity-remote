package com.toddshop.onefinity.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.foundation.layout.fillMaxSize
import com.toddshop.onefinity.desktop.ui.Dashboard
import com.toddshop.onefinity.desktop.video.Vlc

/** Writes any crash to %APPDATA%\OnefinityRemote\crash.log, so a report can include the real error. */
fun logCrash(where: String, e: Throwable) = runCatching {
    val dir = java.io.File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "OnefinityRemote").apply { mkdirs() }
    val f = java.io.File(dir, "crash.log")
    if (f.length() > 1_000_000) f.delete()
    f.appendText("\n=== ${java.time.LocalDateTime.now()} $where (version ${BuildInfo.VERSION})\n" + e.stackTraceToString())
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun main() {
    Thread.setDefaultUncaughtExceptionHandler { t, e -> logCrash("thread ${t.name}", e) }
    runApp()
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun runApp() = application {
    val vm = remember { AppModel() }
    val windowState = rememberWindowState(placement = WindowPlacement.Maximized, size = DpSize(1600.dp, 900.dp))
    val icon = remember {
        Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")?.use { BitmapPainter(loadImageBitmap(it)) }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.window.LocalWindowExceptionHandlerFactory provides androidx.compose.ui.window.WindowExceptionHandlerFactory { w ->
            val fallback = androidx.compose.ui.window.DefaultWindowExceptionHandlerFactory.exceptionHandler(w)
            androidx.compose.ui.window.WindowExceptionHandler { e -> logCrash("window", e); fallback.onException(e) }
        },
    ) {
    Window(
        onCloseRequest = { vm.close(); Vlc.release(); exitApplication() },
        title = "Onefinity Remote",
        state = windowState,
        icon = icon,
        onPreviewKeyEvent = { handleWindowKey(vm, it) || handleJogKey(vm, it) },
    ) {
        vm.window = window
        LaunchedEffect(vm.fullScreen) {
            if (vm.fullScreen) {
                windowState.placement = WindowPlacement.Fullscreen
            } else if (windowState.placement == WindowPlacement.Fullscreen) {
                // Going straight from full screen to maximised can leave the window stuck borderless on Windows:
                // step through a normal window first.
                windowState.placement = WindowPlacement.Floating
                kotlinx.coroutines.delay(150)
                windowState.placement = WindowPlacement.Maximized
                windowState.isMinimized = false
            }
        }
        // If Windows takes the app out of full screen by itself (minimise, another window), follow it, so the
        // button never gets stuck saying the wrong thing.
        LaunchedEffect(Unit) {
            androidx.compose.runtime.snapshotFlow { windowState.placement to windowState.isMinimized }.collect { (p, min) ->
                if (vm.fullScreen && (p != WindowPlacement.Fullscreen || min)) vm.fullScreen = false
            }
        }
        // Losing focus (alt-tab, another window) must never leave a jog running.
        val focused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(focused) { if (!focused) { vm.releaseAllJog(); heldKeys.clear() } }
        val settings by vm.settings.collectAsState()
        MaterialTheme(colorScheme = com.toddshop.onefinity.theme.Accent.fromKey(settings.accent).scheme(dark = true)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Dashboard(vm)
            }
        }
    }
    }
}

private val heldKeys = mutableSetOf<Key>()

/** F11 toggles fullscreen; Esc leaves it (and still stops any keyboard jog). */
private fun handleWindowKey(vm: AppModel, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    return when {
        e.key == Key.F11 -> { vm.fullScreen = !vm.fullScreen; true }
        e.key == Key.Escape && vm.fullScreen && !vm.modalOpen -> {
            vm.fullScreen = false
            vm.releaseAllJog(); heldKeys.clear()
            true
        }
        else -> false
    }
}

/**
 * Keyboard jogging, only while the "Keyboard jog" switch is on and no Files/Settings window is open:
 * arrows move X/Y, Page Up/Down move Z. In step mode each key press is one step (holding doesn't repeat);
 * in shuttle mode the axis moves while the key is held. Esc stops all jogging.
 */
private fun handleJogKey(vm: AppModel, e: KeyEvent): Boolean {
    if (!vm.keyboardJog || vm.modalOpen) return false
    val dir: Pair<Char, Int> = when (e.key) {
        Key.DirectionLeft -> 'x' to -1
        Key.DirectionRight -> 'x' to 1
        Key.DirectionUp -> 'y' to 1
        Key.DirectionDown -> 'y' to -1
        Key.PageUp -> 'z' to 1
        Key.PageDown -> 'z' to -1
        Key.Escape -> { if (e.type == KeyEventType.KeyDown) { vm.releaseAllJog(); heldKeys.clear() }; return true }
        else -> return false
    }
    val (axis, sign) = dir
    when (e.type) {
        KeyEventType.KeyDown -> {
            if (!heldKeys.add(e.key)) return true // auto-repeat: ignore
            val st = vm.cnc.state.value
            if (vm.shuttleMode) {
                when (axis) { 'x' -> vm.keyX = sign.toFloat(); 'y' -> vm.keyY = sign.toFloat(); else -> vm.keyZ = sign.toFloat() }
            } else if (st.isReady) {
                vm.cnc.jog(axis, sign * vm.jogStep(st.metric), st.metric)
            }
        }
        KeyEventType.KeyUp -> {
            heldKeys.remove(e.key)
            when (axis) { 'x' -> vm.keyX = 0f; 'y' -> vm.keyY = 0f; else -> vm.keyZ = 0f }
        }
    }
    return true
}
