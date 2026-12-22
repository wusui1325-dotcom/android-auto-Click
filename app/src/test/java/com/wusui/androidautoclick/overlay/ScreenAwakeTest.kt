package com.wusui.androidautoclick.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAwakeTest {

    /** Layout flags the overlay already uses; must survive keep-screen changes. */
    private val baseFlags =
        0x00000008 or // FLAG_NOT_FOCUSABLE
            0x00000100 or // FLAG_LAYOUT_IN_SCREEN
            0x00000200 // FLAG_LAYOUT_NO_LIMITS

    @Test
    fun flagOnWhenRunStarts() {
        assertTrue(ScreenAwake.shouldKeepScreenOn(runActive = true))
        val flags = ScreenAwake.afterStart(baseFlags, started = true)
        assertEquals(ScreenAwake.KEEP_SCREEN_ON_BIT, flags and ScreenAwake.KEEP_SCREEN_ON_BIT)
        assertEquals(baseFlags, flags and baseFlags)
    }

    @Test
    fun flagOffWhenRunStops() {
        val during = ScreenAwake.afterStart(baseFlags, started = true)
        val stopped = ScreenAwake.afterStop(during)
        assertFalse(ScreenAwake.shouldKeepScreenOn(runActive = false))
        assertEquals(0, stopped and ScreenAwake.KEEP_SCREEN_ON_BIT)
        assertEquals(baseFlags, stopped)
    }

    @Test
    fun flagOffIfStartFails() {
        val flags = ScreenAwake.afterStart(baseFlags, started = false)
        assertFalse(ScreenAwake.shouldKeepScreenOn(runActive = false))
        assertEquals(baseFlags, flags)
        assertEquals(0, flags and ScreenAwake.KEEP_SCREEN_ON_BIT)
    }

    @Test
    fun flagOffIfStartFailsAfterPreviousRun() {
        val during = ScreenAwake.afterStart(baseFlags, started = true)
        val failed = ScreenAwake.afterStart(during, started = false)
        assertEquals(0, failed and ScreenAwake.KEEP_SCREEN_ON_BIT)
        assertEquals(baseFlags, failed)
    }

    @Test
    fun flagOffWhileOverlayIdle() {
        val idle = ScreenAwake.apply(baseFlags, runActive = false)
        assertEquals(baseFlags, idle)
        assertEquals(0, idle and ScreenAwake.KEEP_SCREEN_ON_BIT)
    }

    @Test
    fun flagOffWhenOverlayRemoved() {
        val during = ScreenAwake.afterStart(baseFlags, started = true)
        val removed = ScreenAwake.afterOverlayRemoved(during)
        assertEquals(0, removed and ScreenAwake.KEEP_SCREEN_ON_BIT)
        assertEquals(baseFlags, removed)
    }
}
