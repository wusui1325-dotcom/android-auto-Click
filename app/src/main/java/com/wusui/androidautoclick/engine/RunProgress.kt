package com.wusui.androidautoclick.engine

/**
 * Which play-list point is next, and how many are still left in this cycle.
 * [orders] are the 1-based marker orders of the play list (drag ends are omitted).
 * Stored coordinates are not involved.
 */
object RunProgress {

    data class Snapshot(
        /** 0-based play-list index of the point that will run next. -1 if the run is over. */
        val nextPlayIndex: Int,
        /** Marker order of that point. 0 if the run is over. */
        val nextOrder: Int,
        /** Points still to run this cycle, including the next one. */
        val remaining: Int,
        val finished: Boolean
    )

    /**
     * State after the point at [finishedIndex] finishes.
     * Pass -1 before any point has finished (the next point is index 0).
     * [cycleCount] -1 means the run loops.
     */
    fun afterPointFinished(
        orders: List<Int>,
        finishedIndex: Int,
        cycleIndex: Int,
        cycleCount: Int
    ): Snapshot {
        if (orders.isEmpty()) return done()
        val nextIndex = finishedIndex + 1
        if (nextIndex < orders.size) {
            return Snapshot(
                nextPlayIndex = nextIndex,
                nextOrder = orders[nextIndex],
                remaining = orders.size - nextIndex,
                finished = false
            )
        }
        if (finishedIndex < orders.lastIndex) return done()
        val nextCycle = cycleIndex + 1
        if (cycleCount > 0 && nextCycle >= cycleCount) return done()
        return Snapshot(
            nextPlayIndex = 0,
            nextOrder = orders[0],
            remaining = orders.size,
            finished = false
        )
    }

    /** [template] is a [String.format] pattern: %1$d next order, %2$d remaining. */
    fun format(snapshot: Snapshot, template: String): String {
        if (snapshot.finished || snapshot.remaining <= 0) return ""
        return template.format(snapshot.nextOrder, snapshot.remaining)
    }

    private fun done() = Snapshot(nextPlayIndex = -1, nextOrder = 0, remaining = 0, finished = true)
}
