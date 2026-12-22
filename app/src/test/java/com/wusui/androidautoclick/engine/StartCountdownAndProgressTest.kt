package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Countdown is the gate in front of playback: [StartCountdown.start]'s onFire
 * is the only path that may inject. Progress text is the play-list index
 * after a point finishes, not the marker that just ran.
 */
class StartCountdownAndProgressTest {

    @Test
    fun countdownZeroFiresWithoutWaiting() {
        var scheduled = 0
        var fires = 0
        val ticks = mutableListOf<Int>()
        val countdown = StartCountdown { _, _ -> scheduled++ }
        countdown.start(
            seconds = 0,
            onTick = { ticks += it },
            onFire = { fires++ }
        )
        assertEquals(1, fires)
        assertEquals(0, scheduled)
        assertTrue(ticks.isEmpty())
        assertTrue(countdown.fired)
    }

    @Test
    fun cancelDuringCountdownInjectsNothing() {
        val pending = ArrayDeque<() -> Unit>()
        var fires = 0
        val ticks = mutableListOf<Int>()
        val countdown = StartCountdown { delay, block ->
            assertEquals(StartCountdown.TICK_MS, delay)
            pending.add(block)
        }
        countdown.start(
            seconds = 3,
            onTick = { ticks += it },
            onFire = { fires++ }
        )
        assertEquals(listOf(3), ticks)
        assertEquals(0, fires)
        assertFalse(countdown.fired)
        countdown.cancel()
        while (pending.isNotEmpty()) pending.removeFirst().invoke()
        assertEquals(0, fires)
        assertFalse(countdown.fired)
        assertEquals(listOf(3), ticks)
    }

    @Test
    fun countdownReachesFireOnlyAfterEachSecond() {
        val pending = ArrayDeque<() -> Unit>()
        var fires = 0
        val ticks = mutableListOf<Int>()
        val countdown = StartCountdown { _, block -> pending.add(block) }
        countdown.start(
            seconds = 3,
            onTick = { ticks += it },
            onFire = { fires++ }
        )
        assertEquals(0, fires)
        pending.removeFirst().invoke()
        pending.removeFirst().invoke()
        assertEquals(0, fires)
        pending.removeFirst().invoke()
        assertEquals(listOf(3, 2, 1), ticks)
        assertEquals(1, fires)
        assertTrue(countdown.fired)
        assertTrue(pending.isEmpty())
    }

    @Test
    fun countdownSettingCyclesZeroThreeFive() {
        assertEquals(3, StartCountdown.DEFAULT_SEC)
        assertEquals(0, StartCountdown.normalize(0))
        assertEquals(0, StartCountdown.normalize(-4))
        assertEquals(3, StartCountdown.normalize(1))
        assertEquals(3, StartCountdown.normalize(4))
        assertEquals(5, StartCountdown.normalize(5))
        assertEquals(5, StartCountdown.normalize(30))
        assertEquals(3, StartCountdown.next(0))
        assertEquals(5, StartCountdown.next(3))
        assertEquals(0, StartCountdown.next(5))
    }

    @Test
    fun progressTextUsesNextIndexWhenPointFinishes() {
        // Order 2 is a drag end and is not in the play list. The text must
        // use the next play-list order (3), not the finished order (1) and
        // not finishedIndex + 1 (2).
        val orders = listOf(1, 3, 4)
        val template = "Next %1\$d · %2\$d left"

        val afterFirst = RunProgress.afterPointFinished(
            orders = orders,
            finishedIndex = 0,
            cycleIndex = 0,
            cycleCount = -1
        )
        assertFalse(afterFirst.finished)
        assertEquals(1, afterFirst.nextPlayIndex)
        assertEquals(3, afterFirst.nextOrder)
        assertEquals(2, afterFirst.remaining)
        assertEquals("Next 3 · 2 left", RunProgress.format(afterFirst, template))

        val afterSecond = RunProgress.afterPointFinished(
            orders = orders,
            finishedIndex = 1,
            cycleIndex = 0,
            cycleCount = 1
        )
        assertEquals(2, afterSecond.nextPlayIndex)
        assertEquals(4, afterSecond.nextOrder)
        assertEquals(1, afterSecond.remaining)
        assertEquals("Next 4 · 1 left", RunProgress.format(afterSecond, template))

        val done = RunProgress.afterPointFinished(
            orders = orders,
            finishedIndex = 2,
            cycleIndex = 0,
            cycleCount = 1
        )
        assertTrue(done.finished)
        assertEquals(-1, done.nextPlayIndex)
        assertEquals("", RunProgress.format(done, template))
    }
}
