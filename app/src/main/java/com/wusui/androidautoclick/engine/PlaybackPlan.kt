package com.wusui.androidautoclick.engine

/**
 * Pure playback sequencing. The engine used to walk a rebuilt list by index,
 * so deleting or inserting a point mid-run skipped or repeated later points,
 * and a drag's wait lived on two markers that playback did not agree on.
 */
object PlaybackPlan {

    /** Factory wait written on a new drag's start marker. */
    const val DEFAULT_DRAG_START_GAP = 300L

    /** Factory wait previously written only on a new drag's end marker. */
    const val DEFAULT_DRAG_END_GAP = 200L

    enum class Action { CLICKS, SWIPE, SKIP }

    data class PlayItem(
        val node: TouchNode,
        val end: TouchNode? = null,
        val action: Action
    )

    data class PlaybackCursor(
        val cycleIndex: Int = 0,
        /** Ids of play items already taken in this cycle. */
        val playedIds: Set<String> = emptySet()
    )

    sealed class Decision {
        data class Run(
            val item: PlayItem,
            val cycleIndex: Int,
            val gapAfterMs: Long,
            /** Last action of a finite run; do not wait [gapAfterMs]. */
            val stopWhenDone: Boolean
        ) : Decision()

        data object StopEmpty : Decision()
        data object StopDone : Decision()
    }

    fun build(nodes: List<TouchNode>): List<PlayItem> {
        val ordered = nodes.sortedBy { it.order }
        val out = mutableListOf<PlayItem>()
        val seenGroups = mutableSetOf<String>()
        for (n in ordered) {
            when (n.kind) {
                NodeKind.CLICK -> out += PlayItem(n, action = Action.CLICKS)
                NodeKind.DRAG_START -> {
                    val gid = n.groupId ?: continue
                    if (!seenGroups.add(gid)) continue
                    val end = ordered.find { it.groupId == gid && it.kind == NodeKind.DRAG_END }
                    if (end == null) out += PlayItem(n, action = Action.SKIP)
                    else out += PlayItem(n, end, Action.SWIPE)
                }
                NodeKind.DRAG_END -> Unit
            }
        }
        return out
    }

    /**
     * One wait after a play item.
     *
     * Clicks use their own interval. A drag used to wait [DEFAULT_DRAG_START_GAP]
     * between steps (the ↑ marker) but [DEFAULT_DRAG_END_GAP] before the next
     * cycle (the ↓ marker), so editing one marker did nothing in the other
     * case. If only one side was changed from those factory values, that side
     * wins; otherwise the start marker wins, because that is the wait playback
     * already used between steps.
     */
    fun gapMs(startInterval: Long, endInterval: Long?): Long {
        val start = startInterval.coerceAtLeast(0L)
        if (endInterval == null) return start
        val end = endInterval.coerceAtLeast(0L)
        val startCustom = start != DEFAULT_DRAG_START_GAP
        val endCustom = end != DEFAULT_DRAG_END_GAP
        return when {
            !startCustom && endCustom -> end
            else -> start
        }
    }

    fun gapAfter(item: PlayItem): Long = gapMs(item.node.intervalToNextMs, item.end?.intervalToNextMs)

    fun gapForNode(nodes: List<TouchNode>, id: String): Long {
        val node = nodes.find { it.id == id } ?: return 0L
        val gid = node.groupId
        if (gid != null) {
            val members = nodes.filter { it.groupId == gid }
            val start = members.find { it.kind == NodeKind.DRAG_START }
            val end = members.find { it.kind == NodeKind.DRAG_END }
            if (start != null) return gapMs(start.intervalToNextMs, end?.intervalToNextMs)
        }
        return node.intervalToNextMs.coerceAtLeast(0L)
    }

    /** True when this marker's wait is the pause before the next cycle. */
    fun isCycleGapMarker(nodes: List<TouchNode>, id: String): Boolean {
        val last = build(nodes).lastOrNull() ?: return false
        return last.node.id == id || last.end?.id == id
    }

    /**
     * Copy one interval onto every marker in the same drag pair so ↑ and ↓
     * cannot drift apart again.
     */
    fun writeInterval(nodes: List<TouchNode>, id: String, gapMs: Long): List<TouchNode> {
        val target = nodes.find { it.id == id } ?: return nodes
        val gap = gapMs.coerceAtLeast(0L)
        val ids = if (target.groupId != null) {
            nodes.filter { it.groupId == target.groupId }.map { it.id }.toSet()
        } else {
            setOf(target.id)
        }
        return nodes.map { n -> if (n.id in ids) n.copy(intervalToNextMs = gap) else n }
    }

    /** Play item the next recorded point should measure its wait from. */
    fun trailingGapAnchorId(nodes: List<TouchNode>): String? {
        val items = build(nodes)
        if (items.isNotEmpty()) return items.last().node.id
        return nodes.maxByOrNull { it.order }?.id
    }

    fun normalizeIntervals(nodes: List<TouchNode>): List<TouchNode> {
        val gapById = mutableMapOf<String, Long>()
        for (members in nodes.filter { it.groupId != null }.groupBy { it.groupId }.values) {
            val start = members.find { it.kind == NodeKind.DRAG_START } ?: continue
            val end = members.find { it.kind == NodeKind.DRAG_END } ?: continue
            val gap = gapMs(start.intervalToNextMs, end.intervalToNextMs)
            gapById[start.id] = gap
            gapById[end.id] = gap
        }
        if (gapById.isEmpty()) return nodes
        return nodes.map { n -> gapById[n.id]?.let { n.copy(intervalToNextMs = it) } ?: n }
    }

    /**
     * Next action. [PlaybackCursor.playedIds] keeps the place when the live
     * list grows or shrinks; a deleted upcoming point is skipped and the one
     * after it still runs. [cycleCount] <= 0 means repeat until stopped.
     */
    fun advance(
        cursor: PlaybackCursor,
        items: List<PlayItem>,
        cycleCount: Int
    ): Pair<PlaybackCursor, Decision> {
        if (items.isEmpty()) return cursor to Decision.StopEmpty
        val remaining = items.filter { it.node.id !in cursor.playedIds }
        if (remaining.isEmpty()) {
            val nextCycle = cursor.cycleIndex + 1
            if (cycleCount > 0 && nextCycle >= cycleCount) {
                return cursor to Decision.StopDone
            }
            val first = items.first()
            val stopWhenDone = items.size == 1 && cycleCount > 0 && (nextCycle + 1) >= cycleCount
            val next = PlaybackCursor(nextCycle, setOf(first.node.id))
            return next to Decision.Run(first, nextCycle, gapAfter(first), stopWhenDone)
        }
        val item = remaining.first()
        val played = cursor.playedIds + item.node.id
        val more = items.any { it.node.id !in played }
        val stopWhenDone = !more && cycleCount > 0 && (cursor.cycleIndex + 1) >= cycleCount
        return cursor.copy(playedIds = played) to Decision.Run(
            item,
            cursor.cycleIndex,
            gapAfter(item),
            stopWhenDone
        )
    }
}

/**
 * Elapsed time between recorded clicks. The previous point must keep the real gap.
 * Subtraction is done only when both stamps are ordered and non-negative, so a
 * wrapped Long cannot become a multi-year wait.
 */
object RecordGap {
    fun between(hasPrevious: Boolean, nowMs: Long, lastStampMs: Long): Long {
        if (!hasPrevious) return 0L
        if (nowMs < 0L || lastStampMs < 0L) return 0L
        if (nowMs < lastStampMs) return 0L
        return nowMs - lastStampMs
    }
}
