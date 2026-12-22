package com.wusui.androidautoclick.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wusui.androidautoclick.ui.AppColors

private val CardShape = RoundedCornerShape(16.dp)
private val Ink = Color(0xFF1D1D1F)
private val PressedInk = Color(0xFF2C2C2E)

/** Screen-reader order for the settings column. Lower numbers are visited first. */
object SettingsOrder {
    const val PERMISSIONS = 0f
    const val CLICK_METHOD = 1f
    const val START = 2f
    const val LANGUAGE = 3f
    const val CONTROL_BAR = 4f
    const val HELP = 5f
    const val ABOUT = 6f
}

private val LocalSettingsOrder = compositionLocalOf { SettingsOrder.PERMISSIONS }

/** Keeps a block's heading and rows together, ahead of later blocks such as help. */
@Composable
fun SettingsGroup(order: Float, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettingsOrder provides order, content = content)
}

@Composable
fun SectionLabel(text: String) {
    val order = LocalSettingsOrder.current
    Text(
        text = text,
        color = AppColors.secondary(),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.01).em,
        modifier = Modifier
            .padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) {
                heading()
                traversalIndex = order
            }
    )
}

@Composable
fun SettingsCard(
    prominent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = CardShape
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (prominent) Ink else AppColors.card())
            .border(1.dp, if (prominent) Ink else AppColors.cardBorder(), shape),
        content = content
    )
}

/**
 * One settings row. [prominent] is the filled primary action.
 * [paragraph] gives a multi-line subtitle room to breathe.
 * [dividerBelow] draws an inset hairline before the next row.
 */
@Composable
fun SettingsRow(
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    showArrow: Boolean = false,
    selected: Boolean = false,
    prominent: Boolean = false,
    muted: Boolean = false,
    emphasizeTrailing: Boolean = false,
    paragraph: Boolean = false,
    dividerBelow: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = when {
        prominent && pressed -> PressedInk
        prominent -> Ink
        pressed -> Color(0xFFD1D1D6)
        selected -> AppColors.selected()
        else -> Color.Transparent
    }
    val titleColor = when {
        prominent -> Color.White
        muted -> AppColors.secondary()
        else -> AppColors.text()
    }
    val subColor = if (prominent) Color.White.copy(alpha = 0.72f) else AppColors.secondary()
    val trailColor = when {
        prominent -> Color.White
        emphasizeTrailing -> AppColors.text()
        else -> AppColors.secondary()
    }
    val arrowColor = if (prominent) Color.White.copy(alpha = 0.86f) else AppColors.arrow
    val order = LocalSettingsOrder.current
    Column(
        modifier = Modifier
            .semantics(mergeDescendants = true) { traversalIndex = order }
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick
                ) else Modifier
            )
            .background(bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = titleColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = (-0.01).em,
                    lineHeight = 22.sp
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(if (paragraph) 6.dp else 3.dp))
                    Text(
                        subtitle,
                        color = subColor,
                        fontSize = if (paragraph) 14.sp else 13.sp,
                        lineHeight = if (paragraph) 20.sp else 18.sp
                    )
                }
            }
            if (!trailing.isNullOrEmpty()) {
                Text(
                    trailing,
                    color = trailColor,
                    fontSize = 15.sp,
                    fontWeight = if (emphasizeTrailing || prominent) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
            if (showArrow) {
                Text(
                    "›",
                    color = arrowColor,
                    fontSize = 22.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(start = if (trailing.isNullOrEmpty()) 8.dp else 2.dp)
                )
            }
        }
        if (dividerBelow) {
            Box(
                Modifier
                    .padding(start = 16.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(if (prominent) Color.White.copy(alpha = 0.14f) else AppColors.divider())
            )
        }
    }
}

/** Quiet copy inside a card — not a tappable row. */
@Composable
fun SettingsNote(text: String) {
    val order = LocalSettingsOrder.current
    Text(
        text = text,
        color = AppColors.secondary(),
        fontSize = 13.sp,
        lineHeight = 18.sp,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { traversalIndex = order }
    )
}

@Composable
fun GraySwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val track = if (checked) AppColors.trackOn() else AppColors.trackOff()
    val border = if (checked) AppColors.trackBorderOn else AppColors.trackBorderOff
    Box(
        modifier = Modifier
            .size(46.dp, 28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(track)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) },
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            Modifier
                .padding(2.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(AppColors.knob)
        )
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AppColors.text(), fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Spacer(Modifier.height(3.dp))
                Text(subtitle, color = AppColors.secondary(), fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        GraySwitch(checked, onChange)
    }
}

@Composable
fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    suffix: String = "",
    text: Boolean = false,
    fieldWidth: Int = 72
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (text) KeyboardType.Text else KeyboardType.Number
            ),
            textStyle = TextStyle(color = AppColors.text(), fontSize = 15.sp),
            cursorBrush = SolidColor(AppColors.text()),
            modifier = Modifier
                .width(fieldWidth.dp)
                .defaultMinSize(minHeight = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (AppColors.isDark()) AppColors.circleDark else AppColors.circleLight)
                .border(1.dp, AppColors.divider(), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        )
        if (suffix.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(suffix, color = AppColors.secondary(), fontSize = 13.sp)
        }
    }
}

@Composable
fun ActionButton(label: String, onClick: () -> Unit, danger: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    danger && pressed -> AppColors.danger.copy(alpha = 0.28f)
                    danger -> AppColors.danger.copy(alpha = 0.16f)
                    pressed -> AppColors.selected()
                    else -> if (AppColors.isDark()) AppColors.circleDark else AppColors.circleLight
                }
            )
            .border(
                1.dp,
                if (danger) AppColors.danger.copy(alpha = 0.5f) else AppColors.arrow,
                RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (danger) AppColors.danger else AppColors.text(),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun CircleBack(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (pressed) AppColors.circleBtnPressed() else AppColors.circleBtn())
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("‹", color = AppColors.text(), fontSize = 22.sp, fontWeight = FontWeight.Medium)
    }
}
