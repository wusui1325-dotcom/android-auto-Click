package com.wusui.androidautoclick.engine

import java.util.UUID

enum class SessionType {
    SINGLE, MULTI, RECORD;

    fun labelRes(): Int = when (this) {
        SINGLE -> com.wusui.androidautoclick.R.string.session_single
        MULTI -> com.wusui.androidautoclick.R.string.session_multi
        RECORD -> com.wusui.androidautoclick.R.string.session_record
    }

    /** Localized label using persisted app language. */
    fun label(): String {
        val ctx = com.wusui.androidautoclick.data.AppStore.appContext
            ?: return when (this) {
                SINGLE -> "單點"
                MULTI -> "多點"
                RECORD -> "錄製"
            }
        return com.wusui.androidautoclick.i18n.LocaleHelper.str(ctx, labelRes())
    }
}

enum class ClickBackend { ACCESSIBILITY, ROOT }

enum class NodeKind { CLICK, DRAG_START, DRAG_END }

/**
 * Ordered touch / drag endpoint. [order] is 1-based display & cycle order.
 * For drag pairs, [groupId] links START+END; END is skipped in playback.
 */
data class TouchNode(
    val id: String = UUID.randomUUID().toString(),
    val order: Int,
    val x: Float,
    val y: Float,
    /** Gap after finishing this node's action(s), before the next order. */
    val intervalToNextMs: Long = 200L,
    /** How many taps at this point each cycle (CLICK only). */
    val clickCount: Int = 1,
    /** Press duration per tap at this point (ms, ≥1). */
    val tapDurationMs: Long = 16L,
    val kind: NodeKind = NodeKind.CLICK,
    val groupId: String? = null
)

/** Optional app that must be the resumed foreground app before clicks inject. */
data class TargetApp(
    val packageName: String,
    val label: String
)

data class GlobalParams(
    /** Number of full cycles; -1 = infinite. */
    val cycleCount: Int = -1,
    /** Stop after this many ms from start; 0 = no time limit. */
    val stopAfterMs: Long = 0L,
    /** Small random offset on each tap (anti-detect). */
    val jitter: Boolean = false,
    /** Press duration per tap (ms). Floor 1; system serial — cannot overlap. Default ~1 frame. */
    val tapDurationMs: Long = 16L,
    val swipeDurationMs: Long = 280L,
    /**
     * Seconds before the first gesture, so the user can open the target app.
     * Default 0 starts immediately. 3 and 5 are opt-in.
     */
    val startCountdownSec: Int = StartCountdown.DEFAULT_SEC
) {
    fun sanitized(): GlobalParams = copy(
        tapDurationMs = tapDurationMs.coerceAtLeast(1L),
        swipeDurationMs = swipeDurationMs.coerceIn(1L, 60_000L),
        stopAfterMs = stopAfterMs.coerceAtLeast(0L),
        cycleCount = if (cycleCount < -1) -1 else cycleCount,
        startCountdownSec = StartCountdown.normalize(startCountdownSec)
    )
}

data class Scheme(
    val name: String,
    val type: SessionType,
    val nodes: List<TouchNode>,
    val params: GlobalParams = GlobalParams(),
    /** Screen the coordinates were saved on. 0 = unknown (older schemes). */
    val frameW: Int = 0,
    val frameH: Int = 0,
    /** Short reminder shown in the library. Empty when the user has not written one. */
    val note: String = "",
    /** Wall-clock millis of the last load or save. 0 means it has not been used. */
    val lastUsedAt: Long = 0L
)

data class EngineStatus(
    val running: Boolean = false,
    val paused: Boolean = false,
    val recording: Boolean = false,
    val totalActions: Int = 0,
    val currentOrder: Int = 0,
    val cycleIndex: Int = 0,
    val lastError: String = "",
    val message: String = "",
    /** True during the pre-run countdown. No gesture has been injected yet. */
    val countingDown: Boolean = false,
    val countdownSec: Int = 0,
    /** 1-based marker order of the point that will run next. 0 when unknown. */
    val nextOrder: Int = 0,
    /** Play-list points still to run this cycle, including [nextOrder]. */
    val remainingPoints: Int = 0,
    /** Short line on the control bar. Empty keeps the bar as it is today. */
    val banner: String = ""
) {
    val active: Boolean get() = running
}
