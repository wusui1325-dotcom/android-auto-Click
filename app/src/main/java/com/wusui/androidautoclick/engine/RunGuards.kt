package com.wusui.androidautoclick.engine

/**
 * Rules for starting one mode while the other is active, for a notification
 * action after the overlay service is gone, and for an accessibility disconnect.
 */
object EngineSession {
    enum class Start {
        PROCEED,
        ALREADY_RUNNING,
        ALREADY_RECORDING,
        BLOCKED_BY_RECORDING,
        BLOCKED_BY_PLAYBACK
    }

    data class AccessibilityLoss(
        val stopPlayback: Boolean,
        val stopRecording: Boolean,
        val reportDisconnect: Boolean
    )

    fun requestPlayback(running: Boolean, recording: Boolean): Start = when {
        running -> Start.ALREADY_RUNNING
        recording -> Start.BLOCKED_BY_RECORDING
        else -> Start.PROCEED
    }

    fun requestRecording(running: Boolean, recording: Boolean): Start = when {
        recording -> Start.ALREADY_RECORDING
        running -> Start.BLOCKED_BY_PLAYBACK
        else -> Start.PROCEED
    }

    /**
     * Root playback does not use the accessibility service. Recording always does.
     * A disconnect must not kill a root run, and must not leave a recording armed.
     */
    fun accessibilityLost(usingRoot: Boolean, running: Boolean, recording: Boolean): AccessibilityLoss {
        val stopPlayback = running && !usingRoot
        return AccessibilityLoss(
            stopPlayback = stopPlayback,
            stopRecording = recording,
            reportDisconnect = stopPlayback
        )
    }
}

/** Stop / toggle from the notification, including after the overlay process has died. */
object NotificationActions {
    enum class Kind { STOP, TOGGLE }

    data class Plan(
        val stopPlayback: Boolean,
        val stopRecording: Boolean,
        val togglePlayback: Boolean,
        val cancelRunningNotification: Boolean,
        /** The foreground-service notification. Cancel it only when that service is already gone. */
        val cancelOverlayNotification: Boolean
    )

    fun plan(kind: Kind, overlayServiceRunning: Boolean): Plan = when (kind) {
        Kind.STOP -> Plan(
            stopPlayback = true,
            stopRecording = true,
            togglePlayback = false,
            cancelRunningNotification = true,
            cancelOverlayNotification = !overlayServiceRunning
        )
        Kind.TOGGLE -> if (overlayServiceRunning) {
            Plan(
                stopPlayback = false,
                stopRecording = false,
                togglePlayback = true,
                cancelRunningNotification = false,
                cancelOverlayNotification = false
            )
        } else {
            // Do not start a hidden run from a leftover action.
            Plan(
                stopPlayback = true,
                stopRecording = true,
                togglePlayback = false,
                cancelRunningNotification = true,
                cancelOverlayNotification = true
            )
        }
    }
}

/** Screen off must not keep injecting into the lock screen. Doze follows that pause. */
object ScreenGate {
    data class Transition(val cancelPending: Boolean, val resumePlayback: Boolean)

    fun onInteractiveChange(
        wasInteractive: Boolean,
        nowInteractive: Boolean,
        running: Boolean
    ): Transition {
        if (wasInteractive == nowInteractive) return Transition(false, false)
        if (!nowInteractive) return Transition(cancelPending = running, resumePlayback = false)
        return Transition(cancelPending = false, resumePlayback = running)
    }
}

/**
 * Overlay permission revoked, or accessibility turned off, during a run.
 * Root playback does not need accessibility, so that disconnect keeps the run
 * and the bar. Losing the overlay permission always ends both and the service.
 */
object RunShutdown {
    data class Effect(
        val stopPlayback: Boolean,
        val stopRecording: Boolean,
        val stopOverlay: Boolean
    )

    fun overlayPermission(canDraw: Boolean): Effect =
        if (canDraw) Effect(false, false, false)
        else Effect(stopPlayback = true, stopRecording = true, stopOverlay = true)

    fun accessibilityOff(usingRoot: Boolean, runActive: Boolean): Effect {
        if (!runActive) return Effect(false, false, false)
        return if (usingRoot) {
            Effect(stopPlayback = false, stopRecording = true, stopOverlay = false)
        } else {
            Effect(stopPlayback = true, stopRecording = true, stopOverlay = true)
        }
    }
}

/** An in-flight stroke must not schedule the next step after stop or a generation bump. */
object RunControl {
    fun callbackStillCurrent(
        capturedGeneration: Int,
        currentGeneration: Int,
        running: Boolean
    ): Boolean = capturedGeneration == currentGeneration && running
}

/**
 * Injection coordinates stay in screen pixels. A non-finite value is not a point:
 * snapping it to (0, 0) would click the corner. Negative values are left alone
 * so a stored off-screen point is not moved onto the origin edge.
 */
object InjectTarget {
    fun point(x: Float, y: Float): Pair<Float, Float>? {
        if (!x.isFinite() || !y.isFinite()) return null
        return x to y
    }
}
