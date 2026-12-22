package com.wusui.androidautoclick.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DurableTextTest {

    @Test
    fun tornPrimaryFallsBackToThePreviousCompleteFile() {
        val dir = tempDir()
        assertTrueSave(dir, "schemes.json", """[{"name":"kept"}]""")
        assertTrueSave(dir, "schemes.json", """[{"name":"newer"}]""")
        File(dir, "schemes.json").writeText("""[{"name":"torn"""")
        val loaded = DurableText.load(dir, "schemes.json", SchemeJson::isWellFormedList)
        // The torn latest file is ignored. The previous complete write remains.
        assertEquals("""[{"name":"kept"}]""", loaded)
    }

    @Test
    fun failedWriteDoesNotReplaceTheLastGoodFile() {
        val dir = tempDir()
        assertTrueSave(dir, "live-session.json", """{"open":true}""")
        val blocked = File(dir, "not-a-directory")
        blocked.writeText("x")
        assertFalse(DurableText.save(blocked, "live-session.json", """{"open":false}""") { true })
        assertEquals("""{"open":true}""", File(dir, "live-session.json").readText())
    }

    @Test
    fun corruptTailIsNotTreatedAsAnEmptySave() {
        assertFalse(SchemeJson.isWellFormedList("""[{"name":"a""""))
        assertTrue(SchemeJson.isWellFormedList("[]"))
        assertFalse(SchemeJson.isWellFormedLive("""{"open":true"""))
        assertTrue(SchemeJson.isWellFormedLive("""{"open":false}"""))
        assertNull(DurableText.load(tempDir(), "missing.json") { true })
    }

    private fun assertTrueSave(dir: File, name: String, text: String) {
        val ok = DurableText.save(dir, name, text) { raw ->
            raw.startsWith("[") || raw.startsWith("{")
        }
        assertTrue(ok)
    }

    private fun tempDir(): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "autoclick-durable-" + System.nanoTime())
        dir.mkdirs()
        dir.deleteOnExit()
        return dir
    }
}
