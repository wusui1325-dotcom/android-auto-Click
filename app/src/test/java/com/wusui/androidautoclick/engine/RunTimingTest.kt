package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTimingTest {

    @Test
    fun noLimitKeepsTheGap() {
        assertEquals(RunTiming.GapPlan.Continue(0), RunTiming.planGap(0, 500, 0))
        assertEquals(RunTiming.GapPlan.Continue(40), RunTiming.planGap(-1, 500, 40))
    }

    @Test
    fun deadlineAlreadyPassedStopsImmediately() {
        assertTrue(RunTiming.deadlineReached(1000, 1000))
        assertTrue(RunTiming.deadlineReached(1000, 1001))
        assertFalse(RunTiming.deadlineReached(1000, 999))
        assertFalse(RunTiming.deadlineReached(0, 50_000))
        assertEquals(RunTiming.GapPlan.StopNow, RunTiming.planGap(1000, 1000, 20))
    }

    @Test
    fun gapLongerThanTheRemainingTimeStopsAtTheDeadline() {
        assertEquals(RunTiming.GapPlan.StopAfter(30), RunTiming.planGap(1000, 970, 5_000))
    }

    @Test
    fun gapInsideTheWindowContinues() {
        assertEquals(RunTiming.GapPlan.Continue(30), RunTiming.planGap(1000, 100, 30))
    }

    @Test
    fun negativeGapIsZero() {
        assertEquals(RunTiming.GapPlan.Continue(0), RunTiming.planGap(0, 0, -5))
    }
}
