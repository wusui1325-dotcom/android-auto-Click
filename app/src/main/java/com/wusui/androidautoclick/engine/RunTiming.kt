package com.wusui.androidautoclick.engine

/**
 * "Stop after N ms" is measured from the start of the run. A long gap or a
 * point that taps many times must not keep going past that deadline.
 */
object RunTiming {
    fun deadlineReached(stopAfterMs: Long, elapsedMs: Long): Boolean =
        stopAfterMs > 0L && elapsedMs >= stopAfterMs

    sealed class GapPlan {
        data object StopNow : GapPlan()
        /** Wait, then stop. The next action would start at or after the deadline. */
        data class StopAfter(val waitMs: Long) : GapPlan()
        data class Continue(val waitMs: Long) : GapPlan()
    }

    fun planGap(stopAfterMs: Long, elapsedMs: Long, gapMs: Long): GapPlan {
        val gap = gapMs.coerceAtLeast(0L)
        if (stopAfterMs <= 0L) return GapPlan.Continue(gap)
        val remain = stopAfterMs - elapsedMs
        if (remain <= 0L) return GapPlan.StopNow
        if (gap >= remain) return GapPlan.StopAfter(remain)
        return GapPlan.Continue(gap)
    }
}
