package com.wusui.androidautoclick.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wusui.androidautoclick.BuildConfig
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.content.FixTarget
import com.wusui.androidautoclick.content.PermissionGap
import com.wusui.androidautoclick.content.PlayRecord
import com.wusui.androidautoclick.content.PlaybackCaps
import com.wusui.androidautoclick.content.PlaybackFacts
import com.wusui.androidautoclick.content.SchemeLibrary
import com.wusui.androidautoclick.content.SessionPlans
import com.wusui.androidautoclick.content.StarterRecipes
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.i18n.AppLang
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.root.RootStatus
import com.wusui.androidautoclick.service.OverlayService
import com.wusui.androidautoclick.service.PermissionHelper
import com.wusui.androidautoclick.ui.components.SectionLabel
import com.wusui.androidautoclick.ui.components.SettingsCard
import com.wusui.androidautoclick.ui.components.SettingsRow
import com.wusui.androidautoclick.ui.components.SwitchRow

@Composable
fun HomeExperience() {
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf("main") }
    var arg by rememberSaveable { mutableStateOf("") }
    var notice by rememberSaveable { mutableStateOf("") }
    var noticeError by rememberSaveable { mutableStateOf(false) }
    var schemeBanner by rememberSaveable { mutableStateOf("") }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val startFresh: (String) -> Unit = { typeName ->
        requestNotification(context, notifLauncher)
        val intent = Intent(context, OverlayService::class.java)
            .putExtra(OverlayService.EXTRA_TYPE, typeName)
        ContextCompat.startForegroundService(context, intent)
    }
    val startStaged: () -> Unit = {
        requestNotification(context, notifLauncher)
        ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
    }
    val flash: (String, Boolean) -> Unit = { text, error ->
        notice = text
        noticeError = error
        page = "main"
        arg = ""
    }
    when (page) {
        "recipe" -> RecipePage(arg, onBack = { page = "main" }, onFlash = flash, startOverlay = startStaged)
        "scheme" -> SchemePage(
            name = arg,
            banner = schemeBanner,
            onBanner = { schemeBanner = it },
            onBack = {
                AppStore.discardUndo()
                page = "main"
                schemeBanner = ""
            },
            onRenamed = { arg = it },
            onFlash = flash,
            startOverlay = startStaged
        )
        "import" -> ImportPage(onBack = { page = "main" }, onDone = { flash(it, false) })
        "export" -> ExportPage(onBack = { page = "main" })
        "log" -> RunLogPage(
            onBack = { page = "main" },
            onOpen = { page = "logitem"; arg = it },
            onCleared = { flash(t(context, R.string.xp_log_cleared), false) }
        )
        "logitem" -> RunLogDetailPage(
            recordId = arg,
            onBack = { page = "log" },
            onFlash = flash,
            startOverlay = startStaged
        )
        else -> HomeMain(
            notice = notice,
            noticeError = noticeError,
            onDismissNotice = { notice = "" },
            onOpenRecipe = { page = "recipe"; arg = it },
            onOpenScheme = { schemeBanner = ""; page = "scheme"; arg = it },
            onImport = { page = "import" },
            onExport = { page = "export" },
            onOpenLog = { page = "log"; arg = "" },
            onStartFresh = startFresh,
            onStartStaged = startStaged,
            onNotice = flash
        )
    }
}

