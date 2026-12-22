package com.wusui.androidautoclick.ui.layout

import android.content.Context
import android.view.View.MeasureSpec
import android.widget.HorizontalScrollView
import android.widget.ScrollView

/**
 * The floating bar's scroll container. A plain ScrollView with wrap_content
 * grows to its children and never scrolls, so extra buttons land off-screen.
 * These cap the measured window at the safe viewport; the content scrolls
 * inside it only when it does not fit.
 */
class CappedVerticalScroll(
    context: Context,
    private val maxWidthPx: Int,
    private val maxHeightPx: Int
) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(atMost(maxWidthPx), atMost(maxHeightPx))
    }
}

class CappedHorizontalScroll(
    context: Context,
    private val maxWidthPx: Int,
    private val maxHeightPx: Int
) : HorizontalScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(atMost(maxWidthPx), atMost(maxHeightPx))
    }
}

private fun atMost(maxPx: Int): Int =
    MeasureSpec.makeMeasureSpec(maxPx.coerceAtLeast(1), MeasureSpec.AT_MOST)
