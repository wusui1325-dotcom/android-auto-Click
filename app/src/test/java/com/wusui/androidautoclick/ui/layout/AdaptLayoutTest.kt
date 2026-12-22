package com.wusui.androidautoclick.ui.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min
import kotlin.math.roundToInt

class AdaptLayoutTest {

    private val viewports = listOf(
        320 to 568,
        390 to 844,
        430 to 932,
        740 to 360,
        768 to 1024,
        1024 to 768,
        844 to 390,
        1280 to 800,
        1440 to 900,
        1920 to 1080
    )

    @Test
    fun columnNeverExceedsViewportOrReadingMeasure() {
        for ((w, h) in viewports) {
            val metrics = AdaptLayout.pageMetrics(w, h)
            val column = AdaptLayout.columnWidthDp(w)
            assertTrue(column <= w)
            assertEquals(min(w, AdaptLayout.COLUMN_MAX_DP), column)
            assertEquals(AdaptLayout.COLUMN_MAX_DP, metrics.columnMaxDp)
            val body = column - 2 * metrics.horizontalPaddingDp - 2 * AdaptLayout.ROW_H_PADDING_DP
            assertTrue("body $body at ${w}x$h", body in 200..500)
            assertTrue(metrics.horizontalPaddingDp * 2 < column)
        }
    }

    @Test
    fun shortLandscapeTightensSpacingWithoutChangingTheColumnRule() {
        val tall = AdaptLayout.pageMetrics(390, 844)
        val short = AdaptLayout.pageMetrics(740, 360)
        assertFalse(tall.shortHeight)
        assertTrue(short.shortHeight)
        assertTrue(short.verticalPaddingDp < tall.verticalPaddingDp)
        assertTrue(short.sectionGapDp < tall.sectionGapDp)
        assertEquals(390, AdaptLayout.columnWidthDp(390))
        assertTrue(AdaptLayout.pageMetrics(320, 360).shortHeight)
        assertTrue(AdaptLayout.pageMetrics(600, 390).shortHeight)
        assertFalse(AdaptLayout.pageMetrics(320, 568).shortHeight)
        assertEquals(AdaptLayout.COLUMN_MAX_DP, AdaptLayout.columnWidthDp(740))
        assertEquals(AdaptLayout.COLUMN_MAX_DP, AdaptLayout.columnWidthDp(1280))
    }

    @Test
    fun narrowPhoneUsesTighterHorizontalPadding() {
        val small = AdaptLayout.pageMetrics(320, 568)
        val regular = AdaptLayout.pageMetrics(390, 844)
        val wide = AdaptLayout.pageMetrics(768, 1024)
        assertEquals(16, small.horizontalPaddingDp)
        assertEquals(20, regular.horizontalPaddingDp)
        assertEquals(24, wide.horizontalPaddingDp)
        assertFalse(small.shortHeight)
    }

    @Test
    fun rowBudgetFitsInsideTheInnerWidth() {
        val widths = listOf(56, 80, 120, 180, 260, 320, 484, 600)
        for (inner in widths) {
            for (arrow in listOf(false, true)) {
                val trailing = AdaptLayout.trailingMaxDp(inner, arrow)
                val chrome = if (arrow) {
                    AdaptLayout.ARROW_SLOT_DP + AdaptLayout.TRAILING_GAP_DP
                } else {
                    0
                }
                assertTrue(
                    "inner=$inner arrow=$arrow trailing=$trailing",
                    trailing >= 0 && trailing + chrome <= inner
                )
            }
        }
        val phoneInner = 320 - 2 * 16 - 2 * AdaptLayout.ROW_H_PADDING_DP
        val trailing = AdaptLayout.trailingMaxDp(phoneInner, true)
        assertTrue(trailing in 72..160)
    }

    @Test
    fun touchFloorDoesNotShrinkWithBarSize() {
        for (density in listOf(1f, 2f, 2.75f, 3f, 3.5f)) {
            val touch = AdaptLayout.touchMinPx(density)
            assertEquals((AdaptLayout.TOUCH_MIN_DP * density).roundToInt(), touch)
            for (size in 0..2) {
                val icon = AdaptLayout.barIconPx(density, size)
                assertTrue(icon in 1..touch)
                assertTrue(AdaptLayout.barLabelSp(size) >= 11f)
            }
        }
        assertTrue(AdaptLayout.barIconPx(1f, 2) > AdaptLayout.barIconPx(1f, 0))
    }

    @Test
    fun barViewportStaysInsideTheSafeArea() {
        data class Case(val w: Int, val h: Int, val l: Int, val t: Int, val r: Int, val b: Int, val d: Float)
        val cases = listOf(
            Case(320, 568, 0, 24, 0, 0, 1f),
            Case(390, 844, 0, 47, 0, 34, 2.75f),
            Case(740, 360, 48, 0, 24, 0, 2.75f),
            Case(768, 1024, 0, 24, 0, 24, 2f),
            Case(1024, 768, 0, 24, 0, 24, 2f),
            Case(1280, 800, 0, 0, 0, 0, 1f),
            Case(200, 200, 180, 180, 180, 180, 1f)
        )
        for (c in cases) {
            val (vw, vh) = AdaptLayout.barViewportPx(c.w, c.h, c.l, c.t, c.r, c.b, c.d)
            assertTrue(vw in 1..c.w)
            assertTrue(vh in 1..c.h)
            val safeW = c.w - c.l.coerceAtLeast(0) - c.r.coerceAtLeast(0)
            val safeH = c.h - c.t.coerceAtLeast(0) - c.b.coerceAtLeast(0)
            val touch = AdaptLayout.touchMinPx(c.d)
            if (safeW >= touch) assertEquals(safeW, vw)
            if (safeH >= touch) assertEquals(safeH, vh)
        }
    }

