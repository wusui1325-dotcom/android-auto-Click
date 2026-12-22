package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickHapticPolicyTest {

    @Test
    fun defaultSwitchIsOnAndTickIsShort() {
        assertTrue(ClickHapticPolicy.DEFAULT_ENABLED)
        assertTrue(ClickHapticPolicy.TICK_MS in 20L..40L)
    }

    @Test
    fun successfulInjectWithSwitchOnRequestsOneTick() {
        val haptic = ClickHapticRequests(enabled = true)
        haptic.onInjectOutcome(InjectOutcome.SUCCESS)
        assertEquals(1, haptic.ticksRequested)
    }

    @Test
    fun switchOffRequestsNone() {
        val haptic = ClickHapticRequests(enabled = false)
        haptic.onInjectOutcome(InjectOutcome.SUCCESS)
        haptic.onInjectOutcome(InjectOutcome.SUCCESS)
        assertEquals(0, haptic.ticksRequested)
        assertFalse(ClickHapticPolicy.shouldRequestTick(false, InjectOutcome.SUCCESS))
    }

    @Test
    fun skippedPointRequestsNone() {
        val haptic = ClickHapticRequests(enabled = true)
        haptic.onInjectOutcome(InjectOutcome.SKIPPED)
        assertEquals(0, haptic.ticksRequested)
        assertFalse(ClickHapticPolicy.shouldRequestTick(true, InjectOutcome.SKIPPED))
    }

    @Test
    fun failedInjectRequestsNone() {
        val haptic = ClickHapticRequests(enabled = true)
        haptic.onInjectOutcome(InjectOutcome.FAILED)
        assertEquals(0, haptic.ticksRequested)
    }

    @Test
    fun eachSuccessfulPointRequestsItsOwnTick() {
        val haptic = ClickHapticRequests(enabled = true)
        haptic.onInjectOutcome(InjectOutcome.SUCCESS)
        haptic.onInjectOutcome(InjectOutcome.SKIPPED)
        haptic.onInjectOutcome(InjectOutcome.SUCCESS)
        assertEquals(2, haptic.ticksRequested)
    }
}
