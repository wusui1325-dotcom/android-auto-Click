package com.wusui.androidautoclick.ui.layout

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Large font scales and long translations for the floating bar and panel fields.
 * The settings screen covers the same scales in [com.wusui.androidautoclick.ui.SettingsAdaptTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en-rUS-mdpi")
class ChromeAdaptTest {

    @Test
    @Config(fontScale = 1.3f)
    fun fontScale13KeepsBarAndFieldsInTheWindow() = assertChromeFits()

    @Test
    @Config(fontScale = 1.5f)
    fun fontScale15KeepsBarAndFieldsInTheWindow() = assertChromeFits()

    private fun assertChromeFits() {
        val context = RuntimeEnvironment.getApplication()
        val labels = listOf(
            "Start", "Add", "Drag", "Delete", "Save", "Schemes", "Params",
            "Collapse", "Close", "Stop rec",
            "開始", "加點", "拖拽", "刪除", "保存", "方案", "參數", "收起", "關閉", "停錄"
        )
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEach { label ->
            row.addView(barActionColumn(context, label, sizeIndex = 1, icon = View(context)) {})
        }
        val scroll = CappedHorizontalScroll(context, maxWidthPx = 320, maxHeightPx = 360)
        scroll.addView(row)
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        scroll.measure(unspecified, unspecified)
        scroll.layout(0, 0, scroll.measuredWidth, scroll.measuredHeight)
        assertTrue(scroll.measuredWidth in 1..320)
        assertTrue(row.measuredWidth >= scroll.measuredWidth)
        val last = row.getChildAt(row.childCount - 1)
        assertTrue(last.right <= row.measuredWidth)
        assertTrue(last.right > scroll.measuredWidth)
        for (i in 0 until row.childCount) {
            val button = row.getChildAt(i) as LinearLayout
            assertTrue(button.measuredWidth >= 44)
            assertTrue(button.right <= row.measuredWidth)
            val labelView = button.getChildAt(1) as TextView
            labelView.layout(0, 0, labelView.measuredWidth, labelView.measuredHeight)
            val textLayout = labelView.layout
            if (textLayout != null) {
                for (line in 0 until textLayout.lineCount) {
                    assertEquals(0, textLayout.getEllipsisCount(line))
                }
            }
        }

        val fieldLabels = listOf(
            "Wait after gesture (ms) = next cycle",
            "手勢完成後再等(ms)＝下輪循環",
            "錄製序列仍需開啟無障礙（依賴系統點擊事件）。Root 只負責播放點擊與滑動。"
        )
        val inner = 264
        for (label in fieldLabels) {
            val (fieldRow, _) = panelFieldRow(
                context = context,
                label = label,
                value = "1200",
                innerWidthPx = inner,
                density = 1f,
                touchPx = 44
            )
            fieldRow.measure(
                View.MeasureSpec.makeMeasureSpec(inner, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            fieldRow.layout(0, 0, fieldRow.measuredWidth, fieldRow.measuredHeight)
            assertTrue("$label width ${fieldRow.measuredWidth}", fieldRow.measuredWidth <= inner)
            val labelView = fieldRow.getChildAt(0) as TextView
            labelView.layout(0, 0, labelView.measuredWidth, labelView.measuredHeight)
            val textLayout = labelView.layout
            if (textLayout != null) {
                for (line in 0 until textLayout.lineCount) {
                    assertEquals(label, 0, textLayout.getEllipsisCount(line))
                }
            }
        }
    }
}
