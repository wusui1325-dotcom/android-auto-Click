package com.wusui.androidautoclick.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.StartCountdown
import com.wusui.androidautoclick.i18n.AppLang
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.root.RootStatus
import com.wusui.androidautoclick.service.OverlayService
import com.wusui.androidautoclick.service.PermissionHelper
import com.wusui.androidautoclick.ui.components.AppIconKind
import com.wusui.androidautoclick.ui.components.CircleMenuButton
import com.wusui.androidautoclick.ui.components.HelpCircleButton
import com.wusui.androidautoclick.ui.components.MenuStartBanner
import com.wusui.androidautoclick.ui.components.SectionLabel
import com.wusui.androidautoclick.ui.components.SettingsCard
import com.wusui.androidautoclick.ui.components.SettingsRow
import com.wusui.androidautoclick.ui.components.SwitchRow

internal enum class MenuSection(val icon: AppIconKind, val titleRes: Int) {
    PERMISSIONS(AppIconKind.PERMISSIONS, R.string.section_permissions),
    CLICK_METHOD(AppIconKind.CLICK_METHOD, R.string.section_click_method),
    RECIPES(AppIconKind.RECIPES, R.string.xp_section_recipes),
    LIBRARY(AppIconKind.LIBRARY, R.string.xp_section_library),
    LIMITS(AppIconKind.TIMER, R.string.menu_item_limits),
    RADAR(AppIconKind.RADAR, R.string.section_radar),
    RHYTHMS(AppIconKind.RHYTHM, R.string.section_rhythms),
    CONTROL_BAR(AppIconKind.CONTROL_BAR, R.string.section_control_bar),
    RUN_LOG(AppIconKind.LOG, R.string.xp_section_log),
    LANGUAGE(AppIconKind.LANGUAGE, R.string.section_language),
    TROUBLE(AppIconKind.TROUBLE, R.string.xp_section_troubles),
    ABOUT(AppIconKind.ABOUT, R.string.section_about);

    companion object {
        fun fromName(name: String): MenuSection =
            entries.firstOrNull { it.name == name } ?: PERMISSIONS
    }
}

private val TABLET_BREAKPOINT = 600.dp

