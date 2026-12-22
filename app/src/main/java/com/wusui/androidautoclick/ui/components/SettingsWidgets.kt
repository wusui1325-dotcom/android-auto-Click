package com.wusui.androidautoclick.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.ui.AppColors
import com.wusui.androidautoclick.ui.layout.AdaptLayout
import com.wusui.androidautoclick.ui.layout.atLeastTouchTarget
import kotlin.math.roundToInt

private val CardShape = RoundedCornerShape(16.dp)
private val BannerShape = RoundedCornerShape(20.dp)
private val Ink = Color(0xFF1D1D1F)
private val PressedInk = Color(0xFF2C2C2E)

/** Screen-reader order for the settings column. Lower numbers are visited first. */
object SettingsOrder {
    const val PERMISSIONS = 0f
    const val CLICK_METHOD = 1f
    const val START = 2f
    const val RADAR = 2.2f
    const val RHYTHMS = 2.4f
    const val SCHEMES = 2.6f
    const val LANGUAGE = 3f
    const val CONTROL_BAR = 4f
    const val HELP = 5f
    const val GUIDE = 5.5f
    const val ABOUT = 6f
}

private val LocalSettingsOrder = compositionLocalOf { SettingsOrder.PERMISSIONS }

/** Keeps a block's heading and rows together, ahead of later blocks such as help. */
@Composable
fun SettingsGroup(order: Float, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettingsOrder provides order, content = content)
}

/**
 * Circular top-left menu toggle button.
 */
