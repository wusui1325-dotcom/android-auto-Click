package com.wusui.androidautoclick.engine

/**
 * Whether the current point may be injected while a target app is set.
 *
 * No target always injects, which is the run behavior without this gate.
 * A missing sample ([ForegroundSnapshot.Pending]) or a different package holds
 * the point index and injects nothing. [WAIT_MS] is the fastest the engine may
 * poll again — never a tight loop.
 *
 * If this click method cannot see a foreground package
 * ([ForegroundSnapshot.Unknown]), inject as usual and announce that once.
 */
object TargetWait {
    const val WAIT_MS = 1_000L

    enum class Permission { ALLOW, WAIT, UNVERIFIED }

    sealed class Plan {
        data class Inject(val nextIndex: Int, val announceUnverified: Boolean) : Plan()
        data class Wait(val index: Int) : Plan()
        data class Stopped(val index: Int) : Plan()
    }

    fun permission(targetPackage: String?, snapshot: ForegroundSnapshot): Permission {
        if (targetPackage.isNullOrBlank()) return Permission.ALLOW
        return when (snapshot) {
            ForegroundSnapshot.Pending -> Permission.WAIT
            ForegroundSnapshot.Unknown -> Permission.UNVERIFIED
            is ForegroundSnapshot.Visible ->
                if (snapshot.packageName == targetPackage) Permission.ALLOW else Permission.WAIT
        }
    }

    fun plan(
        running: Boolean,
        playIndex: Int,
        targetPackage: String?,
        snapshot: ForegroundSnapshot,
        unverifiedAlreadySaid: Boolean
    ): Plan {
        if (!running) return Plan.Stopped(playIndex)
        return when (permission(targetPackage, snapshot)) {
            Permission.WAIT -> Plan.Wait(playIndex)
            Permission.ALLOW -> Plan.Inject(nextIndex = playIndex + 1, announceUnverified = false)
            Permission.UNVERIFIED -> Plan.Inject(
                nextIndex = playIndex + 1,
                announceUnverified = !unverifiedAlreadySaid
            )
        }
    }
}

/** What the active click method can see of the resumed foreground app. */
sealed class ForegroundSnapshot {
    /** Query is in flight; do not inject yet. */
    data object Pending : ForegroundSnapshot()

    /** This click method cannot see a foreground package. Do not block the run. */
    data object Unknown : ForegroundSnapshot()

    data class Visible(val packageName: String) : ForegroundSnapshot()
}
