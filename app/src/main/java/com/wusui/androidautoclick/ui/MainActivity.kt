package com.wusui.androidautoclick.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wusui.androidautoclick.BuildConfig
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.StartCountdown
import com.wusui.androidautoclick.i18n.AppLang
import com.wusui.androidautoclick.i18n.LocaleHelper
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.root.RootStatus
import com.wusui.androidautoclick.service.OverlayService
import com.wusui.androidautoclick.service.PermissionHelper
import com.wusui.androidautoclick.ui.components.SectionLabel
import com.wusui.androidautoclick.ui.components.SettingsCard
import com.wusui.androidautoclick.ui.components.SettingsGroup
import com.wusui.androidautoclick.ui.components.SettingsNote
import com.wusui.androidautoclick.ui.components.SettingsOrder
import com.wusui.androidautoclick.ui.components.SettingsRow
import com.wusui.androidautoclick.ui.components.SwitchRow
import com.wusui.androidautoclick.ui.layout.AdaptLayout
import com.wusui.androidautoclick.ui.layout.settingsColumn
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapBoot(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SettingsTheme {
                // language collected inside; recreate already applied new attachBaseContext
                HomeExperience()
            }
        }
        updateBarIcons()
    }

    override fun onResume() {
        super.onResume()
        updateBarIcons()
    }

    private fun updateBarIcons() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
    }
}

