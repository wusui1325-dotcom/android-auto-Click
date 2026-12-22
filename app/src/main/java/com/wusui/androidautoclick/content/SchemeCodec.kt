package com.wusui.androidautoclick.content

import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode

/**
 * Scheme JSON. Prefs keep a bare array (the 3.0.13 shape, plus note and
 * lastUsedAt). Sharing uses an envelope so a pasted note is not mistaken
 * for a scheme list.
 */
object SchemeCodec {

    const val FORMAT = 1
    const val MAX_CHARS = 512 * 1024
    const val MAX_SCHEMES = 200
    const val MAX_NODES = 400

    enum class Problem { EMPTY, TOO_LARGE, UNREADABLE, NOTHING }

    sealed interface Import {
        data class Ok(
            val schemes: List<Scheme>,
            val renamed: List<Pair<String, String>>,
            val skipped: Int
        ) : Import

        data class Err(val problem: Problem) : Import
    }

    sealed interface Stored {
        data class Ok(val schemes: List<Scheme>) : Stored
        data object Bad : Stored
    }

    fun exportEnvelope(schemes: List<Scheme>): String {
        val root = JsonMini.obj(
            "autoclick" to JsonMini.num(FORMAT.toLong()),
            "schemes" to JsonMini.arr(schemes.map { schemeValue(it) })
        )
        return JsonMini.pretty(root)
    }

    fun encodeStored(schemes: List<Scheme>): String =
        JsonMini.compact(JsonMini.arr(schemes.map { schemeValue(it) }))

    fun decodeStored(raw: String): Stored {
        if (raw.isBlank()) return Stored.Ok(emptyList())
        val root = try {
            JsonMini.parse(raw.trim().removePrefix("\uFEFF"))
        } catch (_: JsonMini.ParseException) {
            return Stored.Bad
        }
        val items = when (root) {
            is JsonMini.Jv.Arr -> root.items
            is JsonMini.Jv.Obj -> root.items("schemes") ?: return Stored.Bad
            else -> return Stored.Bad
        }
        val out = ArrayList<Scheme>()
        for (item in items) {
            val scheme = parseScheme(item as? JsonMini.Jv.Obj ?: continue, trust = true) ?: continue
            val index = out.indexOfFirst { it.name == scheme.name }
            if (index >= 0) out[index] = scheme else out += scheme
        }
        return Stored.Ok(out)
    }

    fun preview(raw: String, existingNames: Set<String>): Import {
        val text = raw.trim().removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return Import.Err(Problem.EMPTY)
        if (text.length > MAX_CHARS) return Import.Err(Problem.TOO_LARGE)
        val root = try {
            JsonMini.parse(text)
        } catch (_: JsonMini.ParseException) {
            return Import.Err(Problem.UNREADABLE)
        }
        val items = schemeItems(root) ?: return Import.Err(Problem.UNREADABLE)
        if (items.size > MAX_SCHEMES) return Import.Err(Problem.TOO_LARGE)
        val taken = existingNames.toMutableSet()
        val accepted = mutableListOf<Scheme>()
        val renamed = mutableListOf<Pair<String, String>>()
        var skipped = 0
        for (item in items) {
            val parsed = parseScheme(item as? JsonMini.Jv.Obj, trust = false)
            if (parsed == null) {
                skipped++
                continue
            }
            if (parsed.nodes.size > MAX_NODES) {
                skipped++
                continue
            }
            if (parsed.nodes.isEmpty() && parsed.type != SessionType.RECORD) {
                skipped++
                continue
            }
            val original = parsed.name
            var name = original
            if (name.length > SchemeLibrary.NAME_MAX) {
                name = name.take(SchemeLibrary.NAME_MAX).trim()
            }
            if (name.isEmpty()) {
                skipped++
                continue
            }
            val unique = SchemeLibrary.uniqueName(name, taken)
            if (unique.isEmpty()) {
                skipped++
                continue
            }
            if (unique != original) renamed += original to unique
            taken += unique
            val note = if (parsed.note.length > SchemeLibrary.NOTE_MAX) {
                parsed.note.take(SchemeLibrary.NOTE_MAX).trim()
            } else {
                parsed.note
            }
            accepted += parsed.copy(name = unique, note = note)
        }
        if (accepted.isEmpty()) return Import.Err(Problem.NOTHING)
        return Import.Ok(accepted, renamed, skipped)
    }

    private fun schemeItems(root: JsonMini.Jv): List<JsonMini.Jv>? = when (root) {
        is JsonMini.Jv.Arr -> root.items
        is JsonMini.Jv.Obj -> {
            when (val schemes = root.fields["schemes"]) {
                is JsonMini.Jv.Arr -> schemes.items
                null -> if (root.text("name") != null) listOf(root) else null
                else -> null
            }
        }
        else -> null
    }

