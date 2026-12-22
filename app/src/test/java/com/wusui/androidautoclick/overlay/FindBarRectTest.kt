package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindBarRectTest {

    @Test
    fun stalePortraitDisplay_landscapeConfig_barStaysInsideLandscapeFrame() {
        val barW = 240
        val barH = 64
        val inset = 24
        val rect = OverlayGeometry.findBarRect(
            displayW = 1080,
            displayH = 2400,
            configW = 2400,
            configH = 1080,
            configLandscape = true,
            barW = barW,
            barH = barH,
            statusInsetTop = inset
        )
        assertEquals(2400 to 1080, OverlayGeometry.recoveryScreenSize(1080, 2400, 2400, 1080, true))
        assertEquals(barW, rect.right - rect.left)
        assertEquals(barH, rect.bottom - rect.top)
        assertEquals((2400 - barW) / 2, rect.left)
        assertEquals(inset, rect.top)
        assertTrue(rect.left >= 0)
        assertTrue(rect.top >= inset)
        assertTrue(rect.right <= 2400)
        assertTrue(rect.bottom <= 1080)
        // Clamping against the stale 1080×2400 size can leave the bar below y=1080.
        assertTrue(rect.bottom <= 1080)
        assertTrue(rect.top < 1080)
    }
}
