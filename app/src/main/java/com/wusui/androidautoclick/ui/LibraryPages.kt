package com.wusui.androidautoclick.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.content.Placement
import com.wusui.androidautoclick.content.SchemeCodec
import com.wusui.androidautoclick.content.SchemeLibrary
import com.wusui.androidautoclick.content.SessionPlans
import com.wusui.androidautoclick.content.StarterRecipes
import com.wusui.androidautoclick.content.UnsavedWork
import com.wusui.androidautoclick.content.applyReplacesLive
import com.wusui.androidautoclick.content.loadReplacesLive
import com.wusui.androidautoclick.content.mustConfirmReplace
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.root.RootStatus
import com.wusui.androidautoclick.service.OverlayService
import com.wusui.androidautoclick.ui.components.SectionLabel
import com.wusui.androidautoclick.ui.components.SettingsCard
import com.wusui.androidautoclick.ui.components.SettingsRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun RecipePage(
    recipeKey: String,
    onBack: () -> Unit,
    onFlash: (String, Boolean) -> Unit,
    startOverlay: () -> Unit,
    applySafeDrawing: Boolean = true
) {
    val context = LocalContext.current
    val id = StarterRecipes.Id.fromKey(recipeKey)
    val (width, height) = rememberScreenPx()
    val draft = remember(id, width, height) {
        id?.let { StarterRecipes.materialize(it, width, height) }
    }
    val perms = rememberPerms()
    val overlayRunning by OverlayService.runningFlow.collectAsState()
    val backend by AppStore.clickBackend.collectAsState()
    val rootStatus by RootClickBackend.status.collectAsState()
    val engine by ClickEngine.status.collectAsState()
    var feedback by remember { mutableStateOf("") }
    var feedbackError by remember { mutableStateOf(false) }
    var applied by remember { mutableStateOf(false) }
    var pendingSaveOnly by remember { mutableStateOf<Boolean?>(null) }
    var pendingWork by remember { mutableStateOf<UnsavedWork>(UnsavedWork.None) }

    PageScaffold(
        title = if (id == null) stringResource(R.string.xp_section_recipes) else stringResource(recipeTitleRes(id)),
        onBack = onBack,
        helpText = id?.let { stringResource(recipeSubRes(it)) },
        applySafeDrawing = applySafeDrawing
    ) {
        if (id == null) {
            SettingsCard {
                SettingsRow(title = stringResource(R.string.xp_recipe_missing))
            }
            return@PageScaffold
        }
        if (draft == null) {
            SettingsCard {
                SettingsRow(
                    title = stringResource(R.string.xp_recipe_no_screen),
                    titleColor = AppColors.danger
                )
            }
            return@PageScaffold
        }
        SectionLabel(stringResource(R.string.xp_recipe_what))
        SettingsCard {
            SettingsRow(title = paramsLine(draft.params))
            if (draft.nodes.any { it.kind != NodeKind.CLICK }) {
                SettingsRow(title = stringResource(R.string.xp_swipe_ms, draft.params.swipeDurationMs))
            }
            val (shown, hidden) = Placement.listed(draft.nodes)
            shown.forEach { node ->
                SettingsRow(title = nodeLine(node, width, height))
            }
            if (hidden > 0) {
                SettingsRow(title = stringResource(R.string.xp_scheme_more, hidden))
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            PaddedAction(stringResource(R.string.xp_recipe_apply)) {
                if (applied) return@PaddedAction
                if (askBeforeReplace(saveOnly = false, perms, overlayRunning, backend == ClickBackend.ROOT, rootStatus == RootStatus.AUTHORIZED, engine.running, engine.recording) { work ->
                    pendingSaveOnly = false
                    pendingWork = work
                }) return@PaddedAction
                val wrote = applyDraft(
                    context = context,
                    draft = draft,
                    saveOnly = false,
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
                    onLeave = onFlash
                )
                if (wrote) applied = true
            }
            PaddedAction(stringResource(R.string.xp_recipe_save)) {
                if (applied) return@PaddedAction
                val wrote = applyDraft(
                    context = context,
                    draft = draft,
                    saveOnly = true,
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
                    onLeave = onFlash
                )
                if (wrote) applied = true
            }
        }
        val waiting = pendingSaveOnly
        if (waiting != null) {
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsRow(title = replaceMessage(pendingWork, stringResource(recipeTitleRes(id))))
                PaddedAction(stringResource(R.string.xp_replace_go)) {
                    pendingSaveOnly = null
                    val wrote = applyDraft(
                        context = context,
                        draft = draft,
                        saveOnly = waiting,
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
                        onLeave = onFlash
                    )
                    if (wrote) applied = true
                }
                PaddedAction(stringResource(R.string.cancel)) { pendingSaveOnly = null }
            }
        }
        if (feedback.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsRow(
                    title = feedback,
                    titleColor = if (feedbackError) AppColors.danger else null
                )
            }
        }
    }
}

