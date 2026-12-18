package com.toddshop.onefinity.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.toddshop.onefinity.MainActivity
import com.toddshop.onefinity.OnefinityApp
import com.toddshop.onefinity.R
import com.toddshop.onefinity.cnc.ConnectionStatus
import com.toddshop.onefinity.cnc.MachineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Runs only while job alerts are turned on. Keeps the controller connection alive with the screen off and
 * posts a notification when a job finishes, stops, waits for Todd, hits an error, or is about to end.
 * Android requires a visible "watching" notification while it runs.
 */
class AlertService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val watcher = JobWatcher()
    private var lastOngoing = ""
    private var lastOngoingAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        startForeground(ONGOING_ID, ongoing("Connecting to the Onefinity…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)

        val app = application as OnefinityApp
        val cnc = app.cnc
        scope.launch {
            combine(cnc.state, cnc.status, cnc.programTime, app.settings) { st, status, total, s -> Quad(st, status, total, s) }
                .collect { (st, status, total, s) ->
                    val prefs = s?.alerts ?: return@collect
                    if (!prefs.enabled) { stopSelf(); return@collect }
                    watcher.update(st, status, total, prefs).forEach(::post)
                    updateOngoing(st, status, total)
                }
        }
        // A dropped connection sends no state changes, so check now and then too.
        scope.launch {
            while (isActive) {
                delay(15_000)
                val prefs = app.settings.value?.alerts ?: continue
                watcher.update(cnc.state.value, cnc.status.value, cnc.programTime.value, prefs).forEach(::post)
                updateOngoing(cnc.state.value, cnc.status.value, cnc.programTime.value)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private data class Quad(val st: MachineState, val status: ConnectionStatus, val total: Double?, val s: com.toddshop.onefinity.settings.AppSettings?)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun ongoing(text: String): Notification =
        NotificationCompat.Builder(this, CH_WATCH)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Watching the Onefinity")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp())
            .build()

    private fun updateOngoing(st: MachineState, status: ConnectionStatus, total: Double?) {
        val text = when {
            status != ConnectionStatus.Connected -> "Not connected to the controller"
            st.isRunning || st.isHolding -> {
                val left = total?.let { (it - st.planTime).coerceAtLeast(0.0) }
                val pct = total?.takeIf { it > 0 }?.let { (st.planTime / it * 100).toInt().coerceIn(0, 100) }
                listOfNotNull(st.displayState.lowercase().replaceFirstChar { it.uppercase() }, pct?.let { "$it%" },
                    left?.let { "about ${(it / 60).toInt()} min left" }).joinToString(" · ")
            }
            else -> st.displayState.lowercase().replaceFirstChar { it.uppercase() }.ifEmpty { "Connected" }
        }
        val now = System.currentTimeMillis()
        // The text changes every second while running; refresh at most every 20 s.
        if (text == lastOngoing || (now - lastOngoingAt < 20_000 && text.substringBefore(" ·") == lastOngoing.substringBefore(" ·"))) return
        lastOngoing = text; lastOngoingAt = now
        NotificationManagerCompat.from(this).takeIf { canNotify(this) }?.notify(ONGOING_ID, ongoing(text))
    }

    private fun post(a: JobAlert) {
        if (!canNotify(this)) return
        val n = NotificationCompat.Builder(this, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(a.title)
            .setContentText(a.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (a.kind == AlertKind.Error) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(this).notify(ALERT_BASE + a.kind.ordinal, n)
    }

    companion object {
        private const val CH_ALERTS = "job_alerts"
        private const val CH_WATCH = "watching"
        private const val ONGOING_ID = 1
        private const val ALERT_BASE = 100

        fun canNotify(ctx: Context) =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun createChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Job alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Job finished, stopped, waiting for you, errors, and ending soon"
            })
            nm.createNotificationChannel(NotificationChannel(CH_WATCH, "Watching the machine", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while job alerts are on"
            })
        }

        /** Start or stop to match the setting. Call from a visible screen (Android won't start it from the background). */
        fun sync(ctx: Context, enabled: Boolean) {
            val i = Intent(ctx, AlertService::class.java)
            if (enabled && canNotify(ctx)) ContextCompat.startForegroundService(ctx, i) else ctx.stopService(i)
        }
    }
}
