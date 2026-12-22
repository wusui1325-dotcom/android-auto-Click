package com.wusui.androidautoclick.engine

/**
 * Rhythms people actually set up in an auto-clicker.
 * Applying one writes global press / swipe timing and, when points exist,
 * each point's gap and press. Coordinates are left where the user put them.
 */
object ClickPresets {

    data class Preset(
        val id: String,
        val tapDurationMs: Long,
        val swipeDurationMs: Long,
        val intervalMs: Long,
        val jitter: Boolean,
        /** -1 = run until stopped. */
        val cycleCount: Int
    )

    val burst = Preset(
        id = "burst",
        tapDurationMs = 16L,
        swipeDurationMs = 280L,
        intervalMs = 30L,
        jitter = false,
        cycleCount = -1
    )

    /** One careful pass. For buttons that need the screen to catch up. */
    val signin = Preset(
        id = "signin",
        tapDurationMs = 80L,
        swipeDurationMs = 280L,
        intervalMs = 450L,
        jitter = false,
        cycleCount = 1
    )

    val page = Preset(
        id = "page",
        tapDurationMs = 16L,
        swipeDurationMs = 380L,
        intervalMs = 700L,
        jitter = false,
        cycleCount = -1
    )

    val human = Preset(
        id = "human",
        tapDurationMs = 36L,
        swipeDurationMs = 320L,
        intervalMs = 120L,
        jitter = true,
        cycleCount = -1
    )

    val all = listOf(burst, signin, page, human)

    fun applyParams(params: GlobalParams, preset: Preset): GlobalParams = params.copy(
        tapDurationMs = preset.tapDurationMs.coerceAtLeast(1L),
        swipeDurationMs = preset.swipeDurationMs.coerceIn(1L, 60_000L),
        jitter = preset.jitter,
        cycleCount = preset.cycleCount
    )

    fun applyNode(node: TouchNode, preset: Preset): TouchNode {
        val tap = if (node.kind == NodeKind.CLICK) preset.tapDurationMs.coerceAtLeast(1L) else node.tapDurationMs
        return node.copy(
            intervalToNextMs = preset.intervalMs.coerceAtLeast(0L),
            tapDurationMs = tap
        )
    }
}
