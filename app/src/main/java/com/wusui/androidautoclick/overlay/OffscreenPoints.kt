package com.wusui.androidautoclick.overlay

/**
 * Decide the current screen frame and whether stored click points sit inside it.
 * Stored coordinates stay in the pixels they were recorded in; this helper
 * never remaps them.
 */
object OffscreenPoints {

    /**
     * Prefer [real] size (the live Display reading the overlay already uses)
     * when it agrees with [config]. If they disagree in orientation — for
     * example a stale portrait 1080×2400 [real] size after a rotate to a
     * landscape configuration — use the configuration frame.
     */
    fun resolveFrame(
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int
    ): ScreenSize {
        val realOk = realW > 0 && realH > 0
        val configOk = configW > 0 && configH > 0
        if (realOk && configOk && orientationDisagrees(realW, realH, configW, configH)) {
            return ScreenSize(configW, configH)
        }
        val (w, h) = OverlayGeometry.preferLiveSize(realW, realH, configW, configH)
        return ScreenSize(w, h)
    }

    /**
     * 1-based index of the first point outside [screen], or null if every
     * point is inside. A point on the last inside pixel (`width-1`, `height-1`)
     * is inside.
     */
    fun firstOutsideIndex(
        points: Iterable<Pair<Float, Float>>,
        screen: ScreenSize
    ): Int? {
        var index = 0
        for ((x, y) in points) {
            index++
            if (!screen.containsPoint(x, y)) return index
        }
        return null
    }

    fun canStart(points: Iterable<Pair<Float, Float>>, screen: ScreenSize): Boolean =
        firstOutsideIndex(points, screen) == null

    private fun orientationDisagrees(
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int
    ): Boolean {
        if (realW == realH || configW == configH) return false
        val realLandscape = realW > realH
        val configLandscape = configW > configH
        return realLandscape != configLandscape
    }
}
