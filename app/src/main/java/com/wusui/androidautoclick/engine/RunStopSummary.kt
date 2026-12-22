package com.wusui.androidautoclick.engine

/**
 * Why a playback run ended. [UNKNOWN] is used when the engine cannot name a
 * cause; callers must not invent one.
 */
enum class StopReason {
    USER,
    LIST_FINISHED,
    STOP_AFTER,
    REPEAT_FINISHED,
    UNKNOWN;

    companion object {
        /**
         * After the last action of a finite run: one cycle means the list
         * finished; more than one means the repeat count finished.
         */
        fun whenCyclesComplete(cycleCount: Int): StopReason = when {
            cycleCount == 1 -> LIST_FINISHED
            cycleCount > 1 -> REPEAT_FINISHED
            else -> UNKNOWN
        }
    }
}

data class RunStopSummary(
    val injectedClicks: Int,
    val reason: StopReason
)

data class RunStopLabels(
    val user: String,
    val listFinished: String,
    val stopAfter: String,
    val repeatFinished: String,
    /** Pattern with click count (%1$d) and reason (%2$s). */
    val withReason: String,
    /** Pattern with click count (%1$d) when the cause is unknown. */
    val withoutReason: String
)

object RunStopSummaryFormatter {
    fun format(summary: RunStopSummary, labels: RunStopLabels): String {
        val clicks = summary.injectedClicks.coerceAtLeast(0)
        val reasonText = when (summary.reason) {
            StopReason.USER -> labels.user
            StopReason.LIST_FINISHED -> labels.listFinished
            StopReason.STOP_AFTER -> labels.stopAfter
            StopReason.REPEAT_FINISHED -> labels.repeatFinished
            StopReason.UNKNOWN -> null
        }
        return if (reasonText.isNullOrBlank()) {
            String.format(labels.withoutReason, clicks)
        } else {
            String.format(labels.withReason, clicks, reasonText)
        }
    }
}
