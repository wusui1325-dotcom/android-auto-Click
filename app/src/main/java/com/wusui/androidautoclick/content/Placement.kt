package com.wusui.androidautoclick.content

import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.TouchNode

/** Where a saved point sits on the current screen. Pixels are not remapped. */
object Placement {

    enum class Band { OFF_LOW, LOW, MID, HIGH, OFF_HIGH }

    enum class Role { TAP, DRAG_START, DRAG_END }

    data class NodeFacts(
        val order: Int,
        val horizontal: Band,
        val vertical: Band,
        val role: Role,
        val clicks: Int,
        val waitMs: Long
    )

    fun band(position: Float, span: Int): Band {
        if (span <= 0) return Band.MID
        if (position < 0f) return Band.OFF_LOW
        if (position >= span) return Band.OFF_HIGH
        val ratio = position / span.toFloat()
        return when {
            ratio < 0.34f -> Band.LOW
            ratio > 0.66f -> Band.HIGH
            else -> Band.MID
        }
    }

    fun describe(node: TouchNode, width: Int, height: Int): NodeFacts {
        val role = when (node.kind) {
            NodeKind.DRAG_START -> Role.DRAG_START
            NodeKind.DRAG_END -> Role.DRAG_END
            NodeKind.CLICK -> Role.TAP
        }
        return NodeFacts(
            order = node.order,
            horizontal = band(node.x, width),
            vertical = band(node.y, height),
            role = role,
            clicks = node.clickCount.coerceAtLeast(1),
            waitMs = node.intervalToNextMs.coerceAtLeast(0L)
        )
    }

    /** -1 when the screen size is unknown, so the UI does not pretend every point is outside. */
    fun outsideCount(nodes: List<TouchNode>, width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return -1
        return nodes.count { node ->
            node.x < 0f || node.y < 0f || node.x >= width || node.y >= height
        }
    }

    fun listed(nodes: List<TouchNode>, limit: Int = 30): Pair<List<TouchNode>, Int> {
        if (nodes.size <= limit) return nodes to 0
        return nodes.take(limit) to (nodes.size - limit)
    }
}