    @Test
    fun panelsStayOnScreenAboveTheKeyboard() {
        val sizes = listOf(
            320 to 568,
            390 to 844,
            430 to 932,
            740 to 360,
            768 to 1024,
            1024 to 768,
            1280 to 800,
            1920 to 1080
        )
        val densities = listOf(1f, 2f, 2.75f, 3.5f)
        for ((wDp, hDp) in sizes) {
            for (d in densities) {
                val sw = (wDp * d).roundToInt()
                val sh = (hDp * d).roundToInt()
                for (ime in listOf(0, AdaptLayout.keyboardReservePx(sh, d))) {
                    val notchLeft = if (wDp > hDp) (32f * d).roundToInt() else 0
                    val notchTop = if (hDp > wDp) (28f * d).roundToInt() else 0
                    val frame = AdaptLayout.overlayPanel(
                        screenW = sw,
                        screenH = sh,
                        density = d,
                        safeLeft = notchLeft,
                        safeTop = notchTop,
                        safeBottom = (16f * d).roundToInt(),
                        imeBottom = ime
                    )
                    assertTrue(frame.x >= 0)
                    assertTrue(frame.width >= 1)
                    assertTrue(frame.x + frame.width <= sw)
                    assertTrue(frame.maxHeight >= 1)
                    val readable = (AdaptLayout.COLUMN_MAX_DP * d).roundToInt()
                    assertTrue(frame.width <= readable)
                    val top = frame.topFor(frame.maxHeight)
                    val bottom = top + frame.maxHeight
                    if (ime < sh) {
                        assertTrue(
                            "bottom $bottom limit ${frame.bottomLimit} ${wDp}x$hDp d=$d ime=$ime",
                            bottom <= frame.bottomLimit + 1
                        )
                        assertTrue(top >= 0)
                        assertTrue(bottom <= sh)
                    }
                    assertTrue(frame.topFor(1) >= 0)
                    assertTrue(frame.topFor(10_000) + min(10_000, frame.maxHeight) <= sh + 1 || ime >= sh)
                }
            }
        }
    }

    @Test
    fun widePanelsUseTheReadingMeasureAndPhonesUseTheSafeWidth() {
        val phone = AdaptLayout.overlayPanel(390, 844, density = 1f)
        assertTrue(phone.width > 320)
        assertTrue(phone.width < 390)
        val tablet = AdaptLayout.overlayPanel(1024, 768, density = 1f)
        assertEquals(AdaptLayout.COLUMN_MAX_DP, tablet.width)
        val desktop = AdaptLayout.overlayPanel(1440, 900, density = 1f)
        assertEquals(AdaptLayout.COLUMN_MAX_DP, desktop.width)
    }

    @Test
    fun shortLandscapePanelClearsAKeyboard() {
        val ime = AdaptLayout.keyboardReservePx(360, 1f)
        val frame = AdaptLayout.overlayPanel(740, 360, density = 1f, imeBottom = ime)
        val top = frame.topFor(frame.maxHeight)
        assertTrue(top + frame.maxHeight <= 360 - ime)
        assertTrue(frame.maxHeight < 360)
        assertTrue(frame.width == AdaptLayout.COLUMN_MAX_DP)
    }

    @Test
    fun narrowPanelStacksFields() {
        assertTrue(AdaptLayout.stackFields(innerWidthPx = 200, density = 1f))
        assertFalse(AdaptLayout.stackFields(innerWidthPx = 280, density = 1f))
        assertTrue(AdaptLayout.stackFields(innerWidthPx = (200 * 2.75f).roundToInt(), density = 2.75f))
        assertFalse(AdaptLayout.stackFields(innerWidthPx = (300 * 3f).roundToInt(), density = 3f))
    }

    @Test
    fun cappedInsetsLeaveAUsableStrip() {
        val normal = AdaptLayout.cappedInsets(1080, 2400, 0, 80, 0, 48, minContentPx = 200)
        assertEquals(0, normal.left)
        assertEquals(80, normal.top)
        assertEquals(48, normal.bottom)
        val eaten = AdaptLayout.cappedInsets(800, 360, 400, 200, 400, 200, minContentPx = 160)
        assertTrue(eaten.left >= 0 && eaten.right >= 0 && eaten.top >= 0 && eaten.bottom >= 0)
        assertTrue(800 - eaten.left - eaten.right >= 160)
        assertTrue(360 - eaten.top - eaten.bottom >= 160)
        val keyboard = AdaptLayout.cappedInsets(740, 360, 0, 24, 0, 280, minContentPx = 160)
        assertTrue(360 - keyboard.top - keyboard.bottom >= 160)
        assertTrue(keyboard.bottom > 0)
    }

    @Test
    fun absurdInsetsDoNotProduceNegativeFrames() {
        val frame = AdaptLayout.overlayPanel(
            screenW = 100,
            screenH = 80,
            density = 1f,
            safeLeft = 90,
            safeRight = 90,
            safeTop = 70,
            safeBottom = 70,
            imeBottom = 200
        )
        assertTrue(frame.x >= 0)
        assertTrue(frame.x + frame.width <= 100)
        assertTrue(frame.maxHeight >= 1)
        val top = frame.topFor(frame.maxHeight)
        assertTrue(top >= 0)
        assertTrue(top < 80)
    }
}
