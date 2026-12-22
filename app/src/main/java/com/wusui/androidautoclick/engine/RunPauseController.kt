package com.wusui.androidautoclick.engine

/**
 * Pause / resume gate for a full play-list run.
 *
 * [playIndex] is the play-list index of the next point that has not been
 * injected yet. Pause leaves that index unchanged and blocks further injects.
 * Resume continues from the same index. Stop ends the run; a later [beginRun]
 * starts again at the first point.
 */
class RunPauseController {
    var running: Boolean = false
        private set
    var paused: Boolean = false
        private set
    var playIndex: Int = 0
        private set

    fun beginRun() {
        running = true
        paused = false
        playIndex = 0
    }

    fun pause(): Boolean {
        if (!running || paused) return false
        paused = true
        return true
    }

    fun resume(): Boolean {
        if (!running || !paused) return false
        paused = false
        return true
    }

    fun stop() {
        running = false
        paused = false
    }

    /** True only while a run is active and not paused. */
    fun canInjectNext(): Boolean = running && !paused

    /**
     * Record that the point at [playIndex] was injected (dispatched).
     * No-op if the run is stopped. Pause after dispatch still advances,
     * because that point has already been injected.
     */
    fun onPointInjected() {
        if (!running) return
        playIndex++
    }

    fun wrapToNextCycle() {
        if (!running) return
        playIndex = 0
    }
}
