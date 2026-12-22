package com.wusui.androidautoclick.overlay

/**
 * User lock for point markers. Default is unlocked so existing drag
 * behavior stays. While locked, a drag must not change stored coordinates;
 * long-press still opens the existing point popup.
 *
 * Playback's running lock (markers not touchable while a run is active)
 * is separate and is not this toggle.
 */
object PointLock {

    const val DEFAULT_LOCKED: Boolean = false

    /** Unlocked drags may update the stored coordinate; locked drags may not. */
    fun dragUpdatesCoordinate(pointsLocked: Boolean): Boolean = !pointsLocked

    /**
     * Long-press still opens the point popup while points are locked.
     * [pointsLocked] is accepted so callers use the same lock flag as drag.
     */
    fun longPressOpensPopup(pointsLocked: Boolean): Boolean = true

    /**
     * Coordinate to keep after a marker drag. Locked: original [currentX]/[currentY].
     * Unlocked: [proposedX]/[proposedY].
     */
    fun coordinateAfterDrag(
        pointsLocked: Boolean,
        currentX: Float,
        currentY: Float,
        proposedX: Float,
        proposedY: Float
    ): Pair<Float, Float> =
        if (dragUpdatesCoordinate(pointsLocked)) proposedX to proposedY
        else currentX to currentY
}