@Composable
internal fun HomeScreen() {
    val context = LocalContext.current
    var a11y by remember { mutableStateOf(PermissionHelper.isAccessibilityEnabled(context)) }
    var overlay by remember { mutableStateOf(PermissionHelper.canDrawOverlay(context)) }
    var pickType by rememberSaveable { mutableStateOf(false) }
    var frameW by remember { mutableIntStateOf(0) }
    var frameH by remember { mutableIntStateOf(0) }
    val configuration = LocalConfiguration.current
    fun refreshFrame() {
        val (w, h) = ScreenMetrics.realSize(context)
        frameW = w
        frameH = h
    }
    val overlayRunning by OverlayService.runningFlow.collectAsState()
    val sessionOpen by AppStore.sessionOpen.collectAsState()
    val liveNodes by AppStore.nodes.collectAsState()
    val sessionType by AppStore.sessionType.collectAsState()
    val barVertical by AppStore.barVertical.collectAsState()
    val barSize by AppStore.barSize.collectAsState()
    val language by AppStore.language.collectAsState()
    val clickBackend by AppStore.clickBackend.collectAsState()
    val params by AppStore.params.collectAsState()
    val clickHaptic by AppStore.clickHaptic.collectAsState()
    val rootStatus by RootClickBackend.status.collectAsState()
    val rootBusy by RootClickBackend.busy.collectAsState()
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Notification permission is optional; overlay still runs either way. */ }
    val ready = overlay && when (clickBackend) {
        ClickBackend.ACCESSIBILITY -> a11y
        ClickBackend.ROOT -> rootStatus == RootStatus.AUTHORIZED
    }
    val currentLang = AppLang.fromTag(language)
    val startSubtitle = when {
        !overlay && clickBackend == ClickBackend.ACCESSIBILITY && !a11y ->
            stringResource(R.string.start_need_perm)
        !overlay -> stringResource(R.string.start_need_overlay)
        clickBackend == ClickBackend.ACCESSIBILITY && !a11y ->
            stringResource(R.string.start_need_perm)
        clickBackend == ClickBackend.ROOT && rootStatus != RootStatus.AUTHORIZED ->
            stringResource(R.string.start_need_root)
        clickBackend == ClickBackend.ROOT -> stringResource(R.string.start_ready_root_sub)
        else -> stringResource(R.string.start_ready_sub)
    }
    val rootStatusLabel = when (rootStatus) {
        RootStatus.NOT_DETECTED -> stringResource(R.string.root_status_not_detected)
        RootStatus.NEED_GRANT -> stringResource(R.string.root_status_need_grant)
        RootStatus.AUTHORIZED -> stringResource(R.string.root_status_authorized)
        RootStatus.DENIED -> stringResource(R.string.root_status_denied)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                a11y = PermissionHelper.isAccessibilityEnabled(context)
                overlay = PermissionHelper.canDrawOverlay(context)
                RootClickBackend.refreshDetection()
                refreshFrame()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(
        configuration.orientation,
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.densityDpi
    ) {
        refreshFrame()
    }

    val config = LocalConfiguration.current
    val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val ensureReady: (() -> Unit) -> Unit = { block ->
        if (!ready) {
            when {
                !overlay -> PermissionHelper.openOverlaySettings(context)
                clickBackend == ClickBackend.ACCESSIBILITY && !a11y ->
                    PermissionHelper.openAccessibilitySettings(context)
                clickBackend == ClickBackend.ROOT && rootStatus != RootStatus.AUTHORIZED && !rootBusy ->
                    RootClickBackend.requestAccess(context)
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            block()
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(AppColors.bg())
    ) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val bars = WindowInsets.safeDrawing.union(WindowInsets.ime)
        val minContentPx = with(density) { 160.dp.roundToPx() }
        val insets = AdaptLayout.cappedInsets(
            widthPx = constraints.maxWidth,
            heightPx = constraints.maxHeight,
            left = bars.getLeft(density, direction),
            top = bars.getTop(density),
            right = bars.getRight(density, direction),
            bottom = bars.getBottom(density),
            minContentPx = minContentPx
        )
        val usableW = with(density) { (constraints.maxWidth - insets.left - insets.right).toDp() }
        val usableH = with(density) { (constraints.maxHeight - insets.top - insets.bottom).toDp() }
        val metrics = AdaptLayout.pageMetrics(
            usableW.value.roundToInt(),
            usableH.value.roundToInt()
        )
        val twoPane = usableW.value.roundToInt() >= 640 && !metrics.shortHeight
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.current_screen_frame, frameW, frameH),
            color = AppColors.secondary(),
            fontSize = 12.sp
        )
        Spacer(Modifier.height(20.dp))

        @Composable
        fun StartBlock(compact: Boolean) {
            StartBlock(
                overlayRunning = overlayRunning,
                ready = ready,
                startSubtitle = startSubtitle,
                sessionOpen = sessionOpen,
                pointCount = liveNodes.size,
                sessionType = sessionType,
                pickType = pickType,
                ensureReady = ensureReady,
                onPick = { pickType = it },
                onContinue = { startOverlay(context, type = null) },
                onFresh = { AppStore.endSession() },
                clickBackend = clickBackend,
                compact = compact
            )
        }

        val startArgs = @Composable { StartBlock(metrics.shortHeight) }

        if (twoPane) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(
                        start = with(density) { insets.left.toDp() },
                        top = with(density) { insets.top.toDp() },
                        end = with(density) { insets.right.toDp() },
                        bottom = with(density) { insets.bottom.toDp() }
                    )
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("settings-column"),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                ) {
                    HomeHeader(landscape)
                    Spacer(Modifier.height(12.dp))
                    FirstRunCard()
                    Spacer(Modifier.height(12.dp))
                    startArgs()
                    Spacer(Modifier.height(16.dp))
                    PermissionsBlock(clickBackend, a11y, overlay)
                    Spacer(Modifier.height(16.dp))
                    MethodBlock(clickBackend, rootStatus, rootStatusLabel, rootBusy)
                    Spacer(Modifier.height(16.dp))
                    BarBlock(barVertical, barSize, overlayRunning)
                    Spacer(Modifier.height(16.dp))
                    LanguageBlock(currentLang)
                    Spacer(Modifier.height(24.dp))
                }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                ) {
                    RadarSection()
                    Spacer(Modifier.height(16.dp))
                    RhythmSection()
                    Spacer(Modifier.height(16.dp))
                    SchemeSection()
                    Spacer(Modifier.height(16.dp))
                    HelpBlock()
                    Spacer(Modifier.height(16.dp))
                    GuideSection()
                    Spacer(Modifier.height(16.dp))
                    AboutBlock()
                    Spacer(Modifier.height(24.dp))
                }
            }
        } else {
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(
                        start = with(density) { insets.left.toDp() },
                        top = with(density) { insets.top.toDp() },
                        end = with(density) { insets.right.toDp() },
                        bottom = with(density) { insets.bottom.toDp() }
                    )
                    .settingsColumn(metrics)
                    .testTag("settings-column")
                    .fillMaxHeight()
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = metrics.horizontalPaddingDp.dp,
                            vertical = metrics.verticalPaddingDp.dp
                        )
                ) {
                    HomeHeader(landscape)
                    Spacer(Modifier.height(metrics.headerGapDp.dp))
                    FirstRunCard()
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    if (!metrics.shortHeight) {
                        startArgs()
                        Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    }
                    RadarSection()
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    PermissionsBlock(clickBackend, a11y, overlay, metrics.shortHeight)
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    MethodBlock(clickBackend, rootStatus, rootStatusLabel, rootBusy, metrics.shortHeight)
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    BarBlock(barVertical, barSize, overlayRunning, metrics.shortHeight)
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    RhythmSection()
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    SchemeSection()
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    LanguageBlock(currentLang, metrics.shortHeight)
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    HelpBlock(metrics.shortHeight)
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    GuideSection()
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                    AboutBlock(metrics.shortHeight)
                    Spacer(Modifier.height(metrics.sectionGapDp.dp))
                }
                if (metrics.shortHeight) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = metrics.horizontalPaddingDp.dp)
                            .padding(bottom = metrics.verticalPaddingDp.dp)
                            .testTag("primary-action")
                    ) {
                        startArgs()
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionsBlock(
    clickBackend: ClickBackend,
    a11y: Boolean,
    overlay: Boolean,
    compact: Boolean = false
) {
    val context = LocalContext.current
    SettingsGroup(SettingsOrder.PERMISSIONS) {
    SectionLabel(compact = compact, text = stringResource(R.string.section_permissions))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.a11y_title),
            subtitle = when {
                clickBackend == ClickBackend.ROOT && a11y ->
                    stringResource(R.string.a11y_on_root_mode)
                clickBackend == ClickBackend.ROOT && !a11y ->
                    stringResource(R.string.a11y_off_root_mode)
                a11y -> stringResource(R.string.a11y_on)
                else -> stringResource(R.string.a11y_off_hint)
            },
            trailing = if (a11y) "✓" else stringResource(R.string.go_enable),
            showArrow = !a11y,
            emphasizeTrailing = !a11y,
            dividerBelow = true,
            onClick = { if (!a11y) PermissionHelper.openAccessibilitySettings(context) }
        )
        SettingsRow(
            title = stringResource(R.string.overlay_title),
            subtitle = if (overlay) stringResource(R.string.overlay_on) else stringResource(R.string.overlay_off_hint),
            trailing = if (overlay) "✓" else stringResource(R.string.go_enable),
            showArrow = !overlay,
            emphasizeTrailing = !overlay,
            onClick = { if (!overlay) PermissionHelper.openOverlaySettings(context) }
        )
    }
    }
}

