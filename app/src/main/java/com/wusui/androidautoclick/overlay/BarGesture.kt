package com.wusui.androidautoclick.overlay

/**
 * The control bar is inside a scroll view when it does not fit, but the drag
 * shell used to steal every move past touch slop, so the overflow buttons
 * (save, schemes, parameters, close) could not be scrolled into reach.
 *
 * [canScrollNegativeX] is true when the content can move toward the start
 * (finger moving in +x). [canScrollPositiveX] is the opposite direction.
 * The same mapping applies to Y.
 */
object BarGesture {
    fun shouldStealForDrag(
        dx: Float,
        dy: Float,
        slop: Int,
        canScrollNegativeX: Boolean,
        canScrollPositiveX: Boolean,
        canScrollNegativeY: Boolean,
        canScrollPositiveY: Boolean
    ): Boolean {
        if (!OverlayGeometry.exceededSlop(dx, dy, slop)) return false
        val horizontal = kotlin.math.abs(dx) >= kotlin.math.abs(dy)
        if (horizontal) {
            val scrolling = when {
                dx > 0f -> canScrollNegativeX
                dx < 0f -> canScrollPositiveX
                else -> false
            }
            if (scrolling) return false
        } else {
            val scrolling = when {
                dy > 0f -> canScrollNegativeY
                dy < 0f -> canScrollPositiveY
                else -> false
            }
            if (scrolling) return false
        }
        return true
    }

    /** Running markers must not eat the taps they are supposed to inject. */
    fun markerTouchLocked(engineRunning: Boolean): Boolean = engineRunning
}
