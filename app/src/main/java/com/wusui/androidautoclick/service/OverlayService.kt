package com.wusui.androidautoclick.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.provider.Settings
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.Switch
import androidx.core.app.ServiceCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.data.LaunchableApps
import com.wusui.androidautoclick.data.SessionStartPolicy
import com.wusui.androidautoclick.engine.TargetApp
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.engine.EngineStatus
import com.wusui.androidautoclick.engine.FormParse
import com.wusui.androidautoclick.engine.StartCountdown
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.PlaybackPlan
import com.wusui.androidautoclick.engine.RunShutdown
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.StepPlayback
import com.wusui.androidautoclick.engine.TouchNode
import com.wusui.androidautoclick.i18n.LocaleHelper
import com.wusui.androidautoclick.overlay.BarGesture
import com.wusui.androidautoclick.overlay.LayoutOffset
import com.wusui.androidautoclick.overlay.NodePopupCoords
import com.wusui.androidautoclick.overlay.NodePopupModel
import com.wusui.androidautoclick.overlay.OffscreenEdge
import com.wusui.androidautoclick.overlay.OverlayGeometry
import com.wusui.androidautoclick.overlay.PointCoordinates
import com.wusui.androidautoclick.overlay.PointLock
import com.wusui.androidautoclick.overlay.PointNudge
import com.wusui.androidautoclick.overlay.PointRef
import com.wusui.androidautoclick.overlay.ScreenAwake
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.overlay.ScreenSize
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.ui.FlatIconView
import com.wusui.androidautoclick.ui.OverlayChrome
import com.wusui.androidautoclick.ui.layout.AdaptLayout
import com.wusui.androidautoclick.ui.layout.CappedHorizontalScroll
import com.wusui.androidautoclick.ui.layout.CappedVerticalScroll
import com.wusui.androidautoclick.ui.layout.barActionColumn
import com.wusui.androidautoclick.ui.layout.panelFieldRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Floating control bar (center-drag, H/V) + ordered touch markers (alpha 0.75).
 * Tap marker = position only / delete; long-press = adjust interval & click count.
 */
class OverlayService : Service() {

    companion object {
        private val _running = MutableStateFlow(false)
        val runningFlow: StateFlow<Boolean> = _running.asStateFlow()
        val isRunning: Boolean get() = _running.value

        @Volatile
        private var activeInstance: OverlayService? = null

        /** Safely release the overlay from within the same process without background startService(). */
        fun requestRelease() {
            val svc = activeInstance ?: return
            svc.mainHandler.post { svc.releaseKeepSession() }
        }

        const val ACTION_SHOW = "show"
        const val ACTION_HIDE = "hide"
        /** Stop playback and the foreground service, and keep the saved points. */
        const val ACTION_RELEASE = "release"
        const val ACTION_RECENTER = "recenter"
        const val ACTION_FIND_BAR = "com.wusui.androidautoclick.action.FIND_BAR"
        const val EXTRA_TYPE = "session_type"
        private const val MARKER_ALPHA = 0.75f
    }

    private lateinit var windowManager: WindowManager
    private var barView: View? = null
    private var barParams: WindowManager.LayoutParams? = null
    /** LayoutParams-space center of the control bar. Visual center is this plus [layoutOffset]. */
    private var barCenterX = 0f
    private var barCenterY = 0f
    private var barCenterInited = false
    /** Where the bar sits as a fraction of the screen it was last placed on. */
    private var anchorX = 0.2f
    private var anchorY = 0.16f
    private var anchorReady = false
    private var forceAnchor = false
    private var draggingBar = false
    private var rotatedDuringGesture = false
    /** Screen the active bar drag was last expressed in. */
    private var dragFrameW = 0
    private var dragFrameH = 0
    private var configOverride: Configuration? = null
    private var settleStep = 0
    private var settleGen = 0
    private var correctionCount = 0
    private val docks = LinkedHashMap<OffscreenEdge, Pair<TextView, WindowManager.LayoutParams>>()
    private var lastOffscreenToastCount = 0
    private var markerGesture: MarkerGesture? = null
    private var expanded = true
    private var barAnimating = false
    private val markers = mutableMapOf<String, Pair<View, WindowManager.LayoutParams>>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var layoutOffset = LayoutOffset()
    private var offsetCalibrated = false
    private var draggingMarker = false
    private var markersDirty = true
    private var popupView: View? = null
    private var panelContentHeight = 0
    private var panelImeInset = 0
    private var panelFieldFocused = false
    private var scope: CoroutineScope? = null
    private var observeJob: Job? = null
    private var lastScreenW = 0
    private var lastScreenH = 0
    private var lastDensityDpi = 0
    private var lastRotation = -1
    private var lastToastedError = ""
    /** Tail of a volume-down press delivered to a focused popup. */
    private var popupVolumeCaptured = false
    private var lastEngineRunning = false
    private var lastToastedStopSummary = ""
    private var displayManager: DisplayManager? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var releasing = false
    @Volatile
    private var barActive = false
    @Volatile
    private var destroyed = false
    private var barGeneration = 0