@Composable
fun HomeExperience() {
    val context = LocalContext.current
    // Default to menu open on launch
    var menuOpen by rememberSaveable { mutableStateOf(true) }
    var selectedSectionName by rememberSaveable { mutableStateOf(MenuSection.PERMISSIONS.name) }
    var subPage by rememberSaveable { mutableStateOf("") }
    var arg by rememberSaveable { mutableStateOf("") }
    var notice by rememberSaveable { mutableStateOf("") }
    var noticeError by rememberSaveable { mutableStateOf(false) }
    var schemeBanner by rememberSaveable { mutableStateOf("") }
    var pickType by rememberSaveable { mutableStateOf(false) }

    val selectedSection = MenuSection.fromName(selectedSectionName)

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val startFresh: (String) -> Unit = { typeName ->
        try {
            requestNotification(context, notifLauncher)
            val intent = Intent(context, OverlayService::class.java)
                .putExtra(OverlayService.EXTRA_TYPE, typeName)
            ContextCompat.startForegroundService(context, intent)
        } catch (_: Throwable) {
            notice = t(context, R.string.start_need_overlay)
            noticeError = true
        }
    }
    val startStaged: () -> Unit = {
        try {
            requestNotification(context, notifLauncher)
            ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
        } catch (_: Throwable) {
            notice = t(context, R.string.start_need_overlay)
            noticeError = true
        }
    }
    val flash: (String, Boolean) -> Unit = { text, error ->
        notice = text
        noticeError = error
        subPage = ""
        arg = ""
    }

    val perms = rememberPerms()
    val (frameW, frameH) = rememberScreenPx()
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
    val staged = SessionPlans.startChoice(sessionOpen, nodes.size) == SessionPlans.StartChoice.RESUME_STAGED

    val handleStartTap: () -> Unit = {
        if (overlayRunning) {
            try {
                context.startService(
                    Intent(context, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE)
                )
            } catch (_: Throwable) {
                OverlayService.requestRelease()
            }
            pickType = false
        } else if (!ready) {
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
        } else if (staged || sessionOpen) {
            startStaged()
        } else {
            pickType = !pickType
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg())
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val isTablet = maxWidth >= TABLET_BREAKPOINT

        // System back handling: pop sub-page first, or return to full-screen menu on phone
        BackHandler(enabled = subPage.isNotEmpty() || (!isTablet && !menuOpen)) {
            when {
                subPage == "scheme" -> {
                    AppStore.discardUndo()
                    subPage = ""
                    schemeBanner = ""
                }
                subPage == "logitem" -> {
                    subPage = ""
                    arg = ""
                }
                subPage.isNotEmpty() -> {
                    subPage = ""
                    arg = ""
                }
                !isTablet && !menuOpen -> {
                    menuOpen = true
                }
            }
        }

        val selectSection: (MenuSection) -> Unit = { section ->
            selectedSectionName = section.name
            subPage = ""
            arg = ""
            if (!isTablet) {
                menuOpen = false
            }
        }

        val detailContent: @Composable () -> Unit = {
            when (subPage) {
                "recipe" -> RecipePage(
                    recipeKey = arg,
                    onBack = { subPage = ""; arg = "" },
                    onFlash = flash,
                    startOverlay = startStaged,
                    applySafeDrawing = false
                )
                "scheme" -> SchemePage(
                    name = arg,
                    banner = schemeBanner,
                    onBanner = { schemeBanner = it },
                    onBack = {
                        AppStore.discardUndo()
                        subPage = ""
                        schemeBanner = ""
                    },
                    onRenamed = { arg = it },
                    onFlash = flash,
                    startOverlay = startStaged,
                    applySafeDrawing = false
                )
                "import" -> ImportPage(
                    onBack = { subPage = "" },
                    onDone = { flash(it, false) },
                    applySafeDrawing = false
                )
                "export" -> ExportPage(
                    onBack = { subPage = "" },
                    applySafeDrawing = false
                )
                "logitem" -> RunLogDetailPage(
                    recordId = arg,
                    onBack = { subPage = ""; arg = "" },
                    onFlash = flash,
                    startOverlay = startStaged,
                    applySafeDrawing = false
                )
                else -> DetailPane(
                    section = selectedSection,
                    showMenuButton = !isTablet || !menuOpen,
                    onOpenMenu = { menuOpen = true },
                    notice = notice,
                    noticeError = noticeError,
                    onDismissNotice = { notice = "" },
                    perms = perms,
                    frameW = frameW,
                    frameH = frameH,
                    overlayRunning = overlayRunning,
                    barVertical = barVertical,
                    barSize = barSize,
                    language = language,
                    clickBackend = clickBackend,
                    clickHaptic = clickHaptic,
                    rootStatus = rootStatus,
                    rootBusy = rootBusy,
                    schemes = schemes,
                    playLog = playLog,
                    params = params,
                    sessionOpen = sessionOpen,
                    activeName = activeName,
                    onOpenRecipe = { subPage = "recipe"; arg = it },
                    onOpenScheme = { schemeBanner = ""; subPage = "scheme"; arg = it },
                    onImport = { subPage = "import" },
                    onExport = { subPage = "export" },
                    onOpenLogItem = { subPage = "logitem"; arg = it },
                    onNotice = flash
                )
            }
        }

        val menuContent: @Composable () -> Unit = {
            MenuPane(
                isTablet = isTablet,
                selectedSection = selectedSection,
                perms = perms,
                ready = ready,
                staged = staged,
                overlayRunning = overlayRunning,
                sessionOpen = sessionOpen,
                sessionType = sessionType,
                nodesCount = nodes.size,
                activeName = activeName,
                clickBackend = clickBackend,
                rootStatus = rootStatus,
                schemesCount = schemes.size,
                playLogCount = playLog.size,
                params = params,
                language = language,
                barSize = barSize,
                pickType = pickType,
                onToggleMenu = { menuOpen = !menuOpen },
                onStartTap = handleStartTap,
                onPickSessionType = { type ->
                    pickType = false
                    startFresh(type.name)
                },
                onCancelPickType = { pickType = false },
                onNewSession = {
                    AppStore.endSession()
                    pickType = ready
                },
                onSelectSection = selectSection
            )
        }

        if (isTablet) {
            Row(Modifier.fillMaxSize()) {
                if (menuOpen) {
                    Box(
                        Modifier
                            .weight(0.30f)
                            .fillMaxHeight()
                            .testTag("tablet-menu-pane")
                    ) {
                        menuContent()
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(AppColors.divider())
                    )
                }
                Box(
                    Modifier
                        .weight(if (menuOpen) 0.70f else 1f)
                        .fillMaxHeight()
                        .testTag("tablet-detail-pane")
                ) {
                    detailContent()
                }
            }
        } else {
            if (subPage.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("phone-subpage-pane")
                ) {
                    detailContent()
                }
            } else if (menuOpen) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("phone-menu-pane")
                ) {
                    menuContent()
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag("phone-detail-pane")
                ) {
                    detailContent()
                }
            }
        }
    }
}

