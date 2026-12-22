package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NodePopupCoordsTest {

    @Test
    fun popupModel_includesStoredXAndY() {
        val model = NodePopupCoords.model(
            x = 540.5f,
            y = 1200f,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400,
            configOrientation = NodePopupCoords.ORIENTATION_PORTRAIT
        )
        assertEquals(540.5f, model.x)
        assertEquals(1200f, model.y)
        assertEquals("540.5", NodePopupCoords.formatCoord(model.x))
        assertEquals("1200", NodePopupCoords.formatCoord(model.y))
    }

    @Test
    fun outsidePoint_isMarked() {
        val model = NodePopupCoords.model(
            x = 1080f,
            y = 10f,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400
        )
        assertTrue(model.outside)
        assertEquals(1080f, model.x)
        assertEquals(10f, model.y)
    }

    @Test
    fun insidePoint_isNotMarked() {
        val inside = NodePopupCoords.model(
            x = 100f,
            y = 200f,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400
        )
        assertFalse(inside.outside)

        // Last inside pixel stays inside.
        val last = NodePopupCoords.model(
            x = 1079f,
            y = 2399f,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400
        )
        assertFalse(last.outside)
        assertEquals(1079f, last.x)
        assertEquals(2399f, last.y)
    }

    @Test
    fun stalePortraitSize_withLandscapeConfiguration_marksPointOutsideLandscapeFrame() {
        // Display.getRealSize still reports portrait after the phone is landscape.
        // Y=2000 is inside 1080×2400, but outside the 2400×1080 landscape frame.
        val model = NodePopupCoords.model(
            x = 200f,
            y = 2000f,
            realW = 1080,
            realH = 2400,
            configW = 2400,
            configH = 1080,
            configOrientation = NodePopupCoords.ORIENTATION_LANDSCAPE
        )
        assertEquals(2400, model.frameWidth)
        assertEquals(1080, model.frameHeight)
        assertTrue(model.outside)
        assertEquals(200f, model.x)
        assertEquals(2000f, model.y)
    }

    @Test
    fun stalePortraitMetrics_withLandscapeOrientation_usesLandscapeConfigurationFrame() {
        val model = NodePopupCoords.model(
            x = 200f,
            y = 2000f,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400,
            configOrientation = NodePopupCoords.ORIENTATION_LANDSCAPE
        )
        assertEquals(2400, model.frameWidth)
        assertEquals(1080, model.frameHeight)
        assertTrue(model.outside)
    }
}
