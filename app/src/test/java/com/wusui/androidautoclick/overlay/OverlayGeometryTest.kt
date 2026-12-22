package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OverlayGeometryTest {

    @Test
    fun offsetFromLocation_isScreenMinusParams() {
        val offset = OverlayGeometry.offsetFromLocation(
            locationX = 10,
            locationY = 80,
            paramsX = 10,
            paramsY = 24
        )
        assertEquals(LayoutOffset(0, 56), offset)
    }

    @Test
    fun paramsAndScreen_roundTripWithinOnePixel() {
        val offset = LayoutOffset(x = 12, y = 56)
        val half = 22f
        val screenX = 540.4f
        val screenY = 1200.6f
        val (px, py) = OverlayGeometry.paramsFromScreen(screenX, screenY, half, offset)
        val (rx, ry) = OverlayGeometry.screenFromParams(px, py, half, offset)
        assertTrue(abs(rx - screenX) < 1f)
        assertTrue(abs(ry - screenY) < 1f)
    }

    @Test
    fun paramsFromScreen_appliesBothAxes() {
        val offset = LayoutOffset(x = 20, y = 40)
        val (x, y) = OverlayGeometry.paramsFromScreen(100f, 200f, halfSize = 10f, offset)
        assertEquals(70, x) // 100 - 10 - 20
        assertEquals(150, y) // 200 - 10 - 40
    }

    @Test
    fun screenFromParams_appliesBothAxes() {
        val offset = LayoutOffset(x = 20, y = 40)
        val (x, y) = OverlayGeometry.screenFromParams(70, 150, halfSize = 10f, offset)
        assertEquals(100f, x)
        assertEquals(200f, y)
    }

    @Test
    fun clampBarCenter_keepsBarFullyOnScreen() {
        val (cx, cy) = OverlayGeometry.clampBarCenter(
            centerX = 2000f,
            centerY = 3000f,
            barW = 200,
            barH = 80,
            screenW = 1080,
            screenH = 2400
        )
        assertEquals(980f, cx) // 1080 - 200/2
        assertEquals(2360f, cy) // 2400 - 80/2
    }

    @Test
    fun clampBarCenter_portraitYPastLandscapeHeight_isPulledOnScreen() {
        // Typical report: bar parked at portrait Y, then the phone rotates.
        val (cx, cy) = OverlayGeometry.clampBarCenter(
            centerX = 200f,
            centerY = 2000f,
            barW = 240,
            barH = 64,
            screenW = 2400,
            screenH = 1080
        )
        assertEquals(200f, cx)
        assertEquals(1048f, cy) // 1080 - 32
        val top = cy - 32f
        val bottom = cy + 32f
        assertTrue(top >= 0f)
        assertTrue(bottom <= 1080f)
    }

    @Test
    fun clampBarCenter_accountsForLayoutOffset() {
        val offset = LayoutOffset(x = 0, y = 48)
        val (cx, cy) = OverlayGeometry.clampBarCenter(
            centerX = 100f,
            centerY = 2000f,
            barW = 100,
            barH = 50,
            screenW = 800,
            screenH = 360,
            offset = offset
        )
        // visual center y = cy + 48 must be <= 360 - 25
        val visY = cy + offset.y
        assertTrue(visY + 25f <= 360f + 0.01f)
        assertTrue(visY - 25f >= -0.01f)
        assertEquals(100f, cx)
    }

    @Test
    fun clampBarCenter_wideBarPinsToOrigin() {
        val (cx, cy) = OverlayGeometry.clampBarCenter(
            centerX = 400f,
            centerY = 100f,
            barW = 2000,
            barH = 40,
            screenW = 1080,
            screenH = 2400
        )
        // origin pinned to 0, center = 1000
        assertEquals(1000f, cx)
        assertEquals(100f, cy)
    }

    @Test
    fun containsPoint_andCountOutside() {
        val screen = ScreenSize(1080, 2400)
        assertTrue(screen.containsPoint(0f, 0f))
        assertTrue(screen.containsPoint(1079f, 2399f))
        assertFalse(screen.containsPoint(1080f, 10f))
        assertFalse(screen.containsPoint(10f, 2400f))
        assertFalse(screen.containsPoint(-1f, 10f))
        val n = OverlayGeometry.countPointsOutside(
            listOf(100f to 100f, 2000f to 100f, 10f to 5000f, 50f to 50f),
            screen
        )
        assertEquals(2, n)
    }

    @Test
    fun panelLayout_landscapePhoneStaysOnShortEdge() {
        val layout = OverlayGeometry.panelLayout(
            screenW = 2400,
            screenH = 1080,
            minMargin = 8
        )
        assertEquals((2400 * 0.82f).toInt(), layout.width)
        assertTrue(layout.x >= 0)
        assertTrue(layout.x + layout.width <= 2400)
        assertTrue(layout.y >= 0)
        assertTrue(layout.maxHeight > 0)
        assertTrue(layout.y + layout.maxHeight <= 1080)
        // Must leave room on the short edge (old 82% width WRAP_CONTENT at y=22% could overflow).
        assertTrue(layout.maxHeight <= (1080 * 0.70f).toInt())
    }

    @Test
    fun panelLayout_portraitStillNearPreferredY() {
        val layout = OverlayGeometry.panelLayout(
            screenW = 1080,
            screenH = 2400,
            minMargin = 8
        )
        assertEquals((2400 * 0.22f).toInt(), layout.y)
        assertTrue(layout.maxHeight >= (2400 * 0.70f).toInt() - 1)
        assertTrue(layout.y + layout.maxHeight < 2400)
    }

    @Test
    fun preferLiveSize_usesDisplayEvenIfFallbackIsPortrait() {
        // Application window metrics often stay 1080x2400 after a landscape rotate.
        val (w, h) = OverlayGeometry.preferLiveSize(2400, 1080, 1080, 2400)
        assertEquals(2400, w)
        assertEquals(1080, h)
    }

    @Test
    fun preferLiveSize_fallsBackWhenDisplayUnavailable() {
        val (w, h) = OverlayGeometry.preferLiveSize(0, 0, 1080, 2400)
        assertEquals(1080, w)
        assertEquals(2400, h)
    }

    @Test
    fun preferLiveSize_lastResortIsOneByOne() {
        assertEquals(1 to 1, OverlayGeometry.preferLiveSize(0, -1, 0, 0))
    }

    @Test
    fun clampFrame_portraitConfigurationYieldsThatWidthAndHeight() {
        val (w, h) = OverlayGeometry.clampFrame(
            displayW = 1080,
            displayH = 2400,
            configW = 1080,
            configH = 2400,
            configOrientation = OverlayGeometry.ORIENTATION_PORTRAIT
        )
        assertEquals(1080, w)
        assertEquals(2400, h)
    }

    @Test
    fun clampFrame_stalePortraitDisplayWithLandscapeConfigurationShowsLandscape() {
        val (w, h) = OverlayGeometry.clampFrame(
            displayW = 1080,
            displayH = 2400,
            configW = 2400,
            configH = 1080,
            configOrientation = OverlayGeometry.ORIENTATION_LANDSCAPE
        )
        assertEquals(2400, w)
        assertEquals(1080, h)
        assertTrue(w > h)
    }

    @Test
    fun clampFrame_staleDisplayAndStaleConfigPixelsStillFollowLandscapeOrientation() {
        val (w, h) = OverlayGeometry.clampFrame(
            displayW = 1080,
            displayH = 2400,
            configW = 1080,
            configH = 2400,
            configOrientation = OverlayGeometry.ORIENTATION_LANDSCAPE
        )
        assertEquals(2400, w)
        assertEquals(1080, h)
    }

    @Test
    fun clampBarCenter_leftCutoutPinsBarOutOfNotch() {
        val (cx, cy) = OverlayGeometry.clampBarCenter(
            centerX = 40f,
            centerY = 200f,
            barW = 100,
            barH = 40,
            screenW = 2400,
            screenH = 1080,
            safeLeft = 80
        )
        // origin pinned to 80, center = 80 + 50
        assertEquals(130f, cx)
        assertEquals(200f, cy)
        assertTrue(cx - 50f >= 80f - 0.01f)
    }

    @Test
    fun clampBarCenter_rightCutoutKeepsBarOffCamera() {
        val (cx, _) = OverlayGeometry.clampBarCenter(
            centerX = 2390f,
            centerY = 200f,
            barW = 100,
            barH = 40,
            screenW = 2400,
            screenH = 1080,
            safeRight = 80
        )
        // origin max = 2400 - 80 - 100 = 2220, center = 2270
        assertEquals(2270f, cx)
        assertTrue(cx + 50f <= 2400f - 80f + 0.01f)
    }

    @Test
    fun clampBarCenter_accountsForLayoutOffsetAndCutout() {
        val offset = LayoutOffset(x = 0, y = 48)
        val (cx, cy) = OverlayGeometry.clampBarCenter(
            centerX = 100f,
            centerY = 2000f,
            barW = 100,
            barH = 50,
            screenW = 800,
            screenH = 360,
            offset = offset,
            safeTop = 20,
            safeBottom = 20
        )
        val visY = cy + offset.y
        assertTrue(visY - 25f >= 20f - 0.01f)
        assertTrue(visY + 25f <= 360f - 20f + 0.01f)
        assertEquals(100f, cx)
    }

    @Test
    fun clampBarCenter_barWiderThanSafeAreaPinsToSafeLeft() {
        val (cx, _) = OverlayGeometry.clampBarCenter(
            centerX = 400f,
            centerY = 100f,
            barW = 2000,
            barH = 40,
            screenW = 1080,
            screenH = 2400,
            safeLeft = 80,
            safeRight = 80
        )
        // origin pinned to 80, center = 80 + 1000
        assertEquals(1080f, cx)
    }

    @Test
    fun screenFromLocation_isVisualCenter() {
        val (x, y) = OverlayGeometry.screenFromLocation(100, 200, halfSize = 22f)
        assertEquals(122f, x)
        assertEquals(222f, y)
    }

    @Test
    fun screenFromLocation_ignoresAStaleLayoutOffset() {
        // Marker was placed with offset 0; calibration later becomes (0, 80).
        // Saving with screenFromParams would jump Y by 80; location must not.
        val paramsX = 100
        val paramsY = 200
        val half = 22f
        val changed = LayoutOffset(x = 0, y = 80)
        val jumped = OverlayGeometry.screenFromParams(paramsX, paramsY, half, changed)
        assertEquals(122f, jumped.first)
        assertEquals(302f, jumped.second)
        val locX = paramsX + 0 // actual getLocationOnScreen if system offset was already applied
        val locY = paramsY + 0
        val stable = OverlayGeometry.screenFromLocation(locX, locY, half)
        assertEquals(122f, stable.first)
        assertEquals(222f, stable.second)
    }

    @Test
    fun screenFromLocation_matchesParamsWhenOffsetKnown() {
        val offset = LayoutOffset(x = 12, y = 56)
        val half = 22f
        val paramsX = 70
        val paramsY = 150
        val locX = paramsX + offset.x
        val locY = paramsY + offset.y
        val fromLoc = OverlayGeometry.screenFromLocation(locX, locY, half)
        val fromParams = OverlayGeometry.screenFromParams(paramsX, paramsY, half, offset)
        assertEquals(fromParams.first, fromLoc.first)
        assertEquals(fromParams.second, fromLoc.second)
    }

    @Test
    fun exceededSlop_tapInsideSlopIsNotADrag() {
        assertFalse(OverlayGeometry.exceededSlop(4f, -3f, slop = 8))
        assertFalse(OverlayGeometry.exceededSlop(8f, 8f, slop = 8))
        assertTrue(OverlayGeometry.exceededSlop(9f, 0f, slop = 8))
        assertTrue(OverlayGeometry.exceededSlop(0f, -9f, slop = 8))
    }

    @Test
    fun markerCommitSlop_isLargerOf24dpAndTwoAndAHalfTouchSlop() {
        // density 1: 24dp = 24px; 2.5 × 8 = 20 → 24
        assertEquals(24, OverlayGeometry.markerCommitSlop(touchSlopPx = 8, density = 1f))
        // xxhdpi with default 8dp slop (24px): 24dp=72, 2.5×24=60 → 72
        assertEquals(72, OverlayGeometry.markerCommitSlop(touchSlopPx = 24, density = 3f))
        // unusually large touch slop wins: 2.5 × 20 = 50 > 24
        assertEquals(50, OverlayGeometry.markerCommitSlop(touchSlopPx = 20, density = 1f))
        assertTrue(OverlayGeometry.markerCommitSlop(8, 1f) >= 24)
        assertTrue(OverlayGeometry.markerCommitSlop(8, 1f) >= (8 * 2.5f).toInt())
    }

    @Test
    fun markerCommitSlop_sloppyTapPastDefaultSlopIsNotACommit() {
        val commit = OverlayGeometry.markerCommitSlop(touchSlopPx = 8, density = 1f)
        // A normal finger tap often exceeds the default 8px slop (~12–20px).
        assertTrue(OverlayGeometry.exceededSlop(12f, 4f, slop = 8))
        assertFalse(OverlayGeometry.exceededSlop(12f, 4f, slop = commit))
        assertTrue(OverlayGeometry.exceededSlop(25f, 0f, slop = commit))
        assertFalse(OverlayGeometry.exceededSlop(24f, 24f, slop = commit))
    }

    @Test
    fun isUsableLocationOnScreen_rejectsZeroSizeAndStaleOrigin() {
        assertFalse(
            OverlayGeometry.isUsableLocationOnScreen(0, 0, 200, 400, viewWidth = 0, viewHeight = 44)
        )
        assertFalse(
            OverlayGeometry.isUsableLocationOnScreen(0, 0, 200, 400, viewWidth = 44, viewHeight = 44)
        )
        // A window that really is at the origin is fine.
        assertTrue(
            OverlayGeometry.isUsableLocationOnScreen(0, 0, 0, 0, viewWidth = 44, viewHeight = 44)
        )
        assertTrue(
            OverlayGeometry.isUsableLocationOnScreen(200, 400, 200, 344, viewWidth = 44, viewHeight = 44)
        )
    }

    @Test
    fun committedScreenCenter_isDownLocationPlusFingerDelta() {
        val (x, y) = OverlayGeometry.committedScreenCenter(
            downLocationX = 100,
            downLocationY = 200,
            halfSize = 22f,
            deltaX = 40f,
            deltaY = -15f
        )
        assertEquals(162f, x)
        assertEquals(207f, y)
    }

    @Test
    fun isPlausibleMarkerCommit_rejectsZeroZeroAndCornerJumpFromBadStart() {
        assertFalse(
            OverlayGeometry.isPlausibleMarkerCommit(
                newX = 0f, newY = 0f,
                startX = 122f, startY = 222f,
                expectedX = 122f, expectedY = 222f,
                screenW = 1080, screenH = 2400
            )
        )
        // Stale (0,0) location used as start would jump a mid-screen point to a corner.
        val jumped = OverlayGeometry.committedScreenCenter(0, 0, halfSize = 22f, deltaX = 8f, deltaY = 4f)
        assertFalse(
            OverlayGeometry.isPlausibleMarkerCommit(
                newX = jumped.first, newY = jumped.second,
                startX = 22f, startY = 22f,
                expectedX = 540f, expectedY = 1200f,
                screenW = 1080, screenH = 2400
            )
        )
        // Honest start at the stored position plus a real drag is accepted.
        val ok = OverlayGeometry.committedScreenCenter(518, 1178, halfSize = 22f, deltaX = 80f, deltaY = -20f)
        assertTrue(
            OverlayGeometry.isPlausibleMarkerCommit(
                newX = ok.first, newY = ok.second,
                startX = 540f, startY = 1200f,
                expectedX = 540f, expectedY = 1200f,
                screenW = 1080, screenH = 2400
            )
        )
        assertEquals(620f, ok.first)
        assertEquals(1180f, ok.second)
        assertFalse(
            OverlayGeometry.isPlausibleMarkerCommit(
                newX = Float.NaN, newY = 100f,
                startX = 100f, startY = 100f,
                expectedX = 100f, expectedY = 100f,
                screenW = 1080, screenH = 2400
            )
        )
        assertFalse(
            OverlayGeometry.isPlausibleMarkerCommit(
                newX = 2000f, newY = 100f,
                startX = 100f, startY = 100f,
                expectedX = 100f, expectedY = 100f,
                screenW = 1080, screenH = 2400
            )
        )
    }

    @Test
    fun isPlausibleLayoutOffset_rejectsGarbageFirstSamples() {
        // Zero-size view.
        assertFalse(
            OverlayGeometry.isPlausibleLayoutOffset(
                100, 200, 100, 144, viewWidth = 0, viewHeight = 48,
                screenW = 1080, screenH = 2400
            )
        )
        // (0,0) location while the window is mid-screen.
        assertFalse(
            OverlayGeometry.isPlausibleLayoutOffset(
                0, 0, 200, 400, viewWidth = 120, viewHeight = 48,
                screenW = 1080, screenH = 2400
            )
        )
        // Typical status-bar Y offset is accepted.
        assertTrue(
            OverlayGeometry.isPlausibleLayoutOffset(
                100, 200, 100, 144, viewWidth = 120, viewHeight = 48,
                screenW = 1080, screenH = 2400
            )
        )
        // Stale mid-rotation sample: location still in portrait, params already landscape-clamped.
        assertFalse(
            OverlayGeometry.isPlausibleLayoutOffset(
                100, 2056, 100, 1016, viewWidth = 200, viewHeight = 64,
                screenW = 2400, screenH = 1080
            )
        )
        // Implied offset far larger than a status bar / cutout.
        assertFalse(
            OverlayGeometry.isPlausibleLayoutOffset(
                100, 900, 100, 100, viewWidth = 120, viewHeight = 48,
                screenW = 1080, screenH = 2400
            )
        )
        // Zero offset (params already in screen space) is fine.
        assertTrue(
            OverlayGeometry.isPlausibleLayoutOffset(
                200, 400, 200, 400, viewWidth = 44, viewHeight = 44,
                screenW = 1080, screenH = 2400
            )
        )
    }

    /**
     * Caller policy: only commit previous when both sources share an aspect.
     * A synthesized landscape size must not become previous, or the next retry
     * treats the still-stale display as a fresh rotation and undoes the fix.
     */
    private fun resolveCommitted(
        displayW: Int,
        displayH: Int,
        configW: Int,
        configH: Int,
        agreed: IntArray
    ): Pair<Int, Int> {
        val resolved = OverlayGeometry.resolveScreenSize(
            displayW, displayH, configW, configH, agreed[0], agreed[1]
        )
        if (OverlayGeometry.sameAspect(displayW, displayH, configW, configH)) {
            agreed[0] = resolved.first
            agreed[1] = resolved.second
        }
        return resolved
    }

    @Test
    fun staleDisplay_portraitColdStart_isNotTrustedOverLandscapeConfig() {
        // The old helper returns the stale portrait display whenever it is non-zero.
        assertEquals(1080 to 2400, OverlayGeometry.preferLiveSize(1080, 2400, 2340, 1080))
        val fixed = OverlayGeometry.resolveScreenSize(1080, 2400, 2340, 1080, 1080, 2400)
        assertEquals(2400 to 1080, fixed)
    }

    @Test
    fun orientationCycle_bothColdStarts_repeatFlips_doNotReturnToTheOldFrame() {
        val agreed = intArrayOf(0, 0)

        // Cold start in portrait. Both sources agree.
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2400, agreed))

        // Rotate to landscape. Display is still the portrait cold-start size.
        assertEquals(2400 to 1080, resolveCommitted(1080, 2400, 2340, 1080, agreed))
        // Retry before getRealSize catches up must not flip back to portrait.
        assertEquals(2400 to 1080, resolveCommitted(1080, 2400, 2340, 1080, agreed))
        // Display catches up. Config is the window size, a little shorter than real pixels.
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2340, 1080, agreed))

        // Back to portrait. Display still landscape, config already portrait.
        assertEquals(1080 to 2400, resolveCommitted(2400, 1080, 1080, 2340, agreed))
        assertEquals(1080 to 2400, resolveCommitted(2400, 1080, 1080, 2340, agreed))
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2340, agreed))

        // Second lap, this time the display leads and config is stale.
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 1080, 2340, agreed))
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 1080, 2340, agreed))
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2300, 1080, agreed))

        // And back, both sources already agree.
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2300, agreed))
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2400, agreed))
    }

    @Test
    fun orientationCycle_coldStartLandscape_thenPortrait_thenBack() {
        val agreed = intArrayOf(0, 0)
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2340, 1080, agreed))
        assertEquals(1080 to 2400, resolveCommitted(2400, 1080, 1080, 2340, agreed))
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2340, agreed))
        assertEquals(2400 to 1080, resolveCommitted(1080, 2400, 2340, 1080, agreed))
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2340, 1080, agreed))
    }

    @Test
    fun rotation180_samePixels_staysOnTheAgreedFrame() {
        val agreed = intArrayOf(0, 0)
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2400, agreed))
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1070, 2380, agreed))
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2380, 1070, agreed))
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2400, 1080, agreed))
    }

    @Test
    fun anchoredBar_portraitCenter_staysCenteredAfterLandscape_andBack() {
        val (ax, ay) = OverlayGeometry.captureAnchor(540f, 1200f, 1080, 2400)
        assertEquals(0.5f, ax)
        assertEquals(0.5f, ay)
        var anchorX = ax
        var anchorY = ay
        val sizes = listOf(2400 to 1080, 1080 to 2400, 2400 to 1080, 1080 to 2400)
        for ((w, h) in sizes) {
            val (cx, cy) = OverlayGeometry.placeAnchoredBar(anchorX, anchorY, 240, 64, w, h)
            val top = cy - 32f
            val bottom = cy + 32f
            val left = cx - 120f
            val right = cx + 120f
            assertTrue("top $top on $w x $h", top >= -0.5f)
            assertTrue("bottom $bottom on $w x $h", bottom <= h + 0.5f)
            assertTrue(left >= -0.5f)
            assertTrue(right <= w + 0.5f)
            // Mid-screen anchor stays mid-screen, not slammed to the new edge.
            assertEquals(w / 2f, cx, 1f)
            assertEquals(h / 2f, cy, 1f)
            val next = OverlayGeometry.captureAnchor(cx, cy, w, h)
            anchorX = next.first
            anchorY = next.second
        }
    }

    @Test
    fun anchoredBar_tallFraction_isClampedOnShortEdge_andDoesNotWalkOff() {
        var anchorX = 0.5f
        var anchorY = 0.95f
        val sizes = listOf(1080 to 2400, 2400 to 1080, 1080 to 2400, 2400 to 1080, 1080 to 2400)
        for ((w, h) in sizes) {
            val (cx, cy) = OverlayGeometry.placeAnchoredBar(anchorX, anchorY, 240, 500, w, h)
            assertTrue(cy - 250f >= -0.5f)
            assertTrue(cy + 250f <= h + 0.5f)
            assertTrue(cx - 120f >= -0.5f)
            assertTrue(cx + 120f <= w + 0.5f)
            val next = OverlayGeometry.captureAnchor(cx, cy, w, h)
            anchorX = next.first
            anchorY = next.second
        }
    }

    @Test
    fun anchoredBar_respectsLandscapeCutout() {
        val (cx, _) = OverlayGeometry.placeAnchoredBar(
            anchorX = 0.02f,
            anchorY = 0.5f,
            barW = 200,
            barH = 64,
            screenW = 2400,
            screenH = 1080,
            safeLeft = 100
        )
        assertTrue(cx - 100f >= 100f - 0.5f)
    }

    @Test
    fun retargetCenter_keepsVisualPositionWhenOffsetChanges() {
        val old = LayoutOffset(0, 80)
        val (nx, ny) = OverlayGeometry.retargetCenterForOffset(200f, 300f, old, LayoutOffset(10, 40))
        assertEquals(190f, nx)
        assertEquals(340f, ny)
        assertEquals(200f, nx + 10f)
        assertEquals(380f, ny + 40f)
    }

    @Test
    fun viewCorrection_pullsPortraitYBackOntoLandscape_andIsIdempotent() {
        val (dx, dy) = OverlayGeometry.viewCorrection(
            locationX = 100,
            locationY = 1600,
            viewW = 200,
            viewH = 64,
            screenW = 2400,
            screenH = 1080
        )
        assertEquals(0, dx)
        assertTrue(dy < 0)
        val ny = 1600 + dy
        assertTrue(ny >= 0)
        assertTrue(ny + 64 <= 1080)
        val (dx2, dy2) = OverlayGeometry.viewCorrection(100 + dx, ny, 200, 64, 2400, 1080)
        assertEquals(0, dx2)
        assertEquals(0, dy2)
    }

    @Test
    fun viewCorrection_ignoresUnlaidOutView() {
        assertEquals(0 to 0, OverlayGeometry.viewCorrection(100, 1600, 0, 0, 2400, 1080))
    }

    @Test
    fun barWindow_capsWideBarOnPortrait_andTallBarOnLandscape() {
        val wide = OverlayGeometry.barWindowSize(1400, 180, 1080, 2400, margin = 8)
        assertTrue(wide.first <= 1080 - 16)
        assertEquals(180, wide.second)
        val tall = OverlayGeometry.barWindowSize(220, 1400, 2400, 1080, safeBottom = 40, margin = 8)
        assertEquals(220, tall.first)
        assertTrue(tall.second <= 1080 - 40 - 16)
        assertTrue(tall.second < 1400)
    }

    @Test
    fun portraitPointsBelowTheFold_areMarked_andReflowKeepsThemFindable() {
        val portrait = listOf(
            PointRef("a", 1, 540f, 200f),
            PointRef("b", 2, 200f, 2000f),
            PointRef("c", 3, 900f, 2200f)
        )
        val landscape = ScreenSize(2400, 1080)
        val marks = OverlayGeometry.marksOutside(portrait, landscape)
        assertEquals(2, marks.size)
        assertEquals(OffscreenEdge.BOTTOM, marks[0].edge)
        assertTrue(marks.all { it.edge == OffscreenEdge.BOTTOM })
        assertEquals(OffscreenEdge.BOTTOM, OverlayGeometry.dominantEdge(marks))

        val (dockX, dockY) = OverlayGeometry.dockTopLeft(
            OffscreenEdge.BOTTOM, 2400, 1080, dockW = 280, dockH = 48, margin = 12
        )
        assertTrue(dockX >= 0 && dockX + 280 <= 2400)
        assertTrue(dockY >= 0 && dockY + 48 <= 1080)

        val source = OverlayGeometry.frameForReflow(1080, 2400, portrait.map { it.x to it.y }, 2400, 1080)
        assertEquals(1080 to 2400, source)
        val moved = portrait.map {
            OverlayGeometry.reflowPoint(it.x, it.y, 1080, 2400, 2400, 1080)
        }
        assertTrue(moved.all { landscape.containsPoint(it.first, it.second) })
        // The low portrait point stays in the lower part of the new screen, not a random corner.
        val low = moved[1]
        assertTrue(low.second > 1080 * 0.6f)
        assertEquals(200f / 1080f * 2400f, low.first, 2f)
    }

    @Test
    fun landscapeColdStart_pointPastPortraitWidth_isMarkedOnTheRight() {
        val points = listOf(PointRef("a", 1, 2000f, 400f))
        val marks = OverlayGeometry.marksOutside(points, ScreenSize(1080, 2400))
        assertEquals(1, marks.size)
        assertEquals(OffscreenEdge.RIGHT, marks[0].edge)
        val pulled = OverlayGeometry.pullIntoScreen(2000f, 400f, ScreenSize(1080, 2400), margin = 28)
        assertTrue(pulled.first < 1080)
        assertEquals(400f, pulled.second)
        val inferred = OverlayGeometry.inferPreviousFrame(listOf(2000f to 400f), 1080, 2400)
        assertEquals(2400 to 1080, inferred)
    }

    @Test
    fun reflow_isRefusedWhenPointsWereHandEditedAcrossOrientations() {
        val points = listOf(100f to 2000f)
        assertEquals(null, OverlayGeometry.frameForReflow(-1, -1, points, 2400, 1080))
    }

    @Test
    fun reflow_infersSwappedFrame_whenSchemeHasNoFrame() {
        val points = listOf(120f to 1800f, 400f to 2100f)
        assertEquals(1080 to 2400, OverlayGeometry.frameForReflow(0, 0, points, 2400, 1080))
        // Already inside the current screen: nothing to infer.
        assertEquals(null, OverlayGeometry.frameForReflow(0, 0, listOf(100f to 100f), 2400, 1080))
    }

    @Test
    fun pullIntoScreen_secondPass_doesNotMoveAPointThatAlreadyFits() {
        val screen = ScreenSize(2400, 1080)
        val once = OverlayGeometry.pullIntoScreen(200f, 2000f, screen, 28)
        val twice = OverlayGeometry.pullIntoScreen(once.first, once.second, screen, 28)
        assertEquals(once.first, twice.first)
        assertEquals(once.second, twice.second)
        assertTrue(screen.containsPoint(twice.first, twice.second))
    }

    @Test
    fun disagreement_forSeveralFrames_onSecondAndThirdFlip_doesNotFreezeColdStart() {
        val agreed = intArrayOf(0, 0)
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2400, agreed))

        // Flip 1: display stays portrait for three frames.
        repeat(3) {
            assertEquals(2400 to 1080, resolveCommitted(1080, 2400, 2340, 1080, agreed))
            assertEquals(1080, agreed[0]) // not committed until both agree
            assertEquals(2400, agreed[1])
        }
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2340, 1080, agreed))
        assertEquals(2400, agreed[0])

        // Flip 2: display leads, config stays landscape for three frames.
        repeat(3) {
            assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 2340, 1080, agreed))
            assertEquals(2400, agreed[0])
        }
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2340, agreed))

        // 180°: pixels unchanged, stay on the agreed portrait frame.
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1070, 2380, agreed))
        assertEquals(1080 to 2400, resolveCommitted(1080, 2400, 1080, 2400, agreed))

        // Flip 3 back to landscape, again disagreeing for more than one frame.
        repeat(3) {
            val land = resolveCommitted(1080, 2400, 2340, 1080, agreed)
            assertEquals(2400 to 1080, land)
            assertFalse(land.first == 1080 && land.second == 2400)
        }
        assertEquals(2400 to 1080, resolveCommitted(2400, 1080, 2300, 1080, agreed))
    }

    @Test
    fun rebaseBar_midDrag_portraitToLandscape_dropsTheOldFrame() {
        val rebased = OverlayGeometry.rebaseBarCenter(
            visualX = 200f,
            visualY = 1800f,
            fromW = 1080,
            fromH = 2400,
            toW = 2400,
            toH = 1080,
            barW = 240,
            barH = 64,
            safeTop = 80,
            safeBottom = 48
        )
        val top = rebased.centerY - 32f
        val bottom = rebased.centerY + 32f
        assertTrue(top >= 80f)
        assertTrue(bottom <= 1080f - 48f)
        assertTrue(rebased.centerY < 1080f)
        // Same fraction of the new height, not the portrait Y.
        assertEquals(1800f / 2400f * 1080f, rebased.centerY, 2f)
        // Next finger step is added to the new center, not 1800.
        val nextY = rebased.centerY + 20f
        assertTrue(nextY < 1080f)
        assertTrue(kotlin.math.abs(nextY - 1820f) > 500f)
    }

    @Test
    fun rebaseBar_180_samePixels_doesNotMove() {
        val rebased = OverlayGeometry.rebaseBarCenter(
            visualX = 400f, visualY = 500f,
            fromW = 1080, fromH = 2400,
            toW = 1080, toH = 2400,
            barW = 200, barH = 60
        )
        assertEquals(400f, rebased.centerX, 1f)
        assertEquals(500f, rebased.centerY, 1f)
    }

    @Test
    fun rebaseBar_clearsStatusCutoutAndGestureInsets() {
        val rebased = OverlayGeometry.rebaseBarCenter(
            visualX = 20f,
            visualY = 30f,
            fromW = 1080,
            fromH = 2400,
            toW = 2400,
            toH = 1080,
            barW = 200,
            barH = 64,
            safeLeft = 96,
            safeTop = 80,
            safeRight = 24,
            safeBottom = 64
        )
        assertTrue(rebased.centerX - 100f >= 96f)
        assertTrue(rebased.centerY - 32f >= 80f)
        assertTrue(rebased.centerX + 100f <= 2400f - 24f)
        assertTrue(rebased.centerY + 32f <= 1080f - 64f)
    }

    @Test
    fun draggedPoint_insideNewFrame_staysPut_outsideFollowsFraction() {
        val stays = OverlayGeometry.placeDraggedPoint(400f, 900f, 1080, 2400, 2400, 1080)
        assertEquals(400f, stays.first)
        assertEquals(900f, stays.second)
        val moved = OverlayGeometry.placeDraggedPoint(200f, 2000f, 1080, 2400, 2400, 1080)
        assertEquals(200f / 1080f * 2400f, moved.first, 2f)
        assertEquals(2000f / 2400f * 1080f, moved.second, 2f)
        assertTrue(ScreenSize(2400, 1080).containsPoint(moved.first, moved.second))
    }

    @Test
    fun insidePoint_isNotMarkedAndPullLeavesIt() {
        val screen = ScreenSize(2400, 1080)
        val inside = PointRef("keep", 1, 400f, 900f)
        val outside = PointRef("low", 2, 200f, 2000f)
        val marks = OverlayGeometry.marksOutside(listOf(inside, outside), screen)
        assertEquals(1, marks.size)
        assertEquals("low", marks[0].id)
        val held = OverlayGeometry.pullIntoScreen(400f, 900f, screen, margin = 28)
        assertEquals(400f, held.first)
        assertEquals(900f, held.second)
    }

    @Test
    fun chip_sitsOnTheEdgeThatPointCrossed() {
        val landscape = ScreenSize(2400, 1080)
        val portrait = ScreenSize(1080, 2400)
        val low = OverlayGeometry.marksOutside(listOf(PointRef("b", 2, 200f, 2000f)), landscape)
        val right = OverlayGeometry.marksOutside(listOf(PointRef("a", 1, 2000f, 400f)), portrait)
        assertEquals(listOf(OffscreenEdge.BOTTOM), OverlayGeometry.edgesCrossed(low))
        assertEquals(listOf(OffscreenEdge.RIGHT), OverlayGeometry.edgesCrossed(right))
        val (bx, by) = OverlayGeometry.dockTopLeft(
            OffscreenEdge.BOTTOM, 2400, 1080, 160, 36,
            inset = CutoutInsets(top = 40, bottom = 48), margin = 12
        )
        assertTrue(by + 36 <= 1080 - 48)
        assertTrue(by + 36 >= 1080 - 48 - 12 - 4)
        val (rx, ry) = OverlayGeometry.dockTopLeft(
            OffscreenEdge.RIGHT, 1080, 2400, 80, 36, margin = 12
        )
        assertTrue(rx + 80 <= 1080)
        assertTrue(rx + 80 >= 1080 - 12 - 4)
        assertTrue(ry > 0 && ry + 36 < 2400)
        // Both edges crossed: a chip on each, not one chip on the majority edge only.
        val both = OverlayGeometry.marksOutside(
            listOf(PointRef("b", 2, 200f, 2000f), PointRef("r", 3, 3000f, 100f)),
            landscape
        )
        assertEquals(
            listOf(OffscreenEdge.BOTTOM, OffscreenEdge.RIGHT),
            OverlayGeometry.edgesCrossed(both)
        )
    }

    @Test
    fun pullOnePoint_offScreenMovesToNearestInsidePixel() {
        val points = listOf(2000f to 100f, 100f to 200f)
        val pulled = OverlayGeometry.pullOnePointOntoFrame(
            points,
            index = 0,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400
        )
        assertEquals(1079f, pulled[0].first)
        assertEquals(100f, pulled[0].second)
        assertEquals(100f, pulled[1].first)
        assertEquals(200f, pulled[1].second)
    }

    @Test
    fun pullOnePoint_insidePointStays() {
        val points = listOf(540f to 1200f, 100f to 200f)
        val pulled = OverlayGeometry.pullOnePointOntoFrame(
            points,
            index = 0,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400
        )
        assertEquals(540f, pulled[0].first)
        assertEquals(1200f, pulled[0].second)
        assertEquals(100f, pulled[1].first)
        assertEquals(200f, pulled[1].second)
    }

    @Test
    fun pullOnePoint_otherPointUnchanged() {
        val points = listOf(-20f to 50f, 300f to 400f)
        val pulled = OverlayGeometry.pullOnePointOntoFrame(
            points,
            index = 0,
            realW = 1080,
            realH = 2400,
            configW = 1080,
            configH = 2400
        )
        assertEquals(0f, pulled[0].first)
        assertEquals(50f, pulled[0].second)
        assertEquals(300f, pulled[1].first)
        assertEquals(400f, pulled[1].second)
    }

    @Test
    fun pullOnePoint_lastInsidePixelIsInside() {
        val screen = OverlayGeometry.frameForPull(1080, 2400, 1080, 2400)
        assertTrue(screen.containsPoint(1079f, 2399f))
        val stayed = OverlayGeometry.nearestInsidePixel(1079f, 2399f, screen)
        assertEquals(1079f, stayed.first)
        assertEquals(2399f, stayed.second)
    }

    @Test
    fun pullOnePoint_stalePortraitSizeWithLandscapeConfig_pullsBelowLandscapeFrame() {
        // getRealSize still portrait 1080x2400; Configuration is landscape 2400x1080.
        // y=1500 is inside the stale portrait height but below the landscape frame.
        val points = listOf(200f to 1500f, 80f to 90f)
        val frame = OverlayGeometry.frameForPull(
            realW = 1080,
            realH = 2400,
            configW = 2400,
            configH = 1080
        )
        assertEquals(2400, frame.width)
        assertEquals(1080, frame.height)
        val pulled = OverlayGeometry.pullOnePointOntoFrame(
            points,
            index = 0,
            realW = 1080,
            realH = 2400,
            configW = 2400,
            configH = 1080
        )
        assertEquals(200f, pulled[0].first)
        assertEquals(1079f, pulled[0].second)
        assertEquals(80f, pulled[1].first)
        assertEquals(90f, pulled[1].second)
        assertTrue(frame.containsPoint(pulled[0].first, pulled[0].second))
    }
}
