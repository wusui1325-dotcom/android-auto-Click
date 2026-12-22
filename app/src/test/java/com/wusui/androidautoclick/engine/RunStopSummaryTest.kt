package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunStopSummaryTest {

    private val labels = RunStopLabels(
        user = "You pressed stop",
        listFinished = "List finished",
        stopAfter = "Stop-after time elapsed",
        repeatFinished = "Repeat count finished",
        withReason = "Stopped: %1\$d clicks injected (%2\$s)",
        withoutReason = "Stopped: %1\$d clicks injected"
    )

    @Test
    fun userStopAfterThreeInjectedClicksSaysThreeAndUserStopReason() {
        var injected = 0
        repeat(3) { injected++ }
        val text = RunStopSummaryFormatter.format(
            RunStopSummary(injected, StopReason.USER),
            labels
        )
        assertTrue(text.contains("3"))
        assertTrue(text.contains(labels.user))
        assertFalse(text.contains(labels.listFinished))
        assertFalse(text.contains(labels.stopAfter))
        assertFalse(text.contains(labels.repeatFinished))
    }

    @Test
    fun finishedListSaysTheFinishedReason() {
        val reason = StopReason.whenCyclesComplete(cycleCount = 1)
        assertEquals(StopReason.LIST_FINISHED, reason)
        val text = RunStopSummaryFormatter.format(
            RunStopSummary(injectedClicks = 4, reason = reason),
            labels
        )
        assertTrue(text.contains(labels.listFinished))
        assertFalse(text.contains(labels.user))
        assertFalse(text.contains(labels.repeatFinished))
    }

    @Test
    fun stopWithZeroClicksSaysZero() {
        val text = RunStopSummaryFormatter.format(
            RunStopSummary(injectedClicks = 0, reason = StopReason.USER),
            labels
        )
        assertTrue(text.contains("0"))
        assertTrue(text.contains(labels.user))
    }

    @Test
    fun unknownReasonDoesNotInventACause() {
        val text = RunStopSummaryFormatter.format(
            RunStopSummary(injectedClicks = 2, reason = StopReason.UNKNOWN),
            labels
        )
        assertTrue(text.contains("2"))
        assertFalse(text.contains(labels.user))
        assertFalse(text.contains(labels.listFinished))
        assertFalse(text.contains(labels.stopAfter))
        assertFalse(text.contains(labels.repeatFinished))
    }

    @Test
    fun finiteRepeatCountUsesRepeatFinishedReason() {
        assertEquals(StopReason.REPEAT_FINISHED, StopReason.whenCyclesComplete(3))
        val text = RunStopSummaryFormatter.format(
            RunStopSummary(injectedClicks = 9, reason = StopReason.REPEAT_FINISHED),
            labels
        )
        assertTrue(text.contains(labels.repeatFinished))
        assertTrue(text.contains("9"))
    }

    @Test
    fun stopAfterTimeUsesElapsedReason() {
        val text = RunStopSummaryFormatter.format(
            RunStopSummary(injectedClicks = 5, reason = StopReason.STOP_AFTER),
            labels
        )
        assertTrue(text.contains(labels.stopAfter))
        assertTrue(text.contains("5"))
    }
}
