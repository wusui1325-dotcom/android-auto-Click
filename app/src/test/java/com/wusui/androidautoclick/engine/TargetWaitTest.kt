package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mirrors [ClickEngine] point selection: [TargetWait.plan] decides inject vs hold,
 * and only an [TargetWait.Plan.Inject] advances the index or records an injection.
 */
class TargetWaitTest {

    @Test
    fun noTargetInjectsAsToday() {
        val wrongApp = RunSim(target = null, foreground = ForegroundSnapshot.Visible("com.other"))
        wrongApp.tick()
        wrongApp.tick()
        wrongApp.tick()
        assertEquals(listOf(0, 1, 2), wrongApp.injected)
        assertEquals(3, wrongApp.playIndex)
        assertFalse(wrongApp.announcedUnverified)

        val unknown = RunSim(target = null, foreground = ForegroundSnapshot.Unknown)
        unknown.tick()
        assertEquals(listOf(0), unknown.injected)
        assertEquals(1, unknown.playIndex)
        assertFalse(unknown.announcedUnverified)

        val pending = RunSim(target = null, foreground = ForegroundSnapshot.Pending)
        pending.tick()
        assertEquals(listOf(0), pending.injected)
        assertEquals(1, pending.playIndex)
    }

    @Test
    fun wrongForegroundHoldsTheSameIndexAndInjectsNothing() {
        val run = RunSim(target = "com.target", foreground = ForegroundSnapshot.Visible("com.other"))
        run.playIndex = 4
        repeat(5) { run.tick() }
        assertEquals(4, run.playIndex)
        assertTrue(run.injected.isEmpty())
        assertTrue(TargetWait.WAIT_MS >= 1_000L)
    }

    @Test
    fun matchingForegroundInjectsAndAdvances() {
        val run = RunSim(target = "com.target", foreground = ForegroundSnapshot.Visible("com.target"))
        run.playIndex = 2
        run.tick()
        run.tick()
        assertEquals(listOf(2, 3), run.injected)
        assertEquals(4, run.playIndex)
        assertFalse(run.announcedUnverified)
    }

    @Test
    fun stopWhileWaitingInjectsNothing() {
        val run = RunSim(target = "com.target", foreground = ForegroundSnapshot.Visible("com.other"))
        run.tick()
        assertTrue(run.injected.isEmpty())
        assertEquals(0, run.playIndex)
        run.stop()
        run.foreground = ForegroundSnapshot.Visible("com.target")
        run.tick()
        run.tick()
        assertTrue(run.injected.isEmpty())
        assertEquals(0, run.playIndex)
    }

    @Test
    fun pendingSampleHoldsIndexUntilItIsKnown() {
        val run = RunSim(target = "com.target", foreground = ForegroundSnapshot.Pending)
        run.tick()
        assertTrue(run.injected.isEmpty())
        assertEquals(0, run.playIndex)
        run.foreground = ForegroundSnapshot.Visible("com.target")
        run.tick()
        assertEquals(listOf(0), run.injected)
        assertEquals(1, run.playIndex)
    }

    @Test
    fun unknownForegroundInjectsOnceNotedAndDoesNotBlock() {
        val run = RunSim(target = "com.target", foreground = ForegroundSnapshot.Unknown)
        run.tick()
        run.tick()
        assertEquals(listOf(0, 1), run.injected)
        assertEquals(2, run.playIndex)
        assertEquals(1, run.unverifiedAnnouncements)
    }

    private class RunSim(
        private val target: String?,
        var foreground: ForegroundSnapshot
    ) {
        var playIndex = 0
        var running = true
        val injected = mutableListOf<Int>()
        var announcedUnverified = false
            private set
        var unverifiedAnnouncements = 0
            private set

        fun tick() {
            when (
                val plan = TargetWait.plan(
                    running = running,
                    playIndex = playIndex,
                    targetPackage = target,
                    snapshot = foreground,
                    unverifiedAlreadySaid = announcedUnverified
                )
            ) {
                is TargetWait.Plan.Stopped -> Unit
                is TargetWait.Plan.Wait -> playIndex = plan.index
                is TargetWait.Plan.Inject -> {
                    if (plan.announceUnverified) {
                        announcedUnverified = true
                        unverifiedAnnouncements++
                    }
                    injected += playIndex
                    playIndex = plan.nextIndex
                }
            }
        }

        fun stop() {
            running = false
        }
    }
}
