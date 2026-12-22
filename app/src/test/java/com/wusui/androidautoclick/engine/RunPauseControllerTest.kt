package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Serial play-list used by unit tests: inject the point at [RunPauseController.playIndex]
 * only when the gate allows it. Mirrors ClickEngine pause / resume / stop.
 */
private class FakeRun(private val points: List<String>) {
    val gate = RunPauseController()
    val injected = mutableListOf<String>()

    fun start() {
        gate.beginRun()
        injectNext()
    }

    fun pause() {
        gate.pause()
    }

    fun resume() {
        gate.resume()
        injectNext()
    }

    fun stop() {
        gate.stop()
    }

    /** Inject the next uninjected point if the run is active and not paused. */
    fun injectNext() {
        if (!gate.canInjectNext()) return
        val index = gate.playIndex
        if (index >= points.size) return
        injected += points[index]
        gate.onPointInjected()
    }
}

class RunPauseControllerTest {

    @Test
    fun pauseBeforeNextInjectMeansThatPointIsNotInjected() {
        val run = FakeRun(listOf("A", "B", "C"))
        run.start()
        assertEquals(listOf("A"), run.injected)
        assertEquals(1, run.gate.playIndex)

        run.pause()
        run.injectNext()

        assertEquals(listOf("A"), run.injected)
        assertEquals(1, run.gate.playIndex)
        assertTrue(run.gate.paused)
        assertFalse(run.gate.canInjectNext())
    }

    @Test
    fun resumeInjectsThatSamePointNotTheFirstPoint() {
        val run = FakeRun(listOf("A", "B", "C"))
        run.start()
        run.pause()
        run.injectNext()
        assertEquals(listOf("A"), run.injected)

        run.resume()

        assertEquals(listOf("A", "B"), run.injected)
        assertEquals(2, run.gate.playIndex)
        assertFalse(run.gate.paused)
        assertTrue(run.injected.first() == "A")
        assertTrue(run.injected[1] == "B")
    }

    @Test
    fun stopWhilePausedInjectsNothingFurther() {
        val run = FakeRun(listOf("A", "B", "C"))
        run.start()
        run.pause()
        run.stop()

        run.injectNext()
        run.resume()
        run.injectNext()

        assertEquals(listOf("A"), run.injected)
        assertFalse(run.gate.running)
        assertFalse(run.gate.paused)
        assertFalse(run.gate.canInjectNext())
    }

    @Test
    fun startAfterFullStopBeginsFromFirstPoint() {
        val run = FakeRun(listOf("A", "B", "C"))
        run.start()
        run.injectNext()
        run.pause()
        run.stop()

        run.start()

        assertEquals(listOf("A", "B", "A"), run.injected)
        assertEquals(1, run.gate.playIndex)
        assertTrue(run.gate.running)
        assertFalse(run.gate.paused)
    }
}
