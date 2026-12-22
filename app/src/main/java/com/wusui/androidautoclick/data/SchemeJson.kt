package com.wusui.androidautoclick.data

import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.RepeatCount
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.PlaybackPlan
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.StartCountdown
import com.wusui.androidautoclick.engine.TouchNode
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Saved schemes and the live session. One corrupt entry used to throw out of
 * the whole load and leave the map empty. Node ids are kept so a restored
 * session still matches its drag pairs.
 */
object SchemeJson {

    data class LiveSession(
        val open: Boolean,
        val type: SessionType,
        val nodes: List<TouchNode>,
        val frameW: Int = 0,
        val frameH: Int = 0,
        val frameMixed: Boolean = false
    )

    fun isWellFormedList(raw: String): Boolean = try {
        JSONArray(raw)
        true
    } catch (_: Exception) {
        false
    }

    fun isWellFormedLive(raw: String): Boolean = try {
        JSONObject(raw).has("open")
    } catch (_: Exception) {
        false
    }

    fun encodeSchemes(schemes: Collection<Scheme>): String {
        val arr = JSONArray()
        schemes.forEach { arr.put(schemeToJson(it)) }
        return arr.toString()
    }

    fun decodeSchemes(raw: String?): LinkedHashMap<String, Scheme> {
        if (raw.isNullOrBlank()) return linkedMapOf()
        val arr = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return linkedMapOf()
        }
        val map = linkedMapOf<String, Scheme>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val scheme = try {
                parseScheme(obj)
            } catch (_: Exception) {
                null
            } ?: continue
            map[scheme.name] = scheme
        }
        return map
    }

    fun encodeLive(session: LiveSession): String = JSONObject().apply {
        put("open", session.open)
        put("type", session.type.name)
        put("nodes", nodesToJson(session.nodes))
        if (session.frameMixed) {
            put("frameMixed", true)
        } else if (session.frameW > 1 && session.frameH > 1) {
            put("frameW", session.frameW)
            put("frameH", session.frameH)
        }
    }.toString()

    fun decodeLive(raw: String?): LiveSession? {
        if (raw.isNullOrBlank()) return null
        return try {
            val o = JSONObject(raw)
            val type = try {
                SessionType.valueOf(o.optString("type", SessionType.SINGLE.name))
            } catch (_: Exception) {
                SessionType.SINGLE
            }
            LiveSession(
                open = o.optBoolean("open", false),
                type = type,
                nodes = parseNodes(o.optJSONArray("nodes")),
                frameW = o.optInt("frameW", 0),
                frameH = o.optInt("frameH", 0),
                frameMixed = o.optBoolean("frameMixed", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun schemeToJson(s: Scheme): JSONObject = JSONObject().apply {
        put("name", s.name)
        put("type", s.type.name)
        put("cycleCount", s.params.cycleCount)
        put("stopAfter", s.params.stopAfterMs)
        put("jitter", s.params.jitter)
        put("tapDur", s.params.tapDurationMs)
        put("swipeDur", s.params.swipeDurationMs)
        put("startCountdown", StartCountdown.normalize(s.params.startCountdownSec))
        if (s.frameW > 1 && s.frameH > 1) {
            put("frameW", s.frameW)
            put("frameH", s.frameH)
        }
        if (s.note.isNotBlank()) put("note", s.note)
        if (s.lastUsedAt > 0L) put("lastUsedAt", s.lastUsedAt)
        put("nodes", nodesToJson(s.nodes))
    }

    private fun nodesToJson(nodes: List<TouchNode>): JSONArray {
        val arr = JSONArray()
        nodes.forEach { n ->
            arr.put(JSONObject().apply {
                put("id", n.id)
                put("order", n.order)
                put("x", n.x.toDouble())
                put("y", n.y.toDouble())
                put("interval", n.intervalToNextMs)
                put("clicks", n.clickCount)
                put("tapDur", n.tapDurationMs)
                put("kind", n.kind.name)
                if (n.groupId == null) put("groupId", JSONObject.NULL) else put("groupId", n.groupId)
            })
        }
        return arr
    }

    private fun parseScheme(o: JSONObject): Scheme? {
        val name = o.optString("name").trim().ifBlank { return null }
        val type = try {
            SessionType.valueOf(o.optString("type", "MULTI"))
        } catch (_: Exception) {
            SessionType.MULTI
        }
        val params = GlobalParams(
            cycleCount = o.optInt("cycleCount", -1),
            stopAfterMs = o.optLong("stopAfter", 0),
            jitter = o.optBoolean("jitter", false),
            tapDurationMs = o.optLong("tapDur", 16),
            swipeDurationMs = o.optLong("swipeDur", 280),
            startCountdownSec = StartCountdown.normalize(
                if (o.has("startCountdown")) o.optInt("startCountdown", StartCountdown.DEFAULT_SEC)
                else StartCountdown.DEFAULT_SEC
            )
        ).sanitized()
        return Scheme(
            name, type, parseNodes(o.optJSONArray("nodes")), params,
            frameW = o.optInt("frameW", 0),
            frameH = o.optInt("frameH", 0),
            note = o.optString("note").trim(),
            lastUsedAt = o.optLong("lastUsedAt", 0L).coerceAtLeast(0L)
        )
    }

    private fun parseNodes(arr: JSONArray?): List<TouchNode> {
        if (arr == null) return emptyList()
        val nodes = mutableListOf<TouchNode>()
        for (i in 0 until arr.length()) {
            val n = arr.optJSONObject(i) ?: continue
            val parsed = try {
                parseNode(n, i)
            } catch (_: Exception) {
                null
            } ?: continue
            nodes += parsed
        }
        return PlaybackPlan.normalizeIntervals(nodes)
    }

    private fun parseNode(n: JSONObject, index: Int): TouchNode {
        val gid = if (!n.has("groupId") || n.isNull("groupId")) {
            null
        } else {
            n.optString("groupId").ifBlank { null }
        }
        val kind = try {
            NodeKind.valueOf(n.optString("kind", "CLICK"))
        } catch (_: Exception) {
            NodeKind.CLICK
        }
        val id = n.optString("id").ifBlank { UUID.randomUUID().toString() }
        return TouchNode(
            id = id,
            order = n.optInt("order", index + 1),
            x = n.optDouble("x", 0.0).toFloat(),
            y = n.optDouble("y", 0.0).toFloat(),
            intervalToNextMs = n.optLong("interval", 200).coerceAtLeast(0L),
            clickCount = RepeatCount.resolve(n.optInt("clicks", 1)),
            tapDurationMs = n.optLong("tapDur", 16).coerceAtLeast(1L),
            kind = kind,
            groupId = gid
        )
    }
}
