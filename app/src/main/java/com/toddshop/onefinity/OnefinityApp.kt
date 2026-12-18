package com.toddshop.onefinity

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.toddshop.onefinity.cnc.CncClient
import com.toddshop.onefinity.settings.AppSettings
import com.toddshop.onefinity.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * One controller connection for the whole app, shared by the screens and the job-alert service, so alerts keep
 * working with the screen off. The connection stays open while a screen is showing or job alerts are on.
 */
class OnefinityApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    lateinit var repo: SettingsRepository
        private set
    val cnc by lazy { CncClient(scope) }
    lateinit var settings: StateFlow<AppSettings?>
        private set
    private val visibleScreens = MutableStateFlow(0)

    override fun onCreate() {
        super.onCreate()
        repo = SettingsRepository(this)
        settings = repo.settings.stateIn(scope, SharingStarted.Eagerly, null)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { visibleScreens.value++ }
            override fun onActivityStopped(a: Activity) { visibleScreens.value = (visibleScreens.value - 1).coerceAtLeast(0) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })

        scope.launch {
            combine(settings, visibleScreens) { s, v -> s to v }.collect { (s, visible) ->
                if (s == null) return@collect
                if (visible > 0 || s.alerts.enabled) cnc.connect(s.controllerHost) else cnc.disconnect()
            }
        }
        scope.launch {
            cnc.state.collect { st -> if (st.raw.isNotEmpty()) cnc.refreshProgramTime(st.selectedFile, st.selectedTime) }
        }
    }
}