@Composable
fun CircleMenuButton(
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val cd = stringResource(if (isOpen) R.string.menu_close_cd else R.string.menu_open_cd)
    Box(
        modifier = modifier
            .testTag("menu-toggle-button")
            .semantics { contentDescription = cd }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .atLeastTouchTarget()
            .size(AdaptLayout.TOUCH_MIN_DP.dp)
            .clip(CircleShape)
            .background(if (pressed) AppColors.circleBtnPressed() else AppColors.circleBtn())
            .border(1.dp, AppColors.cardBorder(), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AppIcon(
            kind = if (isOpen) AppIconKind.CLOSE else AppIconKind.MENU,
            size = 20.dp,
            tint = AppColors.text()
        )
    }
}

/**
 * Compact circular "?" help button that opens a concise modal dialog with necessary explanation.
 */
@Composable
fun HelpCircleButton(
    helpText: String,
    title: String = "",
    onDarkSurface: Boolean = false,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val cd = stringResource(R.string.help_button_cd)
    val bg = when {
        onDarkSurface && pressed -> Color.White.copy(alpha = 0.28f)
        onDarkSurface -> Color.White.copy(alpha = 0.16f)
        pressed -> AppColors.circleBtnPressed()
        else -> AppColors.circleBtn()
    }
    val tint = if (onDarkSurface) Color.White else AppColors.secondary()
    val borderColor = if (onDarkSurface) Color.White.copy(alpha = 0.28f) else AppColors.cardBorder()

    Box(
        modifier = modifier
            .testTag("help-circle-button")
            .semantics { contentDescription = cd }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = { open = true }
            )
            .atLeastTouchTarget()
            .size(AdaptLayout.TOUCH_MIN_DP.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AppIcon(kind = AppIconKind.HELP, size = 14.dp, tint = tint)
        }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = AppColors.card(),
            titleContentColor = AppColors.text(),
            textContentColor = AppColors.secondary(),
            title = if (title.isNotBlank()) {
                {
                    Text(
                        text = title,
                        color = AppColors.text(),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                null
            },
            text = {
                Text(
                    text = helpText,
                    color = AppColors.secondary(),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { open = false }) {
                    Text(
                        text = stringResource(R.string.help_dialog_ok),
                        color = AppColors.text(),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }
}

/**
 * Thick, tall "Start" banner pinned at the very top of the menu.
 */
@Composable
fun MenuStartBanner(
    title: String,
    statusLine: String,
    running: Boolean,
    helpText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = when {
        running && pressed -> AppColors.danger.copy(alpha = 0.85f)
        running -> AppColors.danger
        pressed -> PressedInk
        else -> Ink
    }
    Row(
        modifier = modifier
            .testTag("menu-start-banner")
            .fillMaxWidth()
            .heightIn(min = 92.dp)
            .clip(BannerShape)
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            AppIcon(
                kind = if (running) AppIconKind.STOP else AppIconKind.PLAY,
                size = 24.dp,
                tint = Color.White
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.01).em,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (statusLine.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = statusLine,
                    color = Color.White.copy(alpha = 0.80f),
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!helpText.isNullOrBlank()) {
            HelpCircleButton(
                helpText = helpText,
                title = title,
                onDarkSurface = true
            )
        }
    }
}

@Composable
fun SectionLabel(
    text: String,
    emphasize: Boolean = false,
    compact: Boolean = false,
    helpText: String? = null
) {
    val order = LocalSettingsOrder.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 4.dp,
                vertical = if (compact) 4.dp else 8.dp
            )
    ) {
        Text(
            text = text,
            color = if (emphasize) AppColors.text() else AppColors.secondary(),
            fontSize = 13.sp,
            fontWeight = if (emphasize) FontWeight.Bold else FontWeight.SemiBold,
            letterSpacing = (-0.01).em,
            softWrap = true,
            modifier = Modifier
                .weight(1f, fill = false)
                .semantics(mergeDescendants = true) {
                    heading()
                    traversalIndex = order
                }
        )
        if (!helpText.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            HelpCircleButton(helpText = helpText, title = text)
        }
    }
}

@Composable
fun SettingsCard(
    prominent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(if (prominent) Ink else AppColors.card())
            .border(1.dp, if (prominent) Ink else AppColors.cardBorder(), CardShape)
            .padding(vertical = 4.dp),
        content = content
    )
}

/**
 * One settings row. [prominent] is the filled primary action.
 * [paragraph] gives a multi-line subtitle room to breathe.
 * [dividerBelow] draws an inset hairline before the next row.
 * [leadingIcon] renders a crisp redrawn geometric icon inside a subtle rounded badge.
 * [helpText] places a circular "?" button beside the title.
 * [checked] renders a redrawn check icon on the trailing side.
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
    titleColor: Color? = null,
    leadingIcon: AppIconKind? = null,
    checked: Boolean = false,
    helpText: String? = null,
    onClick: (() -> Unit)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val prose = trailing == null && !showArrow && !checked
    val order = LocalSettingsOrder.current
    val bg = when {
        prominent && pressed -> PressedInk
        prominent -> Ink
        pressed -> AppColors.selected()
        selected -> AppColors.selected()
        else -> AppColors.card()
    }
    val resolvedTitle = titleColor ?: when {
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
    BoxWithConstraints(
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
            .atLeastTouchTarget()
            .background(bg)
            .padding(horizontal = AdaptLayout.ROW_H_PADDING_DP.dp, vertical = 10.dp)
            .heightIn(min = AdaptLayout.TOUCH_MIN_DP.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val trailingMax = AdaptLayout.trailingMaxDp(
            maxWidth.value.roundToInt(),
            showArrow
        ).dp
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leadingIcon != null) {
                    val badgeBg = when {
                        prominent -> Color.White.copy(alpha = 0.16f)
                        selected -> AppColors.text()
                        else -> if (AppColors.isDark()) AppColors.circleDark else AppColors.circleLight
                    }
                    val iconTint = when {
                        prominent -> Color.White
                        selected -> AppColors.bg()
                        else -> AppColors.text()
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(badgeBg),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIcon(kind = leadingIcon, size = 18.dp, tint = iconTint)
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title,
                            color = resolvedTitle,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            letterSpacing = (-0.01).em,
                            softWrap = true,
                            maxLines = if (prose || paragraph) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!helpText.isNullOrBlank()) {
                            Spacer(Modifier.width(6.dp))
                            HelpCircleButton(
                                helpText = helpText,
                                title = title,
                                onDarkSurface = prominent
                            )
                        }
                    }
                    if (subtitle != null) {
                        Spacer(Modifier.height(if (paragraph) 6.dp else 2.dp))
                        Text(
                            subtitle,
                            color = subColor,
                            fontSize = if (paragraph) 14.sp else 12.sp,
                            lineHeight = if (paragraph) 20.sp else 16.sp,
                            softWrap = true,
                            maxLines = if (prose || paragraph) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (trailing != null || checked || showArrow) {
                    Spacer(Modifier.width(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!trailing.isNullOrEmpty()) {
                            Text(
                                trailing,
                                color = trailColor,
                                fontSize = 14.sp,
                                fontWeight = if (emphasizeTrailing || prominent) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.End,
                                softWrap = true,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = trailingMax)
                            )
                        }
                        if (checked) {
                            if (!trailing.isNullOrEmpty()) {
                                Spacer(Modifier.width(AdaptLayout.TRAILING_GAP_DP.dp))
                            }
                            AppIcon(
                                kind = AppIconKind.CHECK,
                                size = 18.dp,
                                tint = if (prominent) Color.White else AppColors.text()
                            )
                        }
                        if (showArrow) {
                            if (!trailing.isNullOrEmpty() || checked) {
                                Spacer(Modifier.width(AdaptLayout.TRAILING_GAP_DP.dp))
                            }
                            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                            Box(
                                modifier = Modifier
                                    .widthIn(min = AdaptLayout.ARROW_SLOT_DP.dp)
                                    .scale(scaleX = if (rtl) -1f else 1f, scaleY = 1f),
                                contentAlignment = Alignment.Center
                            ) {
                                AppIcon(
                                    kind = AppIconKind.CHEVRON_RIGHT,
                                    size = 16.dp,
                                    tint = arrowColor
                                )
                            }
                        }
                    }
                }
            }
            if (dividerBelow) {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(if (prominent) Color.White.copy(alpha = 0.14f) else AppColors.divider())
                )
            }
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
            .clickable { onCheckedChange(!checked) }
            .atLeastTouchTarget()
            .sizeIn(
                minWidth = AdaptLayout.TOUCH_MIN_DP.dp,
                minHeight = AdaptLayout.TOUCH_MIN_DP.dp
            )
            .size(46.dp, 28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(track)
            .border(1.dp, border, RoundedCornerShape(14.dp)),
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
fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    helpText: String? = null,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .atLeastTouchTarget()
            .padding(horizontal = AdaptLayout.ROW_H_PADDING_DP.dp, vertical = 8.dp)
            .heightIn(min = AdaptLayout.TOUCH_MIN_DP.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    color = AppColors.text(),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    softWrap = true,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!helpText.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    HelpCircleButton(helpText = helpText, title = title)
                }
            }
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    color = AppColors.secondary(),
                    fontSize = 12.sp,
                    softWrap = true,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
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
    val width = fieldWidth.coerceAtLeast(AdaptLayout.TOUCH_MIN_DP)
    Row(
        Modifier
            .defaultMinSize(minHeight = AdaptLayout.TOUCH_MIN_DP.dp)
            .atLeastTouchTarget(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.height(AdaptLayout.TOUCH_MIN_DP.dp))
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
                .widthIn(min = AdaptLayout.TOUCH_MIN_DP.dp, max = width.dp)
                .height(AdaptLayout.TOUCH_MIN_DP.dp)
                .semantics(mergeDescendants = true) {}
                .clip(RoundedCornerShape(10.dp))
                .background(if (AppColors.isDark()) AppColors.circleDark else AppColors.circleLight)
                .border(1.dp, AppColors.divider(), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 10.dp)
        )
        if (suffix.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(
                suffix,
                color = AppColors.secondary(),
                fontSize = 13.sp,
                softWrap = true,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .atLeastTouchTarget()
            .clip(RoundedCornerShape(10.dp))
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
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .heightIn(min = AdaptLayout.TOUCH_MIN_DP.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (danger) AppColors.danger else AppColors.text(),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            softWrap = true,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun CircleBack(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .atLeastTouchTarget()
            .size(AdaptLayout.TOUCH_MIN_DP.dp)
            .clip(CircleShape)
            .background(if (pressed) AppColors.circleBtnPressed() else AppColors.circleBtn())
            .border(1.dp, AppColors.cardBorder(), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AppIcon(kind = AppIconKind.BACK, size = 18.dp, tint = AppColors.text())
    }
}
