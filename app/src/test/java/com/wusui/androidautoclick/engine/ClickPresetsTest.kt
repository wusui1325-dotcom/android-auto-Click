package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickPresetsTest {

    @Test
    fun presets_coverBurstSigninPageAndHuman() {
        assertEquals(listOf("burst", "signin", "page", "human"), ClickPresets.all.map { it.id })
        assertEquals(-1, ClickPresets.burst.cycleCount)
        assertEquals(1, ClickPresets.signin.cycleCount)
        assertTrue(ClickPresets.human.jitter)
        assertFalse(ClickPresets.burst.jitter)
        assertTrue(ClickPresets.all.all { it.tapDurationMs >= 1 })
        assertTrue(ClickPresets.all.all { it.intervalMs >= 0 })
    }

    @Test
    fun apply_changesTiming_andLeavesCoordinatesAlone() {
        val params = GlobalParams(cycleCount = 4, stopAfterMs = 9_000L, jitter = false, tapDurationMs = 16L)
        val next = ClickPresets.applyParams(params, ClickPresets.human)
        assertEquals(36L, next.tapDurationMs)
        assertEquals(320L, next.swipeDurationMs)
        assertTrue(next.jitter)
        assertEquals(-1, next.cycleCount)
        assertEquals(9_000L, next.stopAfterMs)

        val node = TouchNode(order = 2, x = 540f, y = 2000f, intervalToNextMs = 200L, tapDurationMs = 16L)
        val moved = ClickPresets.applyNode(node, ClickPresets.signin)
        assertEquals(540f, moved.x)
        assertEquals(2000f, moved.y)
        assertEquals(450L, moved.intervalToNextMs)
        assertEquals(80L, moved.tapDurationMs)
        assertEquals(2, moved.order)
    }

    @Test
    fun applyNode_doesNotRewriteDragPress() {
        val start = TouchNode(
            order = 1, x = 10f, y = 20f, kind = NodeKind.DRAG_START, tapDurationMs = 12L, intervalToNextMs = 10L
        )
        val next = ClickPresets.applyNode(start, ClickPresets.burst)
        assertEquals(12L, next.tapDurationMs)
        assertEquals(30L, next.intervalToNextMs)
        assertEquals(NodeKind.DRAG_START, next.kind)
    }
}
