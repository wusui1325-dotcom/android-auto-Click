package com.wusui.androidautoclick.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.engine.RunShutdown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ClickAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ClickAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }

    private var keyScope: CoroutineScope? = null

    /**
     * True from the volume-down ACTION_DOWN we consumed until its ACTION_UP.
     * The key filter stays requested for that tail so the rest of the press
     * cannot change the media volume after the run has already stopped.
     */
    private val volumeDownCaptured = MutableStateFlow(false)

    override fun onServiceConnected() {
        try {
            super.onServiceConnected()
            instance = this
            keyScope?.cancel()
            keyScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            keyScope?.launch {
                AppStore.volumeDownStop.collect { enabled ->
                    if (!enabled) volumeDownCaptured.value = false
                }
            }
            // Dynamically toggle BOTH key filtering AND eventTypes so the service
            // receives zero background accessibility IPC wakeups when not recording.
            // Eliminating idle event wakeups prevents OEM battery/power monitors
            // from killing the process and disabling accessibility permission.
            keyScope?.launch {
                combine(
                    AppStore.volumeDownStop,
                    ClickEngine.status.map { it.running }.distinctUntilChanged(),
                    ClickEngine.status.map { it.recording }.distinctUntilChanged(),
                    volumeDownCaptured
                ) { volEnabled, running, recording, captured ->
                    val wantKeyFilter = volEnabled && (running || recording || captured)
                    wantKeyFilter to recording
                }
                    .distinctUntilChanged()
                    .collect { (wantKeyFilter, recording) ->
                        syncServiceInfo(filterKeys = wantKeyFilter, listenClicks = recording)
                    }
            }
        } catch (_: Throwable) {
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        detach()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    private fun detach() {
        try {
            if (instance !== this) return
            val active = ClickEngine.status.value.let { it.running || it.recording }
            val usingRoot = AppStore.clickBackend.value == ClickBackend.ROOT
            instance = null
            stopKeyWatch()
            ClickEngine.onAccessibilityLost()
            if (RunShutdown.accessibilityOff(usingRoot, active).stopOverlay && OverlayService.isRunning) {
                // Use direct in-process release instead of background startService()
                // to avoid IllegalStateException crashes on Android 8+.
                OverlayService.requestRelease()
            }
        } catch (_: Throwable) {
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        return try {
            val st = ClickEngine.status.value
            // Capture is published before stop so the filter does not drop for the
            // rest of this press when the run ends inside the stop callback.
            EmergencyStop.dispatchVolumeDown(
                optionEnabled = AppStore.volumeDownStop.value,
                running = st.running,
                recording = st.recording,
                action = event.action,
                keyCode = event.keyCode,
                pressCaptured = volumeDownCaptured.value,
                repeatCount = event.repeatCount,
                setCaptured = { volumeDownCaptured.value = it },
                stopPlayback = { ClickEngine.stop() },
                stopRecording = { ClickEngine.stopRecording() }
            )
        } catch (_: Throwable) {
            false
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!ClickEngine.status.value.recording) return
        try {
            // Ignore clicks on AutoClick's own overlay bar / popups during recording.
            if (event.packageName?.toString() == packageName) return
            val type = event.eventType
            if (type != AccessibilityEvent.TYPE_VIEW_CLICKED &&
                type != AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
            ) return
            val node = event.source ?: return
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            if (rect.isEmpty) return
            ClickEngine.onAccessibilityClick(rect.centerX().toFloat(), rect.centerY().toFloat())
        } catch (_: Throwable) {
            // Never let an uncaught exception escape onAccessibilityEvent,
            // or Android will immediately disable the AccessibilityService.
        }
    }

    override fun onInterrupt() {}

    private fun stopKeyWatch() {
        try {
            keyScope?.cancel()
            keyScope = null
            volumeDownCaptured.value = false
            syncServiceInfo(filterKeys = false, listenClicks = false)
        } catch (_: Throwable) {
        }
    }

    /**
     * Request key filtering only while volume-down stop can actually fire,
     * and request click events ONLY while recording is active so idle CPU/IPC
     * wakeups stay at zero.
     */
    private fun syncServiceInfo(filterKeys: Boolean, listenClicks: Boolean) {
        try {
            val info = serviceInfo ?: return
            val keyFlag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            val newFlags = if (filterKeys) info.flags or keyFlag else info.flags and keyFlag.inv()
            val newEventTypes = if (listenClicks) {
                AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
            } else {
                0
            }
            if (info.flags == newFlags && info.eventTypes == newEventTypes) return
            info.flags = newFlags
            info.eventTypes = newEventTypes
            serviceInfo = info
        } catch (_: Throwable) {
        }
    }

    /**
     * Application-window packages, top-most first.
     * The service can already see these windows (flagRetrieveInteractiveWindows);
     * this does not request Usage Stats.
     */
    fun applicationPackagesTopFirst(): List<String> {
        val wins = try {
            windows
        } catch (_: Throwable) {
            return emptyList()
        } ?: return emptyList()
        val out = ArrayList<String>(wins.size)
        for (w in wins) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val pkg = try {
                w.root?.packageName?.toString()
            } catch (_: Throwable) {
                null
            } ?: continue
            if (pkg.isNotBlank()) out.add(pkg)
        }
        return out
    }
}
