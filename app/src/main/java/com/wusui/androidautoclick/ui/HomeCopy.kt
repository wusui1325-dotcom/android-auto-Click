package com.wusui.androidautoclick.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.content.LiveSession
import com.wusui.androidautoclick.content.Placement
import com.wusui.androidautoclick.content.PlaybackFacts
import com.wusui.androidautoclick.content.SpanWords
import com.wusui.androidautoclick.content.StarterRecipes
import com.wusui.androidautoclick.content.UnsavedWork
import com.wusui.androidautoclick.content.WhenFact
import com.wusui.androidautoclick.content.WhenKind
import com.wusui.androidautoclick.content.spanWords
import com.wusui.androidautoclick.content.unsavedWork
import com.wusui.androidautoclick.content.whenFact
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.TouchNode
import com.wusui.androidautoclick.i18n.LocaleHelper
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.service.PermissionHelper
import com.wusui.androidautoclick.ui.components.ActionButton
import com.wusui.androidautoclick.ui.components.CircleBack
import com.wusui.androidautoclick.ui.components.HelpCircleButton
import java.time.ZoneId

internal data class PermSnapshot(
    val accessibility: Boolean,
    val overlay: Boolean,
    val batteryUnrestricted: Boolean = true
)

@Composable
internal fun rememberPerms(): PermSnapshot {
    val context = LocalContext.current
    var accessibility by remember { mutableStateOf(PermissionHelper.isAccessibilityEnabled(context)) }
    var overlay by remember { mutableStateOf(PermissionHelper.canDrawOverlay(context)) }
    var batteryUnrestricted by remember { mutableStateOf(PermissionHelper.isIgnoringBatteryOptimizations(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibility = PermissionHelper.isAccessibilityEnabled(context)
                overlay = PermissionHelper.canDrawOverlay(context)
                batteryUnrestricted = PermissionHelper.isIgnoringBatteryOptimizations(context)
                RootClickBackend.refreshDetection()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return PermSnapshot(accessibility, overlay, batteryUnrestricted)
}

@Composable
internal fun rememberScreenPx(): Pair<Int, Int> {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(config.orientation, config.screenWidthDp, config.screenHeightDp, config.densityDpi) {
        try {
            ScreenMetrics.realSize(context)
        } catch (_: Exception) {
            0 to 0
        }
    }
}

@Composable
internal fun PageScaffold(
    title: String,
    onBack: () -> Unit,
    helpText: String? = null,
    applySafeDrawing: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val base = Modifier
        .fillMaxSize()
        .background(AppColors.bg())
        .then(if (applySafeDrawing) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
        .verticalScroll(rememberScrollState())
        .padding(20.dp)
    Column(base) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleBack(onBack)
            Spacer(Modifier.width(12.dp))
            Text(
                title,
                color = AppColors.text(),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.02).em,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!helpText.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                HelpCircleButton(helpText = helpText, title = title)
            }
        }
        Spacer(Modifier.height(16.dp))
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
internal fun PaddedAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        ActionButton(label, onClick, danger)
    }
}

@Composable
internal fun LineField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    minHeight: Int = 44
) {
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        textStyle = TextStyle(color = AppColors.text(), fontSize = 15.sp),
        cursorBrush = SolidColor(AppColors.text()),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .heightIn(min = minHeight.dp)
            .clip(shape)
            .background(if (AppColors.isDark()) AppColors.circleDark else AppColors.circleLight)
            .border(1.dp, AppColors.divider(), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(hint, color = AppColors.secondary(), fontSize = 15.sp)
                }
                inner()
            }
        }
    )
}

