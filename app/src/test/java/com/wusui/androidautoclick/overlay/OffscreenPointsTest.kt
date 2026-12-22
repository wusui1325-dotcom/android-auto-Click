package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OffscreenPointsTest {

    @Test
    fun allPointsInside_starts() {
        val screen = ScreenSize(1080, 2400)
        val points = listOf(0f to 0f, 540f to 1200f, 1079f to 2399f)
        assertTrue(OffscreenPoints.canStart(points, screen))
        assertNull(OffscreenPoints.firstOutsideIndex(points, screen))
    }

    @Test
    fun onePointPastRightEdge_refusesAndNamesThatIndex() {
        val screen = ScreenSize(1080, 2400)
        val points = listOf(100f to 100f, 1080f to 200f, 50f to 50f)
        assertFalse(OffscreenPoints.canStart(points, screen))
        assertEquals(2, OffscreenPoints.firstOutsideIndex(points, screen))
        val hit = OffscreenPoints.firstOutside(points, screen)
        assertEquals(OffscreenPoints.OutsidePoint(2, 1080f, 200f), hit)
        for (lang in listOf("zh-TW", "zh-CN", "en")) {
            val message = OffscreenPoints.refusalMessage(
                lang, hit!!.index, hit.x, hit.y, screen.width, screen.height
            )
            assertTrue(message.contains("2"))
            assertTrue(message.contains("1080"))
            assertTrue(message.contains("200"))
            assertTrue(message.contains("2400"))
            assertTrue(message.contains("(1080, 200)"))
            assertTrue(message.contains("1080×2400"))
        }
    }

    @Test
    fun stalePortraitSize_withLandscapeConfiguration_treatsY2000AsOutside() {
        val frame = OffscreenPoints.resolveFrame(
            realW = 1080,
            realH = 2400,
            configW = 2400,
            configH = 1080
        )
        assertEquals(2400, frame.width)
        assertEquals(1080, frame.height)
        val points = listOf(100f to 2000f)
        assertFalse(OffscreenPoints.canStart(points, frame))
        assertEquals(1, OffscreenPoints.firstOutsideIndex(points, frame))
        val hit = OffscreenPoints.firstOutside(points, frame)!!
        val message = OffscreenPoints.refusalMessage(
            "en", hit.index, hit.x, hit.y, frame.width, frame.height
        )
        assertTrue(message.contains("1"))
        assertTrue(message.contains("100"))
        assertTrue(message.contains("2000"))
        assertTrue(message.contains("2400"))
        assertTrue(message.contains("1080"))
        // The stale portrait size would have treated y=2000 as inside.
        assertTrue(ScreenSize(1080, 2400).containsPoint(100f, 2000f))
    }

    @Test
    fun lastInsidePixel_isAllowed() {
        val screen = ScreenSize(1080, 2400)
        val points = listOf(1079f to 2399f)
        assertTrue(screen.containsPoint(1079f, 2399f))
        assertTrue(OffscreenPoints.canStart(points, screen))
        assertNull(OffscreenPoints.firstOutsideIndex(points, screen))
    }
}