    private fun safeAddView(view: View, params: WindowManager.LayoutParams): Boolean {
        if (destroyed || !Settings.canDrawOverlays(this)) return false
        return try {
            windowManager.addView(view, params)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun safeUpdateViewLayout(view: View, params: WindowManager.LayoutParams) {
        if (destroyed || !view.isAttachedToWindow) return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Throwable) {
        }
    }

    private fun safeRemoveView(view: View) {
        try {
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            } else {
                windowManager.removeView(view)
            }
        } catch (_: Throwable) {
        }
    }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            mainHandler.post { requestSettle() }
        }
    }

    private val pulse = object : Runnable {
        override fun run() {
            if (destroyed || !barActive) return
            if (RunShutdown.overlayPermission(
                    android.provider.Settings.canDrawOverlays(this@OverlayService)
                ).stopOverlay
            ) {
                releaseKeepSession()
                return
            }
            if (markersDirty && !draggingMarker) {
                markersDirty = false
                refreshMarkers()
            }
            val nextDelay = if (markersDirty) 400L else 1_500L
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        destroyed = false
        barActive = false
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        _running.value = true
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        rememberScreen()
        try {
            displayManager?.registerDisplayListener(displayListener, mainHandler)
        } catch (_: Throwable) {
        }
        watchScreen()
        startFg()
        // Only refresh markers when nodes, deleteMode, or running-lock state actually change —
        // NOT on every ClickEngine totalActions/currentOrder tick during playback.
        observeJob = scope?.launch {
            combine(
                AppStore.nodes,
                AppStore.deleteMode,
                AppStore.pointsLocked,
                ClickEngine.status.map { it.running }.distinctUntilChanged()
            ) { _, _, _, _ -> }
                .collect {
                    if (destroyed || !barActive) return@collect
                    if (!draggingMarker) {
                        markersDirty = false
                        refreshMarkers()
                    } else {
                        markersDirty = true
                    }
                }
        }
        scope?.launch {
            combine(
                AppStore.deleteMode,
                AppStore.barVertical,
                AppStore.barSize,
                AppStore.pointsLocked,
                ClickEngine.status.map { Triple(it.running, it.paused, it.recording) }.distinctUntilChanged()
            ) { _, _, _, _, _ -> }
                .collect {
                    if (destroyed || !barActive) return@collect
                    rebuildBarIfNeeded()
                    syncKeepScreenOn()
                }
        }
        scope?.launch {
            ClickEngine.status
                .map { arrayOf(it.running, it.paused, it.countingDown, it.countdownSec, it.nextOrder, it.remainingPoints, it.banner, it.lastError, it.message).contentHashCode() }
                .distinctUntilChanged()
                .collect {
                    if (destroyed || !barActive) return@collect
                    refreshStatusLine()
                    toastEngineError()
                    toastRunStopSummary()
                }
        }
        scope?.launch {
            var langReady = false
            AppStore.language.collect {
                if (!langReady) { langReady = true; return@collect }
                if (destroyed || !barActive) return@collect
                ClickNotification.ensureChannel(this@OverlayService, force = true)
                startFg()
                lastBarKey = ""
                rebuildBar(animated = true)
                dismissPopup()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configOverride = Configuration(newConfig)
        requestSettle()
    }

    private val settleDelays = intArrayOf(0, 48, 160, 360, 700)
    private val settleRunnable: Runnable = object : Runnable {
        override fun run() {
            val step = settleStep
            settleFrame(allowCorrection = step >= 2)
            if (settleStep < settleDelays.size - 1) {
                settleStep++
                mainHandler.postDelayed(this, settleDelays[settleStep].toLong())
            }
        }
    }

    private fun requestSettle() {
        settleGen++
        settleStep = 0
        correctionCount = 0
        mainHandler.removeCallbacks(settleRunnable)
        mainHandler.post(settleRunnable)
    }

    /**
     * Re-read the screen and keep the bar on the same relative spot.
     * Early passes often still see the cold-start size; later passes correct
     * a window the system left outside the new viewport.
     */
    private fun settleFrame(allowCorrection: Boolean) {
        val (sw, sh) = screenSize()
        val dpi = resources.displayMetrics.densityDpi
        val rot = ScreenMetrics.rotation(this)
        val changed = sw != lastScreenW || sh != lastScreenH || dpi != lastDensityDpi || rot != lastRotation
        // Playback and recording do not take this branch: only a finger that is
        // still down has to rebase its own gesture. The bar still leaves the old frame.
        if (draggingBar && changed) {
            rebaseBarDrag((barView as? DragShell)?.lastRawX ?: 0f, (barView as? DragShell)?.lastRawY ?: 0f)
            lastScreenW = sw
            lastScreenH = sh
            lastDensityDpi = dpi
            lastRotation = rot
            ClickEngine.invalidateFrameCache()
            RootClickBackend.notifyScreenSize(sw, sh, rot)
            dismissPopup()
            rotatedDuringGesture = true
            refreshOffscreenDock()
            return
        }
        if (draggingMarker && changed) {
            val bv = barView
            val bp = barParams
            if (bv != null && bp != null && anchorReady) {
                layoutOffset = LayoutOffset()
                offsetCalibrated = false
                val cut = ScreenMetrics.cutoutInsets(this)
                val (cx, cy) = OverlayGeometry.placeAnchoredBar(
                    anchorX, anchorY,
                    barW.coerceAtLeast(1), barH.coerceAtLeast(1),
                    sw, sh, LayoutOffset(),
                    safeLeft = cut.left, safeTop = cut.top, safeRight = cut.right, safeBottom = cut.bottom
                )
                barCenterX = cx
                barCenterY = cy
                applyBarCenter(bv, bp, barW, barH)
            }
            val g = markerGesture
            rebaseMarkerGesture(g?.lastRawX ?: 0f, g?.lastRawY ?: 0f)
            lastScreenW = sw
            lastScreenH = sh
            lastDensityDpi = dpi
            lastRotation = rot
            ClickEngine.invalidateFrameCache()
            RootClickBackend.notifyScreenSize(sw, sh, rot)
            dismissPopup()
            rotatedDuringGesture = true
            return
        }
        val bv = barView
        val bp = barParams
        if (changed || forceAnchor) {
            if (changed) {
                layoutOffset = LayoutOffset()
                offsetCalibrated = false
                lastScreenW = sw
                lastScreenH = sh
                lastDensityDpi = dpi
                lastRotation = rot
                ClickEngine.invalidateFrameCache()
            RootClickBackend.notifyScreenSize(sw, sh, rot)
                dismissPopup()
            }
            if (bv != null && bp != null && anchorReady) {
                if (changed) {
                    val fitted = fitBarWindow(bv, bp)
                    barW = fitted.first
                    barH = fitted.second
                }
                val cut = ScreenMetrics.cutoutInsets(this)
                val (cx, cy) = OverlayGeometry.placeAnchoredBar(
                    anchorX, anchorY,
                    barW.coerceAtLeast(1), barH.coerceAtLeast(1),
                    sw, sh, layoutOffset,
                    safeLeft = cut.left, safeTop = cut.top, safeRight = cut.right, safeBottom = cut.bottom
                )
                barCenterX = cx
                barCenterY = cy
            }
            forceAnchor = false
        }
        if (bv != null && bp != null) {
            val knownW = if (changed) barW else 0
            val knownH = if (changed) barH else 0
            applyBarCenter(bv, bp, knownW, knownH)
            if (allowCorrection) {
                val gen = settleGen
                bv.post { correctBarLocation(bv, bp, gen) }
            }
        }
        if (changed && !draggingMarker) {
            refreshMarkers()
        } else {
            refreshOffscreenDock()
        }
        val over = configOverride
        if (over != null &&
            resources.configuration.orientation == over.orientation &&
            resources.configuration.screenWidthDp == over.screenWidthDp &&
            resources.configuration.screenHeightDp == over.screenHeightDp
        ) {
            configOverride = null
        }
    }

    private fun correctBarLocation(view: View, params: WindowManager.LayoutParams, gen: Int) {
        if (gen != settleGen || draggingBar || draggingMarker || correctionCount >= 2) return
        if (view.width <= 0 || view.height <= 0) return
        try {
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            if (!OverlayGeometry.isUsableLocationOnScreen(
                    loc[0], loc[1], params.x, params.y, view.width, view.height
                )
            ) {
                return
            }
            val (sw, sh) = screenSize()
            val cut = ScreenMetrics.cutoutInsets(this)
            val (dx, dy) = OverlayGeometry.viewCorrection(
                loc[0], loc[1], view.width, view.height, sw, sh,
                cut.left, cut.top, cut.right, cut.bottom
            )
            if (dx == 0 && dy == 0) return
            correctionCount++
            barCenterX += dx
            barCenterY += dy
            params.x += dx
            params.y += dy
            try { if (view.isAttachedToWindow) windowManager.updateViewLayout(view, params) } catch (_: Exception) {}
            syncAnchor(sw, sh)
        } catch (_: Exception) {
        }
    }

    private fun syncAnchor(sw: Int, sh: Int) {
        if (sw <= 1 || sh <= 1) return
        val (ax, ay) = OverlayGeometry.captureAnchor(
            barCenterX + layoutOffset.x,
            barCenterY + layoutOffset.y,
            sw, sh
        )
        anchorX = ax
        anchorY = ay
        anchorReady = true
    }

    /**
     * Rotation landed while the bar drag was still down. Continue from the same
     * fraction of the new screen, and reset the pointer origin so the next
     * delta is not added to the portrait center.
     */
    private fun rebaseBarDrag(rawX: Float, rawY: Float) {
        val shell = barView as? DragShell ?: return
        val (sw, sh) = screenSize()
        val fromW = dragFrameW
        val fromH = dragFrameH
        if (fromW <= 1 || fromH <= 1 || sw <= 1 || sh <= 1) return
        if (OverlayGeometry.sameScreen(sw, sh, fromW, fromH)) return
        val visX = barCenterX + layoutOffset.x
        val visY = barCenterY + layoutOffset.y
        val cut = ScreenMetrics.cutoutInsets(this)
        val rebased = OverlayGeometry.rebaseBarCenter(
            visX, visY, fromW, fromH, sw, sh,
            barW.coerceAtLeast(1), barH.coerceAtLeast(1),
            LayoutOffset(),
            safeLeft = cut.left, safeTop = cut.top, safeRight = cut.right, safeBottom = cut.bottom
        )
        layoutOffset = LayoutOffset()
        offsetCalibrated = false
        barCenterX = rebased.centerX
        barCenterY = rebased.centerY
        anchorX = rebased.anchorX
        anchorY = rebased.anchorY
        anchorReady = true
        shell.rebasePointer(rawX, rawY)
        dragFrameW = sw
        dragFrameH = sh
        val bp = barParams
        if (bp != null) applyBarCenter(shell, bp, barW, barH)
        shell.downCenterX = barCenterX
        shell.downCenterY = barCenterY
    }

    private fun rebaseMarkerGesture(rawX: Float, rawY: Float) {
        val g = markerGesture ?: return
        val (sw, sh) = screenSize()
        if (g.frameW <= 1 || g.frameH <= 1 || sw <= 1 || sh <= 1) return
        if (OverlayGeometry.sameScreen(sw, sh, g.frameW, g.frameH)) return
        val visX = g.params.x + g.half + layoutOffset.x
        val visY = g.params.y + g.half + layoutOffset.y
        val (nx, ny) = OverlayGeometry.placeDraggedPoint(visX, visY, g.frameW, g.frameH, sw, sh)
        val (px, py) = OverlayGeometry.paramsFromScreen(nx, ny, g.half, layoutOffset)
        g.params.x = px
        g.params.y = py
        try { windowManager.updateViewLayout(g.view, g.params) } catch (_: Exception) {}
        g.originX = px
        g.originY = py
        g.rawX = rawX
        g.rawY = rawY
        g.frameW = sw
        g.frameH = sh
        g.rebased = true
    }

    private fun rememberScreen() {
        val (sw, sh) = screenSize()
        lastScreenW = sw
        lastScreenH = sh
        lastDensityDpi = resources.displayMetrics.densityDpi
        lastRotation = ScreenMetrics.rotation(this)
        RootClickBackend.notifyScreenSize(sw, sh, lastRotation)
    }

    /**
     * Try to lock in a layout-to-screen offset from the control bar, which is
     * already on screen and more stable than a newly added marker. Returns
     * true only when a validated sample was accepted (or already matches).
     */
    private fun tryCalibrateFromBarNow(): Boolean {
        if (draggingMarker) return false
        val bv = barView ?: return false
        val bp = barParams ?: return false
        return try {
            if (bv.windowToken == null || bv.width <= 0 || bv.height <= 0) return false
            val loc = IntArray(2)
            bv.getLocationOnScreen(loc)
            val (sw, sh) = screenSize()
            if (!OverlayGeometry.isPlausibleLayoutOffset(
                    loc[0], loc[1], bp.x, bp.y, bv.width, bv.height, sw, sh
                )
            ) {
                return false
            }
            val next = OverlayGeometry.offsetFromLocation(loc[0], loc[1], bp.x, bp.y)
            if (offsetCalibrated && next == layoutOffset) return true
            val old = layoutOffset
            layoutOffset = next
            offsetCalibrated = true
            val (nx, ny) = OverlayGeometry.retargetCenterForOffset(barCenterX, barCenterY, old, next)
            barCenterX = nx
            barCenterY = ny
            applyBarCenter(bv, bp)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun calibrateFrom(view: View, params: WindowManager.LayoutParams, attempt: Int = 0) {
        view.post {
            try {
                // Do not change offset mid-gesture: a tap on a newly added
                // drag-start marker often coincides with first calibration.
                if (draggingMarker) return@post
                if (view.windowToken == null || view.width <= 0 || view.height <= 0) {
                    retryCalibrate(view, params, attempt)
                    return@post
                }
                val loc = IntArray(2)
                view.getLocationOnScreen(loc)
                val (sw, sh) = screenSize()
                if (!OverlayGeometry.isPlausibleLayoutOffset(
                        loc[0], loc[1], params.x, params.y, view.width, view.height, sw, sh
                    )
                ) {
                    retryCalibrate(view, params, attempt)
                    return@post
                }
                val next = OverlayGeometry.offsetFromLocation(loc[0], loc[1], params.x, params.y)
                if (offsetCalibrated && next == layoutOffset) return@post
                val old = layoutOffset
                layoutOffset = next
                offsetCalibrated = true
                val (nx, ny) = OverlayGeometry.retargetCenterForOffset(barCenterX, barCenterY, old, next)
                barCenterX = nx
                barCenterY = ny
                val bv = barView
                val bp = barParams
                if (bv != null && bp != null) {
                    applyBarCenter(bv, bp)
                }
                if (!draggingMarker) {
                    markersDirty = false
                    refreshMarkers()
                } else {
                    markersDirty = true
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun retryCalibrate(view: View, params: WindowManager.LayoutParams, attempt: Int) {
        if (attempt >= 10 || offsetCalibrated) return
        if (attempt < 3) {
            calibrateFrom(view, params, attempt + 1)
        } else {
            val delay = (16L * (attempt - 2)).coerceAtMost(100L)
            view.postDelayed({
                if (!offsetCalibrated && !draggingMarker) {
                    calibrateFrom(view, params, attempt + 1)
                }
            }, delay)
        }
    }

    private fun startFg(): Boolean {
        return try {
            ClickNotification.ensureChannel(this)
            val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                ClickNotification.OVERLAY_NOTIFY_ID,
                ClickNotification.buildOverlayKeepAlive(this, s(R.string.notif_overlay_bar)),
                fgType
            )
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HIDE) {
            closeAll()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RELEASE) {
            releaseKeepSession()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RECENTER) {
            anchorX = 0.18f
            anchorY = 0.14f
            anchorReady = true
            forceAnchor = true
            requestSettle()
            return START_STICKY
        }
        if (intent?.action == ACTION_FIND_BAR) {
            if (!startFg() || !Settings.canDrawOverlays(this)) {
                closeAll(endSession = false)
                return START_NOT_STICKY
            }
            barActive = true
            if (barView == null) {
                if (!showBar()) {
                    closeAll(endSession = false)
                    return START_NOT_STICKY
                }
                barView?.post { if (!destroyed && barActive) findBarNow() }
            } else {
                findBarNow()
            }
            return START_STICKY
        }
        val fgOk = startFg()
        val restarted = intent == null || (flags and START_FLAG_REDELIVERY) != 0
        val action = SessionStartPolicy.resolve(
            requestedTypeName = intent?.getStringExtra(EXTRA_TYPE),
            sessionAlreadyOpen = AppStore.sessionOpen.value,
            restartedWithoutUserRequest = restarted
        )
        if (action is SessionStartPolicy.Action.Stop) {
            // Sticky restart after the user already closed the bar.
            closeAll(endSession = false)
            return START_NOT_STICKY
        }
        if (!android.provider.Settings.canDrawOverlays(this)) {
            // Do not replace or clear a saved session when the bar cannot appear.
            closeAll(endSession = false)
            return START_NOT_STICKY
        }
        when (action) {
            is SessionStartPolicy.Action.Begin -> {
                if (ClickEngine.status.value.running) ClickEngine.stop()
                if (ClickEngine.status.value.recording) ClickEngine.stopRecording()
                AppStore.beginSession(action.type, metricsContext = this)
            }
            SessionStartPolicy.Action.Keep,
            SessionStartPolicy.Action.Stop -> Unit
        }
        if (!fgOk) {
            closeAll(endSession = false)
            return START_NOT_STICKY
        }
        barActive = true
        if (!showBar()) {
            closeAll(endSession = false)
            return START_NOT_STICKY
        }
        requestSettle()
        markersDirty = true
        mainHandler.removeCallbacks(pulse)
        mainHandler.post(pulse)
        return START_STICKY
    }

    private fun releaseKeepSession() {
        if (releasing) return
        releasing = true
        closeAll(endSession = false)
    }

    private fun closeAll(endSession: Boolean = true) {
        barActive = false
        barGeneration++
        ClickEngine.stop()
        ClickEngine.stopRecording()
        if (endSession) AppStore.endSession()
        dismissPopup()
        removeDock()
        removeBar()
        clearMarkers()
        mainHandler.removeCallbacksAndMessages(null)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun baseLp(
        w: Int,
        h: Int,
        focusable: Boolean = false,
        watchOutside: Boolean = false
    ): WindowManager.LayoutParams {
        var flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        if (watchOutside) {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        return WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                setFitInsetsTypes(0)
            }
            if (focusable) {
                // Position is adjusted from IME insets / a keyboard reserve.
                // ADJUST_RESIZE would fight that and is unreliable on overlays.
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            }
        }
    }

    private fun screenSize(): Pair<Int, Int> = ScreenMetrics.realSize(this, configOverride)

    /**
     * Move the existing bar into the current screen. Size comes from
     * [ScreenMetrics.realSize], which uses the configuration frame when
     * [android.view.Display.getRealSize] still reports the cold-start portrait.
     * Click points are left where they are.
     */
    private fun findBarNow() {
        val view = barView ?: return
        val params = barParams ?: return
        val w = when {
            view.width > 0 -> view.width
            barW > 0 -> barW
            else -> dp(120)
        }
        val h = when {
            view.height > 0 -> view.height
            barH > 0 -> barH
            else -> dp(48)
        }
        val (sw, sh) = screenSize()
        val cut = ScreenMetrics.cutoutInsets(this)
        val maxLeft = (sw - w).coerceAtLeast(0)
        val left = ((sw - w) / 2).coerceIn(0, maxLeft)
        val maxTop = (sh - h).coerceAtLeast(0)
        val top = cut.top.coerceAtLeast(0).coerceAtMost(maxTop)
        barW = w
        barH = h
        barCenterX = left + w / 2f - layoutOffset.x
        barCenterY = top + h / 2f - layoutOffset.y
        params.x = (barCenterX - w / 2f).toInt()
        params.y = (barCenterY - h / 2f).toInt()
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
        syncAnchor(sw, sh)
    }

    /**
     * Popup outside-check uses Display.getRealSize, unless that size
     * disagrees in orientation with Configuration — then the configuration
     * frame. Stored node pixels are not moved.
     */
    private fun nodePopupCoords(x: Float, y: Float): NodePopupModel {
        // #4 frame: ScreenMetrics.realSize already uses the configuration frame
        // when Display.getRealSize disagrees with configuration.
        val (sw, sh) = screenSize()
        return NodePopupCoords.model(
            x = x,
            y = y,
            realW = sw,
            realH = sh,
            configW = sw,
            configH = sh,
            configOrientation = resources.configuration.orientation
        )
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Light outer ring plus dark inner ring, so a filled disc reads on white and on black. */
    private fun twoToneDisc(fill: Int): LayerDrawable {
        val light = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(dp(2), Color.WHITE)
        }
        val dark = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dp(2), Color.parseColor("#1D1D1F"))
        }
        return LayerDrawable(arrayOf(light, dark)).apply {
            val inset = dp(2)
            setLayerInset(1, inset, inset, inset, inset)
        }
    }

    // ── i18n ───────────────────────────────────────────────────
    private fun s(id: Int): String = LocaleHelper.str(this, id)
    private fun s(id: Int, vararg args: Any): String = LocaleHelper.str(this, id, *args)

    // ── Control bar ────────────────────────────────────────────

    private fun showBar(): Boolean {
        if (destroyed || !android.provider.Settings.canDrawOverlays(this)) return false
        rebuildBar(animated = false)
        return barView != null
    }

    private var lastBarKey = ""
    /** In-place run status. Not part of [lastBarKey], so a countdown tick does not rebuild the bar. */
    private var statusLine: TextView? = null
    private var statusCountdownShown = false

    private fun barStructureKey(): String {
        val st = ClickEngine.status.value
        return "${expanded}|${AppStore.sessionType.value}|${st.running}|${st.paused}|${st.recording}|${AppStore.deleteMode.value}|${AppStore.barVertical.value}|${AppStore.barSize.value}|${AppStore.pointsLocked.value}"
    }

    private fun rebuildBarIfNeeded() {
        val st = ClickEngine.status.value
        // Countdown seconds and the next-point line change constantly. Leave them
        // out of this key so the bar is not torn down on every tick (avoids flicker).
        val key = barStructureKey()
        if (key == lastBarKey) return
        // Animate only structure changes (expand / orientation / size), not play/record glyph flips
        val old = lastBarKey.split("|")
        val neu = key.split("|")
        val structural = old.size >= 9 && neu.size >= 9 &&
            (old[0] != neu[0] || old[6] != neu[6] || old[7] != neu[7])
        rebuildBar(animated = structural && lastBarKey.isNotEmpty())
    }

    /** Last laid-out bar size for center→top-left conversion. */
    private var barW = 0
    private var barH = 0

    private fun applyBarCenter(
        view: View,
        params: WindowManager.LayoutParams,
        knownW: Int = 0,
        knownH: Int = 0
    ) {
        val w = when {
            knownW > 0 -> knownW
            view.width > 0 -> view.width
            view.measuredWidth > 0 -> view.measuredWidth
            barW > 0 -> barW
            else -> dp(120)
        }
        val h = when {
            knownH > 0 -> knownH
            view.height > 0 -> view.height
            view.measuredHeight > 0 -> view.measuredHeight
            barH > 0 -> barH
            else -> dp(48)
        }
        barW = w
        barH = h
        val (sw, sh) = screenSize()
        val cutout = ScreenMetrics.cutoutInsets(this)
        val (cx, cy) = OverlayGeometry.clampBarCenter(
            barCenterX, barCenterY, w, h, sw, sh, layoutOffset,
            safeLeft = cutout.left,
            safeTop = cutout.top,
            safeRight = cutout.right,
            safeBottom = cutout.bottom
        )
        barCenterX = cx
        barCenterY = cy
        params.x = (barCenterX - w / 2f).toInt()
        params.y = (barCenterY - h / 2f).toInt()
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
        syncAnchor(sw, sh)
    }

    /**
     * Cap the bar window to the safe area so a wide or tall bar scrolls
     * instead of leaving Close past the short edge.
     */
    private fun fitBarWindow(host: View, params: WindowManager.LayoutParams): Pair<Int, Int> {
        val shell = host as? DragShell
        val content = if (shell != null && shell.childCount > 0) shell.getChildAt(0) else host
        val row = when (content) {
            is ScrollView -> if (content.childCount > 0) content.getChildAt(0) else content
            is HorizontalScrollView -> if (content.childCount > 0) content.getChildAt(0) else content
            else -> content
        }
        row.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val desiredW = row.measuredWidth.coerceAtLeast(1)
        val desiredH = row.measuredHeight.coerceAtLeast(1)
        val (sw, sh) = screenSize()
        val cut = ScreenMetrics.cutoutInsets(this)
        val (capW, capH) = OverlayGeometry.barWindowSize(
            desiredW, desiredH, sw, sh, cut.left, cut.top, cut.right, cut.bottom, dp(8)
        )
        val capWidth = desiredW > capW
        val capHeight = desiredH > capH
        if (content !== host) {
            val lp = (content.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            lp.width = if (capWidth) capW else FrameLayout.LayoutParams.WRAP_CONTENT
            lp.height = if (capHeight) capH else FrameLayout.LayoutParams.WRAP_CONTENT
            content.layoutParams = lp
        }
        params.width = if (capWidth) capW else WindowManager.LayoutParams.WRAP_CONTENT
        params.height = if (capHeight) capH else WindowManager.LayoutParams.WRAP_CONTENT
        if (content is ScrollView) content.isVerticalScrollBarEnabled = capHeight
        if (content is HorizontalScrollView) content.isHorizontalScrollBarEnabled = capWidth
        return (if (capWidth) capW else desiredW) to (if (capHeight) capH else desiredH)
    }

    private fun animationsEnabled(): Boolean {
        return try {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        } catch (_: Exception) {
            true
        }
    }

    private fun rebuildBar(animated: Boolean = false) {
        if (destroyed || !barActive || !Settings.canDrawOverlays(this)) return
        val motion = animated && animationsEnabled()
        if (barAnimating && motion) return
        lastBarKey = barStructureKey()
        val gen = ++barGeneration

        val oldHost = barView
        if (motion && oldHost != null) {
            barAnimating = true
            oldHost.animate().cancel()
            oldHost.animate()
                .alpha(0f)
                .scaleX(0.96f)
                .scaleY(0.96f)
                .setDuration(120L)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction {
                    safeRemoveView(oldHost)
                    if (barView === oldHost) barView = null
                    if (destroyed || !barActive || gen != barGeneration) {
                        barAnimating = false
                        return@withEndAction
                    }
                    mountBar(enterAnim = true, gen = gen)
                }
                .start()
        } else {
            oldHost?.animate()?.cancel()
            oldHost?.let { safeRemoveView(it) }
            barView = null
            mountBar(enterAnim = motion, gen = gen)
        }
    }

    private fun mountBar(enterAnim: Boolean, gen: Int = barGeneration) {
        if (destroyed || !barActive || !Settings.canDrawOverlays(this)) {
            barAnimating = false
            return
        }
        val st = ClickEngine.status.value
        val vertical = AppStore.barVertical.value
        val sizeIdx = AppStore.barSize.value
        if (!barCenterInited) {
            val (sw0, sh0) = screenSize()
            anchorX = 0.2f
            anchorY = 0.16f
            val (vx, vy) = OverlayGeometry.visualFromAnchor(anchorX, anchorY, sw0, sh0)
            barCenterX = vx
            barCenterY = vy
            barCenterInited = true
            anchorReady = true
        }

        val row = LinearLayout(this).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#F2F2F7"))
                setStroke(dp(1), Color.parseColor("#D1D1D6"))
            }
            alpha = 0.96f
        }

        fun iconBtn(kind: FlatIconView.Kind, label: String, danger: Boolean = false, onClick: () -> Unit) {
            val icon = FlatIconView(this).apply {
                this.kind = kind
                ink = if (danger) Color.parseColor("#8A8A8E") else Color.parseColor("#1D1D1F")
            }
            val col = barActionColumn(this, label, sizeIdx, icon, onClick)
            col.contentDescription = label
            row.addView(col)
        }

        val type = AppStore.sessionType.value
        val primaryControl = OverlayChrome.primaryControl(st.running, st.recording)
        val playKind = when (primaryControl.icon) {
            OverlayChrome.PrimaryIcon.STOP -> FlatIconView.Kind.STOP
            OverlayChrome.PrimaryIcon.RECORD -> FlatIconView.Kind.RECORD_ON
            OverlayChrome.PrimaryIcon.PLAY -> FlatIconView.Kind.PLAY
        }
        iconBtn(playKind, s(primaryControl.labelRes)) {
            if (st.recording && !st.running) ClickEngine.toggleRecording()
            else ClickEngine.toggle(fromOverlay = true)
            toastEngineError()
            rebuildBar(animated = false)
        }

        iconBtn(FlatIconView.Kind.STEP, s(R.string.action_step)) {
            when (ClickEngine.step(fromOverlay = true)) {
                StepPlayback.Result.FINISHED -> toast(s(R.string.status_list_finished))
                else -> toastEngineError()
            }
            rebuildBar(animated = false)
        }

        if (st.running) {
            iconBtn(
                if (st.paused) FlatIconView.Kind.PLAY else FlatIconView.Kind.PAUSE,
                if (st.paused) s(R.string.action_resume) else s(R.string.action_pause)
            ) {
                ClickEngine.togglePause()
                toastEngineError()
                rebuildBar(animated = false)
            }
        }

        if (expanded) {
            when (type) {
                SessionType.MULTI -> {
                    iconBtn(FlatIconView.Kind.PLUS, s(R.string.action_add_point)) {
                        if (!allowPointEdit()) return@iconBtn
                        val (cw, ch) = screenSize()
                        AppStore.addClickPoint(cw / 2f, ch / 2f)
                    }
                    iconBtn(FlatIconView.Kind.UNDO, s(R.string.action_undo_point)) {
                        if (!allowPointEdit()) return@iconBtn
                        AppStore.undoLastAddedPoint(runActive = ClickEngine.status.value.running)
                    }
                    iconBtn(FlatIconView.Kind.DRAG, s(R.string.action_drag)) {
                        if (!allowPointEdit()) return@iconBtn
                        val (cw, ch) = screenSize()
                        AppStore.addDragGroup(cw * 0.35f, ch / 2f, cw * 0.65f, ch / 2f)
                    }
                    iconBtn(
                        FlatIconView.Kind.DELETE,
                        if (AppStore.deleteMode.value) s(R.string.action_delete_pick) else s(R.string.action_delete),
                        danger = AppStore.deleteMode.value
                    ) {
                        if (ClickEngine.status.value.running) {
                            toast(s(R.string.err_stop_running))
                        } else {
                            AppStore.setDeleteMode(!AppStore.deleteMode.value)
                            toast(if (AppStore.deleteMode.value) s(R.string.toast_delete_hint) else s(R.string.toast_delete_cancel))
                            rebuildBar(animated = false)
                        }
                    }
                }
                SessionType.RECORD -> {
                    iconBtn(
                        if (st.recording) FlatIconView.Kind.RECORD_ON else FlatIconView.Kind.RECORD,
                        if (st.recording) s(R.string.action_record_stop) else s(R.string.action_record)
                    ) {
                        ClickEngine.toggleRecording()
                        toastEngineError()
                        rebuildBar(animated = false)
                    }
                    iconBtn(FlatIconView.Kind.PLUS, s(R.string.action_add_point)) {
                        if (!allowPointEdit()) return@iconBtn
                        val (cw, ch) = screenSize()
                        AppStore.addClickPoint(cw / 2f, ch / 2f)
                    }
                    iconBtn(FlatIconView.Kind.UNDO, s(R.string.action_undo_point)) {
                        if (!allowPointEdit()) return@iconBtn
                        AppStore.undoLastAddedPoint(runActive = ClickEngine.status.value.running)
                    }
                }
                SessionType.SINGLE -> { }
            }
            val pointsLocked = AppStore.pointsLocked.value
            iconBtn(
                if (pointsLocked) FlatIconView.Kind.LOCK_ON else FlatIconView.Kind.LOCK,
                s(R.string.action_lock_points)
            ) {
                AppStore.setPointsLocked(!AppStore.pointsLocked.value)
                rebuildBar(animated = false)
            }
            iconBtn(FlatIconView.Kind.SAVE, s(R.string.action_save)) { showSaveScheme() }
            iconBtn(FlatIconView.Kind.SCHEME, s(R.string.action_scheme)) { showUseScheme() }
            iconBtn(FlatIconView.Kind.PARAMS, s(R.string.action_params)) { showParamsPopup() }
            iconBtn(FlatIconView.Kind.COLLAPSE, s(R.string.action_collapse)) {
                expanded = false
                rebuildBar(animated = true)
            }
        } else {
            iconBtn(FlatIconView.Kind.EXPAND, s(R.string.action_expand)) {
                expanded = true
                rebuildBar(animated = true)
            }
        }

        iconBtn(FlatIconView.Kind.CLOSE, s(R.string.action_close), danger = true) { closeAll() }

        // Soft stagger: mid buttons start slightly transparent (expand feel).
        // Status is not a child of [row], so play stays the unfaded first icon.
        if (enterAnim && expanded && row.childCount > 2) {
            for (i in 1 until row.childCount - 1) {
                row.getChildAt(i).alpha = 0f
            }
        }

        statusLine = null
        val statusView: TextView? = if (st.running) {
            val counting = st.countingDown && st.countdownSec > 0
            statusCountdownShown = counting
            TextView(this).apply {
                text = statusLabel(st)
                gravity = Gravity.CENTER
                minLines = 2
                minimumWidth = dp(108)
                setTextColor(if (counting) Color.parseColor("#FF3B30") else Color.parseColor("#1D1D1F"))
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_PX, statusTextPx(counting))
                setPadding(dp(8), dp(2), dp(8), dp(2))
                isClickable = false
                isFocusable = false
            }.also { statusLine = it }
        } else {
            null
        }
        val barBody: View = if (statusView != null) {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(statusView)
                addView(row)
            }
        } else {
            row
        }

        barBody.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val desiredW = barBody.measuredWidth.coerceAtLeast(1)
        val desiredH = barBody.measuredHeight.coerceAtLeast(1)
        // #4 current-frame size: do not clamp against a stale portrait reading.
        val (swNow, shNow) = screenSize()
        val cutNow = ScreenMetrics.cutoutInsets(this)
        val (frameW, frameH) = OverlayGeometry.barWindowSize(
            desiredW, desiredH, swNow, shNow,
            cutNow.left, cutNow.top, cutNow.right, cutNow.bottom, dp(8)
        )
        val (adaptW, adaptH) = AdaptLayout.barViewportPx(
            swNow, shNow,
            cutNow.left, cutNow.top, cutNow.right, cutNow.bottom,
            resources.displayMetrics.density
        )
        val winW = minOf(frameW, adaptW).coerceAtLeast(1)
        val winH = minOf(frameH, adaptH).coerceAtLeast(1)
        val capW = desiredW > winW
        val capH = desiredH > winH
        barW = if (capW) winW else desiredW
        barH = if (capH) winH else desiredH

        // Always cap, including the collapsed bar: a large font or a short
        // landscape window can push even two buttons past the safe area.
        val content: View = if (vertical) {
            CappedVerticalScroll(this, winW, winH).apply {
                isVerticalScrollBarEnabled = capH
                isHorizontalScrollBarEnabled = false
                isFillViewport = false
                addView(barBody)
            }
        } else {
            CappedHorizontalScroll(this, winW, winH).apply {
                isHorizontalScrollBarEnabled = capW
                isVerticalScrollBarEnabled = false
                addView(barBody)
            }
        }
        if (capW || capH) {
            content.layoutParams = FrameLayout.LayoutParams(
                if (capW) winW else FrameLayout.LayoutParams.WRAP_CONTENT,
                if (capH) winH else FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val host = DragShell(this).apply { addView(content) }

        val lp = baseLp(
            if (capW) winW else WindowManager.LayoutParams.WRAP_CONTENT,
            if (capH) winH else WindowManager.LayoutParams.WRAP_CONTENT
        ).apply {
            x = (barCenterX - barW / 2f).toInt()
            y = (barCenterY - barH / 2f).toInt()
            flags = ScreenAwake.afterStart(
                flags,
                started = st.running,
                keepScreenOnBit = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        // ViewRootImpl recomputes FLAG_KEEP_SCREEN_ON from the hierarchy, so the
        // root view has to agree with the layout flag or the next traversal clears it.
        host.keepScreenOn = ScreenAwake.shouldKeepScreenOn(st.running)
        wireBarDrag(host, lp)
        try {
            if (enterAnim) {
                host.alpha = 0f
                host.scaleX = if (vertical) 1f else 0.94f
                host.scaleY = if (vertical) 0.94f else 1f
            }
            if (!safeAddView(host, lp)) {
                barAnimating = false
                return
            }
            barView = host
            barParams = lp
            host.post {
                if (destroyed || !barActive || gen != barGeneration || barView !== host) {
                    barAnimating = false
                    return@post
                }
                if (host.width > 0) { barW = host.width; barH = host.height }
                applyBarCenter(host, lp)
                calibrateFrom(host, lp)
                if (enterAnim) {
                    host.animate().cancel()
                    host.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180L)
                        .setInterpolator(DecelerateInterpolator())
                        .withEndAction {
                            barAnimating = false
                            // Stagger mid buttons in
                            if (expanded) {
                                val r = row
                                for (i in 1 until r.childCount - 1) {
                                    val c = r.getChildAt(i)
                                    c.animate().cancel()
                                    c.animate()
                                        .alpha(1f)
                                        .setStartDelay((i * 18L).coerceAtMost(90L))
                                        .setDuration(140L)
                                        .setInterpolator(DecelerateInterpolator())
                                        .start()
                                }
                            }
                        }
                        .start()
                } else {
                    barAnimating = false
                }
            }
        } catch (_: Exception) {
            barAnimating = false
        }
    }

    private fun updatePlayGlyph() {
        rebuildBarIfNeeded()
    }

    /** Countdown and next-point text, in the current language, from structured status. */
    private fun statusLabel(st: EngineStatus): String {
        if (!st.running) return ""
        if (st.banner.isNotBlank()) return st.banner
        if (st.paused) return s(R.string.status_paused)
        return when {
            st.countingDown && st.countdownSec > 0 -> s(R.string.status_countdown, st.countdownSec)
            st.nextOrder > 0 && st.remainingPoints > 0 ->
                s(R.string.status_next_remaining, st.nextOrder, st.remainingPoints)
            else -> st.message
        }
    }

    private fun statusTextPx(countdown: Boolean): Float {
        val scale = when (AppStore.barSize.value) {
            0 -> 0.82f
            2 -> 1.22f
            else -> 1f
        }
        val dp = if (countdown) 18 else 12
        return dp * resources.displayMetrics.density * scale
    }

    private fun refreshStatusLine() {
        val tv = statusLine ?: return
        val st = ClickEngine.status.value
        if (!st.running) return
        val label = statusLabel(st)
        val counting = st.countingDown && st.countdownSec > 0
        if (tv.text != label) tv.text = label
        tv.setTextColor(if (counting) Color.parseColor("#FF3B30") else Color.parseColor("#1D1D1F"))
        if (counting == statusCountdownShown) return
        statusCountdownShown = counting
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, statusTextPx(counting))
        val host = barView
        val lp = barParams
        if (host != null && lp != null) {
            host.post { if (barView === host) applyBarCenter(host, lp) }
        }
    }

    /**
     * Hold the existing control-bar window awake only while a click run is active.
     * Idle overlay, a failed start, and a stopped run leave the screen free to time out.
     */
    private fun syncKeepScreenOn() {
        val params = barParams ?: return
        val view = barView ?: return
        val runActive = ClickEngine.status.value.running
        view.keepScreenOn = ScreenAwake.shouldKeepScreenOn(runActive)
        val next = ScreenAwake.apply(
            params.flags,
            runActive,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        if (next == params.flags) return
        params.flags = next
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun removeBar() {
        barAnimating = false
        val view = barView
        val params = barParams
        view?.animate()?.cancel()
        if (view != null && params != null) {
            view.keepScreenOn = false
            params.flags = ScreenAwake.afterOverlayRemoved(
                params.flags,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
            safeUpdateViewLayout(view, params)
        }
        view?.let { safeRemoveView(it) }
        barView = null
        barParams = null
        statusLine = null
    }

    /**
     * Center-anchored drag via [DragShell] intercept: children keep clicks/scroll until
     * finger moves past touch slop, then shell steals the gesture and moves the bar.
     */
    private fun wireBarDrag(shell: DragShell, params: WindowManager.LayoutParams) {
        shell.prepareMove = { rawX, rawY ->
            rebaseBarDrag(rawX, rawY)
        }
        shell.onDrag = { dx, dy ->
            draggingBar = true
            barCenterX = shell.downCenterX + dx
            barCenterY = shell.downCenterY + dy
            applyBarCenter(shell, params)
        }
        shell.onDragEnd = {
            draggingBar = false
            dragFrameW = 0
            dragFrameH = 0
            if (rotatedDuringGesture) {
                rotatedDuringGesture = false
                requestSettle()
            }
        }
        shell.captureDownCenter = {
            shell.downCenterX = barCenterX
            shell.downCenterY = barCenterY
            val (sw, sh) = screenSize()
            dragFrameW = sw
            dragFrameH = sh
        }
    }

    /**
     * Intercepts MOVE past slop so clickable icons cannot eat the drag gesture
     * (ViewGroup OnTouchListener is too late — kids receive DOWN first).
     */
    private class DragShell(context: android.content.Context) : FrameLayout(context) {
        var onDrag: ((dx: Float, dy: Float) -> Unit)? = null
        var onDragEnd: (() -> Unit)? = null
        var prepareMove: ((rawX: Float, rawY: Float) -> Unit)? = null
        var captureDownCenter: (() -> Unit)? = null
        var downCenterX = 0f
        var downCenterY = 0f
        var lastRawX = 0f
        var lastRawY = 0f
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var dragging = false

        fun rebasePointer(rawX: Float, rawY: Float) {
            downRawX = rawX
            downRawY = rawY
            lastRawX = rawX
            lastRawY = rawY
        }

        init {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    lastRawX = ev.rawX
                    lastRawY = ev.rawY
                    dragging = false
                    captureDownCenter?.invoke()
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    lastRawX = ev.rawX
                    lastRawY = ev.rawY
                    if (!dragging) {
                        prepareMove?.invoke(ev.rawX, ev.rawY)
                        val dx = ev.rawX - downRawX
                        val dy = ev.rawY - downRawY
                        if (shouldStealDrag(dx, dy)) {
                            dragging = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            return true
                        }
                    }
                    return dragging
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val was = dragging
                    dragging = false
                    if (was) onDragEnd?.invoke()
                    return was
                }
            }
            return false
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // No child took it (hit padding) — still allow drag from here
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    lastRawX = ev.rawX
                    lastRawY = ev.rawY
                    dragging = false
                    captureDownCenter?.invoke()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    lastRawX = ev.rawX
                    lastRawY = ev.rawY
                    prepareMove?.invoke(ev.rawX, ev.rawY)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                    }
                    if (dragging) {
                        onDrag?.invoke(dx, dy)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val was = dragging
                    dragging = false
                    if (was) onDragEnd?.invoke()
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        /**
         * Let a scrollable bar consume a move it can still scroll. A perpendicular
         * move, or a move at the scroll edge, drags the bar instead.
         */
        private fun shouldStealDrag(dx: Float, dy: Float): Boolean {
            val child = getChildAt(0)
            val horizontal = child as? HorizontalScrollView
            val vertical = child as? ScrollView
            return BarGesture.shouldStealForDrag(
                dx, dy, slop,
                canScrollNegativeX = horizontal?.canScrollHorizontally(-1) == true,
                canScrollPositiveX = horizontal?.canScrollHorizontally(1) == true,
                canScrollNegativeY = vertical?.canScrollVertically(-1) == true,
                canScrollPositiveY = vertical?.canScrollVertically(1) == true
            )
        }
    }

    private class MarkerGesture(
        val view: View,
        val params: WindowManager.LayoutParams,
        val half: Float,
        var frameW: Int,
        var frameH: Int,
        var originX: Int,
        var originY: Int,
        var rawX: Float,
        var rawY: Float,
        var lastRawX: Float = rawX,
        var lastRawY: Float = rawY,
        var rebased: Boolean = false
    )

    /** Popup container that dismisses cleanly on Back key or outside tap. */
    private class PopupHost(
        context: android.content.Context,
        private val onDismiss: () -> Unit,
        private val onVolume: (KeyEvent) -> Boolean
    ) : FrameLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                onDismiss()
                return true
            }
            if (onVolume(event)) return true
            return super.dispatchKeyEvent(event)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                onDismiss()
                return true
            }
            return super.onTouchEvent(event)
        }
    }

    // ── Markers ────────────────────────────────────────────────

    private fun clearMarkers() {
        markers.values.forEach { try { windowManager.removeView(it.first) } catch (_: Exception) {} }
        markers.clear()
        draggingMarker = false
        markerGesture = null
    }

    private fun refreshMarkers() {
        // Prefer a validated offset from the control bar before placing
        // markers, so they are not laid out with (0,0) and later jumped.
        if (!offsetCalibrated) {
            if (!tryCalibrateFromBarNow()) {
                val bv = barView
                val bp = barParams
                if (bv != null && bp != null) {
                    calibrateFrom(bv, bp)
                }
            }
        }
        clearMarkers()
        val nodes = AppStore.orderedNodes()
        val slots = OverlayChrome.overlapSlots(
            nodes.map { it.x to it.y },
            dp(40).toFloat()
        )
        nodes.forEachIndexed { index, node -> addMarker(node, slots[index]) }
        refreshOffscreenDock()
    }

    private fun addMarker(node: TouchNode, overlapSlot: Int = 0) {
        val base = dp(48)
        val badgePx = dp(30)
        val (shiftX, shiftY) = OverlayChrome.badgeShift(overlapSlot, dp(28))
        val size = OverlayChrome.markerWindowPx(base, shiftX, shiftY, badgePx)
        val deleteMode = AppStore.deleteMode.value
        val locked = BarGesture.markerTouchLocked(ClickEngine.status.value.running)
        val label = when (node.kind) {
            NodeKind.DRAG_START -> "↑${node.order}"
            NodeKind.DRAG_END -> "↓${node.order}"
            else -> "${node.order}"
        }
        val discColor = if (deleteMode) Color.parseColor("#FFF1F0") else Color.parseColor("#F7F7F8")

        val wrap = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(size, size)
            alpha = MARKER_ALPHA
            contentDescription = label
            if (overlapSlot <= 0) {
                background = twoToneDisc(discColor)
                addView(TextView(this@OverlayService).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ).apply {
                        val inset = dp(6)
                        setMargins(inset, inset, inset, inset)
                    }
                    gravity = Gravity.CENTER
                    text = label
                    setTextColor(Color.parseColor("#FF3B30"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, OverlayChrome.markerLabelSp(label.length))
                    typeface = Typeface.DEFAULT_BOLD
                    includeFontPadding = false
                })
            } else {
                setBackgroundColor(Color.TRANSPARENT)
                val dot = dp(10)
                addView(View(this@OverlayService).apply {
                    background = twoToneDisc(discColor)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    layoutParams = FrameLayout.LayoutParams(dot, dot).apply {
                        leftMargin = (size - dot) / 2
                        topMargin = (size - dot) / 2
                    }
                })
                addView(TextView(this@OverlayService).apply {
                    layoutParams = FrameLayout.LayoutParams(badgePx, badgePx).apply {
                        leftMargin = size / 2 + shiftX - badgePx / 2
                        topMargin = size / 2 + shiftY - badgePx / 2
                    }
                    gravity = Gravity.CENTER
                    text = label
                    setTextColor(Color.parseColor("#FF3B30"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, OverlayChrome.markerLabelSp(label.length))
                    typeface = Typeface.DEFAULT_BOLD
                    includeFontPadding = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    background = twoToneDisc(discColor)
                })
            }
        }

        val half = size / 2f
        val (clickX, clickY) = OverlayChrome.storedClick(node.x, node.y)
        val params = baseLp(size, size).apply {
            val (px, py) = OverlayGeometry.paramsFromScreen(clickX, clickY, half, layoutOffset)
            x = px
            y = py
            if (locked) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }

        // Ensure child TextView cannot steal touches from wrap's listener path
        for (i in 0 until wrap.childCount) {
            wrap.getChildAt(i).apply {
                isClickable = false
                isFocusable = false
            }
        }
        wrap.isClickable = true
        wrap.isFocusable = false

        if (!locked) {
            val longMs = ViewConfiguration.getLongPressTimeout().toLong()
            val slop = ViewConfiguration.get(this).scaledTouchSlop
            val commitSlop = OverlayGeometry.markerCommitSlop(slop, resources.displayMetrics.density)
            var ix = 0
            var iy = 0
            var tx = 0f
            var ty = 0f
            var downLocX = 0
            var downLocY = 0
            var downLocUsable = false
            var followed = false
            var longFired = false
            val longRun = Runnable {
                longFired = true
                wrap.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                if (PointLock.longPressOpensPopup(AppStore.pointsLocked.value)) {
                    showNodePopup(node)
                }
            }
            // Use DragShell-style: handle on the wrap via listener after making it the touch target
            wrap.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        draggingMarker = true
                        val (fw, fh) = screenSize()
                        markerGesture = MarkerGesture(
                            view = wrap,
                            params = params,
                            half = half,
                            frameW = fw,
                            frameH = fh,
                            originX = params.x,
                            originY = params.y,
                            rawX = e.rawX,
                            rawY = e.rawY
                        )
                        ix = params.x; iy = params.y
                        tx = e.rawX; ty = e.rawY
                        followed = false
                        longFired = false
                        downLocUsable = false
                        // Capture the on-screen center now, before any
                        // updateViewLayout. A later getLocationOnScreen can
                        // still be (0,0) or one frame behind.
                        try {
                            if (wrap.windowToken != null && wrap.width > 0 && wrap.height > 0) {
                                val loc = IntArray(2)
                                wrap.getLocationOnScreen(loc)
                                if (OverlayGeometry.isUsableLocationOnScreen(
                                        loc[0], loc[1], params.x, params.y, wrap.width, wrap.height
                                    )
                                ) {
                                    downLocX = loc[0]
                                    downLocY = loc[1]
                                    downLocUsable = true
                                }
                            }
                        } catch (_: Exception) {
                        }
                        mainHandler.postDelayed(longRun, longMs)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        markerGesture?.let {
                            it.lastRawX = e.rawX
                            it.lastRawY = e.rawY
                        }
                        rebaseMarkerGesture(e.rawX, e.rawY)
                        val g = markerGesture
                        val dx = e.rawX - (g?.rawX ?: tx)
                        val dy = e.rawY - (g?.rawY ?: ty)
                        if (OverlayGeometry.exceededSlop(dx, dy, slop) || g?.rebased == true) {
                            if (!followed) mainHandler.removeCallbacks(longRun)
                            followed = true
                            if (PointLock.dragUpdatesCoordinate(AppStore.pointsLocked.value)) {
                                params.x = (g?.originX ?: ix) + dx.toInt()
                                params.y = (g?.originY ?: iy) + dy.toInt()
                                try { windowManager.updateViewLayout(wrap, params) } catch (_: Exception) {}
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        mainHandler.removeCallbacks(longRun)
                        val g = markerGesture
                        val dx = e.rawX - (g?.rawX ?: tx)
                        val dy = e.rawY - (g?.rawY ?: ty)
                        val shouldCommit = OverlayGeometry.exceededSlop(dx, dy, commitSlop) || g?.rebased == true
                        val liveNode = AppStore.nodes.value.find { it.id == node.id } ?: node
                        if (shouldCommit && PointLock.dragUpdatesCoordinate(AppStore.pointsLocked.value)) {
                            // Prefer DOWN screen position + finger delta, not
                            // params + a possibly stale layoutOffset, and not
                            // a getLocationOnScreen taken after updateViewLayout.
                            // After a mid-gesture rotation the origin is the rebased point.
                            val start = if (g != null && g.rebased) {
                                OverlayGeometry.screenFromParams(g.originX, g.originY, half, layoutOffset)
                            } else if (downLocUsable) {
                                OverlayGeometry.screenFromLocation(downLocX, downLocY, half)
                            } else {
                                liveNode.x to liveNode.y
                            }
                            val saved = if (g != null && g.rebased) {
                                start.first + dx to start.second + dy
                            } else if (downLocUsable) {
                                OverlayGeometry.committedScreenCenter(downLocX, downLocY, half, dx, dy)
                            } else {
                                start.first + dx to start.second + dy
                            }
                            val (sw, sh) = screenSize()
                            val rebasedOnScreen = g != null && g.rebased &&
                                saved.first.isFinite() && saved.second.isFinite() &&
                                ScreenSize(sw, sh).containsPoint(saved.first, saved.second)
                            val accept = rebasedOnScreen || OverlayGeometry.isPlausibleMarkerCommit(
                                saved.first, saved.second,
                                start.first, start.second,
                                liveNode.x, liveNode.y, sw, sh
                            )
                            if (accept) {
                                val (nx, ny) = PointLock.coordinateAfterDrag(
                                    AppStore.pointsLocked.value,
                                    liveNode.x, liveNode.y,
                                    saved.first, saved.second
                                )
                                if (nx != liveNode.x || ny != liveNode.y) {
                                    AppStore.moveNode(liveNode.id, nx, ny)
                                }
                            } else if ((g == null || !g.rebased) && (params.x != ix || params.y != iy)) {
                                params.x = ix
                                params.y = iy
                                try { windowManager.updateViewLayout(wrap, params) } catch (_: Exception) {}
                            }
                        } else if (params.x != ix || params.y != iy) {
                            // Sloppy tap: snap back, do not change stored x/y.
                            params.x = ix
                            params.y = iy
                            try { windowManager.updateViewLayout(wrap, params) } catch (_: Exception) {}
                        }
                        draggingMarker = false
                        markerGesture = null
                        finishMarkerGesture()
                        // Do not calibrateFrom + refreshMarkers on finger-up:
                        // a first-offset calibration here is what still
                        // jumped ↑N after 3.0.10.
                        // Tap: delete-mode only. A short tap must not relocate the point.
                        if (!shouldCommit && !longFired && AppStore.deleteMode.value) {
                            AppStore.removeNodeOrGroup(liveNode.id)
                            rebuildBar()
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(longRun)
                        if (params.x != ix || params.y != iy) {
                            params.x = ix
                            params.y = iy
                            try { windowManager.updateViewLayout(wrap, params) } catch (_: Exception) {}
                        }
                        draggingMarker = false
                        markerGesture = null
                        finishMarkerGesture()
                        true
                    }
                    else -> false
                }
            }
        }

        try {
            if (!safeAddView(wrap, params)) return
            markers[node.id] = wrap to params
            // Do not calibrate from a newly added marker: the first
            // getLocationOnScreen is often (0,0) and a refresh would jump
            // every point. The control bar is the source of truth.
            if (!offsetCalibrated) {
                val bv = barView
                val bp = barParams
                if (bv != null && bp != null) {
                    calibrateFrom(bv, bp)
                }
            }
        } catch (_: Exception) {
        }
    }

    // ── Popups ─────────────────────────────────────────────────

    private fun dismissPopup() {
        popupView?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it, null)
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        popupView = null
        panelContentHeight = 0
        panelImeInset = 0
        panelFieldFocused = false
        popupVolumeCaptured = false
    }

    private fun showPanel(title: String, build: LinearLayout.() -> Unit) {
        dismissPopup()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#F2F2F7"))
                setStroke(dp(1), Color.parseColor("#D1D1D6"))
            }
        }
        card.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#1D1D1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(10))
        })
        card.build()
        card.addView(TextView(this).apply {
            text = s(R.string.action_close)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#6E6E73"))
            minHeight = touchPx()
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { dismissPopup() }
        })
        val frame = currentPanelFrame()
        card.measure(
            View.MeasureSpec.makeMeasureSpec(frame.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        panelContentHeight = card.measuredHeight.coerceAtLeast(1)
        val windowHeight = panelContentHeight.coerceAtMost(frame.maxHeight).coerceAtLeast(1)
        val scroller = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val host = PopupHost(this, { dismissPopup() }, ::dispatchPopupVolume).apply {
            addView(
                scroller,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        val lp = baseLp(frame.width, windowHeight, focusable = true, watchOutside = true).apply {
            x = frame.x
            y = frame.topFor(windowHeight)
        }
        try {
            if (!safeAddView(host, lp)) {
                toast(s(R.string.toast_popup_fail, title))
                return
            }
            popupView = host
            ViewCompat.setOnApplyWindowInsetsListener(host) { view, insets ->
                val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
                if (ime != panelImeInset) {
                    panelImeInset = ime
                    view.post { placePanel() }
                }
                insets
            }
            host.post { ViewCompat.requestApplyInsets(host) }
        } catch (_: Exception) {
            toast(s(R.string.toast_popup_fail, title))
        }
    }

    private fun touchPx(): Int = AdaptLayout.touchMinPx(resources.displayMetrics.density)

    private fun effectiveIme(): Int {
        if (panelImeInset > 0) return panelImeInset
        if (!panelFieldFocused) return 0
        val (_, sh) = screenSize()
        return AdaptLayout.keyboardReservePx(sh, resources.displayMetrics.density)
    }

    private fun currentPanelFrame(): AdaptLayout.PanelFrame {
        val (sw, sh) = screenSize()
        val cutout = ScreenMetrics.cutoutInsets(this)
        return AdaptLayout.overlayPanel(
            screenW = sw,
            screenH = sh,
            density = resources.displayMetrics.density,
            safeLeft = cutout.left,
            safeTop = cutout.top,
            safeRight = cutout.right,
            safeBottom = cutout.bottom,
            imeBottom = effectiveIme()
        )
    }

    /** Move the open panel so the focused field stays above the keyboard. */
    private fun placePanel() {
        val host = popupView ?: return
        val frame = currentPanelFrame()
        val h = panelContentHeight.coerceAtMost(frame.maxHeight).coerceAtLeast(1)
        val top = frame.topFor(h)
        val lp = host.layoutParams as? WindowManager.LayoutParams ?: return
        if (lp.x == frame.x && lp.y == top && lp.width == frame.width && lp.height == h) return
        lp.x = frame.x
        lp.y = top
        lp.width = frame.width
        lp.height = h
        try {
            windowManager.updateViewLayout(host, lp)
        } catch (_: Exception) {
        }
    }

    private fun EditText.trackPanelIme() {
        setOnFocusChangeListener { v, hasFocus ->
            panelFieldFocused = hasFocus
            v.post { placePanel() }
        }
    }

    /**
     * Sits with the run-timing fields (cycle count, stop-after). The switch
     * persists immediately and defaults off. It is not part of a scheme.
     */
    private fun volumeDownStopRow(): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line.addView(TextView(this).apply {
            text = s(R.string.volume_stop_label)
            setTextColor(Color.parseColor("#1D1D1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        line.addView(Switch(this).apply {
            isChecked = AppStore.volumeDownStop.value
            setOnCheckedChangeListener { _, checked ->
                AppStore.setVolumeDownStop(checked)
            }
        })
        wrap.addView(line)
        wrap.addView(TextView(this).apply {
            text = s(R.string.volume_stop_hint)
            setTextColor(Color.parseColor("#6E6E73"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(2), 0, 0)
        })
        return wrap
    }

    /** Volume-down while a popup has focus. Same policy as the accessibility hook. */
    private fun dispatchPopupVolume(event: KeyEvent): Boolean {
        val st = ClickEngine.status.value
        return EmergencyStop.dispatchVolumeDown(
            optionEnabled = AppStore.volumeDownStop.value,
            running = st.running,
            recording = st.recording,
            action = event.action,
            keyCode = event.keyCode,
            pressCaptured = popupVolumeCaptured,
            repeatCount = event.repeatCount,
            setCaptured = { popupVolumeCaptured = it },
            stopPlayback = { ClickEngine.stop() },
            stopRecording = { ClickEngine.stopRecording() }
        )
    }

    private fun fieldRow(label: String, value: String): Pair<LinearLayout, EditText> {
        val frame = currentPanelFrame()
        val inner = (frame.width - dp(32)).coerceAtLeast(1)
        return panelFieldRow(
            context = this,
            label = label,
            value = value,
            innerWidthPx = inner,
            density = resources.displayMetrics.density,
            touchPx = touchPx(),
            onEdit = { it.trackPanelIme() }
        )
    }

    private fun showNodePopup(node: TouchNode) {
        val live = AppStore.nodes.value.find { it.id == node.id } ?: node
        val ordered = AppStore.orderedNodes()
        val isLast = PlaybackPlan.isCycleGapMarker(ordered, live.id)
        val shownGap = PlaybackPlan.gapForNode(ordered, live.id)
        val intervalLabel = if (isLast) {
            s(R.string.node_interval_cycle)
        } else {
            s(R.string.node_interval)
        }
        showPanel(s(R.string.node_popup_title, live.order)) {
            val coords = nodePopupCoords(live.x, live.y)
            addView(TextView(this@OverlayService).apply {
                text = if (coords.outside) {
                    s(
                        R.string.node_popup_coords_outside,
                        NodePopupCoords.formatCoord(coords.x),
                        NodePopupCoords.formatCoord(coords.y)
                    )
                } else {
                    s(
                        R.string.node_popup_coords,
                        NodePopupCoords.formatCoord(coords.x),
                        NodePopupCoords.formatCoord(coords.y)
                    )
                }
                setTextColor(
                    if (coords.outside) Color.parseColor("#FF3B30")
                    else Color.parseColor("#1D1D1F")
                )
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, 0, 0, dp(8))
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.node_rhythm_hint)
                setTextColor(Color.parseColor("#6E6E73"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, 0, 0, dp(6))
            })
            val (rX, etX) = fieldRow(s(R.string.node_x), PointCoordinates.formatStored(live.x))
            etX.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            addView(rX)
            val (rY, etY) = fieldRow(s(R.string.node_y), PointCoordinates.formatStored(live.y))
            etY.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            addView(rY)
            addView(nudgePad(live.id))
            val (r1, etInterval) = fieldRow(intervalLabel, shownGap.toString())
            addView(r1)
            val (rTap, etTap) = fieldRow(s(R.string.node_tap_duration), live.tapDurationMs.toString())
            if (live.kind == NodeKind.CLICK) addView(rTap)
            val (r2, etClicks) = fieldRow(s(R.string.node_click_count), live.clickCount.toString())
            if (live.kind == NodeKind.CLICK) addView(r2)
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.apply)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.DEFAULT_BOLD
                minHeight = touchPx()
                setPadding(dp(8), dp(12), dp(8), dp(8))
                setOnClickListener {
                    val xRaw = etX.text.toString()
                    val yRaw = etY.text.toString()
                    val xPrefill = PointCoordinates.formatStored(live.x)
                    val yPrefill = PointCoordinates.formatStored(live.y)
                    val x = if (xRaw.trim() == xPrefill) {
                        live.x
                    } else {
                        PointCoordinates.parseTypedInteger(xRaw)?.toFloat()
                    }
                    val y = if (yRaw.trim() == yPrefill) {
                        live.y
                    } else {
                        PointCoordinates.parseTypedInteger(yRaw)?.toFloat()
                    }
                    if (x == null || y == null) {
                        toast(s(R.string.toast_invalid_coordinate))
                        return@setOnClickListener
                    }
                    val edit = FormParse.parseNode(
                        intervalRaw = etInterval.text.toString(),
                        tapRaw = if (live.kind == NodeKind.CLICK) etTap.text.toString() else null,
                        clicksRaw = if (live.kind == NodeKind.CLICK) etClicks.text.toString() else null,
                        previousTap = live.tapDurationMs,
                        previousClicks = live.clickCount
                    )
                    if (edit == null) {
                        toast(s(R.string.toast_invalid_number))
                        return@setOnClickListener
                    }
                    if (x != live.x || y != live.y) {
                        AppStore.moveNode(live.id, x, y)
                    }
                    AppStore.setNodeTiming(live.id, edit.intervalMs, edit.tapDurationMs, edit.clickCount)
                    dismissPopup()
                    toast(s(R.string.toast_node_updated, live.order))
                }
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_move_up)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(12), 0, 0)
                setOnClickListener {
                    val runActive = ClickEngine.status.value.running
                    if (runActive) return@setOnClickListener
                    AppStore.moveNodeUp(live.id, runActive = runActive)
                    val updated = AppStore.nodes.value.find { it.id == live.id } ?: return@setOnClickListener
                    showNodePopup(updated)
                }
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_move_down)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(12), 0, 0)
                setOnClickListener {
                    val runActive = ClickEngine.status.value.running
                    if (runActive) return@setOnClickListener
                    AppStore.moveNodeDown(live.id, runActive = runActive)
                    val updated = AppStore.nodes.value.find { it.id == live.id } ?: return@setOnClickListener
                    showNodePopup(updated)
                }
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_pull_on_screen)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(12), 0, 0)
                setOnClickListener {
                    val liveNow = AppStore.nodes.value.find { it.id == live.id } ?: live
                    val frame = ScreenMetrics.frameForPointPull(this@OverlayService)
                    val pulled = OverlayGeometry.nearestInsidePixel(liveNow.x, liveNow.y, frame)
                    if (pulled.first != liveNow.x || pulled.second != liveNow.y) {
                        AppStore.moveNode(liveNow.id, pulled.first, pulled.second)
                        refreshMarkers()
                        dismissPopup()
                    }
                }
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_duplicate_node)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(12), 0, 0)
                setOnClickListener {
                    val (fw, fh) = ScreenMetrics.frameForDuplicate(this@OverlayService)
                    AppStore.duplicateNode(live.id, fw, fh)
                    dismissPopup()
                }
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_delete_node)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#FF3B30"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                minHeight = touchPx()
                setPadding(dp(8), dp(12), dp(8), dp(8))
                setOnClickListener {
                    AppStore.removeNodeOrGroup(live.id)
                    dismissPopup()
                    rebuildBar()
                }
            })
        }
    }

    /** Four 1px nudge controls for the long-pressed point. Popup stays open. */
    private fun nudgePad(nodeId: String): LinearLayout {
        val pad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(4))
        }
        pad.addView(TextView(this).apply {
            text = s(R.string.nudge_hint)
            setTextColor(Color.parseColor("#6E6E73"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
        })
        pad.addView(nudgeButton(R.string.nudge_up, R.string.nudge_up_desc) {
            nudgeNode(nodeId, 0f, -PointNudge.STEP_PX)
        })
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        mid.addView(nudgeButton(R.string.nudge_left, R.string.nudge_left_desc) {
            nudgeNode(nodeId, -PointNudge.STEP_PX, 0f)
        })
        mid.addView(nudgeButton(R.string.nudge_right, R.string.nudge_right_desc) {
            nudgeNode(nodeId, PointNudge.STEP_PX, 0f)
        })
        pad.addView(mid)
        pad.addView(nudgeButton(R.string.nudge_down, R.string.nudge_down_desc) {
            nudgeNode(nodeId, 0f, PointNudge.STEP_PX)
        })
        return pad
    }

    private fun nudgeButton(labelRes: Int, descRes: Int, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = s(labelRes)
            contentDescription = s(descRes)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#1D1D1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(8), dp(16), dp(8))
            minWidth = dp(56)
            minHeight = touchPx()
            setOnClickListener { onClick() }
        }
    }

    /**
     * Move only [nodeId] by 1px. Other points stay put. At the screen-frame
     * edge that direction does nothing. Marker refresh follows [AppStore.nodes].
     * Frame comes from #4 [ScreenMetrics.realSize].
     */
    private fun nudgeNode(nodeId: String, dx: Float, dy: Float) {
        val live = AppStore.nodes.value.find { it.id == nodeId } ?: return
        val (sw, sh) = screenSize()
        val moved = PointNudge.applyTo(
            AppStore.nodes.value.map { PointNudge.NamedPoint(it.id, it.x, it.y) },
            nodeId,
            dx,
            dy,
            sw,
            sh
        )
        val next = moved.find { it.id == nodeId } ?: return
        if (next.x == live.x && next.y == live.y) return
        AppStore.moveNode(nodeId, next.x, next.y)
    }

    private fun showParamsPopup() {
        val p = AppStore.params.value
        showPanel(s(R.string.params_title)) {
            val (r1, etCycles) = fieldRow(
                s(R.string.params_cycles),
                if (p.cycleCount <= 0) "" else p.cycleCount.toString()
            )
            addView(r1)
            val (r2, etStop) = fieldRow(s(R.string.params_stop_after), p.stopAfterMs.toString())
            addView(r2)
            addView(volumeDownStopRow())
            val (r3, etTap) = fieldRow(s(R.string.params_global_tap), p.tapDurationMs.toString())
            addView(r3)
            val (r4, etSwipe) = fieldRow(s(R.string.params_swipe_duration), p.swipeDurationMs.toString())
            addView(r4)
            var countdown = StartCountdown.normalize(p.startCountdownSec)
            fun countdownText(sec: Int) = if (sec <= 0) {
                s(R.string.params_countdown_immediate_row)
            } else {
                s(R.string.params_countdown_row, sec)
            }
            val countdownTv = TextView(this@OverlayService).apply {
                text = countdownText(countdown)
                setTextColor(Color.parseColor("#1D1D1F"))
                setPadding(0, dp(10), 0, dp(6))
                setOnClickListener {
                    countdown = StartCountdown.next(countdown)
                    text = countdownText(countdown)
                }
            }
            addView(countdownTv)
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.params_speed_hint)
                setTextColor(Color.parseColor("#6E6E73"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, dp(4), 0, dp(8))
            })
            var jitter = p.jitter
            val jitterTv = TextView(this@OverlayService).apply {
                text = if (jitter) s(R.string.jitter_on) else s(R.string.jitter_off)
                setTextColor(Color.parseColor("#1D1D1F"))
                minHeight = touchPx()
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    jitter = !jitter
                    text = if (jitter) s(R.string.jitter_on) else s(R.string.jitter_off)
                }
            }
            addView(jitterTv)
            fun applyParamsFromFields() {
                val cycles = etCycles.text.toString().let { raw ->
                    if (raw.isBlank()) -1
                    else (raw.toIntOrNull() ?: p.cycleCount).let { if (it <= 0) -1 else it }
                }
                val stop = etStop.text.toString().toLongOrNull()?.coerceAtLeast(0) ?: p.stopAfterMs
                val tap = etTap.text.toString().toLongOrNull()?.coerceAtLeast(1) ?: p.tapDurationMs
                val swipe = etSwipe.text.toString().toLongOrNull()?.coerceIn(1L, 60_000L)
                    ?: p.swipeDurationMs
                AppStore.setParams(
                    p.copy(
                        cycleCount = cycles,
                        stopAfterMs = stop,
                        jitter = jitter,
                        tapDurationMs = tap,
                        swipeDurationMs = swipe
                    )
                )
            }
            val target = AppStore.targetApp.value
            val targetLabel = target?.label?.ifBlank { target.packageName }
                ?: s(R.string.params_target_none)
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.params_target_app)
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(8), 0, 0)
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.params_target_hint)
                setTextColor(Color.parseColor("#6E6E73"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, dp(2), 0, dp(4))
            })
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.params_target_current, targetLabel)
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(4), 0, dp(4))
                setOnClickListener {
                    applyParamsFromFields()
                    showTargetAppPicker()
                }
            })
            if (target != null) {
                addView(TextView(this@OverlayService).apply {
                    text = s(R.string.params_target_clear)
                    setTextColor(Color.parseColor("#FF3B30"))
                    setPadding(0, dp(4), 0, dp(8))
                    setOnClickListener {
                        AppStore.setTargetApp(null)
                        applyParamsFromFields()
                        showParamsPopup()
                    }
                })
            }
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.apply)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                minHeight = touchPx()
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener {
                    when (
                        val parsed = FormParse.parseParams(
                            cyclesRaw = etCycles.text.toString(),
                            stopRaw = etStop.text.toString(),
                            tapRaw = etTap.text.toString(),
                            swipeRaw = etSwipe.text.toString(),
                            jitter = jitter,
                            previous = p.copy(startCountdownSec = countdown)
                        )
                    ) {
                        is FormParse.ParamsResult.Ok -> {
                            AppStore.setParams(parsed.params)
                            dismissPopup()
                            toast(s(R.string.toast_params_applied, parsed.params.tapDurationMs))
                        }
                        FormParse.ParamsResult.Invalid -> toast(s(R.string.toast_invalid_number))
                    }
                }
            })
        }
    }

    private fun showTargetAppPicker() {
        val apps = LaunchableApps.list(this)
        val selected = AppStore.targetApp.value?.packageName
        showPanel(s(R.string.params_target_pick)) {
            addView(targetChoice(s(R.string.params_target_none), null, selected == null) {
                AppStore.setTargetApp(null)
                dismissPopup()
                showParamsPopup()
            })
            if (apps.isEmpty()) {
                addView(TextView(this@OverlayService).apply {
                    text = s(R.string.params_target_empty)
                    setTextColor(Color.parseColor("#6E6E73"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(8), 0, 0)
                })
            }
            apps.forEach { app ->
                addView(targetChoice(app.label, app.packageName, app.packageName == selected) {
                    AppStore.setTargetApp(TargetApp(app.packageName, app.label))
                    dismissPopup()
                    showParamsPopup()
                })
            }
        }
    }

    private fun targetChoice(
        label: String,
        packageName: String?,
        selected: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { onClick() }
            addView(TextView(this@OverlayService).apply {
                text = if (selected) "✓  $label" else label
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                if (selected) typeface = Typeface.DEFAULT_BOLD
            })
            if (!packageName.isNullOrBlank()) {
                addView(TextView(this@OverlayService).apply {
                    text = packageName
                    setTextColor(Color.parseColor("#8E8E93"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                })
            }
        }
    }

    private fun showSaveScheme() {
        showPanel(s(R.string.save_scheme_title)) {
            val et = EditText(this@OverlayService).apply {
                hint = s(R.string.scheme_name_hint)
                setText(AppStore.sessionType.value.label())
                setTextColor(Color.parseColor("#1D1D1F"))
                setHintTextColor(Color.parseColor("#8E8E93"))
                setBackgroundColor(Color.parseColor("#E5E5EA"))
                minimumHeight = touchPx()
                minWidth = 0
                setPadding(dp(12), dp(10), dp(12), dp(10))
                trackPanelIme()
            }
            addView(et)
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_save)
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#1D1D1F"))
                minHeight = touchPx()
                setPadding(dp(8), dp(12), dp(8), dp(8))
                setOnClickListener {
                    val name = et.text.toString().trim()
                    when (AppStore.saveScheme(name)) {
                        AppStore.SaveSchemeResult.SAVED -> {
                            dismissPopup(); toast(s(R.string.toast_saved, name))
                        }
                        AppStore.SaveSchemeResult.NOT_WRITTEN -> toast(s(R.string.toast_save_not_written))
                        AppStore.SaveSchemeResult.REJECTED -> toast(s(R.string.toast_save_fail))
                    }
                }
            })
        }
    }

    private fun showUseScheme() {
        val names = AppStore.schemes.value.keys.sorted()
        if (names.isEmpty()) {
            toast(s(R.string.toast_no_schemes)); return
        }
        showPanel(s(R.string.use_scheme_title)) {
            names.forEach { name ->
                val scheme = AppStore.schemes.value[name] ?: return@forEach
                val row = LinearLayout(this@OverlayService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                row.addView(TextView(this@OverlayService).apply {
                    val base = s(
                        R.string.scheme_item,
                        name,
                        scheme.type.label(),
                        scheme.nodes.size
                    )
                    text = if (scheme.note.isBlank()) base else base + "\n" + scheme.note
                    maxLines = 3
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(Color.parseColor("#1D1D1F"))
                    setPadding(0, dp(8), dp(8), dp(8))
                    minHeight = touchPx()
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        if (ClickEngine.status.value.running) ClickEngine.stop()
                        if (ClickEngine.status.value.recording) ClickEngine.stopRecording()
                        AppStore.useScheme(name)
                        dismissPopup()
                        rebuildBar()
                        toast(s(R.string.toast_loaded, name))
                    }
                })
                row.addView(TextView(this@OverlayService).apply {
                    text = "×"
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#FF3B30"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    typeface = Typeface.DEFAULT_BOLD
                    minWidth = touchPx()
                    minHeight = touchPx()
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    setOnClickListener {
                        AppStore.deleteScheme(name)
                        toast(s(R.string.toast_scheme_deleted, name))
                        if (AppStore.schemes.value.isEmpty()) dismissPopup()
                        else showUseScheme()
                    }
                })
                addView(row)
            }
        }
    }

    private fun toastEngineError() {
        val err = ClickEngine.status.value.lastError
        if (err.isNotBlank() && err != lastToastedError) {
            lastToastedError = err
            toast(err)
        }
        if (err.isBlank()) lastToastedError = ""
    }

    /** One toast on the existing overlay toast when a run ends. */
    private fun toastRunStopSummary() {
        val st = ClickEngine.status.value
        if (lastEngineRunning && !st.running) {
            val summary = st.message
            if (summary.isNotBlank() && summary != lastToastedStopSummary) {
                lastToastedStopSummary = summary
                toast(summary)
            }
        }
        if (st.running) lastToastedStopSummary = ""
        lastEngineRunning = st.running
    }

    private fun finishMarkerGesture() {
        if (rotatedDuringGesture) {
            rotatedDuringGesture = false
            requestSettle()
        } else {
            refreshOffscreenDock()
        }
    }

    private fun edgeArrow(edge: OffscreenEdge): String = when (edge) {
        OffscreenEdge.LEFT -> "←"
        OffscreenEdge.TOP -> "↑"
        OffscreenEdge.RIGHT -> "→"
        OffscreenEdge.BOTTOM -> "↓"
    }

    private fun edgeName(edge: OffscreenEdge): String = s(
        when (edge) {
            OffscreenEdge.LEFT -> R.string.edge_left
            OffscreenEdge.TOP -> R.string.edge_top
            OffscreenEdge.RIGHT -> R.string.edge_right
            OffscreenEdge.BOTTOM -> R.string.edge_bottom
        }
    )

    private fun kindName(kind: NodeKind): String = s(
        when (kind) {
            NodeKind.CLICK -> R.string.kind_click
            NodeKind.DRAG_START -> R.string.kind_drag_start
            NodeKind.DRAG_END -> R.string.kind_drag_end
        }
    )

    private fun refreshOffscreenDock() {
        if (draggingMarker) return
        val (sw, sh) = screenSize()
        val nodes = AppStore.orderedNodes()
        val marks = OverlayGeometry.marksOutside(
            nodes.map { PointRef(it.id, it.order, it.x, it.y) },
            ScreenSize(sw, sh)
        )
        if (marks.isEmpty() || sw <= 1 || sh <= 1) {
            removeDock()
            lastOffscreenToastCount = 0
            return
        }
        val edges = OverlayGeometry.edgesCrossed(marks)
        val keep = edges.toSet()
        docks.keys.filter { it !in keep }.toList().forEach { edge ->
            docks.remove(edge)?.let { pair ->
                try { windowManager.removeView(pair.first) } catch (_: Exception) {}
            }
        }
        val cut = ScreenMetrics.cutoutInsets(this)
        for (edge in edges) {
            val count = marks.count { it.edge == edge }
            val label = s(R.string.dock_offscreen, edgeArrow(edge), count)
            val existing = docks[edge]
            val tv: TextView
            val lp: WindowManager.LayoutParams
            if (existing == null) {
                tv = TextView(this).apply {
                    setTextColor(Color.parseColor("#1D1D1F"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(Color.parseColor("#F2F2F7"))
                        setStroke(dp(2), Color.parseColor("#1D1D1F"))
                    }
                    setOnClickListener { showOffscreenPanel() }
                }
                lp = baseLp(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT
                )
                val guessW = dp(148)
                val guessH = dp(36)
                val (x, y) = OverlayGeometry.dockTopLeft(edge, sw, sh, guessW, guessH, cut, dp(12))
                lp.x = x - layoutOffset.x
                lp.y = y - layoutOffset.y
                if (!safeAddView(tv, lp)) continue
                docks[edge] = tv to lp
            } else {
                tv = existing.first
                lp = existing.second
            }
            tv.text = label
            tv.post {
                if (tv.width <= 0 || tv.height <= 0) return@post
                val (x, y) = OverlayGeometry.dockTopLeft(
                    edge, sw, sh, tv.width, tv.height, cut, dp(12)
                )
                lp.x = x - layoutOffset.x
                lp.y = y - layoutOffset.y
                try { windowManager.updateViewLayout(tv, lp) } catch (_: Exception) {}
            }
        }
        if (lastOffscreenToastCount != marks.size) {
            lastOffscreenToastCount = marks.size
            Toast.makeText(this, s(R.string.toast_points_offscreen, marks.size), Toast.LENGTH_LONG).show()
        }
    }

    private fun removeDock() {
        docks.values.forEach { pair ->
            try { windowManager.removeView(pair.first) } catch (_: Exception) {}
        }
        docks.clear()
    }

    private fun showOffscreenPanel() {
        val (sw, sh) = screenSize()
        val nodes = AppStore.orderedNodes()
        val marks = OverlayGeometry.marksOutside(
            nodes.map { PointRef(it.id, it.order, it.x, it.y) },
            ScreenSize(sw, sh)
        )
        if (marks.isEmpty()) {
            removeDock()
            return
        }
        val source = AppStore.reflowSource(sw, sh)
        showPanel(s(R.string.radar_off_title, marks.size)) {
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.radar_off_body)
                setTextColor(Color.parseColor("#6E6E73"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, 0, 0, dp(8))
            })
            if (source != null) {
                addView(TextView(this@OverlayService).apply {
                    text = s(R.string.reflow_hint)
                    setTextColor(Color.parseColor("#6E6E73"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, 0, 0, dp(6))
                })
                addView(TextView(this@OverlayService).apply {
                    text = s(R.string.action_reflow)
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#1D1D1F"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(0, dp(8), 0, dp(8))
                    setOnClickListener {
                        val ok = AppStore.reflowPointsTo(sw, sh)
                        dismissPopup()
                        toast(s(if (ok) R.string.toast_reflowed else R.string.toast_reflow_skip))
                    }
                })
            } else {
                addView(TextView(this@OverlayService).apply {
                    text = s(R.string.reflow_unavailable)
                    setTextColor(Color.parseColor("#6E6E73"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, 0, 0, dp(6))
                })
            }
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_pull_all)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(8), 0, dp(10))
                setOnClickListener {
                    val n = AppStore.pullAllOnto(sw, sh)
                    dismissPopup()
                    toast(s(R.string.toast_pulled, n))
                }
            })
            marks.forEach { mark ->
                val node = nodes.find { it.id == mark.id }
                val row = LinearLayout(this@OverlayService).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
                row.addView(TextView(this@OverlayService).apply {
                    text = s(R.string.radar_point_line, mark.order, kindName(node?.kind ?: NodeKind.CLICK))
                    setTextColor(Color.parseColor("#1D1D1F"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                })
                row.addView(TextView(this@OverlayService).apply {
                    text = s(R.string.radar_point_xy, mark.x.toInt(), mark.y.toInt()) +
                        " · " + s(R.string.radar_point_off, edgeName(mark.edge), mark.overflowPx)
                    setTextColor(Color.parseColor("#6E6E73"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, dp(2), 0, 0)
                })
                row.addView(TextView(this@OverlayService).apply {
                    text = s(R.string.action_pull_one)
                    setTextColor(Color.parseColor("#1D1D1F"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(0, dp(4), 0, 0)
                    setOnClickListener {
                        val moved = AppStore.pullNodeOnto(mark.id, sw, sh)
                        dismissPopup()
                        toast(s(R.string.toast_pulled, if (moved) 1 else 0))
                    }
                })
                addView(row)
            }
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    /** A running script must not gain new injection targets until it is stopped. */
    private fun allowPointEdit(): Boolean {
        if (!ClickEngine.status.value.running) return true
        toast(s(R.string.err_stop_running))
        return false
    }

    private fun watchScreen() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            ClickEngine.setScreenInteractive(pm.isInteractive)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    when (intent?.action) {
                        Intent.ACTION_SCREEN_OFF -> ClickEngine.setScreenInteractive(false)
                        Intent.ACTION_SCREEN_ON -> ClickEngine.setScreenInteractive(true)
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
        } catch (_: Exception) {
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the floating bar & service alive when the user swipes the app from Recents.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        destroyed = true
        barActive = false
        barGeneration++
        if (activeInstance === this) activeInstance = null
        screenReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Throwable) {
            }
        }
        screenReceiver = null
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (_: Throwable) {
        }
        displayManager = null
        observeJob?.cancel()
        scope?.cancel()
        dismissPopup()
        removeDock()
        removeBar()
        clearMarkers()
        mainHandler.removeCallbacksAndMessages(null)
        _running.value = false
        super.onDestroy()
    }
}
