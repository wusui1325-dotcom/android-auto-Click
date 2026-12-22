package com.wusui.androidautoclick.data

import com.wusui.androidautoclick.engine.SessionType
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionStartPolicyTest {

    @Test
    fun explicitTypeAlwaysStartsThatSession() {
        val action = SessionStartPolicy.resolve("MULTI", sessionAlreadyOpen = true, restartedWithoutUserRequest = false)
        assertEquals(SessionStartPolicy.Action.Begin(SessionType.MULTI), action)
    }

    @Test
    fun resumeWithoutATypeKeepsTheOpenSession() {
        val action = SessionStartPolicy.resolve(null, sessionAlreadyOpen = true, restartedWithoutUserRequest = false)
        assertEquals(SessionStartPolicy.Action.Keep, action)
    }

    @Test
    fun firstStartWithoutATypeBeginsSingle() {
        val action = SessionStartPolicy.resolve(null, sessionAlreadyOpen = false, restartedWithoutUserRequest = false)
        assertEquals(SessionStartPolicy.Action.Begin(SessionType.SINGLE), action)
    }

    @Test
    fun stickyRestartKeepsASavedSessionEvenIfTheOldTypeExtraIsRedelivered() {
        val action = SessionStartPolicy.resolve(
            "RECORD",
            sessionAlreadyOpen = true,
            restartedWithoutUserRequest = true
        )
        assertEquals(SessionStartPolicy.Action.Keep, action)
    }

    @Test
    fun stickyRestartAfterCloseDoesNotOpenANewBar() {
        val action = SessionStartPolicy.resolve(null, sessionAlreadyOpen = false, restartedWithoutUserRequest = true)
        assertEquals(SessionStartPolicy.Action.Stop, action)
    }

    @Test
    fun unknownTypeNameFallsBackToSingle() {
        assertEquals(SessionType.SINGLE, SessionStartPolicy.parseType("nope"))
    }
}
