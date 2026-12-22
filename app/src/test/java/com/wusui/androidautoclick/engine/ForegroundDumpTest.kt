package com.wusui.androidautoclick.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForegroundDumpTest {

    @Test
    fun readsTopResumedActivityPackage() {
        val dump = """
            ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
            topResumedActivity=ActivityRecord{abc123 u0 com.android.chrome/com.google.android.apps.chrome.Main t18}
        """.trimIndent()
        assertEquals("com.android.chrome", ForegroundDump.parseResumedPackage(dump))
    }

    @Test
    fun readsLegacyResumedActivity() {
        val dump = """
            mResumedActivity: ActivityRecord{d34db33f u0 com.example.game/.MainActivity t5}
        """.trimIndent()
        assertEquals("com.example.game", ForegroundDump.parseResumedPackage(dump))
    }

    @Test
    fun prefersTopResumedOverOlderFields() {
        val dump = """
            mResumedActivity: ActivityRecord{1 u0 com.old.app/.Old t1}
            topResumedActivity=ActivityRecord{2 u0 com.new.app/.New t2}
              Resumed: ActivityRecord{3 u0 com.other/.Other t3}
        """.trimIndent()
        assertEquals("com.new.app", ForegroundDump.parseResumedPackage(dump))
    }

    @Test
    fun ignoresFocusLinesThatAreNotTheResumedActivity() {
        val dump = """
            mCurrentFocus=Window{abc u0 com.wusui.androidautoclick/android.widget.FrameLayout}
            mFocusedApp=ActivityRecord{1 u0 com.android.chrome/.Main t4}
        """.trimIndent()
        assertNull(ForegroundDump.parseResumedPackage(dump))
    }

    @Test
    fun emptyDumpHasNoPackage() {
        assertNull(ForegroundDump.parseResumedPackage(""))
        assertNull(ForegroundDump.parseResumedPackage("topResumedActivity=null"))
    }
}

class ForegroundWindowsTest {

    @Test
    fun skipsOwnOverlayWhenAnotherAppIsVisible() {
        val picked = ForegroundWindows.pick(
            listOf("com.wusui.androidautoclick", "com.android.chrome"),
            ownPackage = "com.wusui.androidautoclick"
        )
        assertEquals("com.android.chrome", picked)
    }

    @Test
    fun onlyOurOverlayDoesNotCountAsAVisibleForegroundApp() {
        assertNull(
            ForegroundWindows.pick(listOf("com.wusui.androidautoclick"), "com.wusui.androidautoclick")
        )
    }

    @Test
    fun noWindowsMeansUnknownToTheCaller() {
        assertNull(ForegroundWindows.pick(emptyList(), "com.wusui.androidautoclick"))
    }
}