private fun requestNotification(
    context: Context,
    launcher: androidx.activity.result.ActivityResultLauncher<String>
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED
    ) {
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
private fun HomeMain(
    notice: String,
    noticeError: Boolean,
    onDismissNotice: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onOpenScheme: (String) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onOpenLog: () -> Unit,
    onStartFresh: (String) -> Unit,
    onStartStaged: () -> Unit,
    onNotice: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val perms = rememberPerms()
    var pickType by rememberSaveable { mutableStateOf(false) }
    var frameW by remember { mutableIntStateOf(0) }
    var frameH by remember { mutableIntStateOf(0) }
    val configuration = LocalConfiguration.current
    LaunchedEffect(
        configuration.orientation,
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.densityDpi
    ) {
        val (w, h) = ScreenMetrics.realSize(context)
        frameW = w
        frameH = h
    }
    val overlayRunning by OverlayService.runningFlow.collectAsState()
    val barVertical by AppStore.barVertical.collectAsState()
    val barSize by AppStore.barSize.collectAsState()
    val language by AppStore.language.collectAsState()
    val clickBackend by AppStore.clickBackend.collectAsState()
    val clickHaptic by AppStore.clickHaptic.collectAsState()
    val rootStatus by RootClickBackend.status.collectAsState()
    val rootBusy by RootClickBackend.busy.collectAsState()
    val schemes by AppStore.schemes.collectAsState()
    val playLog by AppStore.playLog.collectAsState()
    val params by AppStore.params.collectAsState()
    val sessionOpen by AppStore.sessionOpen.collectAsState()
    val sessionType by AppStore.sessionType.collectAsState()
    val nodes by AppStore.nodes.collectAsState()
    val activeName by AppStore.activeSchemeName.collectAsState()
    val ready = perms.overlay && when (clickBackend) {
        ClickBackend.ACCESSIBILITY -> perms.accessibility
        ClickBackend.ROOT -> rootStatus == RootStatus.AUTHORIZED
    }
    val currentLang = AppLang.fromTag(language)
    val rootStatusLabel = when (rootStatus) {
        RootStatus.NOT_DETECTED -> stringResource(R.string.root_status_not_detected)
        RootStatus.NEED_GRANT -> stringResource(R.string.root_status_need_grant)
        RootStatus.AUTHORIZED -> stringResource(R.string.root_status_authorized)
        RootStatus.DENIED -> stringResource(R.string.root_status_denied)
    }
    val staged = SessionPlans.startChoice(sessionOpen, nodes.size) == SessionPlans.StartChoice.RESUME_STAGED
    val startSubtitle = when {
        staged && activeName.isNotBlank() -> stringResource(R.string.xp_staged_sub, activeName)
        staged -> stringResource(R.string.xp_staged_unnamed)
        !perms.overlay && clickBackend == ClickBackend.ACCESSIBILITY && !perms.accessibility ->
            stringResource(R.string.start_need_perm)
        !perms.overlay -> stringResource(R.string.start_need_overlay)
        clickBackend == ClickBackend.ACCESSIBILITY && !perms.accessibility ->
            stringResource(R.string.start_need_perm)
        clickBackend == ClickBackend.ROOT && rootStatus != RootStatus.AUTHORIZED ->
            stringResource(R.string.start_need_root)
        clickBackend == ClickBackend.ROOT -> stringResource(R.string.start_ready_root_sub)
        else -> stringResource(R.string.start_ready_sub)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.bg())
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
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
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.current_screen_frame, frameW, frameH),
            color = AppColors.secondary(),
            fontSize = 12.sp
        )
        Spacer(Modifier.height(20.dp))

        if (notice.isNotBlank()) {
            SettingsCard {
                SettingsRow(
                    title = notice,
                    titleColor = if (noticeError) AppColors.danger else null,
                    trailing = stringResource(R.string.xp_dismiss),
                    showArrow = true,
                    onClick = onDismissNotice
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        RecoveryCard(
            perms = perms,
            rootMode = clickBackend == ClickBackend.ROOT,
            rootAuthorized = rootStatus == RootStatus.AUTHORIZED,
            rootBusy = rootBusy
        )
        PrepSection(
            perms = perms,
            rootMode = clickBackend == ClickBackend.ROOT,
            rootAuthorized = rootStatus == RootStatus.AUTHORIZED,
            hasPlaced = schemes.isNotEmpty() || playLog.isNotEmpty() || staged
        )
        Spacer(Modifier.height(16.dp))

        SectionLabel(stringResource(R.string.section_permissions))
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.a11y_title),
                subtitle = when {
                    clickBackend == ClickBackend.ROOT && perms.accessibility ->
                        stringResource(R.string.a11y_on_root_mode)
                    clickBackend == ClickBackend.ROOT && !perms.accessibility ->
                        stringResource(R.string.a11y_off_root_mode)
                    perms.accessibility -> stringResource(R.string.a11y_on)
                    else -> stringResource(R.string.a11y_off_hint)
                },
                trailing = if (perms.accessibility) "✓" else stringResource(R.string.go_enable),
                showArrow = !perms.accessibility,
                onClick = { if (!perms.accessibility) PermissionHelper.openAccessibilitySettings(context) }
            )
            SettingsRow(
                title = stringResource(R.string.overlay_title),
                subtitle = if (perms.overlay) stringResource(R.string.overlay_on) else stringResource(R.string.overlay_off_hint),
                trailing = if (perms.overlay) "✓" else stringResource(R.string.go_enable),
                showArrow = !perms.overlay,
                onClick = { if (!perms.overlay) PermissionHelper.openOverlaySettings(context) }
            )
        }
        Spacer(Modifier.height(16.dp))

        SectionLabel(stringResource(R.string.section_click_method))
        SettingsCard {
            val a11ySelected = clickBackend == ClickBackend.ACCESSIBILITY
            SettingsRow(
                title = stringResource(R.string.click_method_a11y),
                subtitle = stringResource(R.string.click_method_a11y_sub),
                trailing = if (a11ySelected) "✓" else "",
                showArrow = !a11ySelected,
                onClick = { AppStore.setClickBackend(ClickBackend.ACCESSIBILITY) }
            )
            val rootSelected = clickBackend == ClickBackend.ROOT
            SettingsRow(
                title = stringResource(R.string.click_method_root),
                subtitle = stringResource(R.string.click_method_root_sub),
                trailing = when {
                    rootBusy -> "…"
                    rootSelected && rootStatus == RootStatus.AUTHORIZED -> "✓"
                    else -> rootStatusLabel
                },
                showArrow = !rootSelected || rootStatus != RootStatus.AUTHORIZED,
                onClick = {
                    AppStore.setClickBackend(ClickBackend.ROOT)
                    if (rootStatus != RootStatus.AUTHORIZED && !rootBusy) {
                        RootClickBackend.requestAccess(context)
                    }
                }
            )
            SwitchRow(
                title = stringResource(R.string.click_haptic),
                checked = clickHaptic,
                onChange = { AppStore.setClickHaptic(it) }
            )
            SettingsRow(title = stringResource(R.string.root_record_hint))
        }
        Spacer(Modifier.height(16.dp))

        RecipeList(onOpenRecipe)
        Spacer(Modifier.height(16.dp))
        LibrarySection(
            schemes = AppStore.sortedSchemes(),
            activeName = if (sessionOpen) activeName else "",
            onOpen = onOpenScheme,
            onImport = onImport,
            onExport = onExport
        )
        Spacer(Modifier.height(16.dp))
        CapSection(params.stopAfterMs) { ms ->
            AppStore.updateParams { it.copy(stopAfterMs = ms) }
            onNotice(t(context, R.string.xp_cap_set, t(context, spanRes(ms), *spanArgs(ms))), false)
        }
        Spacer(Modifier.height(16.dp))
        LogSection(playLog, onOpenLog)
        Spacer(Modifier.height(16.dp))

        SectionLabel(stringResource(R.string.section_language))
        SettingsCard {
            AppLang.entries.forEach { lang ->
                val selected = lang == currentLang
                SettingsRow(
                    title = stringResource(lang.labelRes()),
                    trailing = if (selected) "✓" else "",
                    showArrow = !selected,
                    onClick = {
                        if (!selected) {
                            AppStore.setLanguage(lang.tag)
                            (context as? Activity)?.recreate()
                        }
                    }
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        RadarSection()
        Spacer(Modifier.height(16.dp))
        RhythmSection()
        Spacer(Modifier.height(16.dp))

        SectionLabel(stringResource(R.string.section_control_bar))
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.bar_orientation),
                subtitle = if (barVertical) stringResource(R.string.bar_vertical_now) else stringResource(R.string.bar_horizontal_now),
                trailing = if (barVertical) stringResource(R.string.bar_to_horizontal) else stringResource(R.string.bar_to_vertical),
                showArrow = true,
                onClick = { AppStore.setBarVertical(!barVertical) }
            )
            val sizeLabel = when (barSize) {
                0 -> stringResource(R.string.size_s)
                2 -> stringResource(R.string.size_l)
                else -> stringResource(R.string.size_m)
            }
            SettingsRow(
                title = stringResource(R.string.bar_size),
                subtitle = stringResource(R.string.bar_size_hint, sizeLabel),
                trailing = sizeLabel,
                showArrow = true,
                onClick = { AppStore.setBarSize((barSize + 1) % 3) }
            )
            RecenterRow(overlayRunning)
        }
        Spacer(Modifier.height(16.dp))

        if (!overlayRunning && params.cycleCount <= 0 && params.stopAfterMs <= 0L) {
            SettingsCard {
                SettingsRow(
                    title = stringResource(R.string.xp_uncapped_title),
                    subtitle = stringResource(R.string.xp_uncapped_sub),
                    showArrow = true,
                    onClick = {
                        AppStore.updateParams { it.copy(stopAfterMs = PlaybackCaps.SEC_30) }
                        onNotice(t(context, R.string.xp_cap_set, t(context, R.string.xp_cap_30)), false)
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        val countdownParams by AppStore.params.collectAsState()
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.params_countdown),
                subtitle = stringResource(R.string.params_countdown_sub),
                trailing = if (countdownParams.startCountdownSec <= 0) {
                    stringResource(R.string.params_countdown_immediate)
                } else {
                    stringResource(R.string.params_countdown_choice, countdownParams.startCountdownSec)
                },
                showArrow = true,
                onClick = {
                    AppStore.updateParams {
                        it.copy(startCountdownSec = com.wusui.androidautoclick.engine.StartCountdown.next(it.startCountdownSec))
                    }
                }
            )
        }
        Spacer(Modifier.height(16.dp))
        SectionLabel(stringResource(R.string.section_start))
        SettingsCard {
            if (overlayRunning) {
                SettingsRow(
                    title = stringResource(R.string.bar_running_title),
                    subtitle = stringResource(R.string.bar_running_sub),
                    trailing = stringResource(R.string.close),
                    showArrow = true,
                    onClick = {
                        context.startService(
                            Intent(context, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE)
                        )
                    }
                )
            } else if (sessionOpen && !staged) {
                SettingsRow(
                    title = stringResource(R.string.resume_session),
                    subtitle = stringResource(
                        R.string.resume_session_sub,
                        stringResource(sessionType.labelRes()),
                        nodes.size
                    ),
                    trailing = stringResource(R.string.start),
                    showArrow = true,
                    onClick = {
                        if (!ready) {
                            openMissing(
                                context,
                                PermissionGap.firstMissing(
                                    overlayGranted = perms.overlay,
                                    rootMode = clickBackend == ClickBackend.ROOT,
                                    accessibilityOn = perms.accessibility,
                                    rootAuthorized = rootStatus == RootStatus.AUTHORIZED
                                ),
                                rootBusy
                            )
                            return@SettingsRow
                        }
                        onStartStaged()
                    }
                )
                SettingsRow(
                    title = stringResource(R.string.new_session),
                    subtitle = startSubtitle,
                    trailing = stringResource(R.string.start),
                    showArrow = true,
                    onClick = {
                        AppStore.endSession()
                        pickType = ready
                    }
                )
            } else {
                SettingsRow(
                    title = stringResource(R.string.start_autoc_title),
                    subtitle = startSubtitle,
                    trailing = stringResource(R.string.start),
                    showArrow = true,
                    onClick = {
                        if (!ready) {
                            openMissing(
                                context,
                                PermissionGap.firstMissing(
                                    overlayGranted = perms.overlay,
                                    rootMode = clickBackend == ClickBackend.ROOT,
                                    accessibilityOn = perms.accessibility,
                                    rootAuthorized = rootStatus == RootStatus.AUTHORIZED
                                ),
                                rootBusy
                            )
                            return@SettingsRow
                        }
                        if (staged) onStartStaged() else pickType = true
                    }
                )
                if (staged) {
                    SettingsRow(
                        title = stringResource(R.string.xp_staged_drop),
                        subtitle = stringResource(R.string.xp_staged_drop_sub),
                        showArrow = true,
                        onClick = {
                            AppStore.endSession()
                            pickType = ready
                            onNotice(t(context, R.string.xp_staged_dropped), false)
                        }
                    )
                }
            }
        }

        if (pickType && ready && !overlayRunning && !staged) {
            Spacer(Modifier.height(12.dp))
            SectionLabel(stringResource(R.string.section_start_type))
            SettingsCard {
                com.wusui.androidautoclick.engine.SessionType.entries.forEach { type ->
                    SettingsRow(
                        title = stringResource(type.labelRes()),
                        subtitle = when (type) {
                            com.wusui.androidautoclick.engine.SessionType.SINGLE -> stringResource(R.string.session_single_sub)
                            com.wusui.androidautoclick.engine.SessionType.MULTI -> stringResource(R.string.session_multi_sub)
                            com.wusui.androidautoclick.engine.SessionType.RECORD -> stringResource(
                                if (clickBackend == ClickBackend.ROOT) R.string.session_record_sub_root
                                else R.string.session_record_sub
                            )
                        },
                        showArrow = true,
                        onClick = {
                            pickType = false
                            onStartFresh(type.name)
                        }
                    )
                }
                SettingsRow(title = stringResource(R.string.cancel), onClick = { pickType = false })
            }
        }

        Spacer(Modifier.height(16.dp))
        TroubleSection()
        Spacer(Modifier.height(16.dp))
        GuideSection()
        Spacer(Modifier.height(16.dp))
        SectionLabel(stringResource(R.string.section_help))
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.help_title),
                subtitle = stringResource(R.string.help_body)
            )
        }
        Spacer(Modifier.height(16.dp))
        SectionLabel(stringResource(R.string.section_about))
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.about_title),
                subtitle = stringResource(R.string.about_body, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PrepSection(
    perms: PermSnapshot,
    rootMode: Boolean,
    rootAuthorized: Boolean,
    hasPlaced: Boolean
) {
    val methodDone = if (rootMode) rootAuthorized else perms.accessibility
    val ready = perms.overlay && methodDone
    SectionLabel(if (ready) stringResource(R.string.xp_prep_ready) else stringResource(R.string.xp_section_prep))
    Intro(if (ready) stringResource(R.string.xp_prep_intro) else stringResource(R.string.xp_prep_status))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.xp_prep_overlay),
            subtitle = if (perms.overlay) stringResource(R.string.xp_prep_overlay_ok) else stringResource(R.string.xp_prep_overlay_need),
            trailing = if (perms.overlay) "✓" else ""
        )
        val methodSub = when {
            rootMode && rootAuthorized -> stringResource(R.string.xp_prep_root_ok)
            rootMode -> stringResource(R.string.xp_prep_root_need)
            perms.accessibility -> stringResource(R.string.xp_prep_a11y_ok)
            else -> stringResource(R.string.xp_prep_a11y_need)
        }
        SettingsRow(
            title = stringResource(R.string.xp_prep_method),
            subtitle = methodSub,
            trailing = if (methodDone) "✓" else ""
        )
        SettingsRow(
            title = stringResource(R.string.xp_prep_place),
            subtitle = if (hasPlaced) stringResource(R.string.xp_prep_place_ok) else stringResource(R.string.xp_prep_place_need),
            trailing = if (hasPlaced) "✓" else ""
        )
    }
}

