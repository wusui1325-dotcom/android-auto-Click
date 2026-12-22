package com.wusui.androidautoclick.service

import java.util.Locale

/**
 * Which line the existing run notification should show.
 *
 * [Decision.Point] is a 1-based play-list step and how many steps there are.
 * Recording has no step, so it must not invent an index.
 * After stop, [Decision.Idle] is the overlay service's existing idle line.
 * The playback notification itself is cancelled by the caller (that is already
 * what idle does for that id).
 */
object PlaybackNotificationText {

    sealed class Decision {
        data class Point(val index: Int, val total: Int) : Decision()
        data object Recording : Decision()
        data object Idle : Decision()
        /** Run started, but the first step has not been chosen yet. */
        data object Pending : Decision()
    }

    fun decide(
        running: Boolean,
        recording: Boolean,
        pointIndex: Int?,
        pointTotal: Int
    ): Decision {
        if (recording) {
            // Recording is not a play-list step. Never synthesize an index.
            return Decision.Recording
        }
        if (running && pointIndex != null && pointIndex > 0 && pointTotal > 0) {
            return Decision.Point(pointIndex, pointTotal)
        }
        if (running) return Decision.Pending
        return Decision.Idle
    }

    fun text(
        decision: Decision,
        pointTemplate: String,
        recordingText: String,
        idleText: String
    ): String = when (decision) {
        is Decision.Point -> String.format(Locale.US, pointTemplate, decision.index, decision.total)
        Decision.Recording -> recordingText
        Decision.Idle -> idleText
        Decision.Pending -> error("pending run has no point line")
    }
}
