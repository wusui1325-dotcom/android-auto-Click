package com.wusui.androidautoclick.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.engine.RunShutdown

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
        ClickEngine.onAccessibilityLost()
        if (RunShutdown.accessibilityOff(usingRoot, active).stopOverlay && OverlayService.isRunning) {
            startService(
                Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_RELEASE)
            )
        }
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
}
