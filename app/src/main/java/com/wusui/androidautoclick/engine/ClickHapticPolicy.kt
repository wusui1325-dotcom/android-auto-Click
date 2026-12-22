package com.wusui.androidautoclick.engine

/**
 * When a click haptic tick may fire. Playback vibrates only after a stroke
 * actually lands ([InjectOutcome.SUCCESS]) and the user switch is on.
 * Skipped, failed, countdown, wait, and stop never request a tick.
 */
object ClickHapticPolicy {
    /** Default for the run-control switch. */
    const val DEFAULT_ENABLED = true

    /** One short tick, within the 20–40ms window. */
    const val TICK_MS = 30L

    fun shouldRequestTick(enabled: Boolean, outcome: InjectOutcome): Boolean =
        enabled && outcome == InjectOutcome.SUCCESS
}

/**
 * In-memory request log used by unit tests and as the decision path
 * ClickEngine follows before asking the platform vibrator for a tick.
 */
class ClickHapticRequests(
    var enabled: Boolean = ClickHapticPolicy.DEFAULT_ENABLED
) {
    var ticksRequested: Int = 0
        private set

    fun onInjectOutcome(outcome: InjectOutcome) {
        if (ClickHapticPolicy.shouldRequestTick(enabled, outcome)) {
            ticksRequested++
        }
    }
}
