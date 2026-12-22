package com.wusui.androidautoclick.ui

import com.wusui.androidautoclick.R

/**
 * Sizing rules for the floating bar and panels.
 * Pixel budgets only — no rotation transforms and no stored coordinates.
 */
object OverlayChrome {

    /** Largest bar extent that still leaves a gutter, unless the screen is already smaller. */
    fun outerBudget(screenPx: Int, gutterPx: Int, minPx: Int): Int {
        val screen = screenPx.coerceAtLeast(1)
        val gutter = gutterPx.coerceAtLeast(0)
        val min = minPx.coerceAtLeast(1)
        if (screen <= gutter + min) return screen
        return screen - gutter
    }

    fun contentBudget(outerPx: Int, paddingPx: Int): Int =
        (outerPx - paddingPx.coerceAtLeast(0)).coerceAtLeast(1)

    fun fits(contentPx: Int, budgetPx: Int): Boolean = contentPx <= budgetPx

    /**
     * Room left for a scrolling region after pinned controls.
     * If the pinned controls already fill the screen, keep a positive slot
     * so the scroll area does not collapse to nothing.
     */
    fun scrollBudget(availablePx: Int, pinnedPx: Int, minSlotPx: Int): Int {
        val available = availablePx.coerceAtLeast(1)
        val room = available - pinnedPx.coerceAtLeast(0)
        val minSlot = minSlotPx.coerceAtLeast(1)
        return if (room >= minSlot) room else available
    }

    fun cappedWidth(preferredPx: Int, capPx: Int): Int {
        val cap = capPx.coerceAtLeast(1)
        return preferredPx.coerceAtLeast(1).coerceAtMost(cap)
    }

    fun centeredX(layoutX: Int, layoutWidth: Int, width: Int): Int =
        layoutX + (layoutWidth - width) / 2

    /** Body viewport under a fixed header and footer. Never larger than the panel. */
    fun bodyViewport(panelMaxHeight: Int, chromeHeight: Int, minBody: Int): Int {
        val maxH = panelMaxHeight.coerceAtLeast(1)
        val room = maxH - chromeHeight.coerceAtLeast(0)
        val min = minBody.coerceAtLeast(1)
        return when {
            room >= min -> room
            room > 0 -> room
            else -> min
        }
    }

    /** sp sizes that keep 1-, 2-, and 3-character marker labels inside the disc. */
    fun markerLabelSp(charCount: Int): Float = when {
        charCount <= 1 -> 15f
        charCount == 2 -> 13f
        else -> 11f
    }

    enum class PrimaryIcon { PLAY, STOP, RECORD }

    /** Badge silhouette so idle, running, and recording differ without color. */
    enum class PrimaryBadge { CIRCLE, SQUARE, RING }

    data class PrimaryControl(val icon: PrimaryIcon, val badge: PrimaryBadge, val labelRes: Int)

    /**
     * The pinned primary control. A run wins over recording so Stop stays the
     * control that ends playback. Otherwise recording replaces the play glyph.
     * [labelRes] is the same string the button draws, so the spoken name matches the shape.
     */
    fun primaryControl(running: Boolean, recording: Boolean): PrimaryControl = when {
        running -> PrimaryControl(PrimaryIcon.STOP, PrimaryBadge.SQUARE, R.string.action_stop)
        recording -> PrimaryControl(PrimaryIcon.RECORD, PrimaryBadge.RING, R.string.action_record_stop)
        else -> PrimaryControl(PrimaryIcon.PLAY, PrimaryBadge.CIRCLE, R.string.action_start)
    }

    /** Badge shift is visual. The stored click point is this value, unchanged. */
    fun storedClick(x: Float, y: Float): Pair<Float, Float> = x to y

