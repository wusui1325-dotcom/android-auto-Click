package com.wusui.androidautoclick.overlay

import com.wusui.androidautoclick.engine.TouchNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PointCoordinatesTest {

    private val first = TouchNode(
        id = "a",
        order = 1,
        x = 100f,
        y = 200f,
        intervalToNextMs = 250,
        clickCount = 3,
        tapDurationMs = 16
    )
    private val second = TouchNode(
        id = "b",
        order = 2,
        x = 300f,
        y = 400f,
        intervalToNextMs = 180,
        clickCount = 1,
        tapDurationMs = 20
    )
    private val nodes = listOf(first, second)

    @Test
    fun savingXYUpdatesOnlyThatPoint() {
        val next = PointCoordinates.applyTyped(nodes, "a", "120", "240")
        assertEquals(120f, next[0].x)
        assertEquals(240f, next[0].y)
        assertEquals(250L, next[0].intervalToNextMs)
        assertEquals(3, next[0].clickCount)
        assertEquals(16L, next[0].tapDurationMs)
        assertEquals(second, next[1])
    }

    @Test
    fun nonNumericValueDoesNotChangeStoredCoordinate() {
        val next = PointCoordinates.applyTyped(nodes, "a", "abc", "240")
        assertEquals(100f, next[0].x)
        assertEquals(200f, next[0].y)
        assertEquals(second, next[1])
        assertSame(nodes, next)
    }

    @Test
    fun emptyAndFractionalValuesDoNotChangeStoredCoordinate() {
        val empty = PointCoordinates.applyTyped(nodes, "a", "", "240")
        assertEquals(100f, empty[0].x)
        assertEquals(200f, empty[0].y)

        val fractional = PointCoordinates.applyTyped(nodes, "a", "12.5", "240")
        assertEquals(100f, fractional[0].x)
        assertEquals(200f, fractional[0].y)

        val yFractional = PointCoordinates.applyTyped(nodes, "a", "120", "9.0")
        assertEquals(100f, yFractional[0].x)
        assertEquals(200f, yFractional[0].y)
    }

    @Test
    fun negativeIntegerIsStoredAsTyped() {
        val next = PointCoordinates.applyTyped(nodes, "a", "-40", "-8")
        assertEquals(-40f, next[0].x)
        assertEquals(-8f, next[0].y)
        assertEquals(second, next[1])
    }

    @Test
    fun offScreenIntegerIsStoredAsTyped() {
        val next = PointCoordinates.applyTyped(nodes, "b", "5000", "9000")
        assertEquals(first, next[0])
        assertEquals(5000f, next[1].x)
        assertEquals(9000f, next[1].y)
    }

    @Test
    fun parseTypedIntegerAcceptsSignedWholeNumbers() {
        assertEquals(0, PointCoordinates.parseTypedInteger("0"))
        assertEquals(12, PointCoordinates.parseTypedInteger(" 12 "))
        assertEquals(-7, PointCoordinates.parseTypedInteger("-7"))
        assertEquals(8, PointCoordinates.parseTypedInteger("+8"))
        assertNull(PointCoordinates.parseTypedInteger(""))
        assertNull(PointCoordinates.parseTypedInteger("  "))
        assertNull(PointCoordinates.parseTypedInteger("12.5"))
        assertNull(PointCoordinates.parseTypedInteger("1e2"))
        assertNull(PointCoordinates.parseTypedInteger("x"))
    }

    @Test
    fun formatStoredShowsWholeNumbersWithoutDecimal() {
        assertEquals("540", PointCoordinates.formatStored(540f))
        assertEquals("-12", PointCoordinates.formatStored(-12f))
        assertEquals("540.5", PointCoordinates.formatStored(540.5f))
    }
}
