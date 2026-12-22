package com.wusui.androidautoclick.ui.layout

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** Centered settings column. Phones narrower than the cap simply fill the width. */
fun Modifier.settingsColumn(metrics: AdaptLayout.PageMetrics): Modifier =
    this
        .widthIn(max = metrics.columnMaxDp.dp)
        .fillMaxWidth()

/**
 * Reports at least [AdaptLayout.TOUCH_MIN_DP] in height.
 * [androidx.compose.foundation.layout.heightIn] only forwards a min constraint,
 * and a child that measures smaller wins. This layout size is the touch target.
 */
fun Modifier.atLeastTouchTarget(): Modifier = this.layout { measurable, constraints ->
    val minPx = AdaptLayout.TOUCH_MIN_DP.dp.roundToPx()
    val placeable = measurable.measure(constraints)
    val height = max(placeable.height, minPx)
    layout(placeable.width, height) {
        placeable.place(0, (height - placeable.height) / 2)
    }
}
