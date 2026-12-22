package com.wusui.androidautoclick.ui.layout

import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CappedBarScrollTest {

    @Test
    fun horizontalBarScrollsInsteadOfGrowingPastTheScreen() {
        val context = RuntimeEnvironment.getApplication()
        val scroll = CappedHorizontalScroll(context, maxWidthPx = 320, maxHeightPx = 360)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        repeat(10) {
            row.addView(View(context), LinearLayout.LayoutParams(56, 48))
        }
        scroll.addView(row)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        scroll.measure(unspecified, unspecified)
        assertTrue(scroll.measuredWidth in 1..320)
        assertTrue(scroll.measuredHeight in 48..80)
        assertTrue(row.measuredWidth > scroll.measuredWidth)
    }

    @Test
    fun verticalBarScrollsInsteadOfGrowingPastAShortLandscape() {
        val context = RuntimeEnvironment.getApplication()
        val scroll = CappedVerticalScroll(context, maxWidthPx = 740, maxHeightPx = 280)
        val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        repeat(12) {
            row.addView(View(context), LinearLayout.LayoutParams(64, 48))
        }
        scroll.addView(row)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        scroll.measure(unspecified, unspecified)
        assertTrue(scroll.measuredHeight in 1..280)
        assertTrue(scroll.measuredWidth in 64..120)
        assertTrue(row.measuredHeight > scroll.measuredHeight)
    }

    @Test
    fun barThatFitsIsNotStretchedToTheViewport() {
        val context = RuntimeEnvironment.getApplication()
        val scroll = CappedHorizontalScroll(context, maxWidthPx = 800, maxHeightPx = 400)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        repeat(2) {
            row.addView(View(context), LinearLayout.LayoutParams(48, 48))
        }
        scroll.addView(row)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        scroll.measure(unspecified, unspecified)
        assertTrue(scroll.measuredWidth in 90..120)
        assertTrue(scroll.measuredHeight in 48..64)
    }
}
