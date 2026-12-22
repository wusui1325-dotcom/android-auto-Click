package com.wusui.androidautoclick.service

import android.view.KeyEvent

/**
 * Stops a run without the floating bar.
 *
 * The foreground notification already posts a Stop action. That action used to
 * halt playback only, so an in-progress recording kept going when the bar was
 * off-screen. [notificationStop] halts whichever of playback and recording is
 * active, and it never injects a click.
 *
 * Volume-down is a separate opt-in. While the option is off, or while no run
 * is active, the key is left alone so games and video keep their volume.
 * During a run the whole press is consumed, so that press does not change the
 * media volume.
 */
object EmergencyStop {

    data class Halt(
        val stopPlayback: Boolean,
        val stopRecording: Boolean
    ) {
        val requestsStop: Boolean get() = stopPlayback || stopRecording

        /** Stop never schedules or injects another click. */
        val injectsClick: Boolean get() = false
    }

    data class VolumeDownDecision(
        val consume: Boolean,
        val halt: Halt,
        /** True until ACTION_UP of a press we already took. */
        val pressCaptured: Boolean
    ) {
        val requestsStop: Boolean get() = halt.requestsStop
        val injectsClick: Boolean get() = halt.injectsClick
    }

    /**
     * Notification Stop. Invokes [stopPlayback] when playback is active and
     * [stopRecording] when recording is active.
     */
    fun notificationStop(
        running: Boolean,
        recording: Boolean,
        stopPlayback: () -> Unit,
        stopRecording: () -> Unit
    ): Halt {
        val halt = Halt(stopPlayback = running, stopRecording = recording)
        apply(halt, stopPlayback, stopRecording)
        return halt
    }

    /**
     * Volume-down policy.
     *
     * Ignored (not consumed, no stop) when [optionEnabled] is false or when
     * nothing is running and this is not the tail of a press we already
     * captured. The tail stays consumed so the system does not apply a volume
     * change to the rest of that press after the run has already stopped.
     * Only the first ACTION_DOWN of a press requests a stop.
     */
    fun onVolumeDown(
        optionEnabled: Boolean,
        running: Boolean,
        recording: Boolean,
        action: Int = KeyEvent.ACTION_DOWN,
        keyCode: Int = KeyEvent.KEYCODE_VOLUME_DOWN,
        pressCaptured: Boolean = false,
        repeatCount: Int = 0
    ): VolumeDownDecision {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return VolumeDownDecision(
                consume = false,
                halt = Halt(stopPlayback = false, stopRecording = false),
                pressCaptured = pressCaptured
            )
        }
        if (!optionEnabled) {
            return VolumeDownDecision(
                consume = false,
                halt = Halt(stopPlayback = false, stopRecording = false),
                pressCaptured = false
            )
        }
        val runActive = running || recording
        // A fresh press (not a repeat). A lost ACTION_UP must not swallow the
        // next press while idle.
        val newPress = action == KeyEvent.ACTION_DOWN && repeatCount == 0
        if (newPress) {
            if (!runActive) {
                return VolumeDownDecision(
                    consume = false,
                    halt = Halt(stopPlayback = false, stopRecording = false),
                    pressCaptured = false
                )
            }
            return VolumeDownDecision(
                consume = true,
                halt = Halt(stopPlayback = running, stopRecording = recording),
                pressCaptured = true
            )
        }
        if (!pressCaptured) {
            return VolumeDownDecision(
                consume = false,
                halt = Halt(stopPlayback = false, stopRecording = false),
                pressCaptured = false
            )
        }
        return VolumeDownDecision(
            consume = true,
            halt = Halt(stopPlayback = false, stopRecording = false),
            pressCaptured = action != KeyEvent.ACTION_UP
        )
    }

    /**
     * Applies [onVolumeDown]. [setCaptured] runs before the stop callbacks so
     * a key filter can stay up for the rest of the press after the run ends.
     * Returns whether the event was consumed.
     */
    fun dispatchVolumeDown(
        optionEnabled: Boolean,
        running: Boolean,
        recording: Boolean,
        action: Int = KeyEvent.ACTION_DOWN,
        keyCode: Int = KeyEvent.KEYCODE_VOLUME_DOWN,
        pressCaptured: Boolean = false,
        repeatCount: Int = 0,
        setCaptured: (Boolean) -> Unit = {},
        stopPlayback: () -> Unit,
        stopRecording: () -> Unit
    ): Boolean {
        val decision = onVolumeDown(
            optionEnabled = optionEnabled,
            running = running,
            recording = recording,
            action = action,
            keyCode = keyCode,
            pressCaptured = pressCaptured,
            repeatCount = repeatCount
        )
        setCaptured(decision.pressCaptured)
        apply(decision.halt, stopPlayback, stopRecording)
        return decision.consume
    }

    private fun apply(
        halt: Halt,
        stopPlayback: () -> Unit,
        stopRecording: () -> Unit
    ) {
        if (halt.stopPlayback) stopPlayback()
        if (halt.stopRecording) stopRecording()
    }
}
