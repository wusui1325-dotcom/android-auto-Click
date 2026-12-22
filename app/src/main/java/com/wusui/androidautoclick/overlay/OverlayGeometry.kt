package com.wusui.androidautoclick.overlay

/**
 * Pure layout math for the floating control bar, markers, and popups.
 * LayoutParams (x, y) plus a layout-to-screen offset equals on-screen
 * (getLocationOnScreen / dispatchGesture) coordinates.
 *
 * Stored scheme/node coordinates stay in screen pixels and are never
 * rotation-matrix remapped; only the control bar is clamped on-screen
 * (and into the display cutout safe area when insets are provided).
 */
data class ScreenSize(val width: Int, val height: Int) {
    fun containsPoint(x: Float, y: Float): Boolean =
        width > 0 && height > 0 && x >= 0f && y >= 0f && x < width && y < height
}

data class LayoutOffset(val x: Int = 0, val y: Int = 0)

data class PanelLayout(val x: Int, val y: Int, val width: Int, val maxHeight: Int)

/** Screen-pixel rect. [right] and [bottom] are exclusive. */
data class BarRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Display cutout / safe-area insets in screen pixels (all >= 0). */
data class CutoutInsets(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
)

/**
 * Screen the current touch-point coordinates were written in.
 * [MIXED] means some points were edited after a rotation, so a single
 * scale would move points the user already placed by hand.
 */
data class PointFrame(val width: Int, val height: Int) {
    val known: Boolean get() = width > 1 && height > 1
    val mixed: Boolean get() = width < 0 || height < 0

    companion object {
        val UNKNOWN = PointFrame(0, 0)
        val MIXED = PointFrame(-1, -1)
    }
}

data class PointRef(
    val id: String,
    val order: Int,
    val x: Float,
    val y: Float
)

enum class OffscreenEdge { LEFT, TOP, RIGHT, BOTTOM }

data class OffscreenMark(
    val id: String,
    val order: Int,
    val x: Float,
    val y: Float,
    val edge: OffscreenEdge,
    val overflowPx: Int
)

object OverlayGeometry {

    /**
     * Prefer a live, rotation-aware display size over context window metrics.
     * Window metrics / Resources can stay in portrait on an Application context.
     */
    fun preferLiveSize(
        displayW: Int,
        displayH: Int,
        fallbackW: Int,
        fallbackH: Int
    ): Pair<Int, Int> {
        if (displayW > 0 && displayH > 0) return displayW to displayH
        if (fallbackW > 0 && fallbackH > 0) return fallbackW to fallbackH
        return 1 to 1
    }

    /** [android.content.res.Configuration.ORIENTATION_PORTRAIT] */
    const val ORIENTATION_PORTRAIT = 1
    /** [android.content.res.Configuration.ORIENTATION_LANDSCAPE] */
    const val ORIENTATION_LANDSCAPE = 2

    /**
     * Frame the overlay clamps against, in screen pixels.
     *
     * Prefer [displayW]×[displayH] ([android.view.Display.getRealSize]) when
     * that size agrees in orientation with [configOrientation]. If the display
     * size is stale after a rotation, use the configuration frame instead of
     * the leftover display pixels.
     */
    fun clampFrame(
        displayW: Int,
        displayH: Int,
        configW: Int,
        configH: Int,
        configOrientation: Int
    ): Pair<Int, Int> {
        val landscape = isLandscapeConfiguration(configOrientation, configW, configH)
        val displayValid = displayW > 0 && displayH > 0
        val configValid = configW > 0 && configH > 0
        if (displayValid && matchesOrientation(displayW, displayH, landscape)) {
            return displayW to displayH
        }
        if (configValid && matchesOrientation(configW, configH, landscape)) {
            return configW to configH
        }
        if (configValid) return orientSize(configW, configH, landscape)
        if (displayValid) return orientSize(displayW, displayH, landscape)
        return 1 to 1
    }

    private fun isLandscapeConfiguration(
        configOrientation: Int,
        configW: Int,
        configH: Int
    ): Boolean = when (configOrientation) {
        ORIENTATION_LANDSCAPE -> true
        ORIENTATION_PORTRAIT -> false
        else -> configW > 0 && configH > 0 && configW > configH
    }

    private fun matchesOrientation(w: Int, h: Int, landscape: Boolean): Boolean {
        if (w == h) return true
        return (w > h) == landscape
    }

    private fun orientSize(w: Int, h: Int, landscape: Boolean): Pair<Int, Int> {
        val a = w.coerceAtLeast(1)
        val b = h.coerceAtLeast(1)
        val short = minOf(a, b)
        val long = maxOf(a, b)
        return if (landscape) long to short else short to long
    }

    fun offsetFromLocation(
        locationX: Int,
        locationY: Int,
        paramsX: Int,
        paramsY: Int
    ): LayoutOffset = LayoutOffset(locationX - paramsX, locationY - paramsY)

