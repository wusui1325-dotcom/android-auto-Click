package com.wusui.androidautoclick.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.content.Placement
import com.wusui.androidautoclick.content.PlayRecord
import com.wusui.androidautoclick.content.PlaybackFacts
import com.wusui.androidautoclick.content.UnsavedWork
import com.wusui.androidautoclick.content.elapsedMs
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.root.RootStatus
import com.wusui.androidautoclick.service.OverlayService
import com.wusui.androidautoclick.ui.components.SectionLabel
import com.wusui.androidautoclick.ui.components.SettingsCard
import com.wusui.androidautoclick.ui.components.SettingsRow

@Composable
internal fun RunLogPage(
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onCleared: () -> Unit,
    applySafeDrawing: Boolean = true
) {
    val records by AppStore.playLog.collectAsState()
    val now = remember(records.size) { System.currentTimeMillis() }
    var confirm by rememberSaveable { mutableStateOf(false) }
    PageScaffold(
        title = stringResource(R.string.xp_log_page),
        onBack = onBack,
        helpText = stringResource(R.string.xp_log_page_intro),
        applySafeDrawing = applySafeDrawing
    ) {
        if (records.isEmpty()) {
            SettingsCard {
                SettingsRow(
                    title = stringResource(R.string.xp_log_empty_title),
                    helpText = stringResource(R.string.xp_log_empty_body)
                )
            }
            return@PageScaffold
        }
        SettingsCard {
            records.forEach { record ->
                SettingsRow(
                    title = record.label.ifBlank { stringResource(R.string.xp_log_unnamed) },
                    subtitle = logPreview(record, now),
                    showArrow = true,
                    onClick = { onOpen(record.id) }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            if (!confirm) {
                PaddedAction(stringResource(R.string.xp_log_clear), danger = true) { confirm = true }
            } else {
                SettingsRow(title = stringResource(R.string.xp_log_confirm))
                PaddedAction(stringResource(R.string.xp_log_yes), danger = true) {
                    AppStore.clearPlayLog()
                    confirm = false
                    onCleared()
                }
                PaddedAction(stringResource(R.string.cancel)) { confirm = false }
            }
        }
    }
}

@Composable
internal fun RunLogDetailPage(
    recordId: String,
    onBack: () -> Unit,
    onFlash: (String, Boolean) -> Unit,
    startOverlay: () -> Unit,
    applySafeDrawing: Boolean = true
) {
    val context = LocalContext.current
    val records by AppStore.playLog.collectAsState()
    val schemes by AppStore.schemes.collectAsState()
    val record = records.find { it.id == recordId }
    val now = remember(recordId) { System.currentTimeMillis() }
    val perms = rememberPerms()
    val overlayRunning by OverlayService.runningFlow.collectAsState()
    val backend by AppStore.clickBackend.collectAsState()
    val rootStatus by RootClickBackend.status.collectAsState()
    val engine by ClickEngine.status.collectAsState()
    var feedback by rememberSaveable(recordId) { mutableStateOf("") }
    var feedbackError by rememberSaveable(recordId) { mutableStateOf(false) }
    var confirmReplace by remember(recordId) { mutableStateOf(false) }
    var replaceWork by remember(recordId) { mutableStateOf<UnsavedWork>(UnsavedWork.None) }

    PageScaffold(
        title = stringResource(R.string.xp_log_detail),
        onBack = onBack,
        applySafeDrawing = applySafeDrawing
    ) {
        if (record == null) {
            SettingsCard {
                SettingsRow(title = stringResource(R.string.xp_log_missing))
            }
            return@PageScaffold
        }
        val view = PlaybackFacts.viewOf(record)
        val scheme = record.label.takeIf { it.isNotBlank() }?.let { schemes[it] }
        SettingsCard {
            SettingsRow(
                title = record.label.ifBlank { stringResource(R.string.xp_log_unnamed) },
                subtitle = whenLabel(record.endedAtEpochMs, now)
            )
            SettingsRow(
                title = stringResource(R.string.xp_log_reason),
                subtitle = stopReasonText(view)
            )
            SettingsRow(title = stringResource(R.string.xp_log_actions, view.actions))
            SettingsRow(title = stringResource(R.string.xp_log_cycle_row, view.cycle))
            SettingsRow(title = stringResource(R.string.xp_log_duration, elapsedLabel(elapsedMs(record))))
            SettingsRow(
                title = stringResource(R.string.xp_log_backend),
                subtitle = if (record.backend == PlayRecord.BACKEND_ROOT) {
                    stringResource(R.string.xp_backend_root)
                } else {
                    stringResource(R.string.xp_backend_a11y)
                }
            )
        }
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.xp_log_again))
        SettingsCard {
            when {
                record.label.isBlank() -> SettingsRow(title = stringResource(R.string.xp_log_no_label))
                scheme == null -> SettingsRow(title = stringResource(R.string.xp_log_no_scheme, record.label))
                else -> {
                    SettingsRow(
                        title = stringResource(R.string.xp_log_reload),
                        subtitle = stringResource(
                            R.string.xp_scheme_meta,
                            stringResource(scheme.type.labelRes()),
                            scheme.nodes.size
                        ),
                        showArrow = true,
                        onClick = {
                            if (askBeforeLoad(
                                perms, overlayRunning, backend == ClickBackend.ROOT,
                                rootStatus == RootStatus.AUTHORIZED, engine.running, engine.recording
                            ) { work ->
                                replaceWork = work
                                confirmReplace = true
                            }) return@SettingsRow
                            loadScheme(
                                context = context,
                                name = scheme.name,
                                perms = perms,
                                overlayRunning = overlayRunning,
                                rootMode = backend == ClickBackend.ROOT,
                                rootAuthorized = rootStatus == RootStatus.AUTHORIZED,
                                playing = engine.running,
                                recording = engine.recording,
                                startOverlay = startOverlay,
                                onStay = { text, error ->
                                    feedback = text
                                    feedbackError = error
                                },
                                onLeave = { text, error ->
                                    val outside = outsideSentence(context, scheme.nodes)
                                    val combined = if (!error && outside.isNotBlank()) "$text $outside" else text
                                    onFlash(combined, error)
                                }
                            )
                        }
                    )
                }
            }
            if (confirmReplace && scheme != null) {
                SettingsRow(title = replaceMessage(replaceWork, scheme.name))
                PaddedAction(stringResource(R.string.xp_replace_go)) {
                    confirmReplace = false
                    loadScheme(
                        context = context,
                        name = scheme.name,
                        perms = perms,
                        overlayRunning = overlayRunning,
                        rootMode = backend == ClickBackend.ROOT,
                        rootAuthorized = rootStatus == RootStatus.AUTHORIZED,
                        playing = engine.running,
                        recording = engine.recording,
                        startOverlay = startOverlay,
                        onStay = { text, error ->
                            feedback = text
                            feedbackError = error
                        },
                        onLeave = { text, error ->
                            val outside = outsideSentence(context, scheme.nodes)
                            val combined = if (!error && outside.isNotBlank()) "$text $outside" else text
                            onFlash(combined, error)
                        }
                    )
                }
                PaddedAction(stringResource(R.string.cancel)) { confirmReplace = false }
            }
            if (feedback.isNotBlank()) {
                SettingsRow(
                    title = feedback,
                    titleColor = if (feedbackError) AppColors.danger else null
                )
            }
        }
    }
}

private fun outsideSentence(context: android.content.Context, nodes: List<com.wusui.androidautoclick.engine.TouchNode>): String {
    val (width, height) = try {
        ScreenMetrics.realSize(context)
    } catch (_: Exception) {
        return ""
    }
    val outside = Placement.outsideCount(nodes, width, height)
    if (outside <= 0) return ""
    return t(context, R.string.xp_scheme_offscreen, outside)
}

@Composable
private fun logPreview(record: PlayRecord, now: Long): String {
    val view = PlaybackFacts.viewOf(record)
    return stringResource(
        R.string.xp_log_line,
        whenLabel(record.endedAtEpochMs, now),
        stringResource(R.string.xp_log_actions, view.actions),
        stopReasonText(view)
    )
}
