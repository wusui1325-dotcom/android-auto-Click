package com.wusui.androidautoclick.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayChromeTest {

    @Test
    fun outerBudget_leavesGutterOnAPhone() {
        assertEquals(336, OverlayChrome.outerBudget(screenPx = 360, gutterPx = 24, minPx = 160))
    }

    @Test
    fun outerBudget_usesFullScreenWhenGutterWouldStarveTheBar() {
        assertEquals(120, OverlayChrome.outerBudget(screenPx = 120, gutterPx = 24, minPx = 160))
    }

    @Test
    fun contentBudget_subtractsPadding() {
        assertEquals(328, OverlayChrome.contentBudget(outerPx = 336, paddingPx = 8))
    }

    @Test
    fun fits_isInclusive() {
        assertTrue(OverlayChrome.fits(contentPx = 300, budgetPx = 300))
        assertFalse(OverlayChrome.fits(contentPx = 301, budgetPx = 300))
    }

    @Test
    fun scrollBudget_reservesRoomBesidePinnedControls() {
        assertEquals(180, OverlayChrome.scrollBudget(availablePx = 320, pinnedPx = 140, minSlotPx = 48))
    }

    @Test
    fun scrollBudget_doesNotCollapseWhenPinnedControlsFillTheScreen() {
        assertEquals(100, OverlayChrome.scrollBudget(availablePx = 100, pinnedPx = 90, minSlotPx = 48))
    }

    @Test
    fun cappedWidth_centersWithinTheGeometryWidth() {
        assertEquals(400, OverlayChrome.cappedWidth(preferredPx = 656, capPx = 400))
        assertEquals(148, OverlayChrome.centeredX(layoutX = 20, layoutWidth = 656, width = 400))
    }

    @Test
    fun bodyViewport_keepsFooterRoomWithoutExceedingThePanel() {
        assertEquals(420, OverlayChrome.bodyViewport(panelMaxHeight = 600, chromeHeight = 180, minBody = 48))
        assertEquals(40, OverlayChrome.bodyViewport(panelMaxHeight = 200, chromeHeight = 160, minBody = 48))
    }

    @Test
    fun markerLabelSp_shrinksAsTheOrderGrows() {
        assertEquals(15f, OverlayChrome.markerLabelSp(1))
        assertEquals(13f, OverlayChrome.markerLabelSp(2))
        assertEquals(11f, OverlayChrome.markerLabelSp(3))
    }
}
