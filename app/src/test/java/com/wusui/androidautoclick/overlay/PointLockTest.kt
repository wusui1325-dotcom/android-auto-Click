package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PointLockTest {

    @Test
    fun defaultIsUnlocked() {
        assertFalse(PointLock.DEFAULT_LOCKED)
        assertTrue(PointLock.dragUpdatesCoordinate(PointLock.DEFAULT_LOCKED))
    }

    @Test
    fun unlockedDragUpdatesTheCoordinate() {
        val (x, y) = PointLock.coordinateAfterDrag(
            pointsLocked = false,
            currentX = 120f,
            currentY = 340f,
            proposedX = 200f,
            proposedY = 410f
        )
        assertEquals(200f, x)
        assertEquals(410f, y)
        assertTrue(PointLock.dragUpdatesCoordinate(pointsLocked = false))
    }

    @Test
    fun lockedDragLeavesTheCoordinateUnchanged() {
        val (x, y) = PointLock.coordinateAfterDrag(
            pointsLocked = true,
            currentX = 120f,
            currentY = 340f,
            proposedX = 200f,
            proposedY = 410f
        )
        assertEquals(120f, x)
        assertEquals(340f, y)
        assertFalse(PointLock.dragUpdatesCoordinate(pointsLocked = true))
    }

    @Test
    fun lockedLongPressIsStillAllowedByPopupDecision() {
        assertTrue(PointLock.longPressOpensPopup(pointsLocked = true))
        assertTrue(PointLock.longPressOpensPopup(pointsLocked = false))
    }
}
