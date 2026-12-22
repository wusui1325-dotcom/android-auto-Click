package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPlanTest {

    @Test
    fun finiteRunPlaysEachPointOncePerCycleThenStops() {
        val items = PlaybackPlan.build(listOf(click("a", 1, 100), click("b", 2, 250)))
        val log = play(items, cycleCount = 2)
        assertEquals(
            listOf(
                "0:a:false:100",
                "0:b:false:250",
                "1:a:false:100",
                "1:b:true:250"
            ),
            log
        )
    }

    @Test
    fun zeroCycleCountRepeats() {
        val items = PlaybackPlan.build(listOf(click("a", 1, 10)))
        val log = play(items, cycleCount = 0, limit = 3)
        assertEquals(listOf("0:a:false:10", "1:a:false:10", "2:a:false:10"), log)
    }

    @Test
    fun deletingThePointInFlightDoesNotSkipOrReplay() {
        val a = click("a", 1)
        val b = click("b", 2)
        val c = click("c", 3)
        var cursor = PlaybackPlan.PlaybackCursor()
        val (afterA, first) = PlaybackPlan.advance(cursor, PlaybackPlan.build(listOf(a, b, c)), -1)
        assertEquals("a", (first as PlaybackPlan.Decision.Run).item.node.id)
        cursor = afterA
        val (onB, second) = PlaybackPlan.advance(cursor, PlaybackPlan.build(listOf(a, b, c)), -1)
        assertEquals("b", (second as PlaybackPlan.Decision.Run).item.node.id)
        cursor = onB
        val left = PlaybackPlan.build(listOf(a.copy(order = 1), c.copy(order = 2)))
        val (_, next) = PlaybackPlan.advance(cursor, left, -1)
        assertEquals("c", (next as PlaybackPlan.Decision.Run).item.node.id)
    }

    @Test
    fun reorderingWhileOnAPointFollowsIdsNotTheOldIndex() {
        val a = click("a", 1)
        val b = click("b", 2)
        val c = click("c", 3)
        var cursor = PlaybackPlan.PlaybackCursor()
        val (onBCursor, _) = PlaybackPlan.advance(
            PlaybackPlan.advance(cursor, PlaybackPlan.build(listOf(a, b, c)), -1).first,
            PlaybackPlan.build(listOf(a, b, c)),
            -1
        )
        cursor = onBCursor
        // c is now first, a is last. B is the point in flight and stays played.
        val reordered = PlaybackPlan.build(listOf(c.copy(order = 1), b.copy(order = 2), a.copy(order = 3)))
        val (_, next) = PlaybackPlan.advance(cursor, reordered, -1)
        assertEquals("c", (next as PlaybackPlan.Decision.Run).item.node.id)
    }

    @Test
    fun deletingTheNextPointDoesNotSkipTheOneAfterIt() {
        val a = click("a", 1)
        val b = click("b", 2)
        val c = click("c", 3)
        var cursor = PlaybackPlan.PlaybackCursor()
        val (afterA, first) = PlaybackPlan.advance(cursor, PlaybackPlan.build(listOf(a, b, c)), -1)
        assertEquals("a", (first as PlaybackPlan.Decision.Run).item.node.id)
        cursor = afterA
        // b was deleted and the survivors were renumbered. Ids stay.
        val remaining = PlaybackPlan.build(listOf(a.copy(order = 1), c.copy(order = 2)))
        val (_, next) = PlaybackPlan.advance(cursor, remaining, -1)
        assertEquals("c", (next as PlaybackPlan.Decision.Run).item.node.id)
    }

    @Test
    fun addedPointStillPlaysThisCycle() {
        val a = click("a", 1)
        val b = click("b", 2)
        var cursor = PlaybackPlan.PlaybackCursor()
        val (afterA, _) = PlaybackPlan.advance(cursor, PlaybackPlan.build(listOf(a, b)), -1)
        cursor = afterA
        val withNew = PlaybackPlan.build(listOf(a, b, click("d", 3)))
        val ids = mutableListOf<String>()
        for (step in 0 until 4) {
            val (next, decision) = PlaybackPlan.advance(cursor, withNew, -1)
            if (decision !is PlaybackPlan.Decision.Run || decision.cycleIndex > 0) break
            ids += decision.item.node.id
            cursor = next
        }
        assertEquals(listOf("b", "d"), ids)
    }

    @Test
    fun emptyListStops() {
        val (_, decision) = PlaybackPlan.advance(PlaybackPlan.PlaybackCursor(), emptyList(), 3)
        assertEquals(PlaybackPlan.Decision.StopEmpty, decision)
    }

    @Test
    fun dragGapUsesTheEditedMarker() {
        val start = drag("s", 1, NodeKind.DRAG_START, "g", PlaybackPlan.DEFAULT_DRAG_START_GAP)
        val end = drag("e", 2, NodeKind.DRAG_END, "g", 1500)
        val item = PlaybackPlan.build(listOf(start, end)).single()
        assertEquals(PlaybackPlan.Action.SWIPE, item.action)
        assertEquals(1500L, PlaybackPlan.gapAfter(item))
        assertEquals(1500L, PlaybackPlan.gapForNode(listOf(start, end), "s"))
        assertEquals(1500L, PlaybackPlan.gapForNode(listOf(start, end), "e"))
    }

    @Test
    fun untouchedDragKeepsTheStartWaitIncludingTheCycleBoundary() {
        val start = drag("s", 1, NodeKind.DRAG_START, "g", PlaybackPlan.DEFAULT_DRAG_START_GAP)
        val end = drag("e", 2, NodeKind.DRAG_END, "g", PlaybackPlan.DEFAULT_DRAG_END_GAP)
        val log = play(PlaybackPlan.build(listOf(start, end)), cycleCount = 2)
        assertEquals(
            listOf(
                "0:s:false:${PlaybackPlan.DEFAULT_DRAG_START_GAP}",
                "1:s:true:${PlaybackPlan.DEFAULT_DRAG_START_GAP}"
            ),
            log
        )
    }

    @Test
    fun bothCustomIntervalsPreferTheStartMarker() {
        assertEquals(100L, PlaybackPlan.gapMs(100, 500))
    }

    @Test
    fun normalizeCopiesTheEffectiveGapOntoBothMarkers() {
        val start = drag("s", 1, NodeKind.DRAG_START, "g", PlaybackPlan.DEFAULT_DRAG_START_GAP)
        val end = drag("e", 2, NodeKind.DRAG_END, "g", 800)
        val click = click("c", 3, 300)
        val normalized = PlaybackPlan.normalizeIntervals(listOf(start, end, click))
        assertEquals(800L, normalized.first { it.id == "s" }.intervalToNextMs)
        assertEquals(800L, normalized.first { it.id == "e" }.intervalToNextMs)
        assertEquals(300L, normalized.first { it.id == "c" }.intervalToNextMs)
    }

    @Test
    fun writeIntervalFromEitherMarkerUpdatesThePair() {
        val nodes = listOf(
            drag("s", 1, NodeKind.DRAG_START, "g", 300),
            drag("e", 2, NodeKind.DRAG_END, "g", 200)
        )
        val written = PlaybackPlan.writeInterval(nodes, "e", 40)
        assertTrue(written.all { it.intervalToNextMs == 40L })
    }

    @Test
    fun recordedGapAnchorsOnTheDragStartNotTheEndMarker() {
        val nodes = listOf(
            drag("s", 1, NodeKind.DRAG_START, "g", 300),
            drag("e", 2, NodeKind.DRAG_END, "g", 200)
        )
        assertEquals("s", PlaybackPlan.trailingGapAnchorId(nodes))
    }

    @Test
    fun unpairedDragIsSkippedNotPlayedAsATap() {
        val start = drag("s", 1, NodeKind.DRAG_START, "g", 80)
        val item = PlaybackPlan.build(listOf(start)).single()
        assertEquals(PlaybackPlan.Action.SKIP, item.action)
        assertEquals(80L, PlaybackPlan.gapAfter(item))
    }

    @Test
    fun cycleLabelBelongsToBothMarkersOfTheLastDrag() {
        val click = click("c", 1)
        val start = drag("s", 2, NodeKind.DRAG_START, "g", 300)
        val end = drag("e", 3, NodeKind.DRAG_END, "g", 300)
        val nodes = listOf(click, start, end)
        assertFalse(PlaybackPlan.isCycleGapMarker(nodes, "c"))
        assertTrue(PlaybackPlan.isCycleGapMarker(nodes, "s"))
        assertTrue(PlaybackPlan.isCycleGapMarker(nodes, "e"))
    }

    @Test
    fun recordedGapKeepsWaitsLongerThanOneMinute() {
        assertEquals(0L, RecordGap.between(hasPrevious = false, nowMs = 5_000, lastStampMs = 0))
        assertEquals(90_000L, RecordGap.between(hasPrevious = true, nowMs = 100_000, lastStampMs = 10_000))
        assertEquals(0L, RecordGap.between(hasPrevious = true, nowMs = 10, lastStampMs = 50))
    }

    private fun play(items: List<PlaybackPlan.PlayItem>, cycleCount: Int, limit: Int = 20): List<String> {
        var cursor = PlaybackPlan.PlaybackCursor()
        val log = mutableListOf<String>()
        repeat(limit) {
            val (next, decision) = PlaybackPlan.advance(cursor, items, cycleCount)
            when (decision) {
                is PlaybackPlan.Decision.Run -> {
                    log += "${decision.cycleIndex}:${decision.item.node.id}:${decision.stopWhenDone}:${decision.gapAfterMs}"
                    cursor = next
                    if (decision.stopWhenDone) return log
                }
                else -> return log
            }
        }
        return log
    }

    private fun click(id: String, order: Int, interval: Long = 200) = TouchNode(
        id = id,
        order = order,
        x = 10f,
        y = 20f,
        intervalToNextMs = interval
    )

    private fun drag(id: String, order: Int, kind: NodeKind, group: String, interval: Long) = TouchNode(
        id = id,
        order = order,
        x = 10f,
        y = 20f,
        intervalToNextMs = interval,
        kind = kind,
        groupId = group
    )
}
