package com.wusui.androidautoclick.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wusui.androidautoclick.BuildConfig
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.ClickPresets
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.overlay.OffscreenEdge
import com.wusui.androidautoclick.overlay.OverlayGeometry
import com.wusui.androidautoclick.overlay.PointRef
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.overlay.ScreenSize
import com.wusui.androidautoclick.service.OverlayService
import com.wusui.androidautoclick.ui.components.ActionButton
import com.wusui.androidautoclick.ui.components.SectionLabel
import com.wusui.androidautoclick.ui.components.SettingsCard
import com.wusui.androidautoclick.ui.components.SettingsGroup
import com.wusui.androidautoclick.ui.components.SettingsOrder
import com.wusui.androidautoclick.ui.components.SettingsRow

@Composable
fun rememberLiveScreen(): Pair<Int, Int> {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(
        config.orientation,
        config.screenWidthDp,
        config.screenHeightDp,
        config.densityDpi
    ) {
        ScreenMetrics.realSize(context)
    }
}

@Composable
fun HomeHeader(landscape: Boolean) {
    Text(
        "AUTO-C",
        color = AppColors.text(),
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.02).em
    )
    Spacer(Modifier.height(4.dp))
    Text(
        stringResource(R.string.version_line, BuildConfig.VERSION_NAME),
        color = AppColors.secondary(),
        fontSize = 12.sp
    )
    Spacer(Modifier.height(2.dp))
    Text(
        stringResource(
            R.string.orientation_now,
            stringResource(if (landscape) R.string.orientation_landscape else R.string.orientation_portrait)
        ),
        color = AppColors.text(),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    )
}

@Composable
fun FirstRunCard() {
    val dismissed by AppStore.orientationHintDismissed.collectAsState()
    if (dismissed) return
    SettingsCard {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                stringResource(R.string.first_run_title),
                color = AppColors.text(),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.first_run_body),
                color = AppColors.secondary(),
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        }
        SettingsRow(
            title = stringResource(R.string.first_run_dismiss),
            showArrow = true,
            onClick = { AppStore.dismissOrientationHint() }
        )
    }
}

