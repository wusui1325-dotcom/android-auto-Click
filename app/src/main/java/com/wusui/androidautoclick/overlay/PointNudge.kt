package com.wusui.androidautoclick.overlay

/**
 * One-pixel nudge of a single stored screen-space point.
 *
 * Frame selection: prefer [Display.getRealSize] when it agrees in orientation
 * with the context Configuration. If those two sizes disagree (one landscape,
 * one portrait), clamp against the configuration frame so a stale real-size
 * sample cannot push the point off the visible screen.
 *
 * A nudge that would leave `[0, width) × [0, height)` leaves the coordinate
 * unchanged. Other points in a list are never rewritten.
 */
object PointNudge {

    const val STEP_PX = 1f

    data class NamedPoint(val id: String, val x: Float, val y: Float)

    /**
     * Screen frame used to clamp a 1px nudge.
     * [realW]/[realH] come from [android.view.Display.getRealSize];
     * [configW]/[configH] come from the current Configuration / display metrics.
     */
    fun frameSize(realW: Int, realH: Int, configW: Int, configH: Int): Pair<Int, Int> {
        val realOk = realW > 0 && realH > 0
        val configOk = configW > 0 && configH > 0
        if (realOk && configOk && orientationDisagrees(realW, realH, configW, configH)) {
            return configW to configH
        }
        return OverlayGeometry.preferLiveSize(realW, realH, configW, configH)
    }

    /** True when one size is landscape and the other is portrait. Squares agree. */
    fun orientationDisagrees(w1: Int, h1: Int, w2: Int, h2: Int): Boolean {
        if (w1 <= 0 || h1 <= 0 || w2 <= 0 || h2 <= 0) return false
        if (w1 == h1 || w2 == h2) return false
        return (w1 > h1) != (w2 > h2)
    }

    /**
     * Move ([x], [y]) by [dx]/[dy] pixels. If the result would leave the
     * current frame, return the original coordinate.
     */
    fun nudge(
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
        screenW: Int,
        screenH: Int
    ): Pair<Float, Float> {
        if (!x.isFinite() || !y.isFinite()) return x to y
        val nx = x + dx
        val ny = y + dy
        if (!ScreenSize(screenW, screenH).containsPoint(nx, ny)) return x to y
        return nx to ny
    }

    fun nudgeLeft(x: Float, y: Float, screenW: Int, screenH: Int): Pair<Float, Float> =
        nudge(x, y, -STEP_PX, 0f, screenW, screenH)

    fun nudgeRight(x: Float, y: Float, screenW: Int, screenH: Int): Pair<Float, Float> =
        nudge(x, y, STEP_PX, 0f, screenW, screenH)

    fun nudgeUp(x: Float, y: Float, screenW: Int, screenH: Int): Pair<Float, Float> =
        nudge(x, y, 0f, -STEP_PX, screenW, screenH)

    fun nudgeDown(x: Float, y: Float, screenW: Int, screenH: Int): Pair<Float, Float> =
        nudge(x, y, 0f, STEP_PX, screenW, screenH)

    /**
     * Nudge only the point whose [NamedPoint.id] matches [id]. Every other
     * point is copied through unchanged.
     */
    fun applyTo(
        points: List<NamedPoint>,
        id: String,
        dx: Float,
        dy: Float,
        screenW: Int,
        screenH: Int
    ): List<NamedPoint> = points.map { point ->
        if (point.id != id) point
        else {
            val (nx, ny) = nudge(point.x, point.y, dx, dy, screenW, screenH)
            point.copy(x = nx, y = ny)
        }
    }
}
