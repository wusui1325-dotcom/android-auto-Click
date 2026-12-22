package com.wusui.androidautoclick.engine

/**
 * Single-step cursor over the current play list.
 *
 * [step] only schedules the next point. The inject runs later so [stop]
 * can cancel a step that has not injected yet. After a successful inject
 * the cursor advances and playback stays paused until the next [step].
 */
class StepPlayback(
    private val schedule: (delayMs: Long, action: () -> Unit) -> Unit,
    private val cancelScheduled: () -> Unit,
    private val inject: (index: Int, onDone: () -> Unit) -> Unit
) {
    var nextIndex: Int = 0
        private set

    var pending: Boolean = false
        private set

    var injecting: Boolean = false
        private set

    val busy: Boolean get() = pending || injecting

    enum class Result { SCHEDULED, FINISHED, BUSY, EMPTY }

    fun step(listSize: Int, delayMs: Long): Result {
        if (listSize <= 0) return Result.EMPTY
        if (busy) return Result.BUSY
        if (nextIndex >= listSize) return Result.FINISHED
        val index = nextIndex
        pending = true
        val wait = delayMs.coerceAtLeast(0L)
        schedule(wait) {
            if (!pending) return@schedule
            pending = false
            injecting = true
            inject(index) {
                if (!injecting) return@inject
                injecting = false
                nextIndex = index + 1
            }
        }
        return Result.SCHEDULED
    }

    /** Cancel a scheduled or in-flight step. Does not advance the cursor. */
    fun stop() {
        pending = false
        injecting = false
        cancelScheduled()
    }

    fun reset() {
        stop()
        nextIndex = 0
    }

    companion object {
        /**
         * Wait this point's own post-gesture gap before injecting it, and keep
         * the overlay arm so a tap on the bar cannot cancel the stroke.
         */
        fun delayBeforeInject(
            intervalToNextMs: Long,
            fromOverlay: Boolean,
            firstPoint: Boolean
        ): Long {
            val gap = intervalToNextMs.coerceAtLeast(0L)
            val arm = if (fromOverlay && firstPoint) 160L else 0L
            return maxOf(gap, arm)
        }
    }
}
