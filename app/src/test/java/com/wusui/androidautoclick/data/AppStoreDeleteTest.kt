package com.wusui.androidautoclick.data

import com.wusui.androidautoclick.engine.SessionType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppStoreDeleteTest {

    @Before
    fun setUp() {
        AppStore.endSession()
    }

    @After
    fun tearDown() {
        AppStore.endSession()
    }

    @Test
    fun singleDeleteRemovesThePoint() {
        AppStore.beginSession(SessionType.SINGLE)
        assertEquals(SessionType.SINGLE, AppStore.sessionType.value)
        assertEquals(1, AppStore.nodes.value.size)

        val id = AppStore.nodes.value.single().id
        AppStore.removeNodeOrGroup(id)

        assertTrue(AppStore.nodes.value.isEmpty())
        assertEquals(SessionType.SINGLE, AppStore.sessionType.value)
        assertTrue(AppStore.sessionOpen.value)
    }
}