@Composable
private fun RecipeList(onOpen: (String) -> Unit) {
    SectionLabel(stringResource(R.string.xp_section_recipes))
    Intro(stringResource(R.string.xp_recipes_intro))
    SettingsCard {
        StarterRecipes.Id.entries.forEach { id ->
            SettingsRow(
                title = stringResource(recipeTitleRes(id)),
                subtitle = stringResource(recipeSubRes(id)),
                trailing = stringResource(R.string.xp_open),
                showArrow = true,
                onClick = { onOpen(id.key) }
            )
        }
    }
}

@Composable
private fun LibrarySection(
    schemes: List<com.wusui.androidautoclick.engine.Scheme>,
    activeName: String,
    onOpen: (String) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit
) {
    val now = System.currentTimeMillis()
    val finding = schemes.size >= SchemeLibrary.FIND_WHEN_AT_LEAST
    var query by rememberSaveable { mutableStateOf("") }
    var sortRecent by rememberSaveable { mutableStateOf(true) }
    val sort = if (sortRecent) SchemeLibrary.Sort.RECENT else SchemeLibrary.Sort.NAME
    val result = if (finding) {
        SchemeLibrary.query(schemes, query, sort)
    } else {
        SchemeLibrary.Query(SchemeLibrary.sortedForDisplay(schemes), schemes.size)
    }
    SectionLabel(stringResource(R.string.xp_section_library))
    Intro(stringResource(R.string.xp_library_intro))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.xp_library_import),
            showArrow = true,
            onClick = onImport
        )
        SettingsRow(
            title = stringResource(R.string.xp_library_export),
            subtitle = if (schemes.isEmpty()) {
                stringResource(R.string.xp_library_export_empty)
            } else {
                stringResource(R.string.xp_library_count, schemes.size)
            },
            showArrow = true,
            onClick = onExport
        )
        if (finding) {
            LineField(query, { query = it }, stringResource(R.string.xp_search_hint))
            SettingsRow(
                title = stringResource(R.string.xp_sort_row),
                subtitle = if (sortRecent) {
                    stringResource(R.string.xp_sort_recent)
                } else {
                    stringResource(R.string.xp_sort_name)
                },
                trailing = if (sortRecent) {
                    stringResource(R.string.xp_sort_to_name)
                } else {
                    stringResource(R.string.xp_sort_to_recent)
                },
                showArrow = true,
                onClick = { sortRecent = !sortRecent }
            )
        }
        when {
            schemes.isEmpty() -> SettingsRow(
                title = stringResource(R.string.xp_library_empty_title),
                subtitle = stringResource(R.string.xp_library_empty_body)
            )
            finding && query.trim().isNotEmpty() && result.matches.isNotEmpty() -> {
                SettingsRow(
                    title = stringResource(R.string.xp_search_count, result.matches.size, result.total)
                )
                result.matches.forEach { scheme -> schemeRow(scheme, activeName, now, onOpen) }
            }
            result.matches.isEmpty() -> {
                SettingsRow(
                    title = stringResource(R.string.xp_search_none, query.trim()),
                    subtitle = stringResource(R.string.xp_search_none_sub)
                )
                PaddedAction(stringResource(R.string.xp_search_clear)) { query = "" }
            }
            else -> result.matches.forEach { scheme -> schemeRow(scheme, activeName, now, onOpen) }
        }
    }
}