private fun applyDraft(
    context: Context,
    draft: StarterRecipes.Draft,
    saveOnly: Boolean,
    perms: PermSnapshot,
    overlayRunning: Boolean,
    rootMode: Boolean,
    rootAuthorized: Boolean,
    playing: Boolean,
    recording: Boolean,
    startOverlay: () -> Unit,
    onStay: (String, Boolean) -> Unit,
    onLeave: (String, Boolean) -> Unit
): Boolean {
    val gate = SessionPlans.gate(
        playing = playing,
        recording = recording,
        overlayGranted = perms.overlay,
        rootMode = rootMode,
        accessibilityOn = perms.accessibility,
        rootAuthorized = rootAuthorized
    )
    val decision = SessionPlans.decideApply(saveOnly, gate, overlayRunning)
    val title = t(context, recipeTitleRes(draft.id))
    return when (decision.plan) {
        SessionPlans.ApplyPlan.BLOCKED -> {
            onStay(blockedText(context, gate), true)
            false
        }
        SessionPlans.ApplyPlan.SAVE_ONLY -> {
            val name = AppStore.storeScheme(draft.toScheme(title), markUsed = false)
            onStay(storedText(context, name, savedOnly = true, gate = gate), name.isEmpty())
            name.isNotEmpty()
        }
        SessionPlans.ApplyPlan.SAVE_AND_WAIT -> {
            val name = AppStore.storeScheme(draft.toScheme(title), markUsed = false)
            onStay(storedText(context, name, savedOnly = false, gate = gate), name.isEmpty())
            name.isNotEmpty()
        }
        SessionPlans.ApplyPlan.UPDATE_LIVE -> {
            val name = AppStore.storeScheme(draft.toScheme(title), markUsed = true)
            if (name.isEmpty()) {
                onStay(t(context, R.string.xp_could_not_save), true)
                false
            } else {
                AppStore.openPrepared(draft.type, draft.nodes, draft.params, name)
                onLeave(t(context, R.string.xp_applied_live, name), false)
                true
            }
        }
        SessionPlans.ApplyPlan.START_SERVICE -> {
            val name = AppStore.storeScheme(draft.toScheme(title), markUsed = true)
            if (name.isEmpty()) {
                onStay(t(context, R.string.xp_could_not_save), true)
                false
            } else {
                AppStore.openPrepared(draft.type, draft.nodes, draft.params, name)
                startOverlay()
                onLeave(t(context, R.string.xp_applied_started, name), false)
                true
            }
        }
    }
}

private fun askBeforeReplace(
    saveOnly: Boolean,
    perms: PermSnapshot,
    overlayRunning: Boolean,
    rootMode: Boolean,
    rootAuthorized: Boolean,
    playing: Boolean,
    recording: Boolean,
    onAsk: (UnsavedWork) -> Unit
): Boolean {
    val gate = SessionPlans.gate(
        playing, recording, perms.overlay, rootMode, perms.accessibility, rootAuthorized
    )
    val plan = SessionPlans.decideApply(saveOnly, gate, overlayRunning).plan
    val work = currentUnsaved()
    if (!mustConfirmReplace(work, applyReplacesLive(plan))) return false
    onAsk(work)
    return true
}

private fun StarterRecipes.Draft.toScheme(name: String) = Scheme(name, type, nodes, params)

private fun blockedText(context: Context, gate: SessionPlans.Gate): String = when (gate) {
    SessionPlans.Gate.RECORDING -> t(context, R.string.xp_block_recording)
    else -> t(context, R.string.xp_block_playing)
}

private fun storedText(context: Context, name: String, savedOnly: Boolean, gate: SessionPlans.Gate): String {
    if (name.isEmpty()) return t(context, R.string.xp_could_not_save)
    if (savedOnly) return t(context, R.string.xp_saved_only, name)
    return when (gate) {
        SessionPlans.Gate.NEED_OVERLAY -> t(context, R.string.xp_saved_need_overlay, name)
        SessionPlans.Gate.NEED_ROOT -> t(context, R.string.xp_saved_need_root, name)
        else -> t(context, R.string.xp_saved_need_a11y, name)
    }
}

