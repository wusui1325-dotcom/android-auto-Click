package com.wusui.androidautoclick.data

import com.wusui.androidautoclick.engine.TouchNode

/**
 * Single-level undo of the most recently added point (or drag group).
 * Restores the node list to the snapshot taken immediately before that add.
 * A second undo does nothing until another add is recorded.
 */
class LastAddedPointUndo {

    private var snapshotBeforeAdd: List<TouchNode>? = null

    val canUndo: Boolean get() = snapshotBeforeAdd != null

    fun rememberBeforeAdd(nodes: List<TouchNode>) {
        snapshotBeforeAdd = nodes.map { it.copy() }
    }

    fun clear() {
        snapshotBeforeAdd = null
    }

    /**
     * @return the restored list, or null when undo did nothing
     * (empty history, or a run is active).
     */
    fun undo(runActive: Boolean): List<TouchNode>? {
        if (runActive) return null
        val snap = snapshotBeforeAdd ?: return null
        snapshotBeforeAdd = null
        return snap.map { it.copy() }
    }
}
