package com.wusui.androidautoclick.ui.layout

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One layout system for every window size.
 *
 * The settings page is a single column capped at [COLUMN_MAX_DP] so lines stay
 * readable on tablets and desktops, and it just fills the screen on phones.
 * When the usable height is under [SHORT_HEIGHT_DP], spacing tightens and the
 * start action is pinned under the list so a split-screen window still shows it.
 * Touch targets never shrink below [TOUCH_MIN_DP]. Overlay panels and the control bar use the same
 * measure: stay inside the safe area, keep a readable width, and leave room
 * for the keyboard.
 *
 * This file is pure math. Rotation / fly-off calibration stays in the overlay
 * geometry module and is intentionally not adjusted here.
 */
object AdaptLayout {
    const val COLUMN_MAX_DP = 560
    const val TOUCH_MIN_DP = 44
    const val SHORT_HEIGHT_DP = 420
    const val NARROW_DP = 360
    const val WIDE_DP = 600
    const val ROW_H_PADDING_DP = 14
    const val ARROW_SLOT_DP = 20
    const val TRAILING_GAP_DP = 6
    const val TITLE_MIN_DP = 88

    data class InsetPadding(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /**
     * Keep system/IME padding, but never let it consume the whole window.
     * A short landscape plus a tall keyboard would otherwise leave a 0-height list.
     */
    fun cappedInsets(
        widthPx: Int,
        heightPx: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        minContentPx: Int
    ): InsetPadding {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val minContent = minContentPx.coerceIn(1, min(w, h))
        var l = left.coerceAtLeast(0)
        var t = top.coerceAtLeast(0)
        var r = right.coerceAtLeast(0)
        var b = bottom.coerceAtLeast(0)
        if (l + r > w - minContent) {
            val keep = (w - minContent).coerceAtLeast(0)
            val sum = (l + r).coerceAtLeast(1)
            l = l * keep / sum
            r = (keep - l).coerceAtLeast(0)
        }
        if (t + b > h - minContent) {
            val keep = (h - minContent).coerceAtLeast(0)
            val sum = (t + b).coerceAtLeast(1)
            t = t * keep / sum
            b = (keep - t).coerceAtLeast(0)
        }
        return InsetPadding(l, t, r, b)
    }

    data class PageMetrics(
        val columnMaxDp: Int,
        val horizontalPaddingDp: Int,
        val verticalPaddingDp: Int,
        val sectionGapDp: Int,
        val headerGapDp: Int,
        val shortHeight: Boolean
    )

    /**
     * Popup frame in screen pixels. [yMin] is the top of the safe area.
     * [topFor] picks a y that keeps [contentHeight] above the keyboard.
     */
    data class PanelFrame(
        val x: Int,
        val width: Int,
        val maxHeight: Int,
        val yMin: Int,
        val yPreferred: Int,
        val bottomLimit: Int
    ) {
        fun topFor(contentHeight: Int): Int {
            val h = contentHeight.coerceAtLeast(1).coerceAtMost(maxHeight.coerceAtLeast(1))
            val maxTop = (bottomLimit - h).coerceAtLeast(0)
            val minTop = yMin.coerceAtMost(maxTop)
            return yPreferred.coerceIn(minTop, maxTop)
        }
    }

    fun pageMetrics(widthDp: Int, heightDp: Int): PageMetrics {
        val width = widthDp.coerceAtLeast(0)
        val height = heightDp.coerceAtLeast(0)
        val short = height in 1 until SHORT_HEIGHT_DP
        val rawPad = when {
            width >= WIDE_DP -> 24
            width < NARROW_DP -> 16
            else -> 20
        }
        val maxPad = ((width - 120) / 2).coerceAtLeast(8)
        val pad = if (width == 0) 0 else rawPad.coerceAtMost(maxPad)
        return PageMetrics(
            columnMaxDp = COLUMN_MAX_DP,
            horizontalPaddingDp = pad,
            verticalPaddingDp = if (short) 10 else 20,
            sectionGapDp = if (short) 8 else 16,
            headerGapDp = if (short) 12 else 20,
            shortHeight = short
        )
    }

    fun columnWidthDp(widthDp: Int): Int =
        widthDp.coerceAtLeast(0).coerceAtMost(COLUMN_MAX_DP)

    /**
     * Max width for the trailing value so the title keeps a readable share
     * and the row cannot paint past [rowInnerDp].
     */
    fun trailingMaxDp(rowInnerDp: Int, showArrow: Boolean): Int {
        if (rowInnerDp <= 0) return 0
        val chrome = if (showArrow) ARROW_SLOT_DP + TRAILING_GAP_DP else 0
        val available = (rowInnerDp - chrome).coerceAtLeast(0)
        if (available == 0) return 0
        val titleFloor = min(TITLE_MIN_DP, available / 2)
        val trailingRoom = (available - titleFloor).coerceAtLeast(1)
        val share = (available * 0.46f).roundToInt().coerceAtLeast(1)
        return min(min(share, 160), trailingRoom)
    }

    fun touchMinPx(density: Float): Int =
        (TOUCH_MIN_DP * saneDensity(density)).roundToInt().coerceAtLeast(1)

    /** Icon size for the floating bar. The hit box stays at [TOUCH_MIN_DP]. */
    fun barIconPx(density: Float, sizeIndex: Int): Int {
        val d = saneDensity(density)
        val scale = when (sizeIndex) {
            0 -> 0.86f
            2 -> 1.18f
            else -> 1f
        }
        val minPx = (18f * d).roundToInt().coerceAtLeast(1)
        val maxPx = touchMinPx(d).coerceAtLeast(minPx)
        return (22f * scale * d).roundToInt().coerceIn(minPx, maxPx)
    }

    /** Label size in sp. Small never drops below 11sp. */
    fun barLabelSp(sizeIndex: Int): Float = when (sizeIndex) {
        0 -> 11f
        2 -> 13f
        else -> 12f
    }

    /**
     * Largest control-bar window that still sits in the cutout-safe area.
     * If the safe rect is smaller than a touch target, fall back to the full
     * screen so the bar is not crushed into an untappable sliver.
     */
    fun barViewportPx(
        screenW: Int,
        screenH: Int,
        safeLeft: Int,
        safeTop: Int,
        safeRight: Int,
        safeBottom: Int,
        density: Float
    ): Pair<Int, Int> {
        val sw = screenW.coerceAtLeast(1)
        val sh = screenH.coerceAtLeast(1)
        val touch = touchMinPx(density)
        val rawW = sw - safeLeft.coerceAtLeast(0) - safeRight.coerceAtLeast(0)
        val rawH = sh - safeTop.coerceAtLeast(0) - safeBottom.coerceAtLeast(0)
        val maxW = if (rawW >= touch) rawW else sw
        val maxH = if (rawH >= touch) rawH else sh
        return maxW.coerceIn(1, sw) to maxH.coerceIn(1, sh)
    }

    /**
     * Guess used when a field is focused but the window has not reported an
     * IME inset yet (common for overlay windows before API 30).
     */
    fun keyboardReservePx(screenH: Int, density: Float): Int {
        val sh = screenH.coerceAtLeast(1)
        val d = saneDensity(density)
        val minReserve = (148f * d).roundToInt().coerceAtMost(sh)
        val maxReserve = (320f * d).roundToInt().coerceAtLeast(minReserve)
        val guess = (sh * 0.42f).roundToInt()
        val capped = guess.coerceIn(minReserve, maxReserve)
        val ceiling = (sh * 0.62f).roundToInt().coerceAtLeast(1)
        return capped.coerceAtMost(ceiling).coerceAtLeast(0)
    }

    /** Stack a label above its field when a side-by-side row would overflow. */
    fun stackFields(innerWidthPx: Int, density: Float): Boolean {
        val needed = (224f * saneDensity(density)).roundToInt()
        return innerWidthPx < needed
    }

    fun overlayPanel(
        screenW: Int,
        screenH: Int,
        density: Float,
        safeLeft: Int = 0,
        safeTop: Int = 0,
        safeRight: Int = 0,
        safeBottom: Int = 0,
        imeBottom: Int = 0
    ): PanelFrame {
        val d = saneDensity(density)
        val sw = screenW.coerceAtLeast(1)
        val sh = screenH.coerceAtLeast(1)
        val gap = (12f * d).roundToInt().coerceAtLeast(8)

        var left = max(gap, safeLeft.coerceAtLeast(0))
        var right = max(gap, safeRight.coerceAtLeast(0))
        if (left + right >= sw) {
            left = 0
            right = 0
        }

        val occupiedBottom = max(safeBottom.coerceAtLeast(0), imeBottom.coerceAtLeast(0))
        var top = max(gap, safeTop.coerceAtLeast(0))
        var bottomGap = gap
        if (top + occupiedBottom + bottomGap >= sh) {
            bottomGap = 0
            top = min(top, (sh - occupiedBottom - 1).coerceAtLeast(0))
            if (top + occupiedBottom >= sh) top = 0
        }

        val bottomLimit = (sh - occupiedBottom).coerceIn(0, sh)
        val maxHeight = (bottomLimit - top - bottomGap).coerceAtLeast(1).coerceAtMost(sh)
        val availW = (sw - left - right).coerceAtLeast(1)
        val readable = (COLUMN_MAX_DP * d).roundToInt().coerceAtLeast(1)
        val width = min(availW, readable).coerceIn(1, sw)
        val x = (left + (availW - width) / 2).coerceIn(0, (sw - width).coerceAtLeast(0))
        val yMin = top.coerceIn(0, (sh - 1).coerceAtLeast(0))
        val preferred = max(yMin, (sh * 0.10f).roundToInt())
        return PanelFrame(
            x = x,
            width = width,
            maxHeight = maxHeight,
            yMin = yMin,
            yPreferred = preferred,
            bottomLimit = bottomLimit
        )
    }

    private fun saneDensity(density: Float): Float =
        if (density.isFinite() && density >= 0.75f) density else 1f
}
