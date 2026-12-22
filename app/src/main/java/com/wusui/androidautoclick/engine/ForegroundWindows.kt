package com.wusui.androidautoclick.engine

/**
 * Pick a foreground package from accessibility application windows, top-most first.
 *
 * The control bar is our own package and is not the resumed activity, so it is
 * skipped when another application window is visible. If the only window we can
 * see is our own, the resumed app is not visible to this method (return null)
 * and the run must not wait forever.
 */
object ForegroundWindows {
    fun pick(applicationPackagesTopFirst: List<String>, ownPackage: String): String? {
        val cleaned = applicationPackagesTopFirst.map { it.trim() }.filter { it.isNotEmpty() }
        return cleaned.firstOrNull { it != ownPackage }
    }
}