@Composable
private fun MethodBlock(
    clickBackend: ClickBackend,
    rootStatus: RootStatus,
    rootStatusLabel: String,
    rootBusy: Boolean,
    compact: Boolean = false
) {
    val context = LocalContext.current
    SettingsGroup(SettingsOrder.CLICK_METHOD) {
    SectionLabel(compact = compact, text = stringResource(R.string.section_click_method))
    SettingsCard {
        val a11ySelected = clickBackend == ClickBackend.ACCESSIBILITY
        SettingsRow(
            title = stringResource(R.string.click_method_a11y),
            subtitle = stringResource(R.string.click_method_a11y_sub),
            trailing = if (a11ySelected) "✓" else "",
            showArrow = !a11ySelected,
            selected = a11ySelected,
            emphasizeTrailing = a11ySelected,
            dividerBelow = true,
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
            selected = rootSelected,
            emphasizeTrailing = rootSelected && rootStatus == RootStatus.AUTHORIZED,
            dividerBelow = true,
            onClick = {
                AppStore.setClickBackend(ClickBackend.ROOT)
                if (rootStatus != RootStatus.AUTHORIZED && !rootBusy) {
                    RootClickBackend.requestAccess(context)
                }
            }
        )
        SettingsNote(stringResource(R.string.root_record_hint))
        val clickHaptic by AppStore.clickHaptic.collectAsState()
        SwitchRow(
            title = stringResource(R.string.click_haptic),
            checked = clickHaptic,
            onChange = { AppStore.setClickHaptic(it) }
        )
    }
    }
}

