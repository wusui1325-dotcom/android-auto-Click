package com.wusui.androidautoclick.content

/**
 * What the home screen should do when the user applies a starter, loads a
 * scheme, or presses Start. Kept separate from Compose so the branches are tested.
 */
object SessionPlans {

    enum class Gate {
        READY,
        NEED_OVERLAY,
        NEED_ACCESSIBILITY,
        NEED_ROOT,
        PLAYING,
        RECORDING
    }

    enum class ApplyPlan {
        /** Write the scheme and leave the live points alone. */
        SAVE_ONLY,
        /** Permissions are missing. The scheme is kept; playback is not started. */
        SAVE_AND_WAIT,
        /** Control bar is already up. Replace its points. */
        UPDATE_LIVE,
        /** Open the control bar with these points. */
        START_SERVICE,
        /** A run or a recording is in progress. Change nothing. */
        BLOCKED
    }

    enum class LoadPlan {
        BLOCKED,
        STAGE_ONLY,
        STAGE_AND_SHOW,
        STAGE_AND_START
    }

    enum class StartChoice {
        PICK_TYPE,
        RESUME_STAGED
    }

    data class Apply(val plan: ApplyPlan, val gate: Gate)

    fun gate(
        playing: Boolean,
        recording: Boolean,
        overlayGranted: Boolean,
        rootMode: Boolean,
        accessibilityOn: Boolean,
        rootAuthorized: Boolean
    ): Gate {
        if (playing) return Gate.PLAYING
        if (recording) return Gate.RECORDING
        if (!overlayGranted) return Gate.NEED_OVERLAY
        if (rootMode) {
            if (!rootAuthorized) return Gate.NEED_ROOT
        } else if (!accessibilityOn) {
            return Gate.NEED_ACCESSIBILITY
        }
        return Gate.READY
    }

    fun decideApply(saveOnly: Boolean, gate: Gate, overlayRunning: Boolean): Apply {
        if (saveOnly) return Apply(ApplyPlan.SAVE_ONLY, gate)
        return when (gate) {
            Gate.PLAYING, Gate.RECORDING -> Apply(ApplyPlan.BLOCKED, gate)
            Gate.READY -> Apply(
                if (overlayRunning) ApplyPlan.UPDATE_LIVE else ApplyPlan.START_SERVICE,
                gate
            )
            else -> Apply(ApplyPlan.SAVE_AND_WAIT, gate)
        }
    }

    fun decideLoad(gate: Gate, overlayRunning: Boolean): LoadPlan = when (gate) {
        Gate.PLAYING, Gate.RECORDING -> LoadPlan.BLOCKED
        Gate.READY -> if (overlayRunning) LoadPlan.STAGE_AND_SHOW else LoadPlan.STAGE_AND_START
        else -> LoadPlan.STAGE_ONLY
    }

    fun startChoice(sessionOpen: Boolean, nodeCount: Int): StartChoice =
        if (sessionOpen && nodeCount > 0) StartChoice.RESUME_STAGED else StartChoice.PICK_TYPE
}

/** The one permission that is blocking playback, in the order the app already requires. */
enum class FixTarget { NONE, OVERLAY, ACCESSIBILITY, ROOT }

object PermissionGap {
    fun firstMissing(
        overlayGranted: Boolean,
        rootMode: Boolean,
        accessibilityOn: Boolean,
        rootAuthorized: Boolean
    ): FixTarget = when (
        SessionPlans.gate(
            playing = false,
            recording = false,
            overlayGranted = overlayGranted,
            rootMode = rootMode,
            accessibilityOn = accessibilityOn,
            rootAuthorized = rootAuthorized
        )
    ) {
        SessionPlans.Gate.NEED_OVERLAY -> FixTarget.OVERLAY
        SessionPlans.Gate.NEED_ACCESSIBILITY -> FixTarget.ACCESSIBILITY
        SessionPlans.Gate.NEED_ROOT -> FixTarget.ROOT
        else -> FixTarget.NONE
    }
}
