package com.wusui.androidautoclick.content

import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode

/** Points currently on the working session, before a load replaces them. */
data class LiveSession(
    val type: SessionType,
    val nodes: List<TouchNode>,
    val params: GlobalParams,
    val activeName: String
)

/** Work that would disappear if the working points are replaced. */
sealed class UnsavedWork {
    data object None : UnsavedWork()
    data class NewPoints(val count: Int) : UnsavedWork()
    data class Edits(val savedName: String, val count: Int) : UnsavedWork()
}

fun unsavedWork(live: LiveSession, saved: Scheme?): UnsavedWork {
    if (live.nodes.isEmpty()) return UnsavedWork.None
    val matching = saved?.takeIf { live.activeName.isNotBlank() && it.name == live.activeName }
    if (matching == null) return UnsavedWork.NewPoints(live.nodes.size)
    if (matchesSaved(live, matching)) return UnsavedWork.None
    return UnsavedWork.Edits(matching.name, live.nodes.size)
}

fun mustConfirmReplace(work: UnsavedWork, replacesLive: Boolean): Boolean =
    replacesLive && work !is UnsavedWork.None

fun applyReplacesLive(plan: SessionPlans.ApplyPlan): Boolean = when (plan) {
    SessionPlans.ApplyPlan.UPDATE_LIVE, SessionPlans.ApplyPlan.START_SERVICE -> true
    else -> false
}

fun loadReplacesLive(plan: SessionPlans.LoadPlan): Boolean =
    plan != SessionPlans.LoadPlan.BLOCKED

fun matchesSaved(live: LiveSession, saved: Scheme): Boolean {
    if (live.type != saved.type || live.params != saved.params) return false
    return sameNodes(live.nodes, saved.nodes)
}

private fun sameNodes(live: List<TouchNode>, saved: List<TouchNode>): Boolean {
    if (live.size != saved.size) return false
    val left = live.sortedBy { it.order }
    val right = saved.sortedBy { it.order }
    return left.zip(right).all { (a, b) ->
        a.order == b.order &&
            a.x == b.x &&
            a.y == b.y &&
            a.intervalToNextMs == b.intervalToNextMs &&
            a.clickCount == b.clickCount &&
            a.tapDurationMs == b.tapDurationMs &&
            a.kind == b.kind &&
            a.groupId == b.groupId
    }
}