    private fun schemeValue(scheme: Scheme): JsonMini.Jv = JsonMini.obj(
        "name" to JsonMini.str(scheme.name),
        "type" to JsonMini.str(scheme.type.name),
        "note" to JsonMini.str(scheme.note),
        "lastUsedAt" to JsonMini.num(scheme.lastUsedAt),
        "cycleCount" to JsonMini.num(scheme.params.cycleCount.toLong()),
        "stopAfter" to JsonMini.num(scheme.params.stopAfterMs),
        "jitter" to JsonMini.bool(scheme.params.jitter),
        "tapDur" to JsonMini.num(scheme.params.tapDurationMs),
        "swipeDur" to JsonMini.num(scheme.params.swipeDurationMs),
        "startCountdown" to JsonMini.num(scheme.params.startCountdownSec.toLong()),
        "frameW" to JsonMini.num(scheme.frameW.toLong()),
        "frameH" to JsonMini.num(scheme.frameH.toLong()),
        "nodes" to JsonMini.arr(scheme.nodes.map { nodeValue(it) })
    )

    private fun nodeValue(node: TouchNode): JsonMini.Jv = JsonMini.obj(
        "order" to JsonMini.num(node.order.toLong()),
        "x" to JsonMini.num(node.x.toDouble()),
        "y" to JsonMini.num(node.y.toDouble()),
        "interval" to JsonMini.num(node.intervalToNextMs),
        "clicks" to JsonMini.num(node.clickCount.toLong()),
        "tapDur" to JsonMini.num(node.tapDurationMs),
        "kind" to JsonMini.str(node.kind.name),
        "groupId" to (node.groupId?.let { JsonMini.str(it) } ?: JsonMini.Jv.Null)
    )

    private fun parseScheme(obj: JsonMini.Jv.Obj?, trust: Boolean): Scheme? {
        if (obj == null) return null
        val name = obj.text("name")?.trim().orEmpty()
        if (name.isEmpty()) return null
        val type = sessionType(obj.text("type")) ?: if (trust) SessionType.MULTI else return null
        val note = obj.text("note")?.trim().orEmpty()
        val params = GlobalParams(
            cycleCount = cycles(obj.whole("cycleCount")),
            stopAfterMs = (obj.whole("stopAfter") ?: 0L).coerceAtLeast(0L),
            jitter = obj.boolean("jitter") ?: false,
            tapDurationMs = (obj.whole("tapDur") ?: 16L).coerceAtLeast(1L),
            swipeDurationMs = (obj.whole("swipeDur") ?: 280L).coerceAtLeast(1L),
            startCountdownSec = com.wusui.androidautoclick.engine.StartCountdown.normalize(
                (obj.whole("startCountdown") ?: 0L).toInt()
            )
        )
        val nodes = mutableListOf<TouchNode>()
        obj.items("nodes").orEmpty().forEachIndexed { index, item ->
            parseNode(item as? JsonMini.Jv.Obj ?: return@forEachIndexed, index) ?.let { nodes += it }
        }
        return Scheme(
            name = name,
            type = type,
            nodes = nodes,
            params = params,
            note = note,
            lastUsedAt = (obj.whole("lastUsedAt") ?: 0L).coerceAtLeast(0L),
            frameW = (obj.whole("frameW") ?: 0L).toInt().coerceAtLeast(0),
            frameH = (obj.whole("frameH") ?: 0L).toInt().coerceAtLeast(0)
        )
    }

    private fun parseNode(obj: JsonMini.Jv.Obj, index: Int): TouchNode? {
        val x = obj.decimal("x") ?: return null
        val y = obj.decimal("y") ?: return null
        val kind = nodeKind(obj.text("kind"))
        val group = if (obj.nil("groupId")) null else obj.text("groupId")?.ifBlank { null }
        return TouchNode(
            order = (obj.whole("order") ?: (index + 1L)).toInt().coerceAtLeast(1),
            x = x.toFloat(),
            y = y.toFloat(),
            intervalToNextMs = (obj.whole("interval") ?: 200L).coerceAtLeast(0L),
            clickCount = (obj.whole("clicks") ?: 1L).toInt().coerceAtLeast(1),
            tapDurationMs = (obj.whole("tapDur") ?: 16L).coerceAtLeast(1L),
            kind = kind,
            groupId = group
        )
    }

    private fun cycles(raw: Long?): Int {
        val value = raw ?: return -1
        if (value == 0L) return -1
        return value.coerceIn(-1L, 100_000L).toInt()
    }

    private fun sessionType(raw: String?): SessionType? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return SessionType.MULTI
        return SessionType.entries.firstOrNull { it.name.equals(text, ignoreCase = true) }
    }

    private fun nodeKind(raw: String?): NodeKind {
        val text = raw?.trim().orEmpty()
        return NodeKind.entries.firstOrNull { it.name.equals(text, ignoreCase = true) } ?: NodeKind.CLICK
    }
}
