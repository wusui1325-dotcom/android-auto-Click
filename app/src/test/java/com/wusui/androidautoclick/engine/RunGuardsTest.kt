package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunGuardsTest {

    @Test
    fun playbackAndRecordingBlockEachOther() {
        assertEquals(EngineSession.Start.PROCEED, EngineSession.requestPlayback(false, false))
        assertEquals(EngineSession.Start.ALREADY_RUNNING, EngineSession.requestPlayback(true, false))
        assertEquals(EngineSession.Start.BLOCKED_BY_RECORDING, EngineSession.requestPlayback(false, true))
        assertEquals(EngineSession.Start.PROCEED, EngineSession.requestRecording(false, false))
        assertEquals(EngineSession.Start.ALREADY_RECORDING, EngineSession.requestRecording(false, true))
        assertEquals(EngineSession.Start.BLOCKED_BY_PLAYBACK, EngineSession.requestRecording(true, false))
    }

    @Test
    fun accessibilityLossStopsAccessibilityPlaybackAndAnyRecording() {
        val playing = EngineSession.accessibilityLost(usingRoot = false, running = true, recording = false)
        assertTrue(playing.stopPlayback)
        assertTrue(playing.reportDisconnect)
        assertFalse(playing.stopRecording)

        val recording = EngineSession.accessibilityLost(usingRoot = false, running = false, recording = true)
        assertFalse(recording.stopPlayback)
        assertTrue(recording.stopRecording)

        val root = EngineSession.accessibilityLost(usingRoot = true, running = true, recording = false)
        assertFalse(root.stopPlayback)
        assertFalse(root.reportDisconnect)
    }

    @Test
    fun notificationStopHaltsRecordingAndDoesNotStartAnything() {
        val alive = NotificationActions.plan(NotificationActions.Kind.STOP, overlayServiceRunning = true)
        assertTrue(alive.stopPlayback)
        assertTrue(alive.stopRecording)
        assertFalse(alive.togglePlayback)
        assertFalse(alive.cancelOverlayNotification)

        val dead = NotificationActions.plan(NotificationActions.Kind.STOP, overlayServiceRunning = false)
        assertTrue(dead.cancelOverlayNotification)
        assertFalse(dead.togglePlayback)
    }

    @Test
    fun toggleAfterTheServiceDiedDoesNotStartAHiddenRun() {
        val dead = NotificationActions.plan(NotificationActions.Kind.TOGGLE, overlayServiceRunning = false)
        assertFalse(dead.togglePlayback)
        assertTrue(dead.stopPlayback)
        assertTrue(dead.stopRecording)
        assertTrue(dead.cancelOverlayNotification)

        val alive = NotificationActions.plan(NotificationActions.Kind.TOGGLE, overlayServiceRunning = true)
        assertTrue(alive.togglePlayback)
        assertFalse(alive.stopPlayback)
    }

    @Test
    fun revokedOverlayStopsTheRunAndTheService() {
        val denied = RunShutdown.overlayPermission(canDraw = false)
        assertTrue(denied.stopPlayback)
        assertTrue(denied.stopRecording)
        assertTrue(denied.stopOverlay)
        val granted = RunShutdown.overlayPermission(canDraw = true)
        assertFalse(granted.stopOverlay)
    }

    @Test
    fun accessibilityOffStopsAnAccessibilityRunAndLeavesRootPlayback() {
        val a11y = RunShutdown.accessibilityOff(usingRoot = false, runActive = true)
        assertTrue(a11y.stopPlayback)
        assertTrue(a11y.stopRecording)
        assertTrue(a11y.stopOverlay)
        val root = RunShutdown.accessibilityOff(usingRoot = true, runActive = true)
        assertFalse(root.stopPlayback)
        assertFalse(root.stopOverlay)
        assertTrue(root.stopRecording)
        val idle = RunShutdown.accessibilityOff(usingRoot = false, runActive = false)
        assertFalse(idle.stopPlayback)
        assertFalse(idle.stopOverlay)
    }

    @Test
    fun twoStopPlansDoNotStartEitherMode() {
        val first = NotificationActions.plan(NotificationActions.Kind.STOP, overlayServiceRunning = true)
        val second = NotificationActions.plan(NotificationActions.Kind.STOP, overlayServiceRunning = true)
        assertTrue(first.stopPlayback && first.stopRecording)
        assertTrue(second.stopPlayback && second.stopRecording)
        assertFalse(first.togglePlayback)
        assertFalse(second.togglePlayback)
    }

    @Test
    fun screenOffCancelsPendingInjectionAndScreenOnResumes() {
        val off = ScreenGate.onInteractiveChange(wasInteractive = true, nowInteractive = false, running = true)
        assertTrue(off.cancelPending)
        assertFalse(off.resumePlayback)
        val on = ScreenGate.onInteractiveChange(wasInteractive = false, nowInteractive = true, running = true)
        assertFalse(on.cancelPending)
        assertTrue(on.resumePlayback)
        val idle = ScreenGate.onInteractiveChange(wasInteractive = false, nowInteractive = true, running = false)
        assertFalse(idle.resumePlayback)
        val same = ScreenGate.onInteractiveChange(wasInteractive = true, nowInteractive = true, running = true)
        assertFalse(same.cancelPending)
    }

    @Test
    fun inFlightCallbackDiesWhenStoppedOrGenerationMoves() {
        assertTrue(RunControl.callbackStillCurrent(3, 3, running = true))
        assertFalse(RunControl.callbackStillCurrent(3, 4, running = true))
        assertFalse(RunControl.callbackStillCurrent(3, 3, running = false))
    }

    @Test
    fun coordinatesAreNotSnappedToTheOrigin() {
        assertEquals(-12f to 40f, InjectTarget.point(-12f, 40f))
        assertEquals(0f to 0f, InjectTarget.point(0f, 0f))
        assertNull(InjectTarget.point(Float.NaN, 1f))
        assertNull(InjectTarget.point(1f, Float.POSITIVE_INFINITY))
    }

    @Test
    fun identicalDragStaysASwipeAtThatPoint() {
        val start = TouchNode(
            id = "s", order = 1, x = 40f, y = 50f,
            kind = NodeKind.DRAG_START, groupId = "g", intervalToNextMs = 0
        )
        val end = TouchNode(
            id = "e", order = 2, x = 40f, y = 50f,
            kind = NodeKind.DRAG_END, groupId = "g", intervalToNextMs = 0
        )
        val item = PlaybackPlan.build(listOf(start, end)).single()
        assertEquals(PlaybackPlan.Action.SWIPE, item.action)
        assertEquals(40f, item.node.x)
        assertEquals(50f, item.node.y)
        assertEquals(40f, item.end!!.x)
        assertEquals(50f, item.end!!.y)
        assertEquals(0L, PlaybackPlan.gapAfter(item))
    }

    @Test
    fun negativeGapAndStampOverflowDoNotBecomeAHugeWait() {
        assertEquals(0L, PlaybackPlan.gapMs(-20, null))
        assertEquals(0L, RecordGap.between(true, nowMs = 10, lastStampMs = 50))
        assertEquals(0L, RecordGap.between(true, nowMs = Long.MAX_VALUE, lastStampMs = -1))
        assertEquals(0L, RecordGap.between(true, nowMs = 5, lastStampMs = Long.MIN_VALUE))
        assertEquals(7L, RecordGap.between(true, nowMs = Long.MAX_VALUE, lastStampMs = Long.MAX_VALUE - 7))
    }
}
