package com.wusui.androidautoclick.overlay

import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.TouchNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointDuplicateTest {

    private val screenW = 1080
    private val screenH = 2400

    private fun sample(
        x: Float = 100f,
        y: Float = 200f,
        interval: Long = 350L,
        tap: Long = 42L,
        clicks: Int = 3,
        kind: NodeKind = NodeKind.CLICK
    ) = TouchNode(
        id = "orig-1",
        order = 2,
        x = x,
        y = y,
        intervalToNextMs = interval,
        clickCount = clicks,
        tapDurationMs = tap,
        kind = kind
    )

    @Test
    fun duplicate_copiesIntervalDurationCountAndType() {
        val source = sample(kind = NodeKind.DRAG_START)
        val copy = PointDuplicate.copyOf(source, screenW, screenH, order = 3)
        assertEquals(source.intervalToNextMs, copy.intervalToNextMs)
        assertEquals(source.tapDurationMs, copy.tapDurationMs)
        assertEquals(source.clickCount, copy.clickCount)
        assertEquals(source.kind, copy.kind)
        assertNotEquals(source.id, copy.id)
    }

    @Test
    fun copy_isOffsetBy24WhenInsideFrame() {
        val source = sample(x = 100f, y = 200f)
        val copy = PointDuplicate.copyOf(source, screenW, screenH, order = 3)
        assertEquals(124f, copy.x)
        assertEquals(224f, copy.y)
        assertTrue(ScreenSize(screenW, screenH).containsPoint(copy.x, copy.y))
    }

    @Test
    fun copyNearBottomRight_staysInsideFrame() {
        val source = sample(x = 1070f, y = 2390f)
        val copy = PointDuplicate.copyOf(source, screenW, screenH, order = 3)
        assertTrue(copy.x >= 0f && copy.x < screenW)
        assertTrue(copy.y >= 0f && copy.y < screenH)
        assertTrue(ScreenSize(screenW, screenH).containsPoint(copy.x, copy.y))
        assertEquals(1079f, copy.x)
        assertEquals(2399f, copy.y)
    }

    @Test
    fun originalCoordinate_isUnchanged() {
        val source = sample(x = 100f, y = 200f)
        val copy = PointDuplicate.copyOf(source, screenW, screenH, order = 3)
        assertEquals(100f, source.x)
        assertEquals(200f, source.y)
        assertEquals("orig-1", source.id)
        assertNotEquals(source.x, copy.x)
        assertNotEquals(source.y, copy.y)
    }

    @Test
    fun frame_usesConfigurationWhenRealSizeOrientationDisagrees() {
        val (w, h) = PointDuplicate.frameForDuplicate(
            realW = 2400,
            realH = 1080,
            configW = 1080,
            configH = 2400
        )
        assertEquals(1080, w)
        assertEquals(2400, h)
    }

    @Test
    fun frame_keepsRealSizeWhenOrientationAgrees() {
        val (w, h) = PointDuplicate.frameForDuplicate(
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2340
        )
        assertEquals(1080, w)
        assertEquals(2400, h)
    }
}
