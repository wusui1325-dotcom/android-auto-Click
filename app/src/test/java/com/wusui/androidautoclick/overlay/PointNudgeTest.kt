package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PointNudgeTest {

    private val screenW = 1080
    private val screenH = 2400

    private val target = PointNudge.NamedPoint("a", 100f, 200f)
    private val other = PointNudge.NamedPoint("b", 300f, 400f)

    @Test
    fun right_increasesOnlyThatPointXBy1() {
        val next = PointNudge.applyTo(
            listOf(target, other),
            id = "a",
            dx = PointNudge.STEP_PX,
            dy = 0f,
            screenW = screenW,
            screenH = screenH
        )
        assertEquals(101f, next[0].x)
        assertEquals(200f, next[0].y)
        assertEquals(300f, next[1].x)
        assertEquals(400f, next[1].y)
    }

    @Test
    fun down_increasesOnlyThatPointYBy1() {
        val next = PointNudge.applyTo(
            listOf(target, other),
            id = "a",
            dx = 0f,
            dy = PointNudge.STEP_PX,
            screenW = screenW,
            screenH = screenH
        )
        assertEquals(100f, next[0].x)
        assertEquals(201f, next[0].y)
        assertEquals(300f, next[1].x)
        assertEquals(400f, next[1].y)
    }

    @Test
    fun nudgeThatWouldLeaveTheFrame_leavesCoordinateUnchanged() {
        val leftEdge = PointNudge.nudgeLeft(0f, 200f, screenW, screenH)
        assertEquals(0f, leftEdge.first)
        assertEquals(200f, leftEdge.second)

        val topEdge = PointNudge.nudgeUp(100f, 0f, screenW, screenH)
        assertEquals(100f, topEdge.first)
        assertEquals(0f, topEdge.second)

        val rightEdge = PointNudge.nudgeRight((screenW - 1).toFloat(), 200f, screenW, screenH)
        assertEquals((screenW - 1).toFloat(), rightEdge.first)
        assertEquals(200f, rightEdge.second)

        val bottomEdge = PointNudge.nudgeDown(100f, (screenH - 1).toFloat(), screenW, screenH)
        assertEquals(100f, bottomEdge.first)
        assertEquals((screenH - 1).toFloat(), bottomEdge.second)

        val next = PointNudge.applyTo(
            listOf(PointNudge.NamedPoint("a", 0f, 0f), other),
            id = "a",
            dx = -PointNudge.STEP_PX,
            dy = 0f,
            screenW = screenW,
            screenH = screenH
        )
        assertEquals(0f, next[0].x)
        assertEquals(0f, next[0].y)
        assertEquals(other.x, next[1].x)
        assertEquals(other.y, next[1].y)
    }

    @Test
    fun otherPoint_isUnchanged() {
        val afterRight = PointNudge.applyTo(
            listOf(target, other), "a", PointNudge.STEP_PX, 0f, screenW, screenH
        )
        assertEquals(other, afterRight[1])

        val afterDown = PointNudge.applyTo(
            listOf(target, other), "a", 0f, PointNudge.STEP_PX, screenW, screenH
        )
        assertEquals(other, afterDown[1])

        val afterBlocked = PointNudge.applyTo(
            listOf(PointNudge.NamedPoint("a", (screenW - 1).toFloat(), 10f), other),
            "a",
            PointNudge.STEP_PX,
            0f,
            screenW,
            screenH
        )
        assertEquals(other, afterBlocked[1])
    }

    @Test
    fun frameSize_usesConfigurationWhenRealSizeOrientationDisagrees() {
        // Real size still portrait after the phone is already landscape.
        val (w, h) = PointNudge.frameSize(
            realW = 1080,
            realH = 2400,
            configW = 2400,
            configH = 1080
        )
        assertEquals(2400, w)
        assertEquals(1080, h)
        assertTrue(PointNudge.orientationDisagrees(1080, 2400, 2400, 1080))
    }

    @Test
    fun frameSize_prefersRealSizeWhenOrientationAgrees() {
        val (w, h) = PointNudge.frameSize(
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2340
        )
        assertEquals(1080, w)
        assertEquals(2400, h)
        assertFalse(PointNudge.orientationDisagrees(1080, 2400, 1080, 2340))
    }
}
