package com.wusui.androidautoclick.service

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyStopTest {

    @Test
    fun notificationStopHaltsActiveRecordingAsWellAsPlayback() {
        val halted = mutableListOf<String>()
        val both = EmergencyStop.notificationStop(
            running = true,
            recording = true,
            stopPlayback = { halted += "playback" },
            stopRecording = { halted += "recording" }
        )
        assertEquals(listOf("playback", "recording"), halted)
        assertTrue(both.requestsStop)
        assertFalse(both.injectsClick)

        halted.clear()
        val recordingOnly = EmergencyStop.notificationStop(
            running = false,
            recording = true,
            stopPlayback = { halted += "playback" },
            stopRecording = { halted += "recording" }
        )
        assertEquals(listOf("recording"), halted)
        assertTrue(recordingOnly.stopRecording)
        assertFalse(recordingOnly.stopPlayback)
        assertFalse(recordingOnly.injectsClick)
    }

    @Test
    fun volumeDownIgnoredWhenOptionOffOrIdle() {
        var stops = 0
        val stopPlayback = { stops += 1 }
        val stopRecording = { stops += 1 }

        val optionOff = EmergencyStop.onVolumeDown(
            optionEnabled = false,
            running = true,
            recording = true
        )
        val consumedOff = EmergencyStop.dispatchVolumeDown(
            optionEnabled = false,
            running = true,
            recording = true,
            stopPlayback = stopPlayback,
            stopRecording = stopRecording
        )
        assertFalse(optionOff.consume)
        assertFalse(optionOff.requestsStop)
        assertFalse(consumedOff)

        val idle = EmergencyStop.onVolumeDown(
            optionEnabled = true,
            running = false,
            recording = false
        )
        val consumedIdle = EmergencyStop.dispatchVolumeDown(
            optionEnabled = true,
            running = false,
            recording = false,
            stopPlayback = stopPlayback,
            stopRecording = stopRecording
        )
        assertFalse(idle.consume)
        assertFalse(idle.requestsStop)
        assertFalse(consumedIdle)
        assertEquals(0, stops)

        // A new press while idle is ignored even if a previous UP was missed.
        val stale = EmergencyStop.onVolumeDown(
            optionEnabled = true,
            running = false,
            recording = false,
            pressCaptured = true
        )
        assertFalse(stale.consume)
        assertFalse(stale.requestsStop)
        assertFalse(stale.pressCaptured)

        val volumeUp = EmergencyStop.onVolumeDown(
            optionEnabled = true,
            running = true,
            recording = false,
            keyCode = KeyEvent.KEYCODE_VOLUME_UP
        )
        assertFalse(volumeUp.consume)
        assertFalse(volumeUp.requestsStop)
    }

    @Test
    fun volumeDownDuringRunRequestsStopAndIsConsumed() {
        var playback = 0
        var recording = 0
        var captured = false
        val consumed = EmergencyStop.dispatchVolumeDown(
            optionEnabled = true,
            running = true,
            recording = true,
            setCaptured = { captured = it },
            stopPlayback = { playback += 1 },
            stopRecording = { recording += 1 }
        )
        assertTrue(consumed)
        assertEquals(1, playback)
        assertEquals(1, recording)
        assertTrue(captured)

        val decision = EmergencyStop.onVolumeDown(
            optionEnabled = true,
            running = true,
            recording = false
        )
        assertTrue(decision.consume)
        assertTrue(decision.requestsStop)
        assertTrue(decision.halt.stopPlayback)
        assertFalse(decision.injectsClick)

        // The rest of that press stays consumed after the run has stopped,
        // and does not request another stop.
        val repeat = EmergencyStop.onVolumeDown(
            optionEnabled = true,
            running = false,
            recording = false,
            pressCaptured = decision.pressCaptured,
            repeatCount = 1
        )
        assertTrue(repeat.consume)
        assertFalse(repeat.requestsStop)
        assertFalse(repeat.injectsClick)

        val tail = EmergencyStop.onVolumeDown(
            optionEnabled = true,
            running = false,
            recording = false,
            action = KeyEvent.ACTION_UP,
            pressCaptured = decision.pressCaptured
        )
        assertTrue(tail.consume)
        assertFalse(tail.requestsStop)
        assertFalse(tail.pressCaptured)
        assertFalse(tail.injectsClick)
    }
}
