package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NodeReorderTest {

    private fun click(id: String, order: Int, x: Float, y: Float) = TouchNode(
        id = id,
        order = order,
        x = x,
        y = y
    )

    private fun threePoints() = listOf(
        click("a", 1, 10f, 20f),
        click("b", 2, 30f, 40f),
        click("c", 3, 50f, 60f)
    )

    @Test
    fun movingSecondPointUpSwapsWithFirstAndKeepsCoordinates() {
        val moved = NodeReorder.moveUp(threePoints(), "b")
        val byId = moved.associateBy { it.id }

        assertEquals(listOf("b", "a", "c"), moved.sortedBy { it.order }.map { it.id })
        assertEquals(1, byId.getValue("b").order)
        assertEquals(2, byId.getValue("a").order)
        assertEquals(3, byId.getValue("c").order)

        assertEquals(10f, byId.getValue("a").x)
        assertEquals(20f, byId.getValue("a").y)
        assertEquals(30f, byId.getValue("b").x)
        assertEquals(40f, byId.getValue("b").y)
        assertEquals(50f, byId.getValue("c").x)
        assertEquals(60f, byId.getValue("c").y)
    }

    @Test
    fun movingFirstPointUpDoesNothing() {
        val original = threePoints()
        val moved = NodeReorder.moveUp(original, "a")
        assertEquals(original.map { it.id to it.order }, moved.map { it.id to it.order })
        assertEquals(original.map { Triple(it.id, it.x, it.y) }, moved.map { Triple(it.id, it.x, it.y) })
    }

    @Test
    fun movingLastPointDownDoesNothing() {
        val original = threePoints()
        val moved = NodeReorder.moveDown(original, "c")
        assertEquals(original.map { it.id to it.order }, moved.map { it.id to it.order })
        assertEquals(original.map { Triple(it.id, it.x, it.y) }, moved.map { Triple(it.id, it.x, it.y) })
    }

    @Test
    fun reorderDuringRunLeavesOrderUnchanged() {
        val original = threePoints()
        val up = NodeReorder.moveUp(original, "b", runActive = true)
        val down = NodeReorder.moveDown(original, "b", runActive = true)
        assertSame(original, up)
        assertSame(original, down)
        assertEquals(listOf("a", "b", "c"), up.sortedBy { it.order }.map { it.id })
        assertEquals(listOf(1, 2, 3), up.sortedBy { it.order }.map { it.order })
    }

    @Test
    fun movingDragGroupKeepsStartAndEndTogether() {
        val nodes = listOf(
            click("a", 1, 10f, 20f),
            TouchNode(id = "ds", order = 2, x = 30f, y = 40f, kind = NodeKind.DRAG_START, groupId = "g1"),
            TouchNode(id = "de", order = 3, x = 50f, y = 60f, kind = NodeKind.DRAG_END, groupId = "g1"),
            click("c", 4, 70f, 80f)
        )
        val moved = NodeReorder.moveUp(nodes, "de")
        assertEquals(listOf("ds", "de", "a", "c"), moved.sortedBy { it.order }.map { it.id })
        assertEquals(listOf(1, 2, 3, 4), moved.sortedBy { it.order }.map { it.order })
        val byId = moved.associateBy { it.id }
        assertEquals(30f, byId.getValue("ds").x)
        assertEquals(40f, byId.getValue("ds").y)
        assertEquals(50f, byId.getValue("de").x)
        assertEquals(60f, byId.getValue("de").y)
        assertEquals(10f, byId.getValue("a").x)
        assertEquals(20f, byId.getValue("a").y)
    }
}