@Composable
private fun MenuPane(
    isTablet: Boolean,
    selectedSection: MenuSection,
    perms: PermSnapshot,
    ready: Boolean,
    staged: Boolean,
    overlayRunning: Boolean,
    sessionOpen: Boolean,
    sessionType: SessionType,
    nodesCount: Int,
    activeName: String,
    clickBackend: ClickBackend,
    rootStatus: RootStatus,
    schemesCount: Int,
    playLogCount: Int,
    params: com.wusui.androidautoclick.engine.GlobalParams,
    language: String,
    barSize: Int,
    pickType: Boolean,
    onToggleMenu: () -> Unit,
    onStartTap: () -> Unit,
    onPickSessionType: (SessionType) -> Unit,
    onCancelPickType: () -> Unit,
    onNewSession: () -> Unit,
    onSelectSection: (MenuSection) -> Unit
) {
    val startTitle = when {
        overlayRunning -> stringResource(R.string.close)
        staged || sessionOpen -> stringResource(R.string.resume_session)
        else -> stringResource(R.string.start)
    }
    val startStatus = when {
        overlayRunning -> stringResource(R.string.bar_running_title)
        staged && activeName.isNotBlank() -> activeName
        sessionOpen -> stringResource(
            R.string.resume_session_sub,
            stringResource(sessionType.labelRes()),
            nodesCount
        )
        !ready -> stringResource(R.string.menu_need_perm_short)
        clickBackend == ClickBackend.ROOT -> stringResource(R.string.xp_backend_root)
        else -> stringResource(R.string.xp_backend_a11y)
    }
    val startHelp = when {
        overlayRunning -> stringResource(R.string.bar_running_sub)
        !perms.overlay -> stringResource(R.string.start_need_overlay)
        clickBackend == ClickBackend.ACCESSIBILITY && !perms.accessibility ->
            stringResource(R.string.start_need_perm)
        clickBackend == ClickBackend.ROOT && rootStatus != RootStatus.AUTHORIZED ->
            stringResource(R.string.start_need_root)
        clickBackend == ClickBackend.ROOT -> stringResource(R.string.start_ready_root_sub)
        else -> stringResource(R.string.start_ready_sub)
    }

    val currentLang = AppLang.fromTag(language)
    val barSizeLabel = when (barSize) {
        0 -> stringResource(R.string.size_s)
        2 -> stringResource(R.string.size_l)
        else -> stringResource(R.string.size_m)
    }
    val permTrailing = if (ready) "" else stringResource(R.string.go_enable)
    val methodTrailing = if (clickBackend == ClickBackend.ROOT) {
        stringResource(R.string.xp_backend_root)
    } else {
        stringResource(R.string.xp_backend_a11y)
    }
    val limitTrailing = if (params.stopAfterMs <= 0L) {
        stringResource(R.string.xp_cap_none)
    } else {
        spanLabel(params.stopAfterMs)
    }

    val padH = if (isTablet) 14.dp else 18.dp
    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.bg())
            .verticalScroll(rememberScrollState())
            .padding(horizontal = padH, vertical = 14.dp)
    ) {
        // Top bar with circular menu button at top-left
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            CircleMenuButton(isOpen = true, onClick = onToggleMenu)
            Spacer(Modifier.width(12.dp))
            Text(
                text = "AUTO-C",
                color = AppColors.text(),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.02).em,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(14.dp))

        // Thick, tall Start banner pinned at the very top of the menu
        MenuStartBanner(
            title = startTitle,
            statusLine = startStatus,
            running = overlayRunning,
            helpText = startHelp,
            onClick = onStartTap
        )

        if (!overlayRunning && (staged || sessionOpen)) {
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                SettingsRow(
                    title = stringResource(R.string.new_session),
                    showArrow = true,
                    onClick = onNewSession
                )
            }
        }

        if (pickType && ready && !overlayRunning) {
            Spacer(Modifier.height(10.dp))
            SettingsCard {
                SessionType.entries.forEach { type ->
                    val helpRes = when (type) {
                        SessionType.SINGLE -> R.string.session_single_sub
                        SessionType.MULTI -> R.string.session_multi_sub
                        SessionType.RECORD -> if (clickBackend == ClickBackend.ROOT) {
                            R.string.session_record_sub_root
                        } else {
                            R.string.session_record_sub
                        }
                    }
                    SettingsRow(
                        title = stringResource(type.labelRes()),
                        helpText = stringResource(helpRes),
                        showArrow = true,
                        onClick = { onPickSessionType(type) }
                    )
                }
                SettingsRow(
                    title = stringResource(R.string.cancel),
                    muted = true,
                    onClick = onCancelPickType
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Group 1: Setup & Engine
        SettingsCard {
            MenuItemRow(
                section = MenuSection.PERMISSIONS,
                selected = isTablet && selectedSection == MenuSection.PERMISSIONS,
                trailing = permTrailing,
                checked = ready,
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.PERMISSIONS) }
            )
            MenuItemRow(
                section = MenuSection.CLICK_METHOD,
                selected = isTablet && selectedSection == MenuSection.CLICK_METHOD,
                trailing = methodTrailing,
                showArrow = !isTablet,
                onClick = { onSelectSection(MenuSection.CLICK_METHOD) }
            )
        }

        Spacer(Modifier.height(12.dp))

        // Group 2: Automation & Presets
        SettingsCard {
            MenuItemRow(
                section = MenuSection.RECIPES,
                selected = isTablet && selectedSection == MenuSection.RECIPES,
                trailing = "${StarterRecipes.Id.entries.size}",
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.RECIPES) }
            )
            MenuItemRow(
                section = MenuSection.LIBRARY,
                selected = isTablet && selectedSection == MenuSection.LIBRARY,
                trailing = if (schemesCount > 0) "$schemesCount" else "",
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.LIBRARY) }
            )
            MenuItemRow(
                section = MenuSection.LIMITS,
                selected = isTablet && selectedSection == MenuSection.LIMITS,
                trailing = limitTrailing,
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.LIMITS) }
            )
            MenuItemRow(
                section = MenuSection.RADAR,
                selected = isTablet && selectedSection == MenuSection.RADAR,
                trailing = if (nodesCount > 0) "$nodesCount" else "",
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.RADAR) }
            )
            MenuItemRow(
                section = MenuSection.RHYTHMS,
                selected = isTablet && selectedSection == MenuSection.RHYTHMS,
                showArrow = !isTablet,
                onClick = { onSelectSection(MenuSection.RHYTHMS) }
            )
        }

        Spacer(Modifier.height(12.dp))

        // Group 3: Interface & History
        SettingsCard {
            MenuItemRow(
                section = MenuSection.CONTROL_BAR,
                selected = isTablet && selectedSection == MenuSection.CONTROL_BAR,
                trailing = barSizeLabel,
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.CONTROL_BAR) }
            )
            MenuItemRow(
                section = MenuSection.RUN_LOG,
                selected = isTablet && selectedSection == MenuSection.RUN_LOG,
                trailing = if (playLogCount > 0) "$playLogCount" else "",
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.RUN_LOG) }
            )
            MenuItemRow(
                section = MenuSection.LANGUAGE,
                selected = isTablet && selectedSection == MenuSection.LANGUAGE,
                trailing = stringResource(currentLang.labelRes()),
                showArrow = !isTablet,
                onClick = { onSelectSection(MenuSection.LANGUAGE) }
            )
        }

        Spacer(Modifier.height(12.dp))

        // Group 4: Support & About
        SettingsCard {
            MenuItemRow(
                section = MenuSection.TROUBLE,
                selected = isTablet && selectedSection == MenuSection.TROUBLE,
                showArrow = !isTablet,
                dividerBelow = true,
                onClick = { onSelectSection(MenuSection.TROUBLE) }
            )
            MenuItemRow(
                section = MenuSection.ABOUT,
                selected = isTablet && selectedSection == MenuSection.ABOUT,
                trailing = "v${BuildConfig.VERSION_NAME}",
                showArrow = !isTablet,
                onClick = { onSelectSection(MenuSection.ABOUT) }
            )
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun MenuItemRow(
    section: MenuSection,
    selected: Boolean,
    trailing: String = "",
    checked: Boolean = false,
    showArrow: Boolean = true,
    dividerBelow: Boolean = false,
    onClick: () -> Unit
) {
    SettingsRow(
        title = stringResource(section.titleRes),
        trailing = trailing.ifEmpty { null },
        leadingIcon = section.icon,
        checked = checked,
        showArrow = showArrow,
        selected = selected,
        dividerBelow = dividerBelow,
        onClick = onClick
    )
}

@Composable
private fun DetailPane(
    section: MenuSection,
    showMenuButton: Boolean,
    onOpenMenu: () -> Unit,
    notice: String,
    noticeError: Boolean,
    onDismissNotice: () -> Unit,
    perms: PermSnapshot,
    frameW: Int,
    frameH: Int,
    overlayRunning: Boolean,
    barVertical: Boolean,
    barSize: Int,
    language: String,
    clickBackend: ClickBackend,
    clickHaptic: Boolean,
    rootStatus: RootStatus,
    rootBusy: Boolean,
    schemes: Map<String, com.wusui.androidautoclick.engine.Scheme>,
    playLog: List<PlayRecord>,
    params: com.wusui.androidautoclick.engine.GlobalParams,
    sessionOpen: Boolean,
    activeName: String,
    onOpenRecipe: (String) -> Unit,
    onOpenScheme: (String) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onOpenLogItem: (String) -> Unit,
    onNotice: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val sectionHelp = when (section) {
        MenuSection.RECIPES -> stringResource(R.string.xp_recipes_intro)
        MenuSection.LIBRARY -> stringResource(R.string.xp_library_intro)
        MenuSection.LIMITS -> stringResource(R.string.xp_cap_intro)
        MenuSection.RUN_LOG -> stringResource(R.string.xp_log_page_intro)
        MenuSection.TROUBLE -> stringResource(R.string.xp_troubles_intro)
        else -> null
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.bg())
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        // Detail header: top-left circular menu button when menu is collapsed/phone
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (showMenuButton) {
                CircleMenuButton(isOpen = false, onClick = onOpenMenu)
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = stringResource(section.titleRes),
                color = AppColors.text(),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.02).em,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!sectionHelp.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                HelpCircleButton(
                    helpText = sectionHelp,
                    title = stringResource(section.titleRes)
                )
            }
        }
        Spacer(Modifier.height(16.dp))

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
            Spacer(Modifier.height(14.dp))
        }

        when (section) {
            MenuSection.PERMISSIONS -> PermissionsDetail(
                context = context,
                perms = perms,
                clickBackend = clickBackend,
                rootStatus = rootStatus,
                rootBusy = rootBusy
            )
            MenuSection.CLICK_METHOD -> ClickMethodDetail(
                context = context,
                clickBackend = clickBackend,
                clickHaptic = clickHaptic,
                rootStatus = rootStatus,
                rootBusy = rootBusy
            )
            MenuSection.RECIPES -> RecipesDetail(onOpenRecipe)
            MenuSection.LIBRARY -> LibraryDetail(
                schemes = remember(schemes) { AppStore.sortedSchemes() },
                activeName = if (sessionOpen) activeName else "",
                onOpen = onOpenScheme,
                onImport = onImport,
                onExport = onExport
            )
            MenuSection.LIMITS -> LimitsDetail(
                context = context,
                params = params,
                onNotice = onNotice
            )
            MenuSection.RADAR -> RadarSection()
            MenuSection.RHYTHMS -> RhythmSection()
            MenuSection.CONTROL_BAR -> ControlBarDetail(
                barVertical = barVertical,
                barSize = barSize,
                overlayRunning = overlayRunning
            )
            MenuSection.RUN_LOG -> RunLogDetailSection(
                context = context,
                records = playLog,
                onOpenItem = onOpenLogItem,
                onCleared = { onNotice(t(context, R.string.xp_log_cleared), false) }
            )
            MenuSection.LANGUAGE -> LanguageDetail(
                context = context,
                language = language
            )
            MenuSection.TROUBLE -> TroubleDetail()
            MenuSection.ABOUT -> AboutDetail(frameW = frameW, frameH = frameH)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PermissionsDetail(
    context: Context,
    perms: PermSnapshot,
    clickBackend: ClickBackend,
    rootStatus: RootStatus,
    rootBusy: Boolean
) {
    val missing = PermissionGap.firstMissing(
        overlayGranted = perms.overlay,
        rootMode = clickBackend == ClickBackend.ROOT,
        accessibilityOn = perms.accessibility,
        rootAuthorized = rootStatus == RootStatus.AUTHORIZED
    )
    if (missing != FixTarget.NONE) {
        val action = if (missing == FixTarget.ROOT) {
            stringResource(R.string.xp_fix_root_go)
        } else {
            stringResource(R.string.xp_fix_go)
        }
        val body = when (missing) {
            FixTarget.OVERLAY -> stringResource(R.string.xp_fix_overlay)
            FixTarget.ACCESSIBILITY -> stringResource(R.string.xp_fix_a11y)
            FixTarget.ROOT -> stringResource(R.string.xp_fix_root)
            FixTarget.NONE -> ""
        }
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.xp_fix_title),
                helpText = body
            )
            PaddedAction(if (rootBusy && missing == FixTarget.ROOT) "…" else action) {
                openMissing(context, missing, rootBusy)
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    SettingsCard {
        val a11yHelp = when {
            clickBackend == ClickBackend.ROOT && perms.accessibility ->
                stringResource(R.string.a11y_on_root_mode)
            clickBackend == ClickBackend.ROOT && !perms.accessibility ->
                stringResource(R.string.a11y_off_root_mode)
            perms.accessibility -> stringResource(R.string.a11y_on)
            else -> stringResource(R.string.a11y_off_hint)
        }
        SettingsRow(
            title = stringResource(R.string.a11y_title),
            helpText = a11yHelp,
            trailing = if (perms.accessibility) null else stringResource(R.string.go_enable),
            checked = perms.accessibility,
            showArrow = !perms.accessibility,
            dividerBelow = true,
            onClick = { if (!perms.accessibility) PermissionHelper.openAccessibilitySettings(context) }
        )
        SettingsRow(
            title = stringResource(R.string.overlay_title),
            helpText = if (perms.overlay) stringResource(R.string.overlay_on) else stringResource(R.string.overlay_off_hint),
            trailing = if (perms.overlay) null else stringResource(R.string.go_enable),
            checked = perms.overlay,
            showArrow = !perms.overlay,
            dividerBelow = true,
            onClick = { if (!perms.overlay) PermissionHelper.openOverlaySettings(context) }
        )
        SettingsRow(
            title = stringResource(R.string.battery_opt_title),
            helpText = if (perms.batteryUnrestricted) {
                stringResource(R.string.battery_opt_on)
            } else {
                stringResource(R.string.battery_opt_off_hint)
            },
            trailing = if (perms.batteryUnrestricted) null else stringResource(R.string.go_enable),
            checked = perms.batteryUnrestricted,
            showArrow = !perms.batteryUnrestricted,
            onClick = { if (!perms.batteryUnrestricted) PermissionHelper.openBatteryOptimizationSettings(context) }
        )
    }
}

@Composable
private fun ClickMethodDetail(
    context: Context,
    clickBackend: ClickBackend,
    clickHaptic: Boolean,
    rootStatus: RootStatus,
    rootBusy: Boolean
) {
    val rootStatusLabel = when (rootStatus) {
        RootStatus.NOT_DETECTED -> stringResource(R.string.root_status_not_detected)
        RootStatus.NEED_GRANT -> stringResource(R.string.root_status_need_grant)
        RootStatus.AUTHORIZED -> stringResource(R.string.root_status_authorized)
        RootStatus.DENIED -> stringResource(R.string.root_status_denied)
    }
    val a11ySelected = clickBackend == ClickBackend.ACCESSIBILITY
    val rootSelected = clickBackend == ClickBackend.ROOT
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.click_method_a11y),
            helpText = stringResource(R.string.click_method_a11y_sub),
            checked = a11ySelected,
            showArrow = !a11ySelected,
            dividerBelow = true,
            onClick = { AppStore.setClickBackend(ClickBackend.ACCESSIBILITY) }
        )
        SettingsRow(
            title = stringResource(R.string.click_method_root),
            helpText = stringResource(R.string.click_method_root_sub) + "\n\n" + stringResource(R.string.root_record_hint),
            trailing = when {
                rootBusy -> "…"
                rootSelected && rootStatus == RootStatus.AUTHORIZED -> null
                else -> rootStatusLabel
            },
            checked = rootSelected && rootStatus == RootStatus.AUTHORIZED,
            showArrow = !rootSelected || rootStatus != RootStatus.AUTHORIZED,
            dividerBelow = true,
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
    }
}

