package com.wusui.androidautoclick.content

import java.time.Instant
import java.time.ZoneId

enum class StopReason {
    USER,
    TIME_LIMIT,
    CYCLE_LIMIT,
    ERROR,
    EMPTY
}

data class PlayRecord(
    val id: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val actions: Int,
    val cycleOrdinal: Int,
    val finishedAllCycles: Boolean,
    val reason: StopReason,
    val error: String,
    val label: String,
    val backend: String
) {
    companion object {
        const val BACKEND_ACCESSIBILITY = "a11y"
        const val BACKEND_ROOT = "root"
    }
}

fun elapsedMs(record: PlayRecord): Long =
    (record.endedAtEpochMs - record.startedAtEpochMs).coerceAtLeast(0L)

object PlaybackFacts {

    enum class Kind { USER_STOP, CYCLES_DONE, TIME_UP, FAILED, CLEARED }

    data class View(val kind: Kind, val actions: Int, val cycle: Int, val error: String)

    fun resolveStopReason(requested: StopReason, lastError: String): StopReason =
        if (requested == StopReason.USER && lastError.isNotBlank()) StopReason.ERROR else requested

    fun viewOf(record: PlayRecord): View {
        val kind = when (record.reason) {
            StopReason.CYCLE_LIMIT -> Kind.CYCLES_DONE
            StopReason.TIME_LIMIT -> Kind.TIME_UP
            StopReason.ERROR -> Kind.FAILED
            StopReason.EMPTY -> Kind.CLEARED
            StopReason.USER -> Kind.USER_STOP
        }
        return View(
            kind = kind,
            actions = record.actions.coerceAtLeast(0),
            cycle = record.cycleOrdinal.coerceAtLeast(1),
            error = record.error
        )
    }
}

object PlaybackCaps {
    const val SEC_30 = 30_000L
    const val MIN_2 = 120_000L
    const val MIN_10 = 600_000L
    const val NONE = 0L

    fun isPreset(ms: Long): Boolean = ms == SEC_30 || ms == MIN_2 || ms == MIN_10 || ms == NONE
}

sealed interface SpanWords {
    data object Unlimited : SpanWords
    data class Millis(val ms: Long) : SpanWords
    data class Seconds(val seconds: Int) : SpanWords
    data class Minutes(val minutes: Int) : SpanWords
    data class MinutesSeconds(val minutes: Int, val seconds: Int) : SpanWords
}

fun spanWords(ms: Long): SpanWords {
    if (ms <= 0L) return SpanWords.Unlimited
    if (ms < 1_000L) return SpanWords.Millis(ms)
    if (ms % 1_000L != 0L && ms < 60_000L) return SpanWords.Millis(ms)
    val seconds = (ms / 1_000L).toInt()
    if (seconds < 60) return SpanWords.Seconds(seconds)
    val minutes = seconds / 60
    val remain = seconds % 60
    return if (remain == 0) SpanWords.Minutes(minutes) else SpanWords.MinutesSeconds(minutes, remain)
}

enum class WhenKind { JUST_NOW, MINUTES, TODAY, YESTERDAY, OLDER }

data class WhenFact(
    val kind: WhenKind,
    val minutes: Int,
    val hour: Int,
    val minute: Int,
    val month: Int,
    val day: Int
)

object PlayLogCodec {
    fun encode(records: List<PlayRecord>): String {
        val items = records.map { record ->
            JsonMini.obj(
                "id" to JsonMini.str(record.id),
                "start" to JsonMini.num(record.startedAtEpochMs),
                "end" to JsonMini.num(record.endedAtEpochMs),
                "actions" to JsonMini.num(record.actions.toLong()),
                "cycle" to JsonMini.num(record.cycleOrdinal.toLong()),
                "done" to JsonMini.bool(record.finishedAllCycles),
                "reason" to JsonMini.str(record.reason.name),
                "error" to JsonMini.str(record.error),
                "label" to JsonMini.str(record.label),
                "backend" to JsonMini.str(record.backend)
            )
        }
        return JsonMini.compact(JsonMini.arr(items))
    }

    fun decode(raw: String): List<PlayRecord>? {
        if (raw.isBlank()) return emptyList()
        val root = try {
            JsonMini.parse(raw)
        } catch (_: JsonMini.ParseException) {
            return null
        }
        val items = (root as? JsonMini.Jv.Arr)?.items ?: return null
        return items.mapNotNull { item ->
            val obj = item as? JsonMini.Jv.Obj ?: return@mapNotNull null
            val reason = StopReason.entries.firstOrNull { it.name == obj.text("reason") } ?: StopReason.USER
            PlayRecord(
                id = obj.text("id")?.ifBlank { null } ?: return@mapNotNull null,
                startedAtEpochMs = obj.whole("start") ?: 0L,
                endedAtEpochMs = obj.whole("end") ?: 0L,
                actions = (obj.whole("actions") ?: 0L).toInt().coerceAtLeast(0),
                cycleOrdinal = (obj.whole("cycle") ?: 1L).toInt().coerceAtLeast(1),
                finishedAllCycles = obj.boolean("done") ?: false,
                reason = reason,
                error = obj.text("error").orEmpty(),
                label = obj.text("label").orEmpty(),
                backend = obj.text("backend") ?: PlayRecord.BACKEND_ACCESSIBILITY
            )
        }
    }
}

fun whenFact(atMs: Long, nowMs: Long, zone: ZoneId): WhenFact {
    val at = Instant.ofEpochMilli(atMs).atZone(zone)
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    val elapsed = nowMs - atMs
    val kind = when {
        elapsed < 60_000L -> WhenKind.JUST_NOW
        elapsed < 60 * 60_000L && at.toLocalDate() == now.toLocalDate() -> WhenKind.MINUTES
        at.toLocalDate() == now.toLocalDate() -> WhenKind.TODAY
        at.toLocalDate() == now.toLocalDate().minusDays(1) -> WhenKind.YESTERDAY
        else -> WhenKind.OLDER
    }
    val minutes = (elapsed / 60_000L).toInt().coerceAtLeast(0)
    return WhenFact(kind, minutes, at.hour, at.minute, at.monthValue, at.dayOfMonth)
}
