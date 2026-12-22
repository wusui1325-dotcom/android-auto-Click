package com.wusui.androidautoclick.overlay

import android.content.Context
import android.content.res.Configuration
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.WindowManager

/**
 * Current real display size in the same pixel space as
 * [android.view.View.getLocationOnScreen] and Accessibility [dispatchGesture].
 *
 * [Display.getRealSize] and the resource configuration do not update on the
 * same frame. On a Service, getRealSize can stay at the cold-start orientation
 * while configuration has already rotated, and window metrics can do the
 * opposite. [realSize] reconciles the two and only remembers a size once they
 * agree, so a portrait reading cannot keep winning after the phone is landscape.
 */
object ScreenMetrics {

    /**
     * Last size the display and the configuration agreed on.
     * A guessed size is not stored here: [OverlayGeometry.resolveScreenSize]
     * uses this to tell a stale cold-start reading from a real rotation.
     */
    private val agreeLock = Any()
    private var agreedW = 0
    private var agreedH = 0

    fun realSize(context: Context, configuration: Configuration? = null): Pair<Int, Int> {
        val live = liveDisplaySize(context)
        var config = configurationSize(context, configuration)
        if (config.first <= 1 || config.second <= 1) {
            config = windowMetricsSize(context)
        }
        return synchronized(agreeLock) {
            val resolved = OverlayGeometry.resolveScreenSize(
                live.first, live.second, config.first, config.second, agreedW, agreedH
            )
            if (OverlayGeometry.sameAspect(live.first, live.second, config.first, config.second)) {
                agreedW = resolved.first
                agreedH = resolved.second
            }
            resolved
        }
    }

    /**
     * Frame used to clamp a 1px point nudge. Same #4 reconciled size.
     */
    fun nudgeFrameSize(context: Context): Pair<Int, Int> = realSize(context)

    /**
     * Pixel frame the overlay uses for clamping. Same #4 [realSize]:
     * if [Display.getRealSize] disagrees with configuration, the
     * configuration frame wins.
     */
    fun clampFrame(context: Context): Pair<Int, Int> = realSize(context)

    /** Frame used when placing a duplicated point. Same #4 reconciled size. */
    fun frameForDuplicate(context: Context): Pair<Int, Int> = realSize(context)

    fun screenSize(context: Context): ScreenSize {
        val (w, h) = realSize(context)
        return ScreenSize(w, h)
    }

    /**
     * Frame used to decide whether a stored point is on-screen.
     * Same reconciled size as [realSize]: if [android.view.Display.getRealSize]
     * disagrees with configuration, the configuration frame wins.
     */
    fun currentFrame(context: Context, configuration: Configuration? = null): ScreenSize {
        val (w, h) = realSize(context, configuration)
        return ScreenSize(w, h)
    }

    /**
     * Frame for pulling one point back on screen. Same #4 reconciled size.
     */
    fun frameForPointPull(context: Context): ScreenSize = currentFrame(context)

    /** Natural (ROTATION_0) pixel size for a stable uinput / digitizer ABS range. */
    fun nativeSize(context: Context): Pair<Int, Int> {
        val (w, h) = realSize(context)
        return ScreenCoords.nativeSize(w, h, rotation(context))
    }

    /** Current [Display.getRotation], or [Surface.ROTATION_0] if unknown. */
    fun rotation(context: Context): Int {
        return try {
            displayOf(context)?.rotation ?: Surface.ROTATION_0
        } catch (_: Exception) {
            Surface.ROTATION_0
        }
    }

    /** Safe-area insets from the current [Display.cutout], or zeros if none. */
    fun cutoutInsets(context: Context): CutoutInsets {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return CutoutInsets()
        return try {
            val cutout = displayOf(context)?.cutout ?: return CutoutInsets()
            CutoutInsets(
                left = cutout.safeInsetLeft.coerceAtLeast(0),
                top = cutout.safeInsetTop.coerceAtLeast(0),
                right = cutout.safeInsetRight.coerceAtLeast(0),
                bottom = cutout.safeInsetBottom.coerceAtLeast(0)
            )
        } catch (_: Exception) {
            CutoutInsets()
        }
    }

    /**
     * Live default display, not a stale Application window configuration.
     * A visual context's [Context.getDisplay] is tried first; otherwise
     * [Display.DEFAULT_DISPLAY] from DisplayManager.
     */
    private fun displayOf(context: Context): Display? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.display?.let { return it }
            } catch (_: Exception) {
            }
        }
        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.getDisplay(Display.DEFAULT_DISPLAY)?.let { return it }
        } catch (_: Exception) {
        }
        return try {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        } catch (_: Exception) {
            null
        }
    }

    private fun liveDisplaySize(context: Context): Pair<Int, Int> {
        val display = displayOf(context) ?: return 0 to 0
        val point = Point()
        return try {
            @Suppress("DEPRECATION")
            display.getRealSize(point)
            point.x to point.y
        } catch (_: Exception) {
            0 to 0
        }
    }

    /**
     * Current configuration size in pixels. This updates inside
     * [android.app.Service.onConfigurationChanged] even when [Display.getRealSize]
     * is still the orientation the process started in.
     */
    private fun configurationSize(context: Context, configuration: Configuration?): Pair<Int, Int> {
        return try {
            val c = configuration ?: context.resources.configuration
            val wDp = c.screenWidthDp
            val hDp = c.screenHeightDp
            if (wDp <= 0 || hDp <= 0) return 0 to 0
            val density = context.resources.displayMetrics.density
            if (density <= 0f) return 0 to 0
            (wDp * density).toInt() to (hDp * density).toInt()
        } catch (_: Exception) {
            0 to 0
        }
    }

    /** Last-resort size from the context WindowManager / Resources. */
    private fun windowMetricsSize(context: Context): Pair<Int, Int> {
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val bounds = wm.currentWindowMetrics.bounds
                    if (bounds.width() > 0 && bounds.height() > 0) {
                        return bounds.width() to bounds.height()
                    }
                } catch (_: Exception) {
                }
                try {
                    val bounds = wm.maximumWindowMetrics.bounds
                    if (bounds.width() > 0 && bounds.height() > 0) {
                        return bounds.width() to bounds.height()
                    }
                } catch (_: Exception) {
                }
            }
            val dm = context.resources.displayMetrics
            return dm.widthPixels to dm.heightPixels
        } catch (_: Exception) {
            return 0 to 0
        }
    }
}
