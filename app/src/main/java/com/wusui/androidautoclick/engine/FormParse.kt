package com.wusui.androidautoclick.engine

/**
 * Overlay number fields. Chinese IMEs often commit full-width digits; those
 * used to fail [String.toLongOrNull], and Apply still toasted success while
 * keeping the previous value. A blank stop-after field is "no limit" (0).
 * A blank cycle field is infinite.
 */
object NumberText {
    fun normalize(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                in '０'..'９' -> append('0' + (ch - '０'))
                '＋' -> append('+')
                '－', '−', '—' -> append('-')
                '，', ',', ' ', '　', '\u00A0' -> Unit
                else -> append(ch)
            }
        }
    }.trim()
}

/** Per-point repeat. 0 and negatives become one tap. Huge values are capped so a run cannot spin. */
object RepeatCount {
    const val MAX = 100_000

    fun resolve(raw: Int): Int = raw.coerceIn(1, MAX)
}

object FormParse {
    sealed class ParamsResult {
        data class Ok(val params: GlobalParams) : ParamsResult()
        data object Invalid : ParamsResult()
    }

    data class NodeEdit(
        val intervalMs: Long,
        val tapDurationMs: Long,
        val clickCount: Int
    )

    fun parseParams(
        cyclesRaw: String,
        stopRaw: String,
        tapRaw: String,
        swipeRaw: String,
        jitter: Boolean,
        previous: GlobalParams
    ): ParamsResult {
        val cycles = parseCycles(cyclesRaw) ?: return ParamsResult.Invalid
        val stop = parseStop(stopRaw) ?: return ParamsResult.Invalid
        val tap = parseDurationAtLeast1(tapRaw) ?: return ParamsResult.Invalid
        val swipe = parseSwipe(swipeRaw) ?: return ParamsResult.Invalid
        return ParamsResult.Ok(
            previous.copy(
                cycleCount = cycles,
                stopAfterMs = stop,
                jitter = jitter,
                tapDurationMs = tap,
                swipeDurationMs = swipe,
                startCountdownSec = previous.startCountdownSec
            ).sanitized()
        )
    }

    /**
     * [tapRaw] / [clicksRaw] null means this marker has no such field (a drag
     * endpoint). Blank text is invalid: Apply must not claim success.
     */
    fun parseNode(
        intervalRaw: String,
        tapRaw: String?,
        clicksRaw: String?,
        previousTap: Long,
        previousClicks: Int
    ): NodeEdit? {
        val intervalText = NumberText.normalize(intervalRaw)
        if (intervalText.isBlank()) return null
        val interval = intervalText.toLongOrNull()?.coerceAtLeast(0L) ?: return null
        val tap = if (tapRaw == null) {
            previousTap.coerceAtLeast(1L)
        } else {
            parseDurationAtLeast1(tapRaw) ?: return null
        }
        val clicks = if (clicksRaw == null) {
            previousClicks.coerceAtLeast(1)
        } else {
            val text = NumberText.normalize(clicksRaw)
            if (text.isBlank()) return null
            val n = text.toIntOrNull() ?: return null
            RepeatCount.resolve(n)
        }
        return NodeEdit(interval, tap, clicks)
    }

    fun parseCycles(raw: String): Int? {
        val text = NumberText.normalize(raw)
        if (text.isBlank()) return -1
        val n = text.toIntOrNull() ?: return null
        return if (n <= 0) -1 else n
    }

    fun parseStop(raw: String): Long? {
        val text = NumberText.normalize(raw)
        if (text.isBlank()) return 0L
        val n = text.toLongOrNull() ?: return null
        return n.coerceAtLeast(0L)
    }

    fun parseDurationAtLeast1(raw: String): Long? {
        val text = NumberText.normalize(raw)
        if (text.isBlank()) return null
        val n = text.toLongOrNull() ?: return null
        return n.coerceAtLeast(1L)
    }

    fun parseSwipe(raw: String): Long? {
        val text = NumberText.normalize(raw)
        if (text.isBlank()) return null
        val n = text.toLongOrNull() ?: return null
        return n.coerceIn(1L, 60_000L)
    }
}