@Composable
internal fun SchemePage(
    name: String,
    banner: String,
    onBanner: (String) -> Unit,
    onBack: () -> Unit,
    onRenamed: (String) -> Unit,
    onFlash: (String, Boolean) -> Unit,
    startOverlay: () -> Unit,
    applySafeDrawing: Boolean = true
) {
    val context = LocalContext.current
    val schemes by AppStore.schemes.collectAsState()
    val scheme = schemes[name]
    val (width, height) = rememberScreenPx()
    val perms = rememberPerms()
    val overlayRunning by OverlayService.runningFlow.collectAsState()
    val backend by AppStore.clickBackend.collectAsState()
    val rootStatus by RootClickBackend.status.collectAsState()
    val engine by ClickEngine.status.collectAsState()
    var nameText by androidx.compose.runtime.saveable.rememberSaveable(name) { mutableStateOf(name) }
    var noteText by androidx.compose.runtime.saveable.rememberSaveable(name) { mutableStateOf(scheme?.note.orEmpty()) }
    var confirmDelete by remember(name) { mutableStateOf(false) }
    var confirmReplace by remember(name) { mutableStateOf(false) }
    var replaceWork by remember(name) { mutableStateOf<UnsavedWork>(UnsavedWork.None) }
    var feedback by remember(name) { mutableStateOf("") }
    var feedbackError by remember(name) { mutableStateOf(false) }
    val heldUndo = AppStore.peekUndo()?.takeIf { it.name == name && scheme == null }

    PageScaffold(
        title = scheme?.name ?: heldUndo?.name ?: stringResource(R.string.xp_section_library),
        onBack = onBack,
        applySafeDrawing = applySafeDrawing
    ) {
        if (banner.isNotBlank()) {
            SettingsCard {
                SettingsRow(title = banner, trailing = stringResource(R.string.xp_dismiss), showArrow = true) {
                    onBanner("")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (scheme == null) {
            if (heldUndo != null) {
                SettingsCard {
                    SettingsRow(
                        title = stringResource(R.string.xp_undo_title, heldUndo.name),
                        helpText = stringResource(R.string.xp_undo_body)
                    )
                    PaddedAction(stringResource(R.string.xp_undo)) {
                        val snapshot = AppStore.peekUndo() ?: return@PaddedAction
                        val restored = AppStore.restoreScheme(snapshot)
                        if (restored.isEmpty()) {
                            feedback = t(context, R.string.xp_could_not_save)
                            feedbackError = true
                            return@PaddedAction
                        }
                        AppStore.takeUndo()
                        val message = if (restored == snapshot.name) {
                            t(context, R.string.xp_undo_done, restored)
                        } else {
                            t(context, R.string.xp_undo_renamed, restored)
                        }
                        feedback = message
                        feedbackError = false
                        onBanner(message)
                        if (restored != name) onRenamed(restored)
                    }
                }
            } else {
                SettingsCard {
                    SettingsRow(title = stringResource(R.string.xp_scheme_missing, name))
                }
            }
            if (feedback.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                SettingsCard {
                    SettingsRow(title = feedback, titleColor = if (feedbackError) AppColors.danger else null)
                }
            }
            return@PageScaffold
        }
        SettingsCard {
            SettingsRow(
                title = stringResource(scheme.type.labelRes()),
                subtitle = paramsLine(scheme.params)
            )
            if (scheme.nodes.any { it.kind != NodeKind.CLICK }) {
                SettingsRow(title = stringResource(R.string.xp_swipe_ms, scheme.params.swipeDurationMs))
            }
            val outside = Placement.outsideCount(scheme.nodes, width, height)
            SettingsRow(
                title = when {
                    outside < 0 -> stringResource(R.string.xp_scheme_screen_unknown)
                    outside > 0 -> stringResource(R.string.xp_scheme_offscreen, outside)
                    else -> stringResource(R.string.xp_scheme_onscreen)
                },
                titleColor = if (outside > 0) AppColors.danger else null
            )
        }
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.xp_scheme_steps))
        SettingsCard {
            if (scheme.nodes.isEmpty()) {
                SettingsRow(title = stringResource(R.string.xp_scheme_no_steps))
            } else {
                val (shown, hidden) = Placement.listed(scheme.nodes.sortedBy { it.order })
                shown.forEach { node ->
                    SettingsRow(title = nodeLine(node, width, height))
                }
                if (hidden > 0) SettingsRow(title = stringResource(R.string.xp_scheme_more, hidden))
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.xp_scheme_rename))
        SettingsCard {
            LineField(nameText, { nameText = it }, stringResource(R.string.scheme_name_hint))
            PaddedAction(stringResource(R.string.xp_scheme_rename_save)) {
                when (val edit = AppStore.renameScheme(name, nameText)) {
                    is SchemeLibrary.Rename.Ok -> {
                        feedback = ""
                        onBanner(t(context, R.string.xp_scheme_renamed, edit.name))
                        onRenamed(edit.name)
                    }
                    SchemeLibrary.Rename.Empty -> {
                        feedback = t(context, R.string.xp_scheme_name_empty)
                        feedbackError = true
                    }
                    SchemeLibrary.Rename.TooLong -> {
                        feedback = t(context, R.string.xp_scheme_name_long)
                        feedbackError = true
                    }
                    SchemeLibrary.Rename.Duplicate -> {
                        feedback = t(context, R.string.xp_scheme_name_dup)
                        feedbackError = true
                    }
                    SchemeLibrary.Rename.Missing -> {
                        feedback = t(context, R.string.xp_scheme_missing, name)
                        feedbackError = true
                    }
                    SchemeLibrary.Rename.Unchanged -> {
                        feedback = ""
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.xp_scheme_note))
        SettingsCard {
            LineField(
                noteText,
                { noteText = it },
                stringResource(R.string.xp_scheme_note_hint),
                minHeight = 72
            )
            PaddedAction(stringResource(R.string.xp_scheme_note_save)) {
                when (val edit = AppStore.updateSchemeNote(name, noteText)) {
                    is SchemeLibrary.NoteEdit.Ok -> {
                        feedback = t(context, R.string.xp_scheme_note_saved)
                        feedbackError = false
                        noteText = edit.note
                    }
                    SchemeLibrary.NoteEdit.TooLong -> {
                        feedback = t(context, R.string.xp_scheme_note_long)
                        feedbackError = true
                    }
                    SchemeLibrary.NoteEdit.Missing -> {
                        feedback = t(context, R.string.xp_scheme_missing, name)
                        feedbackError = true
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.xp_scheme_load),
                subtitle = stringResource(R.string.xp_scheme_meta, stringResource(scheme.type.labelRes()), scheme.nodes.size),
                showArrow = true
            ) {
                if (askBeforeLoad(
                    perms, overlayRunning, backend == ClickBackend.ROOT,
                    rootStatus == RootStatus.AUTHORIZED, engine.running, engine.recording
                ) { work ->
                    replaceWork = work
                    confirmReplace = true
                }) return@SettingsRow
                loadScheme(
                    context, name, perms, overlayRunning,
                    rootMode = backend == ClickBackend.ROOT,
                    rootAuthorized = rootStatus == RootStatus.AUTHORIZED,
                    playing = engine.running,
                    recording = engine.recording,
                    startOverlay = startOverlay,
                    onStay = { text, error ->
                        feedback = text
                        feedbackError = error
                    },
                    onLeave = onFlash
                )
            }
            SettingsRow(
                title = stringResource(R.string.xp_scheme_duplicate),
                showArrow = true
            ) {
                val copy = AppStore.duplicateScheme(name)
                if (copy == null) {
                    feedback = t(context, R.string.xp_scheme_missing, name)
                    feedbackError = true
                } else {
                    onBanner(t(context, R.string.xp_scheme_duplicated, copy))
                    onRenamed(copy)
                }
            }
            if (!confirmDelete) {
                PaddedAction(stringResource(R.string.xp_scheme_delete), danger = true) { confirmDelete = true }
            } else {
                SettingsRow(
                    title = stringResource(R.string.xp_scheme_delete_confirm, scheme.name),
                    titleColor = AppColors.danger
                )
                PaddedAction(stringResource(R.string.xp_scheme_delete_yes), danger = true) {
                    val snapshot = scheme
                    AppStore.deleteScheme(snapshot.name)
                    AppStore.holdUndo(snapshot)
                    confirmDelete = false
                }
                PaddedAction(stringResource(R.string.cancel)) { confirmDelete = false }
            }
        }
        if (confirmReplace) {
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsRow(title = replaceMessage(replaceWork, scheme.name))
                PaddedAction(stringResource(R.string.xp_replace_go)) {
                    confirmReplace = false
                    loadScheme(
                        context, name, perms, overlayRunning,
                        rootMode = backend == ClickBackend.ROOT,
                        rootAuthorized = rootStatus == RootStatus.AUTHORIZED,
                        playing = engine.running,
                        recording = engine.recording,
                        startOverlay = startOverlay,
                        onStay = { text, error ->
                            feedback = text
                            feedbackError = error
                        },
                        onLeave = onFlash
                    )
                }
                PaddedAction(stringResource(R.string.cancel)) { confirmReplace = false }
            }
        }
        if (feedback.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsRow(title = feedback, titleColor = if (feedbackError) AppColors.danger else null)
            }
        }
    }
}

internal fun askBeforeLoad(
    perms: PermSnapshot,
    overlayRunning: Boolean,
    rootMode: Boolean,
    rootAuthorized: Boolean,
    playing: Boolean,
    recording: Boolean,
    onAsk: (UnsavedWork) -> Unit
): Boolean {
    val gate = SessionPlans.gate(
        playing, recording, perms.overlay, rootMode, perms.accessibility, rootAuthorized
    )
    val plan = SessionPlans.decideLoad(gate, overlayRunning)
    val work = currentUnsaved()
    if (!mustConfirmReplace(work, loadReplacesLive(plan))) return false
    onAsk(work)
    return true
}

internal fun loadScheme(
    context: Context,
    name: String,
    perms: PermSnapshot,
    overlayRunning: Boolean,
    rootMode: Boolean,
    rootAuthorized: Boolean,
    playing: Boolean,
    recording: Boolean,
    startOverlay: () -> Unit,
    onStay: (String, Boolean) -> Unit,
    onLeave: (String, Boolean) -> Unit
) {
    val gate = SessionPlans.gate(playing, recording, perms.overlay, rootMode, perms.accessibility, rootAuthorized)
    when (SessionPlans.decideLoad(gate, overlayRunning)) {
        SessionPlans.LoadPlan.BLOCKED -> onStay(blockedText(context, gate), true)
        SessionPlans.LoadPlan.STAGE_ONLY -> {
            if (!AppStore.useScheme(name)) {
                onStay(t(context, R.string.xp_scheme_missing, name), true)
                return
            }
            val text = when (gate) {
                SessionPlans.Gate.NEED_OVERLAY -> t(context, R.string.xp_loaded_wait_overlay, name)
                SessionPlans.Gate.NEED_ROOT -> t(context, R.string.xp_loaded_wait_root, name)
                else -> t(context, R.string.xp_loaded_wait_a11y, name)
            }
            onLeave(text, false)
        }
        SessionPlans.LoadPlan.STAGE_AND_SHOW -> {
            if (!AppStore.useScheme(name)) {
                onStay(t(context, R.string.xp_scheme_missing, name), true)
            } else {
                onLeave(t(context, R.string.xp_loaded_live, name), false)
            }
        }
        SessionPlans.LoadPlan.STAGE_AND_START -> {
            if (!AppStore.useScheme(name)) {
                onStay(t(context, R.string.xp_scheme_missing, name), true)
            } else {
                startOverlay()
                onLeave(t(context, R.string.xp_loaded_started, name), false)
            }
        }
    }
}

private sealed interface ImportPhase {
    data object Idle : ImportPhase
    data object Checking : ImportPhase
    data class Bad(val problem: SchemeCodec.Problem) : ImportPhase
    data class Ready(val ok: SchemeCodec.Import.Ok) : ImportPhase
}

@Composable
internal fun ImportPage(
    onBack: () -> Unit,
    onDone: (String) -> Unit,
    applySafeDrawing: Boolean = true
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf<ImportPhase>(ImportPhase.Idle) }
    var committed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    PageScaffold(
        title = stringResource(R.string.xp_import_title),
        onBack = onBack,
        helpText = stringResource(R.string.xp_import_intro),
        applySafeDrawing = applySafeDrawing
    ) {
        SettingsCard {
            LineField(
                text,
                {
                    text = it
                    if (phase !is ImportPhase.Checking) phase = ImportPhase.Idle
                },
                stringResource(R.string.xp_import_hint),
                minHeight = 140
            )
            when (val current = phase) {
                ImportPhase.Checking -> SettingsRow(title = stringResource(R.string.xp_import_checking))
                is ImportPhase.Bad -> SettingsRow(
                    title = importProblemText(current.problem),
                    titleColor = AppColors.danger
                )
                is ImportPhase.Ready -> {
                    SettingsRow(title = stringResource(R.string.xp_import_preview, current.ok.schemes.size))
                    if (current.ok.renamed.isNotEmpty()) {
                        SettingsRow(title = stringResource(R.string.xp_import_renamed_h, current.ok.renamed.size))
                        current.ok.renamed.take(6).forEach { (from, to) ->
                            SettingsRow(title = stringResource(R.string.xp_import_arrow, from, to))
                        }
                        if (current.ok.renamed.size > 6) {
                            SettingsRow(title = stringResource(R.string.xp_import_more, current.ok.renamed.size - 6))
                        }
                    }
                    if (current.ok.skipped > 0) {
                        SettingsRow(title = stringResource(R.string.xp_import_skipped, current.ok.skipped))
                    }
                }
                ImportPhase.Idle -> Unit
            }
            if (phase !is ImportPhase.Checking) {
                PaddedAction(stringResource(R.string.xp_import_check)) {
                    val snapshot = text
                    val existing = AppStore.schemes.value.keys
                    phase = ImportPhase.Checking
                    scope.launch {
                        val result = try {
                            withContext(Dispatchers.Default) { SchemeCodec.preview(snapshot, existing) }
                        } catch (_: Exception) {
                            SchemeCodec.Import.Err(SchemeCodec.Problem.UNREADABLE)
                        }
                        if (text != snapshot) {
                            phase = ImportPhase.Idle
                            return@launch
                        }
                        phase = when (result) {
                            is SchemeCodec.Import.Err -> ImportPhase.Bad(result.problem)
                            is SchemeCodec.Import.Ok -> ImportPhase.Ready(result)
                        }
                    }
                }
            }
            val ready = phase as? ImportPhase.Ready
            if (ready != null) {
                PaddedAction(stringResource(R.string.xp_import_go)) {
                    if (committed) return@PaddedAction
                    committed = true
                    AppStore.commitImport(ready.ok.schemes)
                    onDone(importDoneText(context, ready.ok))
                }
            }
        }
    }
}

@Composable
private fun importProblemText(problem: SchemeCodec.Problem): String = when (problem) {
    SchemeCodec.Problem.EMPTY -> stringResource(R.string.xp_import_empty)
    SchemeCodec.Problem.TOO_LARGE -> stringResource(R.string.xp_import_huge)
    SchemeCodec.Problem.UNREADABLE -> stringResource(R.string.xp_import_bad)
    SchemeCodec.Problem.NOTHING -> stringResource(R.string.xp_import_none)
}

private fun importDoneText(context: Context, ok: SchemeCodec.Import.Ok): String {
    val parts = mutableListOf(t(context, R.string.xp_import_done, ok.schemes.size))
    if (ok.renamed.isNotEmpty()) {
        parts += t(context, R.string.xp_import_renamed_h, ok.renamed.size)
        ok.renamed.take(6).forEach { (from, to) ->
            parts += t(context, R.string.xp_import_arrow, from, to)
        }
        if (ok.renamed.size > 6) parts += t(context, R.string.xp_import_more, ok.renamed.size - 6)
    }
    if (ok.skipped > 0) parts += t(context, R.string.xp_import_skipped, ok.skipped)
    return parts.joinToString(" ")
}

@Composable
internal fun ExportPage(
    onBack: () -> Unit,
    applySafeDrawing: Boolean = true
) {
    val context = LocalContext.current
    val schemes by AppStore.schemes.collectAsState()
    val text = remember(schemes) { AppStore.exportText() }
    var feedback by remember { mutableStateOf("") }
    PageScaffold(
        title = stringResource(R.string.xp_export_title),
        onBack = onBack,
        helpText = stringResource(R.string.xp_export_intro),
        applySafeDrawing = applySafeDrawing
    ) {
        if (schemes.isEmpty()) {
            SettingsCard {
                SettingsRow(title = stringResource(R.string.xp_export_empty))
            }
            return@PageScaffold
        }
        SettingsCard {
            SelectionContainer {
                Text(
                    text,
                    color = AppColors.text(),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            PaddedAction(stringResource(R.string.xp_export_copy)) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("autoclick-schemes", text))
                feedback = t(context, R.string.xp_export_copied)
            }
            PaddedAction(stringResource(R.string.xp_export_share)) {
                try {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                        putExtra(Intent.EXTRA_SUBJECT, t(context, R.string.xp_export_share_title))
                    }
                    context.startActivity(Intent.createChooser(send, t(context, R.string.xp_export_share_title)))
                } catch (_: Exception) {
                    feedback = t(context, R.string.xp_export_share_fail)
                }
            }
            if (feedback.isNotBlank()) SettingsRow(title = feedback)
        }
    }
}