@Composable
private fun LanguageBlock(currentLang: AppLang, compact: Boolean = false) {
    val context = LocalContext.current
    SettingsGroup(SettingsOrder.LANGUAGE) {
    SectionLabel(compact = compact, text = stringResource(R.string.section_language))
    SettingsCard {
        val langs = AppLang.entries
        langs.forEachIndexed { index, lang ->
            val selected = lang == currentLang
            SettingsRow(
                title = stringResource(lang.labelRes()),
                trailing = if (selected) "✓" else "",
                showArrow = !selected,
                selected = selected,
                emphasizeTrailing = selected,
                dividerBelow = index != langs.lastIndex,
                onClick = {
                    if (!selected) {
                        AppStore.setLanguage(lang.tag)
                        // AppCompat locales alone may not refresh Compose stringResource
                        (context as? Activity)?.recreate()
                    }
                }
            )
        }
    }
    }
}

@Composable
private fun BarBlock(
    barVertical: Boolean,
    barSize: Int,
    overlayRunning: Boolean,
    compact: Boolean = false
) {
    SettingsGroup(SettingsOrder.CONTROL_BAR) {
    SectionLabel(compact = compact, text = stringResource(R.string.section_control_bar))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.bar_orientation),
            subtitle = if (barVertical) stringResource(R.string.bar_vertical_now) else stringResource(R.string.bar_horizontal_now),
            trailing = if (barVertical) stringResource(R.string.bar_to_horizontal) else stringResource(R.string.bar_to_vertical),
            showArrow = true,
            emphasizeTrailing = true,
            dividerBelow = true,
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
            emphasizeTrailing = true,
            onClick = { AppStore.setBarSize((barSize + 1) % 3) }
        )
        RecenterRow(overlayRunning)
    }
    }
}