    /** Marker / window center in screen pixels from overlay LayoutParams. */
    fun screenFromParams(
        paramsX: Int,
        paramsY: Int,
        halfSize: Float,
        offset: LayoutOffset
    ): Pair<Float, Float> =
        paramsX + halfSize + offset.x to paramsY + halfSize + offset.y

    /** Overlay LayoutParams top-left from a screen-space center. */
    fun paramsFromScreen(
        screenX: Float,
        screenY: Float,
        halfSize: Float,
        offset: LayoutOffset
    ): Pair<Int, Int> =
        (screenX - halfSize - offset.x).toInt() to (screenY - halfSize - offset.y).toInt()

    /**
     * Marker center in screen pixels from [View.getLocationOnScreen].
     * Prefer this when committing a drag: it does not depend on [LayoutOffset],
     * which may still be uncalibrated or may have changed mid-gesture.
     */
    fun screenFromLocation(
        locationX: Int,
        locationY: Int,
        halfSize: Float
    ): Pair<Float, Float> =
        locationX + halfSize to locationY + halfSize

    /** Finger movement past touch slop counts as a drag, not a tap. */
    fun exceededSlop(dx: Float, dy: Float, slop: Int): Boolean {
        val s = slop.coerceAtLeast(0).toFloat()
        return kotlin.math.abs(dx) > s || kotlin.math.abs(dy) > s
    }

    /**
     * Distance the finger must travel before a marker's new position is saved.
     * Visual follow may start at the usual touch slop, but a sloppy tap
     * that jittered past that slop still snaps back unless this threshold
     * is exceeded.
     *
     * Rule: the larger of 24dp and 2.5× [touchSlopPx].
     */
    fun markerCommitSlop(touchSlopPx: Int, density: Float): Int {
        val dp = density.coerceAtLeast(0.01f)
        val floor = (24f * dp).toInt().coerceAtLeast(1)
        val fromTouch = (touchSlopPx.coerceAtLeast(0) * 2.5f).toInt()
        return maxOf(floor, fromTouch)
    }