@Composable
private fun RecipesDetail(onOpen: (String) -> Unit) {
    SettingsCard {
        StarterRecipes.Id.entries.forEachIndexed { index, id ->
            SettingsRow(
                title = stringResource(recipeTitleRes(id)),
                helpText = stringResource(recipeSubRes(id)),
                showArrow = true,
                dividerBelow = index < StarterRecipes.Id.entries.lastIndex,
                onClick = { onOpen(id.key) }
            )
        }
    }
}

@Composable
private fun LibraryDetail(
    schemes: List<com.wusui.androidautoclick.engine.Scheme>,
    activeName: String,
    onOpen: (String) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit
) {
    val now = remember(schemes.size) { System.currentTimeMillis() }
    val finding = schemes.size >= SchemeLibrary.FIND_WHEN_AT_LEAST
    var query by rememberSaveable { mutableStateOf("") }
    var sortRecent by rememberSaveable { mutableStateOf(true) }
    val sort = if (sortRecent) SchemeLibrary.Sort.RECENT else SchemeLibrary.Sort.NAME
    val result = remember(schemes, query, sort, finding) {
        if (finding) {
            SchemeLibrary.query(schemes, query, sort)
        } else {
            SchemeLibrary.Query(SchemeLibrary.sortedForDisplay(schemes), schemes.size)
        }
    }
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.xp_library_import),
            leadingIcon = AppIconKind.IMPORT,
            showArrow = true,
            dividerBelow = true,
            onClick = onImport
        )
        SettingsRow(
            title = stringResource(R.string.xp_library_export),
            leadingIcon = AppIconKind.EXPORT,
            trailing = if (schemes.isEmpty()) null else "${schemes.size}",
            showArrow = true,
            onClick = onExport
        )
    }
    Spacer(Modifier.height(12.dp))
    SettingsCard {
        if (finding) {
            LineField(query, { query = it }, stringResource(R.string.xp_search_hint))
            SettingsRow(
                title = stringResource(R.string.xp_sort_row),
                trailing = if (sortRecent) {
                    stringResource(R.string.xp_sort_recent)
                } else {
                    stringResource(R.string.xp_sort_name)
                },
                showArrow = true,
                dividerBelow = true,
                onClick = { sortRecent = !sortRecent }
            )
        }
        when {
            schemes.isEmpty() -> SettingsRow(
                title = stringResource(R.string.xp_library_empty_title),
                helpText = stringResource(R.string.xp_library_empty_body)
            )
            finding && query.trim().isNotEmpty() && result.matches.isNotEmpty() -> {
                SettingsRow(
                    title = stringResource(R.string.xp_search_count, result.matches.size, result.total),
                    dividerBelow = true
                )
                result.matches.forEachIndexed { idx, scheme ->
                    SchemeRowItem(scheme, activeName, now, idx < result.matches.lastIndex, onOpen)
                }
            }
            result.matches.isEmpty() -> {
                SettingsRow(
                    title = stringResource(R.string.xp_search_none, query.trim()),
                    helpText = stringResource(R.string.xp_search_none_sub)
                )
                PaddedAction(stringResource(R.string.xp_search_clear)) { query = "" }
            }
            else -> result.matches.forEachIndexed { idx, scheme ->
                SchemeRowItem(scheme, activeName, now, idx < result.matches.lastIndex, onOpen)
            }
        }
    }
}

