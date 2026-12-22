package com.wusui.androidautoclick.ui.layout

import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Label + number field used by overlay panels. A narrow inner width stacks the
 * label so it cannot force the row past the panel.
 */
fun panelFieldRow(
    context: Context,
    label: String,
    value: String,
    innerWidthPx: Int,
    density: Float,
    touchPx: Int,
    onEdit: (EditText) -> Unit = {}
): Pair<LinearLayout, EditText> {
    val d = if (density.isFinite() && density > 0f) density else 1f
    fun px(dp: Int) = (dp * d).toInt().coerceAtLeast(1)
    val stack = AdaptLayout.stackFields(innerWidthPx, d)
    val row = LinearLayout(context).apply {
        orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = if (stack) Gravity.START else Gravity.CENTER_VERTICAL
        setPadding(0, px(6), 0, px(6))
    }
    row.addView(TextView(context).apply {
        text = label
        setTextColor(Color.parseColor("#1D1D1F"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        minWidth = 0
        layoutParams = LinearLayout.LayoutParams(
            if (stack) LinearLayout.LayoutParams.MATCH_PARENT else 0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            if (stack) 0f else 1f
        )
    })
    val fieldWidth = px(104).coerceAtLeast(touchPx)
    val edit = EditText(context).apply {
        setText(value)
        inputType = InputType.TYPE_CLASS_NUMBER
        setTextColor(Color.parseColor("#1D1D1F"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setBackgroundColor(Color.parseColor("#E5E5EA"))
        minimumHeight = touchPx
        minWidth = 0
        minEms = 0
        isSingleLine = true
        setPadding(px(12), px(10), px(12), px(10))
        onEdit(this)
        layoutParams = if (stack) {
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = px(4) }
        } else {
            LinearLayout.LayoutParams(fieldWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
    }
    row.addView(edit)
    return row to edit
}
