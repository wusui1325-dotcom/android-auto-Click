package com.wusui.androidautoclick.engine

/**
 * Wait before the first gesture of a run, so the user can leave this app
 * and open the target. This is not a click engine: [onFire] is the only
 * signal that playback may inject, and [ClickEngine] still owns gestures.
 *
 * 0 fires [onFire] before [start] returns and does not schedule.
 * [cancel] invalidates pending ticks, so a late callback cannot fire.
 */
class StartCountdown(
    private val schedule: (delayMs: Long, block: () -> Unit) -> Unit
) {
    private var token = 0
    var fired: Boolean = false
        private set

    fun start(seconds: Int, onTick: (remainingSec: Int) -> Unit, onFire: () -> Unit) {
        cancel()
        val my = token
        fired = false
        val sec = normalize(seconds)
        if (sec == 0) {
            fired = true
            onFire()
            return
        }
        tick(my, sec, onTick, onFire)
    }

    fun cancel() {
        token++
    }

    private fun tick(
        my: Int,
        remaining: Int,
        onTick: (remainingSec: Int) -> Unit,
        onFire: () -> Unit
    ) {
        if (my != token) return
        if (remaining <= 0) {
            if (fired) return
            fired = true
            onFire()
            return
        }
        onTick(remaining)
        if (my != token) return
        schedule(TICK_MS) {
            if (my != token) return@schedule
            tick(my, remaining - 1, onTick, onFire)
        }
    }

    companion object {
        const val DEFAULT_SEC = 3
        const val TICK_MS = 1000L
        val CHOICES: IntArray = intArrayOf(0, 3, 5)

        /** Snap to the offered choices: 0, 3, or 5. */
        fun normalize(seconds: Int): Int = when {
            seconds <= 0 -> 0
            seconds >= 5 -> 5
            else -> 3
        }

        fun next(current: Int): Int {
            val n = normalize(current)
            val i = CHOICES.indexOf(n).let { if (it < 0) 1 else it }
            return CHOICES[(i + 1) % CHOICES.size]
        }
    }
}
