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
        super.onServiceConnected()
        instance = this
        keyScope?.cancel()
        keyScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        keyScope?.launch {
            AppStore.volumeDownStop.collect { enabled ->
                if (!enabled) volumeDownCaptured.value = false
            }
        }
        keyScope?.launch {
            combine(
                AppStore.volumeDownStop,
                ClickEngine.status.map { it.running || it.recording }.distinctUntilChanged(),
                volumeDownCaptured
            ) { enabled, active, captured -> enabled && (active || captured) }
                .distinctUntilChanged()
                .collect { setVolumeKeyFilter(it) }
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
        if (instance !== this) return
        val active = ClickEngine.status.value.let { it.running || it.recording }
        val usingRoot = AppStore.clickBackend.value == ClickBackend.ROOT
        instance = null
        stopKeyWatch()
        ClickEngine.onAccessibilityLost()
        if (RunShutdown.accessibilityOff(usingRoot, active).stopOverlay && OverlayService.isRunning) {
            startService(
                Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_RELEASE)
            )
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val st = ClickEngine.status.value
        // Capture is published before stop so the filter does not drop for the
        // rest of this press when the run ends inside the stop callback.
        return EmergencyStop.dispatchVolumeDown(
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
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (!ClickEngine.status.value.recording) return
        // Ignore clicks on AutoClick's own overlay bar / popups during recording.
        if (event.packageName?.toString() == packageName) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            type != AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        ) return
        val node = event.source ?: return
        try {
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            if (rect.isEmpty) return
            ClickEngine.onAccessibilityClick(rect.centerX().toFloat(), rect.centerY().toFloat())
        } finally {
            // AccessibilityNodeInfo.recycle() deprecated/no-op on modern APIs — do not call.
        }
    }

    override fun onInterrupt() {}

    private fun stopKeyWatch() {
        keyScope?.cancel()
        keyScope = null
        volumeDownCaptured.value = false
        setVolumeKeyFilter(false)
    }

    /** Request key filtering only while volume-down stop can actually fire. */
    private fun setVolumeKeyFilter(enabled: Boolean) {
        try {
            val info = serviceInfo ?: return
            val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            val has = info.flags and flag != 0
            if (has == enabled) return
            info.flags = if (enabled) info.flags or flag else info.flags and flag.inv()
            serviceInfo = info
        } catch (_: Exception) {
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
        } catch (_: Exception) {
            return emptyList()
        } ?: return emptyList()
        val out = ArrayList<String>(wins.size)
        for (w in wins) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val pkg = try {
                w.root?.packageName?.toString()
            } catch (_: Exception) {
                null
            } ?: continue
            if (pkg.isNotBlank()) out.add(pkg)
        }
        return out
    }
}