    /**
     * A [android.view.View.getLocationOnScreen] sample is safe to use as the
     * DOWN origin of a marker drag. Reject a zero-size view, or the classic
     * pre-layout (0, 0) frame when [paramsX]/[paramsY] are not near the origin.
     */
    fun isUsableLocationOnScreen(
        locationX: Int,
        locationY: Int,
        paramsX: Int,
        paramsY: Int,
        viewWidth: Int,
        viewHeight: Int,
        originSlackPx: Int = 16
    ): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
        val slack = originSlackPx.coerceAtLeast(0)
        if (locationX == 0 && locationY == 0) {
            if (kotlin.math.abs(paramsX) > slack || kotlin.math.abs(paramsY) > slack) return false
        }
        return true
    }

    /** Screen-space center at finger-up: DOWN location center plus raw finger delta. */
    fun committedScreenCenter(
        downLocationX: Int,
        downLocationY: Int,
        halfSize: Float,
        deltaX: Float,
        deltaY: Float
    ): Pair<Float, Float> {
        val (sx, sy) = screenFromLocation(downLocationX, downLocationY, halfSize)
        return sx + deltaX to sy + deltaY
    }

    /**
     * Whether a candidate marker coordinate is safe to persist after a drag.
     * Never accept a non-finite value, (0, 0), a point outside the screen,
     * or a start sample that is far from the already-stored position
     * (that would jump the point, often into a corner).
     */
    fun isPlausibleMarkerCommit(
        newX: Float,
        newY: Float,
        startX: Float,
        startY: Float,
        expectedX: Float,
        expectedY: Float,
        screenW: Int,
        screenH: Int
    ): Boolean {
        if (!newX.isFinite() || !newY.isFinite()) return false
        if (!startX.isFinite() || !startY.isFinite()) return false
        if (!expectedX.isFinite() || !expectedY.isFinite()) return false
        if (newX == 0f && newY == 0f) return false
        if (newX < 0f || newY < 0f) return false
        if (screenW > 0 && newX >= screenW) return false
        if (screenH > 0 && newY >= screenH) return false
        val jump = kotlin.math.hypot(
            (startX - expectedX).toDouble(),
            (startY - expectedY).toDouble()
        ).toFloat()
        val shortSide = when {
            screenW > 0 && screenH > 0 -> minOf(screenW, screenH).toFloat()
            screenW > 0 -> screenW.toFloat()
            screenH > 0 -> screenH.toFloat()
            else -> 0f
        }
        val slack = if (shortSide > 0f) {
            minOf(64f, shortSide / 8f).coerceAtLeast(16f)
        } else {
            64f
        }
        return jump <= slack
    }

    /**
     * Whether a getLocationOnScreen vs LayoutParams pair is a trustworthy
     * layout-to-screen offset. Reject a zero-size view, a (0, 0) location
     * while params are not near the origin, or an implied offset that is
     * implausible for a system overlay (larger than a generous inset cap,
     * or a location already off the current screen — typical of a stale
     * sample taken mid-rotation).
     */
    fun isPlausibleLayoutOffset(
        locationX: Int,
        locationY: Int,
        paramsX: Int,
        paramsY: Int,
        viewWidth: Int,
        viewHeight: Int,
        screenW: Int,
        screenH: Int,
        originSlackPx: Int = 16
    ): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0) return false
        if (!isUsableLocationOnScreen(
                locationX, locationY, paramsX, paramsY, viewWidth, viewHeight, originSlackPx
            )
        ) {
            return false
        }
        val ox = locationX - paramsX
        val oy = locationY - paramsY
        val shortSide = when {
            screenW > 0 && screenH > 0 -> minOf(screenW, screenH)
            screenW > 0 -> screenW
            screenH > 0 -> screenH
            else -> 0
        }
        val cap = maxOf(400, shortSide / 4).coerceAtLeast(400)
        if (ox < -64 || oy < -64) return false
        if (ox > cap || oy > cap) return false
        if (screenW > 0 && screenH > 0) {
            if (locationX < -viewWidth || locationY < -viewHeight) return false
            if (locationX > screenW || locationY > screenH) return false
        }
        return true
    }

    /**
     * Keep as much of a [barW] x [barH] window in the safe area as possible.
     * [centerX]/[centerY] and the result are in the same space as LayoutParams
     * (convert to/from screen with [offset]). [safeLeft]/[safeTop]/[safeRight]/
     * [safeBottom] are cutout insets in screen pixels. If the bar is larger than
     * the safe area, pin the origin to the safe-area start so the leading edge
     * stays tappable.
     */
    fun clampBarCenter(
        centerX: Float,
        centerY: Float,
        barW: Int,
        barH: Int,
        screenW: Int,
        screenH: Int,
        offset: LayoutOffset = LayoutOffset(),
        safeLeft: Int = 0,
        safeTop: Int = 0,
        safeRight: Int = 0,
        safeBottom: Int = 0
    ): Pair<Float, Float> {
        val w = barW.coerceAtLeast(1)
        val h = barH.coerceAtLeast(1)
        val visCx = centerX + offset.x
        val visCy = centerY + offset.y
        val left = safeLeft.coerceAtLeast(0).coerceAtMost(screenW.coerceAtLeast(0))
        val top = safeTop.coerceAtLeast(0).coerceAtMost(screenH.coerceAtLeast(0))
        val hiX = (screenW - safeRight.coerceAtLeast(0)).coerceAtLeast(left)
        val hiY = (screenH - safeBottom.coerceAtLeast(0)).coerceAtLeast(top)
        val originX = clampOrigin(visCx - w / 2f, w, left, hiX)
        val originY = clampOrigin(visCy - h / 2f, h, top, hiY)
        return (originX + w / 2f - offset.x) to (originY + h / 2f - offset.y)
    }

    /** Clamp [origin] so a window of [size] stays in `[0, screen)`. */
    fun clampOrigin(origin: Float, size: Int, screen: Int): Float =
        clampOrigin(origin, size, 0, screen)

    /**
     * Clamp [origin] so a window of [size] stays in `[lo, hi)`.
     * If the window is larger than the span, pin to [lo] so the start stays tappable.
     */
    fun clampOrigin(origin: Float, size: Int, lo: Int, hi: Int): Float {
        if (hi <= lo) return origin
        val available = hi - lo
        return if (size >= available) lo.toFloat() else origin.coerceIn(lo.toFloat(), (hi - size).toFloat())
    }

    fun countPointsOutside(points: Iterable<Pair<Float, Float>>, screen: ScreenSize): Int =
        points.count { !screen.containsPoint(it.first, it.second) }

    /** True when one size is landscape (w > h) and the other is portrait (h > w). */
    fun orientationsDisagree(widthA: Int, heightA: Int, widthB: Int, heightB: Int): Boolean {
        if (widthA <= 0 || heightA <= 0 || widthB <= 0 || heightB <= 0) return false
        val aLand = widthA > heightA
        val aPort = heightA > widthA
        val bLand = widthB > heightB
        val bPort = heightB > widthB
        return (aLand && bPort) || (aPort && bLand)
    }

    /**
     * Frame used when pulling a point back on screen.
     * [Display.getRealSize] is preferred when it agrees in orientation with
     * Configuration. If the two disagree, Configuration is the current frame
     * (getRealSize can stay portrait after a landscape rotate, or the reverse).
     */
    fun frameForPull(
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int
    ): ScreenSize {
        val realOk = realW > 0 && realH > 0
        val configOk = configW > 0 && configH > 0
        if (realOk && configOk && orientationsDisagree(realW, realH, configW, configH)) {
            return ScreenSize(configW, configH)
        }
        if (realOk) return ScreenSize(realW, realH)
        if (configOk) return ScreenSize(configW, configH)
        return ScreenSize(1, 1)
    }

    /**
     * Nearest pixel inside [screen]. A point already inside, including the
     * last inside pixel (`width - 1`, `height - 1`), is returned unchanged.
     */
    fun nearestInsidePixel(x: Float, y: Float, screen: ScreenSize): Pair<Float, Float> {
        if (screen.containsPoint(x, y)) return x to y
        if (screen.width <= 0 || screen.height <= 0) return x to y
        val maxX = (screen.width - 1).toFloat()
        val maxY = (screen.height - 1).toFloat()
        val nx = if (x.isFinite()) x.coerceIn(0f, maxX) else 0f
        val ny = if (y.isFinite()) y.coerceIn(0f, maxY) else 0f
        return nx to ny
    }

    /**
     * Move only [index] onto the current pull frame. Other points stay put.
     * An inside point is left unchanged.
     */
    fun pullOnePointOntoFrame(
        points: List<Pair<Float, Float>>,
        index: Int,
        realW: Int,
        realH: Int,
        configW: Int,
        configH: Int
    ): List<Pair<Float, Float>> {
        if (index !in points.indices) return points
        val frame = frameForPull(realW, realH, configW, configH)
        val (x, y) = points[index]
        val pulled = nearestInsidePixel(x, y, frame)
        if (pulled.first == x && pulled.second == y) return points
        return points.mapIndexed { i, p -> if (i == index) pulled else p }
    }

    /**
     * Frame to place the bar in when the user asks to find it.
     * [Display.getRealSize] can still report the portrait cold-start size after
     * the phone is already landscape. If that size is portrait and the
     * configuration is landscape, use the configuration frame instead.
     */
    fun recoveryScreenSize(
        displayW: Int,
        displayH: Int,
        configW: Int,
        configH: Int,
        configLandscape: Boolean
    ): Pair<Int, Int> {
        val displayPortrait = displayW > 0 && displayH > displayW
        if (displayPortrait && configLandscape) {
            if (configW > 0 && configH > 0 && configW >= configH) return configW to configH
            if (configW > 0 && configH > 0) return configH to configW
            return displayH to displayW
        }
        if (displayW > 0 && displayH > 0) return displayW to displayH
        if (configW > 0 && configH > 0) return configW to configH
        return 1 to 1
    }

    /**
     * One-shot bar rect: centered horizontally, top edge at [statusInsetTop],
     * and the whole [barW]×[barH] inside [recoveryScreenSize].
     */
    fun findBarRect(
        displayW: Int,
        displayH: Int,
        configW: Int,
        configH: Int,
        configLandscape: Boolean,
        barW: Int,
        barH: Int,
        statusInsetTop: Int
    ): BarRect {
        val (sw, sh) = recoveryScreenSize(displayW, displayH, configW, configH, configLandscape)
        val w = barW.coerceAtLeast(1)
        val h = barH.coerceAtLeast(1)
        val maxLeft = (sw - w).coerceAtLeast(0)
        val left = ((sw - w) / 2).coerceIn(0, maxLeft)
        val maxTop = (sh - h).coerceAtLeast(0)
        val top = statusInsetTop.coerceAtLeast(0).coerceAtMost(maxTop)
        return BarRect(left, top, left + w, top + h)
    }

    /**
     * Popup placement: ~82% width, preferred top at 22% of height, height capped
     * so the panel stays on-screen (caller puts content in a ScrollView).
     */
    fun panelLayout(
        screenW: Int,
        screenH: Int,
        widthFraction: Float = 0.82f,
        yFraction: Float = 0.22f,
        maxHeightFraction: Float = 0.70f,
        minMargin: Int = 8
    ): PanelLayout {
        val sw = screenW.coerceAtLeast(1)
        val sh = screenH.coerceAtLeast(1)
        val margin = minMargin.coerceAtLeast(0).coerceAtMost((sh / 4).coerceAtLeast(0))
        val maxWidth = (sw - 2 * margin).coerceAtLeast(1)
        val width = (sw * widthFraction).toInt().coerceIn(1, maxWidth)
        val x = ((sw - width) / 2).coerceAtLeast(0)
        val preferredMaxH = (sh * maxHeightFraction).toInt().coerceAtLeast(1)
        val available = (sh - 2 * margin).coerceAtLeast(1)
        val maxH = preferredMaxH.coerceAtMost(available)
        var y = (sh * yFraction).toInt()
        if (y < margin) y = margin
        if (y + maxH + margin > sh) {
            y = (sh - maxH - margin).coerceAtLeast(0)
        }
        return PanelLayout(x = x, y = y, width = width, maxHeight = maxH)
    }

    /**
     * True when both sizes are usable and share portrait-vs-landscape aspect.
     * A square matches only another square. Zero or negative sizes do not match.
     */
    fun sameAspect(w1: Int, h1: Int, w2: Int, h2: Int): Boolean {
        if (w1 <= 1 || h1 <= 1 || w2 <= 1 || h2 <= 1) return false
        if (w1 == h1 && w2 == h2) return true
        if (w1 == h1 || w2 == h2) return false
        return (w1 > h1) == (w2 > h2)
    }

    /** Same aspect and within a status-bar / nav-bar tolerance on both axes. */
    fun sameScreen(w1: Int, h1: Int, w2: Int, h2: Int): Boolean {
        if (!sameAspect(w1, h1, w2, h2)) return false
        return near(w1, w2) && near(h1, h2)
    }

    /**
     * Pick the pixel size of the screen the user is looking at.
     *
     * [Display.getRealSize] and the resource [android.content.res.Configuration]
     * update at different times. On a Service, getRealSize often stays at the
     * cold-start orientation while configuration already rotated — or the
     * display leads by a frame. [preferLiveSize] trusts any non-zero display
     * size, so a stale portrait reading (1080×2400) wins over a live landscape
     * configuration and every later clamp thinks the tall frame still exists.
     *
     * [previousW]/[previousH] is the last size both sources agreed on. It is
     * how a retry can tell "display already rotated" from "display still
     * sitting on the old frame". Callers must NOT store a synthesized size
     * back into previous until the two sources agree, or the next retry
     * treats the stale display as a new rotation and flips the fix back.
     */
    fun resolveScreenSize(
        displayW: Int,
        displayH: Int,
        configW: Int,
        configH: Int,
        previousW: Int,
        previousH: Int
    ): Pair<Int, Int> {
        val displayOk = displayW > 1 && displayH > 1
        val configOk = configW > 1 && configH > 1
        if (displayOk && configOk && sameAspect(displayW, displayH, configW, configH)) {
            return displayW to displayH
        }
        if (displayOk && configOk) {
            val configLandscape = configW > configH
            val prevOk = previousW > 1 && previousH > 1
            if (prevOk) {
                val displayMatchesPrev = near(displayW, previousW) && near(displayH, previousH)
                val configMatchesPrev = near(configW, previousW) && near(configH, previousH)
                val displayMatchesSwap = near(displayW, previousH) && near(displayH, previousW)
                val configMatchesSwap = near(configW, previousH) && near(configH, previousW)
                when {
                    displayMatchesPrev && configMatchesSwap ->
                        return orientToAspect(displayW, displayH, configLandscape)
                    displayMatchesSwap && configMatchesPrev ->
                        return displayW to displayH
                    displayMatchesPrev && !configMatchesPrev ->
                        return orientToAspect(displayW, displayH, configLandscape)
                    configMatchesPrev && !displayMatchesPrev ->
                        return displayW to displayH
                }
            }
            // No agreed frame yet. Keep the hardware pixels; the next agreed
            // sample becomes previous and later disagreements can be judged.
            return if (prevOk) orientToAspect(displayW, displayH, configLandscape) else displayW to displayH
        }
        if (displayOk) return displayW to displayH
        if (configOk) return configW to configH
        if (previousW > 1 && previousH > 1) return previousW to previousH
        return 1 to 1
    }

    /** Fraction of the screen where the control bar's visual center sits. */
    fun captureAnchor(visualX: Float, visualY: Float, screenW: Int, screenH: Int): Pair<Float, Float> {
        if (screenW <= 1 || screenH <= 1) return 0.2f to 0.16f
        if (!visualX.isFinite() || !visualY.isFinite()) return 0.2f to 0.16f
        return (visualX / screenW).coerceIn(0f, 1f) to (visualY / screenH).coerceIn(0f, 1f)
    }

    fun visualFromAnchor(anchorX: Float, anchorY: Float, screenW: Int, screenH: Int): Pair<Float, Float> {
        val w = screenW.coerceAtLeast(1).toFloat()
        val h = screenH.coerceAtLeast(1).toFloat()
        val ax = if (anchorX.isFinite()) anchorX.coerceIn(0f, 1f) else 0.2f
        val ay = if (anchorY.isFinite()) anchorY.coerceIn(0f, 1f) else 0.16f
        return ax * w to ay * h
    }

    /**
     * Keep the same relative place on a new screen, then clamp into the safe
     * area. Result is a LayoutParams-space center, same as [clampBarCenter].
     */
    fun placeAnchoredBar(
        anchorX: Float,
        anchorY: Float,
        barW: Int,
        barH: Int,
        screenW: Int,
        screenH: Int,
        offset: LayoutOffset = LayoutOffset(),
        safeLeft: Int = 0,
        safeTop: Int = 0,
        safeRight: Int = 0,
        safeBottom: Int = 0
    ): Pair<Float, Float> {
        val (vx, vy) = visualFromAnchor(anchorX, anchorY, screenW, screenH)
        return clampBarCenter(
            vx - offset.x,
            vy - offset.y,
            barW,
            barH,
            screenW,
            screenH,
            offset,
            safeLeft,
            safeTop,
            safeRight,
            safeBottom
        )
    }

    data class AnchoredCenter(
        val centerX: Float,
        val centerY: Float,
        val anchorX: Float,
        val anchorY: Float
    )

    /**
     * A drag that started in one orientation must continue in the new one.
     * The finger's next delta is applied from [AnchoredCenter.centerX]/[centerY],
     * which is the same screen fraction clamped into the safe insets — not the
     * old portrait pixel plus the raw delta.
     */
    fun rebaseBarCenter(
        visualX: Float,
        visualY: Float,
        fromW: Int,
        fromH: Int,
        toW: Int,
        toH: Int,
        barW: Int,
        barH: Int,
        offset: LayoutOffset = LayoutOffset(),
        safeLeft: Int = 0,
        safeTop: Int = 0,
        safeRight: Int = 0,
        safeBottom: Int = 0
    ): AnchoredCenter {
        val (ax, ay) = captureAnchor(visualX, visualY, fromW, fromH)
        val (cx, cy) = placeAnchoredBar(
            ax, ay, barW, barH, toW, toH, offset,
            safeLeft, safeTop, safeRight, safeBottom
        )
        val (nax, nay) = captureAnchor(cx + offset.x, cy + offset.y, toW, toH)
        return AnchoredCenter(cx, cy, nax, nay)
    }

    /**
     * Where a point under the finger should sit after a rotation.
     * Absolute pixels that still fall inside the new screen stay put.
     * A point that would be outside is moved to the same fraction of the new screen,
     * which is inside, so the gesture does not continue in the old frame.
     */
    fun placeDraggedPoint(
        visualX: Float,
        visualY: Float,
        fromW: Int,
        fromH: Int,
        toW: Int,
        toH: Int
    ): Pair<Float, Float> {
        if (toW > 1 && toH > 1 &&
            visualX.isFinite() && visualY.isFinite() &&
            visualX >= 0f && visualY >= 0f && visualX < toW && visualY < toH
        ) {
            return visualX to visualY
        }
        val (ax, ay) = captureAnchor(visualX, visualY, fromW, fromH)
        return visualFromAnchor(ax, ay, toW, toH)
    }

    /** Params-space center that preserves the visual center across an offset change. */
    fun retargetCenterForOffset(
        centerX: Float,
        centerY: Float,
        oldOffset: LayoutOffset,
        newOffset: LayoutOffset
    ): Pair<Float, Float> =
        (centerX + oldOffset.x - newOffset.x) to (centerY + oldOffset.y - newOffset.y)

    /**
     * Delta to add to a window's LayoutParams so its current
     * [android.view.View.getLocationOnScreen] rect sits inside the safe area.
     * (0, 0) when it already does, or when the view has not been laid out.
     */
    fun viewCorrection(
        locationX: Int,
        locationY: Int,
        viewW: Int,
        viewH: Int,
        screenW: Int,
        screenH: Int,
        safeLeft: Int = 0,
        safeTop: Int = 0,
        safeRight: Int = 0,
        safeBottom: Int = 0
    ): Pair<Int, Int> {
        if (viewW <= 0 || viewH <= 0 || screenW <= 1 || screenH <= 1) return 0 to 0
        val minX = safeLeft.coerceIn(0, screenW - 1)
        val minY = safeTop.coerceIn(0, screenH - 1)
        val maxRight = (screenW - safeRight.coerceAtLeast(0)).coerceAtLeast(minX + 1)
        val maxBottom = (screenH - safeBottom.coerceAtLeast(0)).coerceAtLeast(minY + 1)
        val nx = clampOrigin(locationX.toFloat(), viewW, minX, maxRight).toInt()
        val ny = clampOrigin(locationY.toFloat(), viewH, minY, maxBottom).toInt()
        return (nx - locationX) to (ny - locationY)
    }

    /**
     * Window size for the control bar. The bar scrolls inside this rect when
     * its buttons are wider than a portrait phone or taller than a landscape one,
     * so the last button cannot sit past the short edge with no way to reach it.
     */
    fun barWindowSize(
        desiredW: Int,
        desiredH: Int,
        screenW: Int,
        screenH: Int,
        safeLeft: Int = 0,
        safeTop: Int = 0,
        safeRight: Int = 0,
        safeBottom: Int = 0,
        margin: Int = 0
    ): Pair<Int, Int> {
        val sw = screenW.coerceAtLeast(1)
        val sh = screenH.coerceAtLeast(1)
        val m = margin.coerceAtLeast(0)
        val availW = (sw - safeLeft.coerceAtLeast(0) - safeRight.coerceAtLeast(0) - m * 2).coerceAtLeast(1)
        val availH = (sh - safeTop.coerceAtLeast(0) - safeBottom.coerceAtLeast(0) - m * 2).coerceAtLeast(1)
        val dw = desiredW.coerceAtLeast(1)
        val dh = desiredH.coerceAtLeast(1)
        return dw.coerceAtMost(availW) to dh.coerceAtMost(availH)
    }

    fun marksOutside(points: List<PointRef>, screen: ScreenSize): List<OffscreenMark> {
        if (screen.width <= 1 || screen.height <= 1) return emptyList()
        val marks = ArrayList<OffscreenMark>(points.size)
        for (p in points) {
            if (!p.x.isFinite() || !p.y.isFinite()) continue
            if (screen.containsPoint(p.x, p.y)) continue
            val edge = dominantOverflow(p.x, p.y, screen)
            marks += OffscreenMark(
                id = p.id,
                order = p.order,
                x = p.x,
                y = p.y,
                edge = edge.first,
                overflowPx = edge.second
            )
        }
        return marks.sortedByDescending { it.overflowPx }
    }

    /** Distinct edges points actually crossed, bottom first so a short-edge exit is obvious. */
    fun edgesCrossed(marks: List<OffscreenMark>): List<OffscreenEdge> {
        if (marks.isEmpty()) return emptyList()
        val present = marks.map { it.edge }.toSet()
        return listOf(
            OffscreenEdge.BOTTOM,
            OffscreenEdge.RIGHT,
            OffscreenEdge.LEFT,
            OffscreenEdge.TOP
        ).filter { it in present }
    }

    fun dominantEdge(marks: List<OffscreenMark>): OffscreenEdge {
        if (marks.isEmpty()) return OffscreenEdge.BOTTOM
        val counts = linkedMapOf(
            OffscreenEdge.BOTTOM to 0,
            OffscreenEdge.RIGHT to 0,
            OffscreenEdge.LEFT to 0,
            OffscreenEdge.TOP to 0
        )
        for (m in marks) counts[m.edge] = (counts[m.edge] ?: 0) + 1
        return counts.maxBy { it.value }.key
    }

    /** Top-left of a small edge chip, fully inside the safe area of [screenW]×[screenH]. */
    fun dockTopLeft(
        edge: OffscreenEdge,
        screenW: Int,
        screenH: Int,
        dockW: Int,
        dockH: Int,
        inset: CutoutInsets = CutoutInsets(),
        margin: Int = 12
    ): Pair<Int, Int> {
        val sw = screenW.coerceAtLeast(1)
        val sh = screenH.coerceAtLeast(1)
        val dw = dockW.coerceIn(1, sw)
        val dh = dockH.coerceIn(1, sh)
        val m = margin.coerceAtLeast(0)
        val minX = (inset.left.coerceAtLeast(0) + m).coerceAtMost((sw - dw).coerceAtLeast(0))
        val minY = (inset.top.coerceAtLeast(0) + m).coerceAtMost((sh - dh).coerceAtLeast(0))
        val maxRight = (sw - inset.right.coerceAtLeast(0) - m).coerceAtLeast(minX + dw)
        val maxBottom = (sh - inset.bottom.coerceAtLeast(0) - m).coerceAtLeast(minY + dh)
        val preferX = when (edge) {
            OffscreenEdge.LEFT -> minX.toFloat()
            OffscreenEdge.RIGHT -> (maxRight - dw).toFloat()
            else -> (sw - dw) / 2f
        }
        val preferY = when (edge) {
            OffscreenEdge.TOP -> minY.toFloat()
            OffscreenEdge.BOTTOM -> (maxBottom - dh).toFloat()
            else -> (sh - dh) / 2f
        }
        val x = clampOrigin(preferX, dw, minX, maxRight).toInt()
            .coerceIn(0, (sw - dw).coerceAtLeast(0))
        val y = clampOrigin(preferY, dh, minY, maxBottom).toInt()
            .coerceIn(0, (sh - dh).coerceAtLeast(0))
        return x to y
    }

    /** Nearest point that still falls inside the screen, inset by [margin]. */
    fun pullIntoScreen(x: Float, y: Float, screen: ScreenSize, margin: Int = 28): Pair<Float, Float> {
        if (!x.isFinite() || !y.isFinite()) return 0f to 0f
        if (screen.width <= 1 || screen.height <= 1) return x to y
        // Still inside the new frame, including a point whose fraction would also fit: do not nudge it.
        if (screen.containsPoint(x, y)) return x to y
        val limit = minOf(screen.width, screen.height) / 4
        val m = margin.coerceAtLeast(0).coerceAtMost(limit.coerceAtLeast(0))
        val maxX = (screen.width - 1 - m).coerceAtLeast(m)
        val maxY = (screen.height - 1 - m).coerceAtLeast(m)
        return x.coerceIn(m.toFloat(), maxX.toFloat()) to y.coerceIn(m.toFloat(), maxY.toFloat())
    }

    /** Map a point from the screen it was authored on into [toW]×[toH], keeping it inside. */
    fun reflowPoint(x: Float, y: Float, fromW: Int, fromH: Int, toW: Int, toH: Int): Pair<Float, Float> {
        val fw = fromW.coerceAtLeast(1).toFloat()
        val fh = fromH.coerceAtLeast(1).toFloat()
        val tw = toW.coerceAtLeast(1)
        val th = toH.coerceAtLeast(1)
        val nx = if (x.isFinite()) x / fw * tw else tw / 2f
        val ny = if (y.isFinite()) y / fh * th else th / 2f
        val maxX = (tw - 1).coerceAtLeast(0).toFloat()
        val maxY = (th - 1).coerceAtLeast(0).toFloat()
        return nx.coerceIn(0f, maxX) to ny.coerceIn(0f, maxY)
    }

    /**
     * Frame a proportional reflow should scale from.
     * Null when it would be a no-op, the points were hand-edited across two
     * orientations, or the previous orientation cannot be inferred.
     */
    fun frameForReflow(
        storedW: Int,
        storedH: Int,
        points: List<Pair<Float, Float>>,
        screenW: Int,
        screenH: Int
    ): Pair<Int, Int>? {
        if (screenW <= 1 || screenH <= 1 || points.isEmpty()) return null
        if (storedW < 0 || storedH < 0) return null
        if (storedW > 1 && storedH > 1) {
            if (sameScreen(storedW, storedH, screenW, screenH)) return null
            return storedW to storedH
        }
        return inferPreviousFrame(points, screenW, screenH)
    }

    /**
     * When a scheme has no saved frame, the previous orientation is the swapped
     * current screen if every point fits there and at least one does not fit now.
     */
    fun inferPreviousFrame(
        points: List<Pair<Float, Float>>,
        screenW: Int,
        screenH: Int
    ): Pair<Int, Int>? {
        if (points.isEmpty() || screenW <= 1 || screenH <= 1 || screenW == screenH) return null
        val swappedW = screenH
        val swappedH = screenW
        fun fits(w: Int, h: Int) = points.all { p ->
            p.first.isFinite() && p.second.isFinite() &&
                p.first >= 0f && p.second >= 0f && p.first < w && p.second < h
        }
        if (fits(screenW, screenH)) return null
        if (fits(swappedW, swappedH)) return swappedW to swappedH
        return null
    }

    private fun dominantOverflow(x: Float, y: Float, screen: ScreenSize): Pair<OffscreenEdge, Int> {
        val w = screen.width
        val h = screen.height
        var edge = OffscreenEdge.BOTTOM
        var overflow = 0
        if (x < 0f) {
            edge = OffscreenEdge.LEFT
            overflow = kotlin.math.ceil(-x.toDouble()).toInt().coerceAtLeast(1)
        }
        val right = if (x >= w) kotlin.math.ceil((x - (w - 1)).toDouble()).toInt().coerceAtLeast(1) else 0
        if (right > overflow) {
            edge = OffscreenEdge.RIGHT
            overflow = right
        }
        val top = if (y < 0f) kotlin.math.ceil(-y.toDouble()).toInt().coerceAtLeast(1) else 0
        if (top > overflow) {
            edge = OffscreenEdge.TOP
            overflow = top
        }
        val bottom = if (y >= h) kotlin.math.ceil((y - (h - 1)).toDouble()).toInt().coerceAtLeast(1) else 0
        if (bottom > overflow) {
            edge = OffscreenEdge.BOTTOM
            overflow = bottom
        }
        return edge to overflow.coerceAtLeast(1)
    }

    private fun orientToAspect(w: Int, h: Int, landscape: Boolean): Pair<Int, Int> {
        val longSide = kotlin.math.max(w, h)
        val shortSide = kotlin.math.min(w, h)
        return if (landscape) longSide to shortSide else shortSide to longSide
    }

    /** Status bar + gesture nav, or 5% — used to compare dp-rounded config with real pixels. */
    private fun near(a: Int, b: Int): Boolean {
        if (a <= 0 || b <= 0) return false
        val diff = kotlin.math.abs(a - b)
        return diff <= 160 || diff * 20 <= kotlin.math.max(a, b)
    }
}
