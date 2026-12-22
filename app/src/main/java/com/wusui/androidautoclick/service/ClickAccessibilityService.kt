package com.wusui.androidautoclick.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.wusui.androidautoclick.engine.ClickEngine

class ClickAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ClickAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
            ClickEngine.stop()
            ClickEngine.stopRecording()
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            ClickEngine.stop()
            ClickEngine.stopRecording()
        }
        super.onDestroy()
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
