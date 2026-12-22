package com.wusui.androidautoclick.content

import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode
import java.util.UUID

/**
 * Ready-made point layouts. Fractions are resolved against the screen the user
 * is looking at now. Saved schemes stay in pixels and are not rotated later.
 */
object StarterRecipes {

    enum class Id(val key: String) {
        CENTER_REPEAT("center_repeat"),
        TWO_BUTTONS("two_buttons"),
        SCROLL_UP("scroll_up"),
        TRIPLE_TAP("triple_tap"),
        BURST("burst"),
        CAREFUL("careful"),
        LIST_SETTLE("list_settle"),
        CHECK_IN("check_in");

        companion object {
            fun fromKey(key: String): Id? = entries.firstOrNull { it.key == key }
        }
    }

    data class Draft(
        val id: Id,
        val type: SessionType,
        val nodes: List<TouchNode>,
        val params: GlobalParams
    )

    fun materialize(id: Id, width: Int, height: Int): Draft? {
        if (width < 100 || height < 100) return null
        val margin = 24f
        fun at(xFraction: Float, yFraction: Float): Pair<Float, Float> {
            val x = (width * xFraction).coerceIn(margin, width - 1f - margin)
            val y = (height * yFraction).coerceIn(margin, height - 1f - margin)
            return x to y
        }
        fun click(order: Int, x: Float, y: Float, wait: Long, taps: Int = 1, press: Long = 16L) = TouchNode(
            order = order,
            x = x,
            y = y,
            intervalToNextMs = wait,
            clickCount = taps,
            tapDurationMs = press.coerceAtLeast(1L)
        )
        return when (id) {
            Id.CENTER_REPEAT -> {
                val (x, y) = at(0.5f, 0.5f)
                Draft(
                    id = id,
                    type = SessionType.SINGLE,
                    nodes = listOf(click(1, x, y, wait = 120)),
                    params = limits(cycles = 40, stopMs = PlaybackCaps.SEC_30)
                )
            }
            Id.TWO_BUTTONS -> {
                val (x1, y1) = at(0.32f, 0.62f)
                val (x2, y2) = at(0.68f, 0.62f)
                Draft(
                    id = id,
                    type = SessionType.MULTI,
                    nodes = listOf(
                        click(1, x1, y1, wait = 350),
                        click(2, x2, y2, wait = 350)
                    ),
                    params = limits(cycles = 24, stopMs = PlaybackCaps.MIN_2)
                )
            }
            Id.SCROLL_UP -> {
                val (x1, y1) = at(0.5f, 0.72f)
                val (x2, y2) = at(0.5f, 0.40f)
                val group = UUID.randomUUID().toString()
                Draft(
                    id = id,
                    type = SessionType.MULTI,
                    nodes = listOf(
                        TouchNode(
                            order = 1, x = x1, y = y1, intervalToNextMs = 400,
                            kind = NodeKind.DRAG_START, groupId = group, tapDurationMs = 16L
                        ),
                        TouchNode(
                            order = 2, x = x2, y = y2, intervalToNextMs = 400,
                            kind = NodeKind.DRAG_END, groupId = group, tapDurationMs = 16L
                        )
                    ),
                    params = limits(cycles = 12, stopMs = 45_000L).copy(swipeDurationMs = 320L)
                )
            }
            Id.TRIPLE_TAP -> {
                val (x, y) = at(0.5f, 0.70f)
                Draft(
                    id = id,
                    type = SessionType.MULTI,
                    nodes = listOf(
                        click(1, x, y, wait = 180),
                        click(2, x, y, wait = 180),
                        click(3, x, y, wait = 800)
                    ),
                    params = limits(cycles = 15, stopMs = 40_000L)
                )
            }
            Id.BURST -> {
                val (x, y) = at(0.5f, 0.58f)
                Draft(
                    id = id,
                    type = SessionType.SINGLE,
                    nodes = listOf(click(1, x, y, wait = 40, press = 8)),
                    params = limits(cycles = 25, stopMs = 15_000L)
                )
            }
            Id.CAREFUL -> {
                val (x, y) = at(0.5f, 0.50f)
                Draft(
                    id = id,
                    type = SessionType.SINGLE,
                    nodes = listOf(click(1, x, y, wait = 800, press = 120)),
                    params = limits(cycles = 10, stopMs = 45_000L)
                )
            }
            Id.LIST_SETTLE -> {
                val (x1, y1) = at(0.5f, 0.78f)
                val (x2, y2) = at(0.5f, 0.32f)
                val group = UUID.randomUUID().toString()
                Draft(
                    id = id,
                    type = SessionType.MULTI,
                    nodes = listOf(
                        TouchNode(
                            order = 1, x = x1, y = y1, intervalToNextMs = 900,
                            kind = NodeKind.DRAG_START, groupId = group, tapDurationMs = 16L
                        ),
                        TouchNode(
                            order = 2, x = x2, y = y2, intervalToNextMs = 900,
                            kind = NodeKind.DRAG_END, groupId = group, tapDurationMs = 16L
                        )
                    ),
                    params = limits(cycles = 8, stopMs = 40_000L).copy(swipeDurationMs = 480L)
                )
            }
            Id.CHECK_IN -> {
                val (x, y) = at(0.5f, 0.78f)
                Draft(
                    id = id,
                    type = SessionType.MULTI,
                    nodes = listOf(
                        click(1, x, y, wait = 1100, press = 40),
                        click(2, x, y, wait = 700, press = 40)
                    ),
                    params = limits(cycles = 5, stopMs = 25_000L)
                )
            }
        }
    }

    private fun limits(cycles: Int, stopMs: Long) = GlobalParams(
        cycleCount = cycles,
        stopAfterMs = stopMs,
        jitter = false,
        tapDurationMs = 16L,
        swipeDurationMs = 280L
    )
}
