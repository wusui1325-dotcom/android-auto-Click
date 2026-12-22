package com.wusui.androidautoclick.overlay

import com.wusui.androidautoclick.engine.TouchNode
import java.util.UUID

/**
 * Duplicate one stored touch point: keep interval, tap duration, click count,
 * and click type; place the copy 24 px right and 24 px down, clamped inside
 * the current screen frame.
 */
object PointDuplicate {

    const val OFFSET_PX = 24f

    /**
     * Prefer [Display.getRealSize] unless it disagrees in orientation with
     * the configuration frame; then use the configuration size.
     */
    fun frameForDuplicate(
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int
    ): Pair<Int, Int> {
        val realOk = realW > 0 && realH > 0
        val configOk = configW > 0 && configH > 0
        if (realOk && configOk && disagreesInOrientation(realW, realH, configW, configH)) {
            return configW to configH
        }
        if (realOk) return realW to realH
        if (configOk) return configW to configH
        return 1 to 1
    }

    fun disagreesInOrientation(w1: Int, h1: Int, w2: Int, h2: Int): Boolean {
        if (w1 <= 0 || h1 <= 0 || w2 <= 0 || h2 <= 0) return false
        return isLandscape(w1, h1) != isLandscape(w2, h2)
    }

    fun isLandscape(width: Int, height: Int): Boolean = width > height

    /**
     * Copy position: original + (24, 24), then nearest inside pixel of
     * [screenW] × [screenH] (valid pixels are 0 .. size-1).
     */
    fun copyPosition(
        x: Float,
        y: Float,
        screenW: Int,
        screenH: Int
    ): Pair<Float, Float> {
        val nx = clampToInsidePixel(x + OFFSET_PX, screenW)
        val ny = clampToInsidePixel(y + OFFSET_PX, screenH)
        return nx to ny
    }

    fun clampToInsidePixel(value: Float, size: Int): Float {
        if (!value.isFinite()) return 0f
        if (size <= 0) return value
        val maxInside = (size - 1).toFloat()
        return value.coerceIn(0f, maxInside)
    }

    /**
     * New node with a fresh id. Interval, tap duration, click count, and
     * kind are copied. Drag [TouchNode.groupId] is not reused so the copy
     * is independent of the original pair.
     */
    fun copyOf(
        source: TouchNode,
        screenW: Int,
        screenH: Int,
        order: Int
    ): TouchNode {
        val (nx, ny) = copyPosition(source.x, source.y, screenW, screenH)
        return source.copy(
            id = UUID.randomUUID().toString(),
            order = order,
            x = nx,
            y = ny,
            groupId = null
        )
    }
}
