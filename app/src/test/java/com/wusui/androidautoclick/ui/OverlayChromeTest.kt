package com.wusui.androidautoclick.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OverlayChromeTest {

    private fun stringRes(valuesDir: String, name: String): String {
        val candidates = listOf(
            File("src/main/res/$valuesDir/strings.xml"),
            File("app/src/main/res/$valuesDir/strings.xml")
        )
        val file = candidates.first { it.exists() }
        val match = Regex("""<string name="$name">([^<]*)</string>""").find(file.readText())
        return match?.groupValues?.get(1) ?: error("missing $name in ${file.path}")
    }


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

    @Test
    fun primaryControl_idlePlayingRecording_differByIconAndBadge() {
        val idle = OverlayChrome.primaryControl(running = false, recording = false)
        val playing = OverlayChrome.primaryControl(running = true, recording = false)
        val recording = OverlayChrome.primaryControl(running = false, recording = true)
        assertEquals(OverlayChrome.PrimaryIcon.PLAY, idle.icon)
        assertEquals(OverlayChrome.PrimaryBadge.CIRCLE, idle.badge)
        assertEquals(com.wusui.androidautoclick.R.string.action_start, idle.labelRes)
        assertEquals(OverlayChrome.PrimaryIcon.STOP, playing.icon)
        assertEquals(OverlayChrome.PrimaryBadge.SQUARE, playing.badge)
        assertEquals(com.wusui.androidautoclick.R.string.action_stop, playing.labelRes)
        assertEquals(OverlayChrome.PrimaryIcon.RECORD, recording.icon)
        assertEquals(OverlayChrome.PrimaryBadge.RING, recording.badge)
        assertEquals(com.wusui.androidautoclick.R.string.action_record_stop, recording.labelRes)
        assertTrue(idle.icon != playing.icon && playing.icon != recording.icon && idle.icon != recording.icon)
        assertTrue(idle.badge != playing.badge && playing.badge != recording.badge && idle.badge != recording.badge)
    }

    @Test
    fun primaryControl_runningWinsOverRecording() {
        val both = OverlayChrome.primaryControl(running = true, recording = true)
        assertEquals(OverlayChrome.PrimaryIcon.STOP, both.icon)
    }

    @Test
    fun overlapSlots_onlyStackedPointsShareASlotSequence() {
        val slots = OverlayChrome.overlapSlots(
            listOf(100f to 100f, 110f to 108f, 400f to 400f),
            thresholdPx = 40f
        )
        assertEquals(0, slots[0])
        assertEquals(1, slots[1])
        assertEquals(0, slots[2])
    }

    @Test
    fun badgeOffsetLeavesTheStoredClickWhereItWas() {
        val shift = OverlayChrome.badgeShift(1, 28)
        val stored = OverlayChrome.storedClick(320f, 640f)
        assertEquals(320f, stored.first)
        assertEquals(640f, stored.second)
        assertFalse(shift == 0 to 0)
    }

    @Test
    fun primaryLabelsMatchVisibleCopyInEachLocale() {
        assertEquals("開始", stringRes("values", "action_start"))
        assertEquals("停止", stringRes("values", "action_stop"))
        assertEquals("停錄", stringRes("values", "action_record_stop"))
        assertEquals("關閉", stringRes("values", "action_close"))
        assertEquals("开始", stringRes("values-zh-rCN", "action_start"))
        assertEquals("停止", stringRes("values-zh-rCN", "action_stop"))
        assertEquals("停录", stringRes("values-zh-rCN", "action_record_stop"))
        assertEquals("关闭", stringRes("values-zh-rCN", "action_close"))
        assertEquals("开始", stringRes("values-b+zh+Hans", "action_start"))
        assertEquals("停录", stringRes("values-b+zh+Hans", "action_record_stop"))
        assertEquals("Start", stringRes("values-en", "action_start"))
        assertEquals("Stop", stringRes("values-en", "action_stop"))
        assertEquals("Stop rec", stringRes("values-en", "action_record_stop"))
        assertEquals("Close", stringRes("values-en", "action_close"))
    }

    @Test
    fun badgeShift_keepsTheFirstBadgeOnThePointAndSeparatesTheNext() {
        assertEquals(0 to 0, OverlayChrome.badgeShift(0, 28))
        val first = OverlayChrome.badgeShift(1, 28)
        val second = OverlayChrome.badgeShift(2, 28)
        assertFalse(first == 0 to 0)
        assertFalse(first == second)
        val window = OverlayChrome.markerWindowPx(48, first.first, first.second, 30)
        assertTrue(window / 2 + kotlin.math.abs(first.first) + 15 <= window)
    }

    @Test
    fun placeClearOf_paramsPanelDoesNotCoverTheStopBar() {
        val barL = 24
        val barT = 80
        val barR = 360
        val barB = 160
        val placed = OverlayChrome.placeClearOf(
            screenW = 1080,
            screenH = 2400,
            preferredW = 440,
            desiredH = 900,
            avoidL = barL,
            avoidT = barT,
            avoidR = barR,
            avoidB = barB,
            margin = 8
        )
        assertFalse(placed.intersects(barL, barT, barR, barB))
        assertTrue(placed.y >= barB)
        assertTrue(placed.height > 0)
    }

    @Test
    fun placeClearOf_putsThePanelAboveABarParkedAtTheBottom() {
        val placed = OverlayChrome.placeClearOf(
            screenW = 1080,
            screenH = 1920,
            preferredW = 440,
            desiredH = 700,
            avoidL = 40,
            avoidT = 1700,
            avoidR = 400,
            avoidB = 1880,
            margin = 8
        )
        assertFalse(placed.intersects(40, 1700, 400, 1880))
        assertTrue(placed.y + placed.height <= 1700)
    }
}
