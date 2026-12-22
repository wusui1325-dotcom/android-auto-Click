package com.wusui.androidautoclick.overlay

/**
 * Read-only coordinates for the long-press node popup.
 * Stored [TouchNode] pixels are shown as-is and are never moved.
 *
 * The current screen frame prefers [android.view.Display.getRealSize].
 * If that size disagrees in orientation with Configuration, the
 * configuration frame is used instead. A point on the last inside
 * pixel (`x == width - 1` or `y == height - 1`) is inside.
 */
data class NodePopupModel(
    val x: Float,
    val y: Float,
    val outside: Boolean,
    val frameWidth: Int,
    val frameHeight: Int
)

object NodePopupCoords {
    /** Matches [android.content.res.Configuration.ORIENTATION_UNDEFINED]. */
    const val ORIENTATION_UNDEFINED = 0
    /** Matches [android.content.res.Configuration.ORIENTATION_PORTRAIT]. */
    const val ORIENTATION_PORTRAIT = 1
    /** Matches [android.content.res.Configuration.ORIENTATION_LANDSCAPE]. */
    const val ORIENTATION_LANDSCAPE = 2

    fun model(
        x: Float,
        y: Float,
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int,
        configOrientation: Int = ORIENTATION_UNDEFINED
    ): NodePopupModel {
        val frame = resolveFrame(realW, realH, configW, configH, configOrientation)
        return NodePopupModel(
            x = x,
            y = y,
            outside = !frame.containsPoint(x, y),
            frameWidth = frame.width,
            frameHeight = frame.height
        )
    }

    /**
     * Prefer a live [realW]×[realH] from Display.getRealSize.
     * When that orientation disagrees with Configuration, use the
     * configuration frame.
     */
    fun resolveFrame(
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int,
        configOrientation: Int = ORIENTATION_UNDEFINED
    ): ScreenSize {
        val config = configurationFrame(configW, configH, configOrientation, realW, realH)
        if (orientationsDisagree(realW, realH, config.width, config.height, configOrientation)) {
            return config
        }
        if (realW > 0 && realH > 0) return ScreenSize(realW, realH)
        return config
    }

    fun orientationsDisagree(
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int,
        configOrientation: Int = ORIENTATION_UNDEFINED
    ): Boolean {
        if (realW <= 0 || realH <= 0) return false
        val realLand = realW > realH
        val realPort = realH > realW
        val configLand = when (configOrientation) {
            ORIENTATION_LANDSCAPE -> true
            ORIENTATION_PORTRAIT -> false
            else -> configW > configH
        }
        val configPort = when (configOrientation) {
            ORIENTATION_LANDSCAPE -> false
            ORIENTATION_PORTRAIT -> true
            else -> configH > configW
        }
        return (realLand && configPort) || (realPort && configLand)
    }

    /**
     * Configuration pixel frame. If metrics are still in the other
     * orientation, swap them so a landscape Configuration stays landscape.
     */
    fun configurationFrame(
        configW: Int,
        configH: Int,
        configOrientation: Int,
        fallbackW: Int = 0,
        fallbackH: Int = 0
    ): ScreenSize {
        var w = if (configW > 0) configW else fallbackW
        var h = if (configH > 0) configH else fallbackH
        if (configOrientation == ORIENTATION_LANDSCAPE && w > 0 && h > 0 && w < h) {
            val t = w
            w = h
            h = t
        } else if (configOrientation == ORIENTATION_PORTRAIT && w > 0 && h > 0 && h < w) {
            val t = w
            w = h
            h = t
        }
        return ScreenSize(w.coerceAtLeast(1), h.coerceAtLeast(1))
    }

    fun formatCoord(value: Float): String {
        if (!value.isFinite()) return value.toString()
        val asInt = value.toInt()
        return if (value == asInt.toFloat()) asInt.toString() else value.toString()
    }
}
