package com.wusui.androidautoclick.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootProtocolTest {
    @Test
    fun formatsCommands() {
        assertEquals("CONFIG 1080 2400 0", RootProtocol.config(1080, 2400))
        assertEquals("CONFIG 1080 2400 1", RootProtocol.config(1080, 2400, 1))
        assertEquals("TAP 100 200 16", RootProtocol.tap(100.4f, 199.6f, 16))
        assertEquals("SWIPE 1 2 3 4 280", RootProtocol.swipe(1f, 2f, 3f, 4f, 280))
        assertEquals("PING", RootProtocol.PING)
    }

    @Test
    fun clampsDurationAndSize() {
        assertEquals("TAP 0 0 1", RootProtocol.tap(0f, 0f, 0))
        assertEquals("CONFIG 1 1 0", RootProtocol.config(0, -5))
        assertEquals("CONFIG 1080 2400 3", RootProtocol.config(1080, 2400, 7))
        assertEquals("SWIPE 0 0 1 1 60000", RootProtocol.swipe(0f, 0f, 1f, 1f, 99_000))
    }

    @Test
    fun parseConfig_twoFieldsDefaultsRotation0() {
        assertEquals(RootProtocol.ConfigCmd(1080, 2400, 0), RootProtocol.parseConfig("CONFIG 1080 2400"))
        assertEquals(RootProtocol.ConfigCmd(1, 1, 0), RootProtocol.parseConfig("CONFIG 0 -5"))
    }

    @Test
    fun parseConfig_threeFieldsIncludesRotation() {
        assertEquals(RootProtocol.ConfigCmd(1080, 2400, 1), RootProtocol.parseConfig("CONFIG 1080 2400 1"))
        assertEquals(RootProtocol.ConfigCmd(1080, 2400, 3), RootProtocol.parseConfig("CONFIG 1080 2400 7"))
        assertEquals(RootProtocol.ConfigCmd(1080, 2400, 2), RootProtocol.parseConfig("  CONFIG  1080  2400  2  "))
    }

    @Test
    fun parseConfig_rejectsJunk() {
        assertNull(RootProtocol.parseConfig("TAP 1 2 3"))
        assertNull(RootProtocol.parseConfig("CONFIG"))
        assertNull(RootProtocol.parseConfig("CONFIG 1080"))
        assertNull(RootProtocol.parseConfig(""))
    }

    @Test
    fun nonFiniteAndHugeCoordinatesDoNotThrow() {
        assertFalse(RootProtocol.coordsUsable(1f, Float.NaN))
        assertTrue(RootProtocol.coordsUsable(1f, 2f))
        assertEquals(0, RootProtocol.roundCoord(Float.NaN))
        assertEquals(0, RootProtocol.roundCoord(Float.POSITIVE_INFINITY))
        assertEquals(1_000_000, RootProtocol.roundCoord(1e20f))
        assertEquals(-1_000_000, RootProtocol.roundCoord(-1e20f))
        assertEquals("TAP 0 0 16", RootProtocol.tap(Float.NaN, Float.NaN, 16))
    }

    @Test
    fun errorWordIsNotAProtocolError() {
        assertFalse(RootProtocol.isErr("ERROR: su"))
        assertFalse(RootProtocol.isTerminal("ERROR: su"))
        assertTrue(RootProtocol.isErr("ERR uinput"))
        assertTrue(RootProtocol.isErr("  ERR"))
        assertTrue(RootProtocol.isTerminal("OK evdev"))
        assertFalse(RootProtocol.isTerminal("ready"))
    }

    @Test
    fun inputFallbackIsAnArgumentListAndRejectsShellText() {
        assertEquals(
            listOf("input", "swipe", "10", "20", "10", "20", "30"),
            RootProtocol.inputArgv("TAP 10 20 30")
        )
        assertEquals(
            listOf("input", "swipe", "-4", "5", "6", "7", "1"),
            RootProtocol.inputArgv("SWIPE -4 5 6 7 -9")
        )
        assertNull(RootProtocol.inputArgv("TAP 1;id 2 3"))
        assertNull(RootProtocol.inputArgv("SWIPE 1 2 3 4 scheme;rm"))
        assertNull(RootProtocol.inputArgv("TAP 1 2 name"))
        val line = RootProtocol.shellFromArgv(RootProtocol.inputArgv("TAP 10 20 30")!!)
        assertEquals("set -- 10 20 10 20 30; input swipe \"\$1\" \"\$2\" \"\$3\" \"\$4\" \"\$5\"", line)
        assertNull(RootProtocol.shellFromArgv(listOf("input", "swipe", "1;id", "2", "1;id", "2", "3")))
    }

    @Test
    fun parsesOk() {
        assertTrue(RootProtocol.isOk("OK"))
        assertTrue(RootProtocol.isOk("OK\n"))
        assertTrue(RootProtocol.isOk(" OK "))
        assertTrue(RootProtocol.isOk("OK evdev"))
        assertTrue(RootProtocol.isOk("OK uinput"))
        assertFalse(RootProtocol.isOk("ERR uinput"))
        assertFalse(RootProtocol.isOk(null))
        assertFalse(RootProtocol.isOk(""))
    }
}
