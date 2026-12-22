package com.wusui.androidautoclick.overlay

/**
 * Whether the floating overlay should hold FLAG_KEEP_SCREEN_ON.
 *
 * The control bar stays on screen while the user is idle (placing points,
 * editing a scheme). The screen should time out in that state. Only an
 * active click run keeps the display awake, so the target app stays visible.
 * A failed start, a stop/cancel, and overlay removal all leave the flag off.
 *
 * [KEEP_SCREEN_ON_BIT] matches
 * [android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON]. Callers that
 * already have the platform constant should pass it through.
 */
object ScreenAwake {
    const val KEEP_SCREEN_ON_BIT: Int = 0x00000080

    fun shouldKeepScreenOn(runActive: Boolean): Boolean = runActive

    /** Flag on only when [started] is true. A failed start leaves it off. */
    fun afterStart(flags: Int, started: Boolean, keepScreenOnBit: Int = KEEP_SCREEN_ON_BIT): Int =
        apply(flags, runActive = started, keepScreenOnBit)

    /** Flag off when a run stops or is cancelled. */
    fun afterStop(flags: Int, keepScreenOnBit: Int = KEEP_SCREEN_ON_BIT): Int =
        apply(flags, runActive = false, keepScreenOnBit)

    /** Flag off when the overlay window is removed, including mid-run. */
    fun afterOverlayRemoved(flags: Int, keepScreenOnBit: Int = KEEP_SCREEN_ON_BIT): Int =
        apply(flags, runActive = false, keepScreenOnBit)

    fun apply(flags: Int, runActive: Boolean, keepScreenOnBit: Int = KEEP_SCREEN_ON_BIT): Int =
        if (shouldKeepScreenOn(runActive)) flags or keepScreenOnBit
        else flags and keepScreenOnBit.inv()
}
