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

    /** First outside point with its 1-based index and stored coordinates. */
    data class OutsidePoint(val index: Int, val x: Float, val y: Float)

    fun firstOutside(
        points: Iterable<Pair<Float, Float>>,
        screen: ScreenSize
    ): OutsidePoint? {
        var index = 0
        for ((x, y) in points) {
            index++
            if (!screen.containsPoint(x, y)) return OutsidePoint(index, x, y)
        }
        return null
    }

    /**
     * Refusal text: 1-based index, that point's x and y, and the frame
     * width and height used for the check. [langTag] is zh-TW / zh-CN / en
     * (also accepts zh-Hant / zh-Hans).
     */
    fun refusalMessage(
        langTag: String,
        index: Int,
        x: Float,
        y: Float,
        frameW: Int,
        frameH: Int
    ): String {
        val xs = formatCoord(x)
        val ys = formatCoord(y)
        val tag = langTag.trim()
        return when {
            tag.equals("en", true) || tag.startsWith("en", true) ->
                "Point $index is outside the current screen at ($xs, $ys); frame ${frameW}×${frameH}"
            tag.equals("zh-CN", true) || tag.equals("zh-Hans", true) ||
                tag.startsWith("zh-Hans", true) || tag.equals("zh-SG", true) ->
                "第 ${index} 个触控点在当前画面外：($xs, $ys)，当前画面 ${frameW}×${frameH}"
            else ->
                "第 ${index} 個觸控點在目前畫面外：($xs, $ys)，目前畫面 ${frameW}×${frameH}"
        }
    }

    private fun formatCoord(value: Float): String {
        val asInt = value.toInt()
        return if (value == asInt.toFloat()) asInt.toString() else value.toString()
    }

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
