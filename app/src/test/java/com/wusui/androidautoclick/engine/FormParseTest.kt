package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormParseTest {

    private val previous = GlobalParams(
        cycleCount = 4,
        stopAfterMs = 2500,
        jitter = false,
        tapDurationMs = 16,
        swipeDurationMs = 280
    )

    @Test
    fun fullWidthDigitsAndBlankStop() {
        val parsed = FormParse.parseParams(
            cyclesRaw = "３",
            stopRaw = "",
            tapRaw = "１６",
            swipeRaw = "1，000",
            jitter = true,
            previous = previous
        )
        val ok = parsed as FormParse.ParamsResult.Ok
        assertEquals(3, ok.params.cycleCount)
        assertEquals(0L, ok.params.stopAfterMs)
        assertEquals(16L, ok.params.tapDurationMs)
        assertEquals(1000L, ok.params.swipeDurationMs)
        assertTrue(ok.params.jitter)
    }

    @Test
    fun blankCyclesAreInfiniteAndZeroCyclesAreInfinite() {
        assertEquals(-1, FormParse.parseCycles(""))
        assertEquals(-1, FormParse.parseCycles("0"))
        assertEquals(-1, FormParse.parseCycles("-2"))
        assertEquals(8, FormParse.parseCycles("8"))
        assertNull(FormParse.parseCycles("nope"))
    }

    @Test
    fun blankTapIsRejectedInsteadOfPretendingToApply() {
        val parsed = FormParse.parseParams("1", "0", "", "280", false, previous)
        assertEquals(FormParse.ParamsResult.Invalid, parsed)
    }

    @Test
    fun zeroTapBecomesOneAndHugeSwipeIsCapped() {
        val parsed = FormParse.parseParams("1", "0", "0", "90000", false, previous)
            as FormParse.ParamsResult.Ok
        assertEquals(1L, parsed.params.tapDurationMs)
        assertEquals(60_000L, parsed.params.swipeDurationMs)
    }

    @Test
    fun nodeRejectsBlankIntervalAndKeepsDragFieldsWhenAbsent() {
        assertNull(
            FormParse.parseNode(
                intervalRaw = " ",
                tapRaw = null,
                clicksRaw = null,
                previousTap = 12,
                previousClicks = 3
            )
        )
        val edit = FormParse.parseNode("４０", null, null, 12, 3)!!
        assertEquals(40L, edit.intervalMs)
        assertEquals(12L, edit.tapDurationMs)
        assertEquals(3, edit.clickCount)
    }

    @Test
    fun repeatCountZeroBlankAndHugeDoNotRunAway() {
        assertEquals(1, RepeatCount.resolve(0))
        assertEquals(1, RepeatCount.resolve(-4))
        assertEquals(RepeatCount.MAX, RepeatCount.resolve(Int.MAX_VALUE))
        assertEquals(8, RepeatCount.resolve(8))
        assertNull(FormParse.parseNode("10", "16", "", 16, 2))
        assertNull(FormParse.parseNode("10", "16", "999999999999", 16, 2))
        val capped = FormParse.parseNode("10", "16", Int.MAX_VALUE.toString(), 16, 2)!!
        assertEquals(RepeatCount.MAX, capped.clickCount)
        val zero = FormParse.parseNode("10", "16", "0", 16, 2)!!
        assertEquals(1, zero.clickCount)
    }

    @Test
    fun negativeStoredTapIsSanitized() {
        val fixed = GlobalParams(tapDurationMs = 0, swipeDurationMs = -4, stopAfterMs = -1, cycleCount = -9)
            .sanitized()
        assertEquals(1L, fixed.tapDurationMs)
        assertEquals(1L, fixed.swipeDurationMs)
        assertEquals(0L, fixed.stopAfterMs)
        assertEquals(-1, fixed.cycleCount)
    }
}
