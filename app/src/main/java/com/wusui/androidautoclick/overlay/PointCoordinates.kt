package com.wusui.androidautoclick.overlay

import com.wusui.androidautoclick.engine.TouchNode

/**
 * Typed x/y edits for a stored touch point.
 *
 * Coordinates are screen pixels. Integers are accepted even when they fall
 * outside the current display so a point can be typed back on-screen.
 * Empty, non-numeric, and fractional text is rejected; values are never clamped.
 */
object PointCoordinates {

    private val INTEGER = Regex("^[+-]?\\d+$")

    /**
     * Parse a typed coordinate. Returns null when [raw] is empty, not an
     * integer, fractional, or outside [Int] range.
     */
    fun parseTypedInteger(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty() || !INTEGER.matches(text)) return null
        return text.toIntOrNull()
    }

    /** Prefill text for a stored coordinate. Whole numbers show without a decimal. */
    fun formatStored(value: Float): String {
        if (!value.isFinite()) return value.toString()
        val asInt = value.toInt()
        if (value == asInt.toFloat()) return asInt.toString()
        val asLong = value.toLong()
        if (value == asLong.toFloat()) return asLong.toString()
        return value.toString()
    }

    /**
     * Write [x] and [y] onto the node with [id]. Other nodes and other fields
     * on the target stay unchanged. Unknown [id] leaves the list as-is.
     */
    fun applyToNode(nodes: List<TouchNode>, id: String, x: Int, y: Int): List<TouchNode> =
        nodes.map { node ->
            if (node.id == id) node.copy(x = x.toFloat(), y = y.toFloat()) else node
        }

    /**
     * Apply typed x/y to [id] only when both values parse as integers.
     * Invalid input returns [nodes] unchanged.
     */
    fun applyTyped(
        nodes: List<TouchNode>,
        id: String,
        xRaw: String,
        yRaw: String
    ): List<TouchNode> {
        val x = parseTypedInteger(xRaw) ?: return nodes
        val y = parseTypedInteger(yRaw) ?: return nodes
        return applyToNode(nodes, id, x, y)
    }
}
