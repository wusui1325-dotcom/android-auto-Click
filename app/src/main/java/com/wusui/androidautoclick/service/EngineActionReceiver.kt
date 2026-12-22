package com.wusui.androidautoclick.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.engine.NotificationActions

class EngineActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val kind = when (intent?.action) {
            ACTION_STOP -> NotificationActions.Kind.STOP
            ACTION_TOGGLE -> NotificationActions.Kind.TOGGLE
            else -> return
        }
        val plan = NotificationActions.plan(kind, OverlayService.isRunning)
        if (plan.togglePlayback) {
            ClickEngine.toggle()
            return
        }
        if (plan.stopPlayback) ClickEngine.stop()
        if (plan.stopRecording) ClickEngine.stopRecording()
        if (plan.cancelRunningNotification) ClickNotification.cancel(context)
        if (plan.cancelOverlayNotification) ClickNotification.cancelOverlay(context)
    }

    companion object {
        const val ACTION_STOP = "com.wusui.androidautoclick.action.STOP"
        const val ACTION_TOGGLE = "com.wusui.androidautoclick.action.TOGGLE"
    }
}
