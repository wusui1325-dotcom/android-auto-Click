package com.wusui.androidautoclick.engine

/**
 * Reorders play sequence by swapping a point (or its drag group) with the
 * previous or next play unit. Coordinates and other node fields stay put;
 * only [TouchNode.order] changes. Drag start/end pairs move together.
 */
object NodeReorder {

    fun moveUp(
        nodes: List<TouchNode>,
        id: String,
        runActive: Boolean = false
    ): List<TouchNode> = move(nodes, id, delta = -1, runActive = runActive)

    fun moveDown(
        nodes: List<TouchNode>,
        id: String,
        runActive: Boolean = false
    ): List<TouchNode> = move(nodes, id, delta = 1, runActive = runActive)

    private fun move(
        nodes: List<TouchNode>,
        id: String,
        delta: Int,
        runActive: Boolean
    ): List<TouchNode> {
        if (runActive) return nodes
        val ordered = nodes.sortedBy { it.order }
        val units = playUnits(ordered).toMutableList()
        val index = units.indexOfFirst { unit -> unit.any { it.id == id } }
        if (index < 0) return nodes
        val dest = index + delta
        if (dest !in units.indices) return nodes
        val current = units[index]
        units[index] = units[dest]
        units[dest] = current
        return units.flatten().mapIndexed { i, node -> node.copy(order = i + 1) }
    }

    /**
     * Play units in order: a click is one unit; a drag group is one unit
     * containing every node that shares [TouchNode.groupId], start before end.
     */
    internal fun playUnits(ordered: List<TouchNode>): List<List<TouchNode>> {
        val units = mutableListOf<List<TouchNode>>()
        val seenGroups = mutableSetOf<String>()
        for (node in ordered) {
            val gid = node.groupId
            if (gid != null) {
                if (!seenGroups.add(gid)) continue
                val group = ordered.filter { it.groupId == gid }
                    .sortedWith(compareBy({ dragKindRank(it.kind) }, { it.order }))
                units += group
            } else {
                units += listOf(node)
            }
        }
        return units
    }

    private fun dragKindRank(kind: NodeKind): Int = when (kind) {
        NodeKind.DRAG_START -> 0
        NodeKind.DRAG_END -> 1
        NodeKind.CLICK -> 2
    }
}
