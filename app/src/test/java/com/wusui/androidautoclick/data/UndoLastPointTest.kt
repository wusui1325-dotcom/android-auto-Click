package com.wusui.androidautoclick.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UndoLastPointTest {

    @Before
    fun resetPoints() {
        AppStore.clearNodes()
    }

    @Test
    fun addThenUndoRestoresPreviousCountAndLastPoint() {
        AppStore.addClickPoint(10f, 20f)
        val previousCount = AppStore.nodes.value.size
        val previousLast = AppStore.orderedNodes().last()

        AppStore.addClickPoint(30f, 40f)
        assertEquals(previousCount + 1, AppStore.nodes.value.size)

        assertTrue(AppStore.undoLastAddedPoint(runActive = false))
        assertEquals(previousCount, AppStore.nodes.value.size)
        val restoredLast = AppStore.orderedNodes().last()
        assertEquals(previousLast.id, restoredLast.id)
        assertEquals(previousLast.x, restoredLast.x, 0.01f)
        assertEquals(previousLast.y, restoredLast.y, 0.01f)
        assertEquals(previousLast.order, restoredLast.order)
    }

    @Test
    fun secondUndoDoesNothing() {
        AppStore.addClickPoint(10f, 20f)
        AppStore.addClickPoint(30f, 40f)
        assertTrue(AppStore.undoLastAddedPoint(runActive = false))

        val countAfterFirstUndo = AppStore.nodes.value.size
        val lastAfterFirstUndo = AppStore.orderedNodes().last()

        assertFalse(AppStore.undoLastAddedPoint(runActive = false))
        assertEquals(countAfterFirstUndo, AppStore.nodes.value.size)
        val lastAfterSecondUndo = AppStore.orderedNodes().last()
        assertEquals(lastAfterFirstUndo.id, lastAfterSecondUndo.id)
        assertEquals(lastAfterFirstUndo.x, lastAfterSecondUndo.x, 0.01f)
        assertEquals(lastAfterFirstUndo.y, lastAfterSecondUndo.y, 0.01f)
    }

    @Test
    fun undoOnEmptyListDoesNothing() {
        assertTrue(AppStore.nodes.value.isEmpty())
        assertFalse(AppStore.undoLastAddedPoint(runActive = false))
        assertTrue(AppStore.nodes.value.isEmpty())
        assertFalse(AppStore.canUndoLastAddedPoint())
    }

    @Test
    fun undoWhileRunActiveDoesNotRemoveAPoint() {
        AppStore.addClickPoint(10f, 20f)
        AppStore.addClickPoint(30f, 40f)
        val count = AppStore.nodes.value.size
        val last = AppStore.orderedNodes().last()

        assertFalse(AppStore.undoLastAddedPoint(runActive = true))
        assertEquals(count, AppStore.nodes.value.size)
        val stillLast = AppStore.orderedNodes().last()
        assertEquals(last.id, stillLast.id)
        assertEquals(last.x, stillLast.x, 0.01f)
        assertEquals(last.y, stillLast.y, 0.01f)
        assertTrue(AppStore.canUndoLastAddedPoint())
    }
}
