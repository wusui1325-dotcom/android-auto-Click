package com.wusui.androidautoclick.ui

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
}
