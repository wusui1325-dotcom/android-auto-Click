package com.wusui.androidautoclick.data

import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.PlaybackPlan
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemeJsonTest {

    @Test
    fun roundTripPreservesIdsAndDragPair() {
        val scheme = Scheme(
            name = "打王 \"A\"",
            type = SessionType.MULTI,
            nodes = listOf(
                TouchNode(id = "s", order = 1, x = 10.5f, y = 20f, intervalToNextMs = 300, kind = NodeKind.DRAG_START, groupId = "g"),
                TouchNode(id = "e", order = 2, x = 80f, y = 20f, intervalToNextMs = 300, kind = NodeKind.DRAG_END, groupId = "g"),
                TouchNode(id = "c", order = 3, x = 40f, y = 90f, intervalToNextMs = 15, clickCount = 4, tapDurationMs = 8)
            ),
            params = GlobalParams(cycleCount = 2, stopAfterMs = 1500, jitter = true, tapDurationMs = 9, swipeDurationMs = 400)
        )
        val back = SchemeJson.decodeSchemes(SchemeJson.encodeSchemes(listOf(scheme))).getValue("打王 \"A\"")
        assertEquals(SessionType.MULTI, back.type)
        assertEquals(2, back.params.cycleCount)
        assertEquals(1500L, back.params.stopAfterMs)
        assertTrue(back.params.jitter)
        assertEquals(9L, back.params.tapDurationMs)
        assertEquals(listOf("s", "e", "c"), back.nodes.map { it.id })
        assertEquals("g", back.nodes[0].groupId)
        assertEquals(NodeKind.DRAG_END, back.nodes[1].kind)
        assertEquals(4, back.nodes[2].clickCount)
        assertEquals(10.5f, back.nodes[0].x, 0.001f)
    }

    @Test
    fun corruptEntryDoesNotDropTheRest() {
        val raw = """
            [
              1,
              {"name":" ","type":"MULTI","nodes":[]},
              {
                "name":"keep",
                "type":"SINGLE",
                "cycleCount":1,
                "nodes":[
                  5,
                  {"id":"c","order":1,"x":3,"y":4,"interval":20,"clicks":2,"tapDur":5,"kind":"CLICK","groupId":null}
                ]
              },
              {"name":"later","type":"RECORD","nodes":[]}
            ]
        """.trimIndent()
        val map = SchemeJson.decodeSchemes(raw)
        assertEquals(listOf("keep", "later"), map.keys.toList())
        val scheme = map.getValue("keep")
        assertEquals(SessionType.SINGLE, scheme.type)
        assertEquals("c", scheme.nodes.single().id)
        assertEquals(2, scheme.nodes.single().clickCount)
    }

    @Test
    fun legacyDragIntervalsAreUnifiedOnLoad() {
        val raw = """
            [{
              "name":"old",
              "type":"MULTI",
              "nodes":[
                {"id":"s","order":1,"x":1,"y":2,"interval":300,"kind":"DRAG_START","groupId":"g"},
                {"id":"e","order":2,"x":3,"y":4,"interval":900,"kind":"DRAG_END","groupId":"g"}
              ]
            }]
        """.trimIndent()
        val nodes = SchemeJson.decodeSchemes(raw).getValue("old").nodes
        assertEquals(900L, nodes[0].intervalToNextMs)
        assertEquals(900L, nodes[1].intervalToNextMs)
        assertEquals(900L, PlaybackPlan.gapMs(nodes[0].intervalToNextMs, nodes[1].intervalToNextMs))
    }

    @Test
    fun garbageAndClosedSession() {
        assertTrue(SchemeJson.decodeSchemes("not-json").isEmpty())
        assertNull(SchemeJson.decodeLive("{"))
        val live = SchemeJson.LiveSession(
            open = true,
            type = SessionType.RECORD,
            nodes = listOf(TouchNode(id = "a", order = 1, x = 1f, y = 2f))
        )
        val back = SchemeJson.decodeLive(SchemeJson.encodeLive(live))!!
        assertTrue(back.open)
        assertEquals(SessionType.RECORD, back.type)
        assertEquals("a", back.nodes.single().id)
        val closed = SchemeJson.decodeLive("""{"open":false,"type":"MULTI","nodes":[]}""")!!
        assertEquals(false, closed.open)
    }
}