@Composable
private fun CapSection(currentMs: Long, onPick: (Long) -> Unit) {
    SectionLabel(stringResource(R.string.xp_section_cap))
    Intro(stringResource(R.string.xp_cap_intro))
    val options = listOf(
        PlaybackCaps.SEC_30 to R.string.xp_cap_30,
        PlaybackCaps.MIN_2 to R.string.xp_cap_120,
        PlaybackCaps.MIN_10 to R.string.xp_cap_600,
        PlaybackCaps.NONE to R.string.xp_cap_none
    )
    SettingsCard {
        options.forEach { (ms, label) ->
            val selected = currentMs == ms
            SettingsRow(
                title = stringResource(label),
                trailing = if (selected) "✓" else "",
                showArrow = !selected,
                onClick = { if (!selected) onPick(ms) }
            )
        }
        if (!PlaybackCaps.isPreset(currentMs)) {
            SettingsRow(
                title = stringResource(R.string.xp_cap_custom, spanLabel(currentMs)),
                subtitle = stringResource(R.string.xp_cap_custom_sub),
                trailing = "✓"
            )
        }
    }
}

private fun spanRes(ms: Long): Int = when (val words = com.wusui.androidautoclick.content.spanWords(ms)) {
    com.wusui.androidautoclick.content.SpanWords.Unlimited -> R.string.xp_span_unlimited
    is com.wusui.androidautoclick.content.SpanWords.Millis -> R.string.xp_span_ms
    is com.wusui.androidautoclick.content.SpanWords.Seconds -> R.string.xp_span_seconds
    is com.wusui.androidautoclick.content.SpanWords.Minutes -> R.string.xp_span_minutes
    is com.wusui.androidautoclick.content.SpanWords.MinutesSeconds -> R.string.xp_span_min_sec
}