@Composable
private fun SchemeRowItem(
    scheme: com.wusui.androidautoclick.engine.Scheme,
    activeName: String,
    now: Long,
    dividerBelow: Boolean,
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
    SettingsRow(
        title = scheme.name,
        subtitle = "$meta · $used",
        trailing = if (scheme.name == activeName) stringResource(R.string.xp_scheme_in_use) else null,
        showArrow = true,
        dividerBelow = dividerBelow,
        onClick = { onOpen(scheme.name) }
    )
}

@Composable
private fun LimitsDetail(
    context: Context,
    params: com.wusui.androidautoclick.engine.GlobalParams,
    onNotice: (String, Boolean) -> Unit
) {
    SectionLabel(
        text = stringResource(R.string.xp_section_cap),
        helpText = stringResource(R.string.xp_cap_intro)
    )
    val options = listOf(
        PlaybackCaps.SEC_30 to R.string.xp_cap_30,
        PlaybackCaps.MIN_2 to R.string.xp_cap_120,
        PlaybackCaps.MIN_10 to R.string.xp_cap_600,
        PlaybackCaps.NONE to R.string.xp_cap_none
    )
    SettingsCard {
        options.forEachIndexed { idx, (ms, label) ->
            val selected = params.stopAfterMs == ms
            SettingsRow(
                title = stringResource(label),
                checked = selected,
                showArrow = !selected,
                dividerBelow = idx < options.lastIndex || !PlaybackCaps.isPreset(params.stopAfterMs),
                onClick = {
                    if (!selected) {
                        AppStore.updateParams { it.copy(stopAfterMs = ms) }
                        onNotice(t(context, R.string.xp_cap_set, t(context, spanRes(ms), *spanArgs(ms))), false)
                    }
                }
            )
        }
        if (!PlaybackCaps.isPreset(params.stopAfterMs)) {
            SettingsRow(
                title = stringResource(R.string.xp_cap_custom, spanLabel(params.stopAfterMs)),
                helpText = stringResource(R.string.xp_cap_custom_sub),
                checked = true
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.params_countdown),
            helpText = stringResource(R.string.params_countdown_sub),
            trailing = if (params.startCountdownSec <= 0) {
                stringResource(R.string.params_countdown_immediate)
            } else {
                stringResource(R.string.params_countdown_choice, params.startCountdownSec)
            },
            showArrow = true,
            onClick = {
                AppStore.updateParams {
                    it.copy(startCountdownSec = StartCountdown.next(it.startCountdownSec))
                }
            }
        )
    }
}

