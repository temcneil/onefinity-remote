package com.toddshop.onefinity.desktop

import com.toddshop.onefinity.alerts.AlertKind
import com.toddshop.onefinity.alerts.JobAlert
import com.toddshop.onefinity.alerts.JobWatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.Toolkit

/**
 * Job alerts on Windows: the same shared watcher as the phone, shown as Windows notifications from a tray icon.
 * The tray icon only exists while alerts are on.
 */
class DesktopAlerts(private val vm: AppModel) {
    private val watcher = JobWatcher()
    private var tray: TrayIcon? = null

    fun start() {
        val cnc = vm.cnc
        vm.scope.launch {
            combine(cnc.state, cnc.status, cnc.programTime, vm.settings) { st, status, total, s -> listOf(st, status, total, s) }
                .collect { (st, status, total, s) ->
                    s as AppSettings
                    showTray(s.alerts.enabled)
                    if (s.alerts.enabled) watcher.update(
                        st as com.toddshop.onefinity.cnc.MachineState,
                        status as com.toddshop.onefinity.cnc.ConnectionStatus,
                        total as Double?, s.alerts,
                    ).forEach(::show)
                }
        }
        // A dropped connection sends no updates, so look now and then.
        vm.scope.launch {
            while (isActive) {
                delay(15_000)
                val p = vm.settings.value.alerts
                if (p.enabled) watcher.update(cnc.state.value, cnc.status.value, cnc.programTime.value, p).forEach(::show)
            }
        }
    }

    private fun showTray(on: Boolean) {
        if (!SystemTray.isSupported()) return
        val st = SystemTray.getSystemTray()
        if (on && tray == null) {
            val img = Thread.currentThread().contextClassLoader.getResource("icon.png")?.let { Toolkit.getDefaultToolkit().getImage(it) } ?: return
            tray = TrayIcon(img, "Onefinity Remote: job alerts on").apply {
                isImageAutoSize = true
                addActionListener { vm.window?.let { w -> w.isVisible = true; w.extendedState = w.extendedState and java.awt.Frame.ICONIFIED.inv(); w.toFront() } }
            }
            runCatching { st.add(tray) }.onFailure { tray = null }
        } else if (!on && tray != null) {
            st.remove(tray)
            tray = null
        }
    }

    private fun show(a: JobAlert) {
        val t = tray ?: return
        t.displayMessage(a.title, a.text, if (a.kind == AlertKind.Error) TrayIcon.MessageType.ERROR else TrayIcon.MessageType.INFO)
    }

    fun close() {
        tray?.let { runCatching { SystemTray.getSystemTray().remove(it) } }
        tray = null
    }
}