private fun spanArgs(ms: Long): Array<Any> = when (val words = com.wusui.androidautoclick.content.spanWords(ms)) {
    com.wusui.androidautoclick.content.SpanWords.Unlimited -> emptyArray()
    is com.wusui.androidautoclick.content.SpanWords.Millis -> arrayOf(words.ms.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    is com.wusui.androidautoclick.content.SpanWords.Seconds -> arrayOf(words.seconds)
    is com.wusui.androidautoclick.content.SpanWords.Minutes -> arrayOf(words.minutes)
    is com.wusui.androidautoclick.content.SpanWords.MinutesSeconds -> arrayOf(words.minutes, words.seconds)
}

@Composable
private fun schemeRow(
    scheme: com.wusui.androidautoclick.engine.Scheme,
    activeName: String,
    now: Long,
    onOpen: (String) -> Unit
) {
    val used = if (scheme.lastUsedAt <= 0L) {
        stringResource(R.string.xp_scheme_unused)
    } else {
        whenLabel(scheme.lastUsedAt, now)
    }
    val meta = stringResource(
        R.string.xp_scheme_meta,
        stringResource(scheme.type.labelRes()),
        scheme.nodes.size
    )
    val note = scheme.note.lineSequence().firstOrNull().orEmpty().take(36)
    SettingsRow(
        title = scheme.name,
        subtitle = if (note.isBlank()) "$meta · $used" else "$meta · $used\n$note",
        trailing = if (scheme.name == activeName) stringResource(R.string.xp_scheme_in_use) else "",
        showArrow = true,
        onClick = { onOpen(scheme.name) }
    )
}

@Composable
private fun LogSection(records: List<PlayRecord>, onOpen: () -> Unit) {
    val now = System.currentTimeMillis()
    val latest = records.firstOrNull()
    SectionLabel(stringResource(R.string.xp_section_log))
    SettingsCard {
        if (latest == null) {
            SettingsRow(
                title = stringResource(R.string.xp_log_empty_title),
                subtitle = stringResource(R.string.xp_log_empty_body),
                trailing = stringResource(R.string.xp_open),
                showArrow = true,
                onClick = onOpen
            )
        } else {
            val view = PlaybackFacts.viewOf(latest)
            SettingsRow(
                title = latest.label.ifBlank { stringResource(R.string.xp_log_unnamed) },
                subtitle = stringResource(
                    R.string.xp_log_line,
                    whenLabel(latest.endedAtEpochMs, now),
                    stringResource(R.string.xp_log_actions, view.actions),
                    stopReasonText(view)
                ),
                trailing = stringResource(R.string.xp_log_open_count, records.size),
                showArrow = true,
                onClick = onOpen
            )
        }
    }
}

@Composable
private fun RecoveryCard(
    perms: PermSnapshot,
    rootMode: Boolean,
    rootAuthorized: Boolean,
    rootBusy: Boolean
) {
    val context = LocalContext.current
    val missing = PermissionGap.firstMissing(
        overlayGranted = perms.overlay,
        rootMode = rootMode,
        accessibilityOn = perms.accessibility,
        rootAuthorized = rootAuthorized
    )
    if (missing == FixTarget.NONE) return
    val body = when (missing) {
        FixTarget.OVERLAY -> stringResource(R.string.xp_fix_overlay)
        FixTarget.ACCESSIBILITY -> stringResource(R.string.xp_fix_a11y)
        FixTarget.ROOT -> stringResource(R.string.xp_fix_root)
        FixTarget.NONE -> return
    }
    val action = if (missing == FixTarget.ROOT) {
        stringResource(R.string.xp_fix_root_go)
    } else {
        stringResource(R.string.xp_fix_go)
    }
    SettingsCard {
        SettingsRow(title = stringResource(R.string.xp_fix_title), subtitle = body)
        PaddedAction(if (rootBusy && missing == FixTarget.ROOT) "…" else action) {
            openMissing(context, missing, rootBusy)
        }
    }
    Spacer(Modifier.height(16.dp))
}

private fun openMissing(context: Context, target: FixTarget, rootBusy: Boolean) {
    when (target) {
        FixTarget.NONE -> Unit
        FixTarget.OVERLAY -> PermissionHelper.openOverlaySettings(context)
        FixTarget.ACCESSIBILITY -> PermissionHelper.openAccessibilitySettings(context)
        FixTarget.ROOT -> if (!rootBusy) RootClickBackend.requestAccess(context)
    }
}

@Composable
private fun TroubleSection() {
    var open by rememberSaveable { mutableStateOf("") }
    val items = listOf(
        "effect" to (R.string.xp_tr_effect to R.string.xp_tr_effect_body),
        "record" to (R.string.xp_tr_record to R.string.xp_tr_record_body),
        "rotate" to (R.string.xp_tr_rotate to R.string.xp_tr_rotate_body),
        "runaway" to (R.string.xp_tr_runaway to R.string.xp_tr_runaway_body),
        "finger" to (R.string.xp_tr_finger to R.string.xp_tr_finger_body),
        "root" to (R.string.xp_tr_root to R.string.xp_tr_root_body)
    )
    SectionLabel(stringResource(R.string.xp_section_troubles))
    Intro(stringResource(R.string.xp_troubles_intro))
    SettingsCard {
        items.forEach { (id, pair) ->
            val expanded = open == id
            SettingsRow(
                title = stringResource(pair.first),
                subtitle = if (expanded) stringResource(pair.second) else null,
                trailing = if (expanded) "–" else "+",
                onClick = { open = if (expanded) "" else id }
            )
        }
    }
}
