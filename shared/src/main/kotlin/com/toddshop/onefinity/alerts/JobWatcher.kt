package com.toddshop.onefinity.alerts

import com.toddshop.onefinity.cnc.ConnectionStatus
import com.toddshop.onefinity.cnc.MachineState

/** Which job alerts Todd wants. Everything is off until he turns alerts on. */
data class AlertPrefs(
    val enabled: Boolean = false,
    val finished: Boolean = true,
    val paused: Boolean = true,
    val errors: Boolean = true,
    /** Minutes before the end for an "ending soon" alert; 0 = off. */
    val endingSoonMinutes: Int = 5,
) {
    companion object {
        val LEAD_CHOICES = listOf(0, 2, 5, 10, 15)
    }
}

enum class AlertKind { Finished, Stopped, Paused, Error, EndingSoon }

data class JobAlert(val kind: AlertKind, val title: String, val text: String)

/**
 * Turns the controller's live state into job alerts: finished, stopped, paused for the operator (a G-code
 * message or tool change), errors (E-stop, lost contact during a job) and "ending soon". Shared by both apps;
 * each app decides how to show them. Feed it every state change, plus a tick now and then so a lost connection
 * is noticed.
 */
class JobWatcher {
    private var active = false
    private var file = ""
    private var macro = false
    private var stopRequested = false
    private var endingSoonSent = false
    private var lastPauseKey: String? = null
    private var lostSince: Long? = null
    private var lostSent = false

    /** True while a program is running or paused, for the apps' "watching" status. */
    val jobActive: Boolean get() = active

    fun update(
        st: MachineState,
        status: ConnectionStatus,
        totalSeconds: Double?,
        prefs: AlertPrefs,
        nowMs: Long = System.currentTimeMillis(),
    ): List<JobAlert> {
        val out = mutableListOf<JobAlert>()

        // A job in progress and the connection drops: the controller may have crashed or lost power.
        if (status != ConnectionStatus.Connected) {
            if (active) {
                val since = lostSince ?: nowMs.also { lostSince = it }
                if (!lostSent && nowMs - since > 45_000) {
                    lostSent = true
                    if (prefs.errors) out += JobAlert(AlertKind.Error, "Lost contact with the Onefinity",
                        "No word from the controller for 45 seconds during ${name()}. Check the machine.")
                }
            }
            return out
        }
        if (lostSince != null) {
            lostSince = null
            if (lostSent && active && prefs.errors && st.raw.isNotEmpty())
                out += JobAlert(AlertKind.Error, "Back in contact", "The controller is answering again (${st.displayState}).")
            lostSent = false
        }
        if (st.raw.isEmpty()) return out

        val running = st.cycle == "running"
        if (!active) {
            if (running && st.selectedFile.isNotEmpty()) {
                active = true
                file = st.selectedFile
                macro = st.isMacro(file)
                stopRequested = false
                endingSoonSent = false
                lastPauseKey = null
            }
            return out
        }

        if (st.state == "STOPPING" || st.pauseReason == "User stop") stopRequested = true

        if (st.estopped) {
            active = false
            if (prefs.errors) out += JobAlert(AlertKind.Error, "E-stop during ${name()}", "The job was stopped by an E-stop.")
            return out
        }

        if (st.isHolding) {
            val text = st.operatorPause
            val key = text?.let { "$it#${st.messages.lastOrNull()?.id}" }
            if (text != null && key != lastPauseKey) {
                lastPauseKey = key
                if (prefs.paused) out += JobAlert(AlertKind.Paused, "${name().replaceFirstChar { it.uppercase() }} is waiting for you", text)
            }
        } else {
            lastPauseKey = null
        }

        val lead = prefs.endingSoonMinutes
        if (!macro && lead > 0 && !endingSoonSent && totalSeconds != null && totalSeconds > lead * 60 + 60 && st.isRunning) {
            val remaining = totalSeconds - st.planTime
            if (remaining in 0.0..(lead * 60.0)) {
                endingSoonSent = true
                out += JobAlert(AlertKind.EndingSoon, "About $lead minutes left", "$file is nearly done.")
            }
        }

        if (!running) {
            active = false
            if (!macro && prefs.finished) out += if (stopRequested)
                JobAlert(AlertKind.Stopped, "Job stopped", "$file was stopped before the end.")
            else
                JobAlert(AlertKind.Finished, "Job finished", "$file is done.")
        }
        return out
    }

    private fun name() = if (macro) "the macro $file" else "the job"
}