@Composable
private fun StartBlock(
    overlayRunning: Boolean,
    ready: Boolean,
    startSubtitle: String,
    sessionOpen: Boolean,
    pointCount: Int,
    sessionType: SessionType,
    pickType: Boolean,
    ensureReady: (() -> Unit) -> Unit,
    onPick: (Boolean) -> Unit,
    onContinue: () -> Unit,
    onFresh: () -> Unit,
    clickBackend: ClickBackend,
    compact: Boolean = false
) {
    val context = LocalContext.current
    val pending = sessionOpen && pointCount > 0 && !overlayRunning
    val startProminent = ready || overlayRunning
    SettingsGroup(SettingsOrder.START) {
    SectionLabel(compact = compact, text = stringResource(R.string.section_start))
    SettingsCard(prominent = startProminent) {
        if (overlayRunning) {
            SettingsRow(
                title = stringResource(R.string.bar_running_title),
                subtitle = stringResource(R.string.bar_running_sub),
                trailing = stringResource(R.string.close),
                showArrow = true,
                prominent = true,
                onClick = {
                    context.startService(
                        Intent(context, OverlayService::class.java).setAction(OverlayService.ACTION_HIDE)
                    )
                }
            )
        } else if (pending) {
            SettingsRow(
                title = stringResource(R.string.continue_session_title),
                subtitle = stringResource(
                    R.string.continue_session_sub,
                    stringResource(sessionType.labelRes()),
                    pointCount
                ),
                trailing = stringResource(R.string.start),
                showArrow = true,
                prominent = ready,
                emphasizeTrailing = true,
                onClick = { ensureReady(onContinue) }
            )
            SettingsRow(
                title = stringResource(R.string.start_fresh),
                subtitle = startSubtitle,
                showArrow = true,
                onClick = { ensureReady { onFresh(); onPick(true) } }
            )
        } else if (sessionOpen) {
            SettingsRow(
                title = stringResource(R.string.resume_session),
                subtitle = stringResource(
                    R.string.resume_session_sub,
                    stringResource(sessionType.labelRes()),
                    pointCount
                ),
                trailing = stringResource(R.string.start),
                showArrow = true,
                prominent = ready,
                emphasizeTrailing = true,
                onClick = { ensureReady(onContinue) }
            )
            SettingsRow(
                title = stringResource(R.string.new_session),
                subtitle = startSubtitle,
                trailing = stringResource(R.string.start),
                showArrow = true,
                onClick = { ensureReady { onFresh(); onPick(true) } }
            )
        } else {
            SettingsRow(
                title = stringResource(R.string.start_autoc_title),
                subtitle = startSubtitle,
                trailing = stringResource(R.string.start),
                showArrow = true,
                prominent = ready,
                emphasizeTrailing = true,
                onClick = { ensureReady { onPick(true) } }
            )
        }
    }
    val params by AppStore.params.collectAsState()
    SettingsRow(
        title = stringResource(R.string.params_countdown),
        subtitle = stringResource(R.string.params_countdown_sub),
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
    val clickHaptic by AppStore.clickHaptic.collectAsState()
    SwitchRow(
        title = stringResource(R.string.click_haptic),
        checked = clickHaptic,
        onChange = { AppStore.setClickHaptic(it) }
    )
    if (pickType && ready && !overlayRunning) {
        Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
        SectionLabel(compact = compact, text = stringResource(R.string.section_start_type))
        val typeCard = @Composable {
            SettingsCard {
                SessionType.entries.forEach { type ->
                    SettingsRow(
                        title = stringResource(type.labelRes()),
                        subtitle = when (type) {
                            SessionType.SINGLE -> stringResource(R.string.session_single_sub)
                            SessionType.MULTI -> stringResource(R.string.session_multi_sub)
                            SessionType.RECORD -> stringResource(
                                if (clickBackend == ClickBackend.ROOT) R.string.session_record_sub_root
                                else R.string.session_record_sub
                            )
                        },
                        showArrow = true,
                        onClick = {
                            onPick(false)
                            startOverlay(context, type)
                        }
                    )
                }
                SettingsRow(
                    title = stringResource(R.string.cancel),
                    muted = true,
                    onClick = { onPick(false) }
                )
            }
        }
        if (compact) {
            Column(
                Modifier
                    .heightIn(max = 168.dp)
                    .verticalScroll(rememberScrollState())
            ) { typeCard() }
        } else {
            typeCard()
        }
    }
    }
}

@Composable
private fun HelpBlock(compact: Boolean = false) {
    SettingsGroup(SettingsOrder.HELP) {
    SectionLabel(compact = compact, text = stringResource(R.string.section_help))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.help_title),
            subtitle = stringResource(R.string.help_body),
            paragraph = true
        )
    }
    }
}

@Composable
private fun AboutBlock(compact: Boolean = false) {
    SettingsGroup(SettingsOrder.ABOUT) {
    SectionLabel(compact = compact, text = stringResource(R.string.section_about))
    SettingsCard {
        SettingsRow(
            title = stringResource(R.string.about_title),
            subtitle = stringResource(
                R.string.about_body,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE
            ),
            paragraph = true
        )
    }
    }
}

private fun startOverlay(context: Context, type: SessionType?) {
    val intent = Intent(context, OverlayService::class.java)
    if (type != null) intent.putExtra(OverlayService.EXTRA_TYPE, type.name)
    try {
        ContextCompat.startForegroundService(context, intent)
    } catch (_: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.toast_overlay_start_fail),
            Toast.LENGTH_SHORT
        ).show()
    }
}
