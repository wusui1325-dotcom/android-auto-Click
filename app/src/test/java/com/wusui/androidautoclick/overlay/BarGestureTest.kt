package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarGestureTest {

    @Test
    fun horizontalMoveScrollsWhenTheBarCanStillScroll() {
        assertFalse(
            BarGesture.shouldStealForDrag(
                dx = 30f, dy = 4f, slop = 8,
                canScrollNegativeX = true,
                canScrollPositiveX = true,
                canScrollNegativeY = false,
                canScrollPositiveY = false
            )
        )
    }

    @Test
    fun horizontalMoveAtTheEdgeDragsTheBar() {
        assertTrue(
            BarGesture.shouldStealForDrag(
                dx = 30f, dy = 2f, slop = 8,
                canScrollNegativeX = false,
                canScrollPositiveX = true,
                canScrollNegativeY = false,
                canScrollPositiveY = false
            )
        )
    }

    @Test
    fun verticalMoveDragsAHorizontalBar() {
        assertTrue(
            BarGesture.shouldStealForDrag(
                dx = 2f, dy = 30f, slop = 8,
                canScrollNegativeX = true,
                canScrollPositiveX = true,
                canScrollNegativeY = false,
                canScrollPositiveY = false
            )
        )
    }

    @Test
    fun movementInsideSlopIsNotADrag() {
        assertFalse(
            BarGesture.shouldStealForDrag(
                dx = 3f, dy = 3f, slop = 8,
                canScrollNegativeX = false,
                canScrollPositiveX = false,
                canScrollNegativeY = false,
                canScrollPositiveY = false
            )
        )
    }

    @Test
    fun runningMarkersStayUntouchableEvenInDeleteMode() {
        assertTrue(BarGesture.markerTouchLocked(engineRunning = true))
        assertFalse(BarGesture.markerTouchLocked(engineRunning = false))
    }
}