@Composable
private fun ControlBarDetail(
    barVertical: Boolean,
    barSize: Int,
    overlayRunning: Boolean
) {
    val sizeLabel = when (barSize) {
        0 -> stringResource(R.string.size_s)
        2 -> stringResource(R.string.size_l)
        else -> stringResource(R.string.size_m)
    }
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.bar_orientation),
            trailing = if (barVertical) stringResource(R.string.bar_vertical_now) else stringResource(R.string.bar_horizontal_now),
            showArrow = true,
            dividerBelow = true,
            onClick = { AppStore.setBarVertical(!barVertical) }
        )
        SettingsRow(
            title = stringResource(R.string.bar_size),
            helpText = stringResource(R.string.bar_size_hint, sizeLabel),
            trailing = sizeLabel,
            showArrow = true,
            dividerBelow = true,
            onClick = { AppStore.setBarSize((barSize + 1) % 3) }
        )
        RecenterRow(overlayRunning)
    }
}

@Composable
private fun RunLogDetailSection(
    context: Context,
    records: List<PlayRecord>,
    onOpenItem: (String) -> Unit,
    onCleared: () -> Unit
) {
    val now = remember(records.size) { System.currentTimeMillis() }
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (records.isEmpty()) {
        SettingsCard {
            SettingsRow(
                title = stringResource(R.string.xp_log_empty_title),
                helpText = stringResource(R.string.xp_log_empty_body)
            )
        }
        return
    }
    SettingsCard {
        records.forEachIndexed { idx, record ->
            val view = PlaybackFacts.viewOf(record)
            SettingsRow(
                title = record.label.ifBlank { stringResource(R.string.xp_log_unnamed) },
                subtitle = stringResource(
                    R.string.xp_log_line,
                    whenLabel(record.endedAtEpochMs, now),
                    stringResource(R.string.xp_log_actions, view.actions),
                    stopReasonText(view)
                ),
                showArrow = true,
                dividerBelow = idx < records.lastIndex,
                onClick = { onOpenItem(record.id) }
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

@Composable
private fun LanguageDetail(context: Context, language: String) {
    val currentLang = AppLang.fromTag(language)
    SettingsCard {
        AppLang.entries.forEachIndexed { idx, lang ->
            val selected = lang == currentLang
            SettingsRow(
                title = stringResource(lang.labelRes()),
                checked = selected,
                showArrow = !selected,
                dividerBelow = idx < AppLang.entries.lastIndex,
                onClick = {
                    if (!selected) {
                        AppStore.setLanguage(lang.tag)
                        (context as? Activity)?.recreate()
                    }
                }
            )
        }
    }
}

@Composable
private fun TroubleDetail() {
    val items = listOf(
        R.string.xp_tr_effect to R.string.xp_tr_effect_body,
        R.string.xp_tr_record to R.string.xp_tr_record_body,
        R.string.xp_tr_rotate to R.string.xp_tr_rotate_body,
        R.string.xp_tr_runaway to R.string.xp_tr_runaway_body,
        R.string.xp_tr_finger to R.string.xp_tr_finger_body,
        R.string.xp_tr_root to R.string.xp_tr_root_body,
        R.string.help_title to R.string.help_body
    )
    SettingsCard {
        items.forEachIndexed { idx, (titleRes, bodyRes) ->
            SettingsRow(
                title = stringResource(titleRes),
                helpText = stringResource(bodyRes),
                dividerBelow = idx < items.lastIndex
            )
        }
    }
}

@Composable
private fun AboutDetail(frameW: Int, frameH: Int) {
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.about_title),
            trailing = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            helpText = stringResource(R.string.about_body, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
            dividerBelow = true
        )
        SettingsRow(
            title = stringResource(R.string.current_screen_frame, frameW, frameH)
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

private fun openMissing(context: Context, target: FixTarget, rootBusy: Boolean) {
    when (target) {
        FixTarget.NONE -> Unit
        FixTarget.OVERLAY -> PermissionHelper.openOverlaySettings(context)
        FixTarget.ACCESSIBILITY -> PermissionHelper.openAccessibilitySettings(context)
        FixTarget.ROOT -> if (!rootBusy) RootClickBackend.requestAccess(context)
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