@Composable
internal fun spanLabel(ms: Long): String = when (val words = spanWords(ms)) {
    SpanWords.Unlimited -> stringResource(R.string.xp_span_unlimited)
    is SpanWords.Millis -> stringResource(R.string.xp_span_ms, words.ms.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    is SpanWords.Seconds -> stringResource(R.string.xp_span_seconds, words.seconds)
    is SpanWords.Minutes -> stringResource(R.string.xp_span_minutes, words.minutes)
    is SpanWords.MinutesSeconds -> stringResource(R.string.xp_span_min_sec, words.minutes, words.seconds)
}

@Composable
internal fun paramsLine(params: GlobalParams): String {
    val cycles = if (params.cycleCount <= 0) {
        stringResource(R.string.xp_cycles_inf)
    } else {
        stringResource(R.string.xp_cycles_n, params.cycleCount)
    }
    return stringResource(
        R.string.xp_summary,
        cycles,
        spanLabel(params.stopAfterMs),
        stringResource(R.string.xp_tap_ms, params.tapDurationMs),
        stringResource(if (params.jitter) R.string.xp_jitter_on else R.string.xp_jitter_off)
    )
}

@Composable
internal fun nodeLine(node: TouchNode, width: Int, height: Int): String {
    val facts = Placement.describe(node, width, height)
    val action = when (facts.role) {
        Placement.Role.TAP -> stringResource(
            R.string.xp_act_tap,
            facts.clicks,
            facts.waitMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        )
        Placement.Role.DRAG_START -> stringResource(
            R.string.xp_act_drag_start,
            facts.waitMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        )
        Placement.Role.DRAG_END -> stringResource(R.string.xp_act_drag_end)
    }
    if (width <= 0 || height <= 0) {
        return stringResource(R.string.xp_node_line_unknown, facts.order, action)
    }
    return stringResource(
        R.string.xp_node_line,
        facts.order,
        bandLabel(facts.horizontal, vertical = false),
        bandLabel(facts.vertical, vertical = true),
        action
    )
}

@Composable
private fun bandLabel(band: Placement.Band, vertical: Boolean): String {
    val id = if (vertical) {
        when (band) {
            Placement.Band.OFF_LOW -> R.string.xp_place_v_off_low
            Placement.Band.LOW -> R.string.xp_place_v_low
            Placement.Band.MID -> R.string.xp_place_v_mid
            Placement.Band.HIGH -> R.string.xp_place_v_high
            Placement.Band.OFF_HIGH -> R.string.xp_place_v_off_high
        }
    } else {
        when (band) {
            Placement.Band.OFF_LOW -> R.string.xp_place_h_off_low
            Placement.Band.LOW -> R.string.xp_place_h_low
            Placement.Band.MID -> R.string.xp_place_h_mid
            Placement.Band.HIGH -> R.string.xp_place_h_high
            Placement.Band.OFF_HIGH -> R.string.xp_place_h_off_high
        }
    }
    return stringResource(id)
}

@Composable
internal fun whenLabel(atMs: Long, nowMs: Long): String {
    val fact = whenFact(atMs, nowMs, ZoneId.systemDefault())
    return whenText(fact)
}

@Composable
private fun whenText(fact: WhenFact): String {
    val clock = "%02d:%02d".format(fact.hour, fact.minute)
    return when (fact.kind) {
        WhenKind.JUST_NOW -> stringResource(R.string.xp_just_now)
        WhenKind.MINUTES -> stringResource(R.string.xp_minutes_ago, fact.minutes)
        WhenKind.TODAY -> stringResource(R.string.xp_today, clock)
        WhenKind.YESTERDAY -> stringResource(R.string.xp_yesterday, clock)
        WhenKind.OLDER -> stringResource(R.string.xp_older, fact.month, fact.day, clock)
    }
}

internal fun recipeTitleRes(id: StarterRecipes.Id): Int = when (id) {
    StarterRecipes.Id.CENTER_REPEAT -> R.string.xp_recipe_center
    StarterRecipes.Id.TWO_BUTTONS -> R.string.xp_recipe_sides
    StarterRecipes.Id.SCROLL_UP -> R.string.xp_recipe_scroll
    StarterRecipes.Id.TRIPLE_TAP -> R.string.xp_recipe_triple
    StarterRecipes.Id.BURST -> R.string.xp_recipe_burst
    StarterRecipes.Id.CAREFUL -> R.string.xp_recipe_careful
    StarterRecipes.Id.LIST_SETTLE -> R.string.xp_recipe_list
    StarterRecipes.Id.CHECK_IN -> R.string.xp_recipe_checkin
}

internal fun recipeSubRes(id: StarterRecipes.Id): Int = when (id) {
    StarterRecipes.Id.CENTER_REPEAT -> R.string.xp_recipe_center_sub
    StarterRecipes.Id.TWO_BUTTONS -> R.string.xp_recipe_sides_sub
    StarterRecipes.Id.SCROLL_UP -> R.string.xp_recipe_scroll_sub
    StarterRecipes.Id.TRIPLE_TAP -> R.string.xp_recipe_triple_sub
    StarterRecipes.Id.BURST -> R.string.xp_recipe_burst_sub
    StarterRecipes.Id.CAREFUL -> R.string.xp_recipe_careful_sub
    StarterRecipes.Id.LIST_SETTLE -> R.string.xp_recipe_list_sub
    StarterRecipes.Id.CHECK_IN -> R.string.xp_recipe_checkin_sub
}

@Composable
internal fun stopReasonText(view: PlaybackFacts.View): String = when (view.kind) {
    PlaybackFacts.Kind.USER_STOP -> stringResource(R.string.xp_log_user, view.cycle)
    PlaybackFacts.Kind.CYCLES_DONE -> stringResource(R.string.xp_log_cycles, view.cycle)
    PlaybackFacts.Kind.TIME_UP -> stringResource(R.string.xp_log_time, view.cycle)
    PlaybackFacts.Kind.FAILED -> if (view.error.isBlank()) {
        stringResource(R.string.xp_log_error_plain)
    } else {
        stringResource(R.string.xp_log_error, view.error)
    }
    PlaybackFacts.Kind.CLEARED -> stringResource(R.string.xp_log_cleared_run)
}

@Composable
internal fun elapsedLabel(ms: Long): String =
    if (ms < 1_000L) stringResource(R.string.xp_log_under_second) else spanLabel(ms)

internal fun currentUnsaved(): UnsavedWork {
    val active = AppStore.activeSchemeName.value
    return unsavedWork(
        LiveSession(
            type = AppStore.sessionType.value,
            nodes = AppStore.nodes.value,
            params = AppStore.params.value,
            activeName = active
        ),
        AppStore.schemes.value[active]
    )
}

@Composable
internal fun replaceMessage(work: UnsavedWork, incoming: String): String = when (work) {
    UnsavedWork.None -> ""
    is UnsavedWork.NewPoints -> stringResource(R.string.xp_replace_new, work.count, incoming)
    is UnsavedWork.Edits -> stringResource(R.string.xp_replace_edit, work.savedName, work.count, incoming)
}

internal fun t(context: Context, id: Int, vararg args: Any): String =
    if (args.isEmpty()) LocaleHelper.str(context, id) else LocaleHelper.str(context, id, *args)
