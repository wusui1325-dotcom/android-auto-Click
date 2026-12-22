package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepPlaybackTest {

    private class FakeScheduler {
        val queued = mutableListOf<() -> Unit>()

        fun schedule(delayMs: Long, action: () -> Unit) {
            queued += action
        }

        fun cancel() {
            queued.clear()
        }

        fun flush() {
            val pending = queued.toList()
            queued.clear()
            pending.forEach { it() }
        }
    }

    private fun player(
        scheduler: FakeScheduler,
        injected: MutableList<Int>
    ): StepPlayback = StepPlayback(
        schedule = scheduler::schedule,
        cancelScheduled = scheduler::cancel,
        inject = { index, onDone ->
            injected += index
            onDone()
        }
    )

    @Test
    fun firstStepInjectsOnlyPoint1() {
        val scheduler = FakeScheduler()
        val injected = mutableListOf<Int>()
        val step = player(scheduler, injected)

        assertEquals(StepPlayback.Result.SCHEDULED, step.step(listSize = 2, delayMs = 200L))
        assertTrue(injected.isEmpty())
        scheduler.flush()

        assertEquals(listOf(0), injected)
        assertFalse(injected.contains(1))
        assertEquals(1, step.nextIndex)
    }

    @Test
    fun secondStepInjectsPoint2() {
        val scheduler = FakeScheduler()
        val injected = mutableListOf<Int>()
        val step = player(scheduler, injected)

        step.step(listSize = 2, delayMs = 0L)
        scheduler.flush()
        assertEquals(listOf(0), injected)

        assertEquals(StepPlayback.Result.SCHEDULED, step.step(listSize = 2, delayMs = 0L))
        scheduler.flush()

        assertEquals(listOf(0, 1), injected)
        assertEquals(2, step.nextIndex)
    }

    @Test
    fun stopBeforeInjectMeansPointIsNotInjected() {
        val scheduler = FakeScheduler()
        val injected = mutableListOf<Int>()
        val step = player(scheduler, injected)

        assertEquals(StepPlayback.Result.SCHEDULED, step.step(listSize = 2, delayMs = 200L))
        step.stop()
        scheduler.flush()

        assertTrue(injected.isEmpty())
        assertEquals(0, step.nextIndex)
    }

    @Test
    fun stepAfterLastPointInjectsNothing() {
        val scheduler = FakeScheduler()
        val injected = mutableListOf<Int>()
        val step = player(scheduler, injected)

        step.step(listSize = 2, delayMs = 0L)
        scheduler.flush()
        step.step(listSize = 2, delayMs = 0L)
        scheduler.flush()
        assertEquals(listOf(0, 1), injected)

        assertEquals(StepPlayback.Result.FINISHED, step.step(listSize = 2, delayMs = 0L))
        scheduler.flush()

        assertEquals(listOf(0, 1), injected)
    }

    @Test
    fun delayUsesPointIntervalAndOverlayArm() {
        assertEquals(200L, StepPlayback.delayBeforeInject(200L, fromOverlay = false, firstPoint = true))
        assertEquals(200L, StepPlayback.delayBeforeInject(200L, fromOverlay = true, firstPoint = true))
        assertEquals(160L, StepPlayback.delayBeforeInject(0L, fromOverlay = true, firstPoint = true))
        assertEquals(0L, StepPlayback.delayBeforeInject(0L, fromOverlay = false, firstPoint = true))
        assertEquals(350L, StepPlayback.delayBeforeInject(350L, fromOverlay = true, firstPoint = false))
    }
}