@Composable
fun RadarSection() {
    val context = LocalContext.current
    val nodes by AppStore.nodes.collectAsState()
    val (sw, sh) = rememberLiveScreen()
    val ordered = nodes.sortedBy { it.order }
    SettingsGroup(SettingsOrder.RADAR) {
    if (sw <= 1 || sh <= 1) {
        SectionLabel(stringResource(R.string.section_radar))
        SettingsCard {
            SettingsRow(title = stringResource(R.string.screen_reading))
        }
        return@SettingsGroup
    }
    val screen = ScreenSize(sw, sh)
    val marks = OverlayGeometry.marksOutside(
        ordered.map { PointRef(it.id, it.order, it.x, it.y) },
        screen
    )
    val markById = marks.associateBy { it.id }
    val off = marks.size
    SectionLabel(
        text = if (off > 0) stringResource(R.string.radar_off_title, off) else stringResource(R.string.section_radar),
        emphasize = off > 0
    )
    SettingsCard {
        when {
            ordered.isEmpty() -> {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        stringResource(R.string.radar_empty_title),
                        color = AppColors.text(),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.radar_empty_body),
                        color = AppColors.secondary(),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }
            else -> {
                if (off == 0) {
                    Text(
                        stringResource(R.string.radar_all_inside, ordered.size),
                        color = AppColors.secondary(),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                } else {
                    Text(
                        stringResource(R.string.radar_off_body),
                        color = AppColors.secondary(),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                ordered.forEach { node ->
                    val mark = markById[node.id]
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(
                                        R.string.radar_point_line,
                                        node.order,
                                        stringResource(kindLabel(node.kind))
                                    ),
                                    color = AppColors.text(),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(Modifier.height(2.dp))
                                val coord = stringResource(R.string.radar_point_xy, node.x.toInt(), node.y.toInt())
                                val where = if (mark == null) {
                                    coord
                                } else {
                                    coord + " · " + stringResource(
                                        R.string.radar_point_off,
                                        stringResource(edgeLabel(mark.edge)),
                                        mark.overflowPx
                                    )
                                }
                                Text(where, color = AppColors.secondary(), fontSize = 12.sp, lineHeight = 16.sp)
                            }
                            if (mark != null) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.action_pull_one),
                                    color = AppColors.text(),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable {
                                        val moved = AppStore.pullNodeOnto(node.id, sw, sh)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.toast_pulled, if (moved) 1 else 0),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
                if (off > 0) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        val source = AppStore.reflowSource(sw, sh)
                        if (source != null) {
                            Text(
                                stringResource(R.string.reflow_hint),
                                color = AppColors.secondary(),
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            ActionButton(
                                label = stringResource(R.string.action_reflow),
                                onClick = {
                                    val ok = AppStore.reflowPointsTo(sw, sh)
                                    Toast.makeText(
                                        context,
                                        context.getString(if (ok) R.string.toast_reflowed else R.string.toast_reflow_skip),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                            Spacer(Modifier.height(8.dp))
                        } else {
                            Text(
                                stringResource(R.string.reflow_unavailable),
                                color = AppColors.secondary(),
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        ActionButton(
                            label = stringResource(R.string.action_pull_all),
                            onClick = {
                                val n = AppStore.pullAllOnto(sw, sh)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.toast_pulled, n),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
fun RhythmSection() {
    val context = LocalContext.current
    SettingsGroup(SettingsOrder.RHYTHMS) {
    SectionLabel(stringResource(R.string.section_rhythms))
    Text(
        stringResource(R.string.rhythm_hint),
        color = AppColors.secondary(),
        fontSize = 12.sp,
        lineHeight = 16.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
    SettingsCard {
        ClickPresets.all.forEach { preset ->
            val title = stringResource(presetTitle(preset.id))
            SettingsRow(
                title = title,
                subtitle = stringResource(presetSubtitle(preset.id)),
                trailing = stringResource(R.string.apply),
                showArrow = true,
                onClick = {
                    AppStore.applyPreset(preset)
                    Toast.makeText(
                        context,
                        context.getString(R.string.toast_preset, title),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }
    }
}

@Composable
fun SchemeSection() {
    val context = LocalContext.current
    val schemes by AppStore.schemes.collectAsState()
    val names = schemes.keys.sorted()
    val overlayRunning by OverlayService.runningFlow.collectAsState()
    SettingsGroup(SettingsOrder.SCHEMES) {
    SectionLabel(stringResource(R.string.section_schemes_home))
    SettingsCard {
        if (names.isEmpty()) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    stringResource(R.string.scheme_empty_title),
                    color = AppColors.text(),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.scheme_empty_body),
                    color = AppColors.secondary(),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        } else {
            names.forEach { name ->
                val scheme = schemes[name] ?: return@forEach
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(name, color = AppColors.text(), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(R.string.scheme_meta, scheme.type.label(), scheme.nodes.size),
                            color = AppColors.secondary(),
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        stringResource(R.string.scheme_load),
                        color = AppColors.text(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable {
                                if (AppStore.useScheme(name)) {
                                    val msg = if (overlayRunning) {
                                        context.getString(R.string.toast_loaded, name)
                                    } else {
                                        context.getString(R.string.scheme_loaded_idle, name)
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                    Text(
                        stringResource(R.string.action_delete),
                        color = AppColors.danger,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable {
                                AppStore.deleteScheme(name)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.toast_scheme_deleted, name),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
    }
}

@Composable
fun GuideSection() {
    SettingsGroup(SettingsOrder.GUIDE) {
    SectionLabel(stringResource(R.string.section_guide))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.guide_rotate_title),
            subtitle = stringResource(R.string.guide_rotate_body),
            paragraph = true
        )
        SettingsRow(
            title = stringResource(R.string.guide_find_title),
            subtitle = stringResource(R.string.guide_find_body),
            paragraph = true
        )
        SettingsRow(
            title = stringResource(R.string.guide_bar_title),
            subtitle = stringResource(R.string.guide_bar_body),
            paragraph = true
        )
        SettingsRow(
            title = stringResource(R.string.guide_record_title),
            subtitle = stringResource(R.string.guide_record_body),
            paragraph = true
        )
        SettingsRow(
            title = stringResource(R.string.guide_root_title),
            subtitle = stringResource(R.string.guide_root_body),
            paragraph = true
        )
    }
    }
}

@Composable
fun RecenterRow(overlayRunning: Boolean) {
    val context = LocalContext.current
    SettingsRow(
        title = stringResource(R.string.action_recenter_bar),
        subtitle = if (overlayRunning) {
            stringResource(R.string.recenter_sub)
        } else {
            stringResource(R.string.recenter_need_bar)
        },
        showArrow = overlayRunning,
        onClick = if (overlayRunning) {
            {
                context.startService(
                    Intent(context, OverlayService::class.java).setAction(OverlayService.ACTION_RECENTER)
                )
            }
        } else {
            null
        }
    )
}

private fun kindLabel(kind: NodeKind): Int = when (kind) {
    NodeKind.CLICK -> R.string.kind_click
    NodeKind.DRAG_START -> R.string.kind_drag_start
    NodeKind.DRAG_END -> R.string.kind_drag_end
}

private fun edgeLabel(edge: OffscreenEdge): Int = when (edge) {
    OffscreenEdge.LEFT -> R.string.edge_left
    OffscreenEdge.RIGHT -> R.string.edge_right
    OffscreenEdge.TOP -> R.string.edge_top
    OffscreenEdge.BOTTOM -> R.string.edge_bottom
}

private fun presetTitle(id: String): Int = when (id) {
    "burst" -> R.string.rhythm_burst
    "signin" -> R.string.rhythm_signin
    "page" -> R.string.rhythm_page
    else -> R.string.rhythm_human
}

private fun presetSubtitle(id: String): Int = when (id) {
    "burst" -> R.string.rhythm_burst_sub
    "signin" -> R.string.rhythm_signin_sub
    "page" -> R.string.rhythm_page_sub
    else -> R.string.rhythm_human_sub
}
