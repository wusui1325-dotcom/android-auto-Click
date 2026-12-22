package com.wusui.androidautoclick.ui.layout

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One floating-bar action. The label uses sp and is not ellipsized, so a large
 * font scale wraps or widens the button instead of clipping it. The bar's
 * capped scroller is what keeps a wide row reachable.
 */
fun barActionColumn(
    context: Context,
    label: String,
    sizeIndex: Int,
    icon: View,
    onClick: () -> Unit
): LinearLayout {
    val density = context.resources.displayMetrics.density
    val touch = AdaptLayout.touchMinPx(density)
    val iconSize = AdaptLayout.barIconPx(density, sizeIndex)
    icon.layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        minimumWidth = touch
        minimumHeight = touch
        val padH = (8f * density).toInt().coerceAtLeast(1)
        val padV = (4f * density).toInt().coerceAtLeast(1)
        setPadding(padH, padV, padH, padV)
        setOnClickListener { onClick() }
        addView(icon)
        addView(TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, AdaptLayout.barLabelSp(sizeIndex))
        })
    }
}