    /**
     * How many earlier points sit within [thresholdPx] of each point.
     * Slot 0 keeps its badge centered. Later overlaps take the next slot.
     * The returned index is not a stored coordinate.
     */
    fun overlapSlots(points: List<Pair<Float, Float>>, thresholdPx: Float): IntArray {
        val thr = thresholdPx.coerceAtLeast(0f)
        val slots = IntArray(points.size)
        for (i in points.indices) {
            val (x, y) = points[i]
            var earlier = 0
            for (j in 0 until i) {
                val dx = x - points[j].first
                val dy = y - points[j].second
                if (dx * dx + dy * dy <= thr * thr) earlier++
            }
            slots[i] = earlier
        }
        return slots
    }

    /** Pixel offset of an order badge. Slot 0 stays on the click point. */
    fun badgeShift(slot: Int, stepPx: Int): Pair<Int, Int> {
        if (slot <= 0 || stepPx == 0) return 0 to 0
        val step = kotlin.math.abs(stepPx)
        val ring = (slot - 1) / 4
        val dir = (slot - 1) % 4
        val d = step * (ring + 1)
        return when (dir) {
            0 -> d to -d
            1 -> -d to d
            2 -> -d to -d
            else -> d to d
        }
    }

    /** Window edge that still contains a badge shifted off the click center. */
    fun markerWindowPx(basePx: Int, shiftX: Int, shiftY: Int, badgePx: Int): Int {
        val base = basePx.coerceAtLeast(1)
        val badge = badgePx.coerceAtLeast(1)
        val reach = maxOf(kotlin.math.abs(shiftX), kotlin.math.abs(shiftY)) + badge / 2
        return maxOf(base, reach * 2)
    }

    data class PlacedPanel(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val pinTop: Boolean
    ) {
        fun intersects(left: Int, top: Int, right: Int, bottom: Int): Boolean =
            x < right && x + width > left && y < bottom && y + height > top
    }

    /**
     * Put a panel in the largest region that does not intersect [avoid].
     * [pinTop] means the top of the panel stays at [y] when the caller
     * shortens it; otherwise the bottom stays against the avoided rect.
     */
    fun placeClearOf(
        screenW: Int,
        screenH: Int,
        preferredW: Int,
        desiredH: Int,
        avoidL: Int,
        avoidT: Int,
        avoidR: Int,
        avoidB: Int,
        margin: Int
    ): PlacedPanel {
        val sw = screenW.coerceAtLeast(1)
        val sh = screenH.coerceAtLeast(1)
        val m = margin.coerceAtLeast(0)
        val prefW = preferredW.coerceAtLeast(1)
        val wantH = desiredH.coerceAtLeast(1)
        data class Band(val l: Int, val t: Int, val r: Int, val b: Int, val pinTop: Boolean)
        val bands = listOf(
            Band(m, avoidB + m, sw - m, sh - m, pinTop = true),
            Band(m, m, sw - m, avoidT - m, pinTop = false),
            Band(avoidR + m, m, sw - m, sh - m, pinTop = true),
            Band(m, m, avoidL - m, sh - m, pinTop = true)
        )
        val chosen = bands.mapNotNull { band ->
            val w = band.r - band.l
            val h = band.b - band.t
            if (w < 1 || h < 1) null else band to (w.toLong() * h)
        }.maxByOrNull { it.second }
        if (chosen == null) {
            val w = (sw - 2 * m).coerceAtLeast(1)
            val h = wantH.coerceAtMost((sh - 2 * m).coerceAtLeast(1))
            return PlacedPanel(m, m, w, h, pinTop = true)
        }
        val band = chosen.first
        val availW = band.r - band.l
        val availH = band.b - band.t
        val width = prefW.coerceAtMost(availW).coerceAtLeast(1)
        val height = wantH.coerceAtMost(availH).coerceAtLeast(1)
        val x = band.l + (availW - width) / 2
        val y = if (band.pinTop) band.t else band.b - height
        return PlacedPanel(x.coerceAtLeast(0), y.coerceAtLeast(0), width, height, band.pinTop)
    }
}
