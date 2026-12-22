package com.wusui.androidautoclick.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Text decision for the run notification: point 1 of 4, point 4 of 4,
 * recording with no index, and idle after stop. Copy comes from the
 * zh-TW / zh-CN / en string resources (idle and recording reuse the lines
 * the service already had).
 */
class PlaybackNotificationTextTest {

    @Test
    fun point1Of4() {
        val decision = PlaybackNotificationText.decide(
            running = true,
            recording = false,
            pointIndex = 1,
            pointTotal = 4
        )
        assertEquals(PlaybackNotificationText.Decision.Point(1, 4), decision)
        assertEquals("第 1 點，共 4 點", render(decision, Lang.ZH_TW))
        assertEquals("第 1 点，共 4 点", render(decision, Lang.ZH_CN))
        assertEquals("Point 1 of 4", render(decision, Lang.EN))
    }

    @Test
    fun point4Of4() {
        val decision = PlaybackNotificationText.decide(
            running = true,
            recording = false,
            pointIndex = 4,
            pointTotal = 4
        )
        assertEquals(PlaybackNotificationText.Decision.Point(4, 4), decision)
        assertEquals("第 4 點，共 4 點", render(decision, Lang.ZH_TW))
        assertEquals("第 4 点，共 4 点", render(decision, Lang.ZH_CN))
        assertEquals("Point 4 of 4", render(decision, Lang.EN))
    }

    @Test
    fun recordingWithNoIndex() {
        val decision = PlaybackNotificationText.decide(
            running = false,
            recording = true,
            pointIndex = null,
            pointTotal = 0
        )
        assertEquals(PlaybackNotificationText.Decision.Recording, decision)
        // A total without an index must not become "point 1 of N".
        val stillRecording = PlaybackNotificationText.decide(
            running = false,
            recording = true,
            pointIndex = null,
            pointTotal = 4
        )
        assertEquals(PlaybackNotificationText.Decision.Recording, stillRecording)
        // A leftover step index must not be shown while recording.
        assertEquals(
            PlaybackNotificationText.Decision.Recording,
            PlaybackNotificationText.decide(
                running = false,
                recording = true,
                pointIndex = 2,
                pointTotal = 4
            )
        )
        for (lang in Lang.entries) {
            val text = render(decision, lang)
            assertEquals(load(lang, "status_recording"), text)
            assertFalse(text.any { it.isDigit() })
            assertEquals(
                when (lang) {
                    Lang.ZH_TW -> "錄製中"
                    Lang.ZH_CN -> "录制中"
                    Lang.EN -> "Recording"
                },
                text
            )
        }
    }

    @Test
    fun idleAfterStop() {
        val decision = PlaybackNotificationText.decide(
            running = false,
            recording = false,
            pointIndex = null,
            pointTotal = 0
        )
        assertEquals(PlaybackNotificationText.Decision.Idle, decision)
        // A stale index from the last step must not keep the point line.
        val stale = PlaybackNotificationText.decide(
            running = false,
            recording = false,
            pointIndex = 4,
            pointTotal = 4
        )
        assertEquals(PlaybackNotificationText.Decision.Idle, stale)
        for (lang in Lang.entries) {
            val text = render(decision, lang)
            assertEquals(load(lang, "notif_overlay_bar"), text)
            assertEquals(
                when (lang) {
                    Lang.ZH_TW -> "AUTO-C 控制列"
                    Lang.ZH_CN -> "AUTO-C 控制栏"
                    Lang.EN -> "AUTO-C control bar"
                },
                text
            )
        }
    }

    private fun render(decision: PlaybackNotificationText.Decision, lang: Lang): String {
        return PlaybackNotificationText.text(
            decision,
            pointTemplate = load(lang, "notif_point_progress"),
            recordingText = load(lang, "status_recording"),
            idleText = load(lang, "notif_overlay_bar")
        )
    }

    private fun load(lang: Lang, name: String): String {
        val values = lang.files.map { stringValue(resFile(it).readText(), name) }.distinct()
        assertEquals(lang.files.toString(), 1, values.size)
        return values.single()
    }

    private enum class Lang(val files: List<String>) {
        ZH_TW(
            listOf(
                "values/strings.xml",
                "values-zh-rTW/strings.xml",
                "values-b+zh+Hant/strings.xml"
            )
        ),
        ZH_CN(
            listOf(
                "values-zh-rCN/strings.xml",
                "values-b+zh+Hans/strings.xml"
            )
        ),
        EN(listOf("values-en/strings.xml"))
    }

    companion object {
        private fun resFile(relative: String): File {
            val userDir = System.getProperty("user.dir") ?: error("user.dir is null")
            var dir: File? = File(userDir).absoluteFile
            repeat(6) {
                val current = dir ?: return@repeat
                val fromModule = File(current, "src/main/res/$relative")
                if (fromModule.isFile) return fromModule
                val fromRoot = File(current, "app/src/main/res/$relative")
                if (fromRoot.isFile) return fromRoot
                dir = current.parentFile
            }
            error("missing app/src/main/res/$relative from $userDir")
        }

        private fun stringValue(xml: String, name: String): String {
            val raw = Regex("""<string\s+name="$name">(.*?)</string>""")
                .find(xml)?.groupValues?.get(1)
                ?: error("missing string $name")
            return raw
                .replace("\\'", "'")
                .replace("\\\"", "\"")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
                .replace("&apos;", "'")
                .replace("&quot;", "\"")
        }
    }
}
