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
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ServiceCompat
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.data.SessionStartPolicy
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.engine.FormParse
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.PlaybackPlan
import com.wusui.androidautoclick.engine.RunShutdown
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode
import com.wusui.androidautoclick.i18n.LocaleHelper
import com.wusui.androidautoclick.overlay.BarGesture
import com.wusui.androidautoclick.overlay.LayoutOffset
import com.wusui.androidautoclick.overlay.OverlayGeometry
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.ui.FlatIconView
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

        const val ACTION_SHOW = "show"
        const val ACTION_HIDE = "hide"
        /** Stop playback and the foreground service, and keep the saved points. */
        const val ACTION_RELEASE = "release"
        const val EXTRA_TYPE = "session_type"
        private const val MARKER_ALPHA = 0.75f
    }

    private lateinit var windowManager: WindowManager
    private var barView: View? = null
    private var barParams: WindowManager.LayoutParams? = null
    /** Visual center of the control bar (screen coords). */
    private var barCenterX = 0f
    private var barCenterY = 0f
    private var barCenterInited = false
    private var expanded = true
    private var barAnimating = false
    private val markers = mutableMapOf<String, Pair<View, WindowManager.LayoutParams>>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var layoutOffset = LayoutOffset()
    private var offsetCalibrated = false
    private var draggingMarker = false
    private var markersDirty = true
    private var popupView: View? = null
    private var scope: CoroutineScope? = null
    private var observeJob: Job? = null
    private var lastScreenW = 0
    private var lastScreenH = 0
    private var lastDensityDpi = 0
    private var lastRotation = -1
    private var lastToastedError = ""
    private var displayManager: DisplayManager? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var releasing = false
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            mainHandler.post { handleDisplayChanged() }
        }
    }

    private val pulse = object : Runnable {
        override fun run() {
            if (RunShutdown.overlayPermission(
                    android.provider.Settings.canDrawOverlays(this@OverlayService)
                ).stopOverlay
            ) {
                releaseKeepSession()
                return
            }
            updatePlayGlyph()
            if (markersDirty && !draggingMarker) {
                markersDirty = false
                refreshMarkers()
            }
            mainHandler.postDelayed(this, 400)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        _running.value = true
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        rememberScreen()
        displayManager?.registerDisplayListener(displayListener, mainHandler)
        watchScreen()
        startFg()
        // Only refresh markers when nodes, deleteMode, or running-lock state actually change —
        // NOT on every ClickEngine totalActions/currentOrder tick during playback.
        observeJob = scope?.launch {
            combine(
                AppStore.nodes,
                AppStore.deleteMode,
                ClickEngine.status.map { it.running }.distinctUntilChanged()
            ) { _, _, _ -> }
                .collect {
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
                ClickEngine.status
            ) { _, _, _, _ -> }
                .collect {
                    rebuildBarIfNeeded()
                    toastEngineError()
                }
        }
        scope?.launch {
            var langReady = false
            AppStore.language.collect {
                if (!langReady) { langReady = true; return@collect }
                ClickNotification.ensureChannel(this@OverlayService)
                startFg()
                lastBarKey = ""
                rebuildBar(animated = true)
                dismissPopup()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handleDisplayChanged()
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
     * Orientation, size, density, or [Display] rotation changed (including
     * 180° / left-right landscape flips where width and height stay the same).
     * Reset X/Y calibration, clamp the control bar into the cutout-safe area,
     * refresh markers at their stored screen pixels (do not remap scheme
     * coordinates), and dismiss popups that would be off-screen.
     */
    private fun handleDisplayChanged() {
        val (sw, sh) = screenSize()
        val dpi = resources.displayMetrics.densityDpi
        val rot = ScreenMetrics.rotation(this)
        if (sw == lastScreenW && sh == lastScreenH && dpi == lastDensityDpi && rot == lastRotation) return
        lastScreenW = sw
        lastScreenH = sh
        lastDensityDpi = dpi
        lastRotation = rot
        layoutOffset = LayoutOffset()
        offsetCalibrated = false
        RootClickBackend.notifyScreenSize(sw, sh, rot)
        val bv = barView
        val bp = barParams
        if (bv != null && bp != null) {
            applyBarCenter(bv, bp)
        }
        dismissPopup()
        markersDirty = true
        if (!draggingMarker) {
            markersDirty = false
            refreshMarkers()
        }
        val outside = OverlayGeometry.countPointsOutside(
            AppStore.orderedNodes().map { it.x to it.y },
            com.wusui.androidautoclick.overlay.ScreenSize(sw, sh)
        )
        if (outside > 0) toast(s(R.string.toast_points_offscreen, outside))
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
            layoutOffset = next
            offsetCalibrated = true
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
                layoutOffset = next
                offsetCalibrated = true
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

    private fun startFg() {
        ServiceCompat.startForeground(
            this,
            ClickNotification.OVERLAY_NOTIFY_ID,
            ClickNotification.buildOverlayKeepAlive(this, s(R.string.notif_overlay_bar)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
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
        startFg()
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
        if (!showBar()) {
            closeAll(endSession = false)
            return START_NOT_STICKY
        }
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
        ClickEngine.stop()
        ClickEngine.stopRecording()
        if (endSession) AppStore.endSession()
        dismissPopup()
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
        }
    }

    private fun screenSize(): Pair<Int, Int> = ScreenMetrics.realSize(this)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ── i18n ───────────────────────────────────────────────────
    private fun s(id: Int): String = LocaleHelper.str(this, id)
    private fun s(id: Int, vararg args: Any): String = LocaleHelper.str(this, id, *args)

    // ── Control bar ────────────────────────────────────────────

    private fun showBar(): Boolean {
        if (!android.provider.Settings.canDrawOverlays(this)) return false
        rebuildBar(animated = barView == null)
        return true
    }

    private var lastBarKey = ""
    private fun rebuildBarIfNeeded() {
        val st = ClickEngine.status.value
        val key =
            "${expanded}|${AppStore.sessionType.value}|${st.running}|${st.recording}|${AppStore.deleteMode.value}|${AppStore.barVertical.value}|${AppStore.barSize.value}"
        if (key == lastBarKey) return
        // Animate only structure changes (expand / orientation / size), not play/record glyph flips
        val old = lastBarKey.split("|")
        val neu = key.split("|")
        val structural = old.size >= 7 && neu.size >= 7 &&
            (old[0] != neu[0] || old[5] != neu[5] || old[6] != neu[6])
        rebuildBar(animated = structural && lastBarKey.isNotEmpty())
    }

    /** Last laid-out bar size for center→top-left conversion. */
    private var barW = 0
    private var barH = 0

    private fun applyBarCenter(view: View, params: WindowManager.LayoutParams) {
        val w = when {
            view.width > 0 -> view.width
            view.measuredWidth > 0 -> view.measuredWidth
            barW > 0 -> barW
            else -> dp(120)
        }
        val h = when {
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
    }

    private fun rebuildBar(animated: Boolean = false) {
        if (barAnimating && animated) return
        val st = ClickEngine.status.value
        val vertical = AppStore.barVertical.value
        val sizeIdx = AppStore.barSize.value
        lastBarKey =
            "${expanded}|${AppStore.sessionType.value}|${st.running}|${st.recording}|${AppStore.deleteMode.value}|$vertical|$sizeIdx"

        val oldHost = barView
        if (animated && oldHost != null) {
            barAnimating = true
            oldHost.animate().cancel()
            oldHost.animate()
                .alpha(0f)
                .scaleX(0.96f)
                .scaleY(0.96f)
                .setDuration(120L)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction {
                    try { windowManager.removeView(oldHost) } catch (_: Exception) {}
                    if (barView === oldHost) barView = null
                    mountBar(enterAnim = true)
                }
                .start()
        } else {
            oldHost?.animate()?.cancel()
            oldHost?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
            barView = null
            mountBar(enterAnim = animated)
        }
    }

    private fun mountBar(enterAnim: Boolean) {
        val st = ClickEngine.status.value
        val vertical = AppStore.barVertical.value
        val sizeIdx = AppStore.barSize.value
        val scale = when (sizeIdx) { 0 -> 0.82f; 2 -> 1.22f; else -> 1f }
        fun sdp(v: Int) = (dp(v) * scale).toInt().coerceAtLeast(1)

        if (!barCenterInited) {
            barCenterX = dp(12) + dp(120).toFloat()
            barCenterY = dp(140) + dp(28).toFloat()
            barCenterInited = true
        }

        val row = LinearLayout(this).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(sdp(6), sdp(6), sdp(6), sdp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#F2F2F7"))
                setStroke(dp(1), Color.parseColor("#D1D1D6"))
            }
            alpha = 0.96f
        }

        fun iconBtn(kind: FlatIconView.Kind, label: String, danger: Boolean = false, onClick: () -> Unit) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(sdp(8), sdp(4), sdp(8), sdp(4))
                setOnClickListener { onClick() }
            }
            val iconSize = sdp(22)
            col.addView(FlatIconView(this).apply {
                this.kind = kind
                ink = if (danger) Color.parseColor("#8A8A8E") else Color.parseColor("#1D1D1F")
                layoutParams = LinearLayout.LayoutParams(iconSize, iconSize)
            })
            col.addView(TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#6E6E73"))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, sdp(9).toFloat().coerceAtLeast(8f))
            })
            row.addView(col)
        }

        val type = AppStore.sessionType.value
        iconBtn(
            if (st.running) FlatIconView.Kind.STOP else FlatIconView.Kind.PLAY,
            if (st.running) s(R.string.action_stop) else s(R.string.action_start)
        ) {
            ClickEngine.toggle(fromOverlay = true)
            toastEngineError()
            rebuildBar(animated = false)
        }

        if (expanded) {
            when (type) {
                SessionType.MULTI -> {
                    iconBtn(FlatIconView.Kind.PLUS, s(R.string.action_add_point)) {
                        if (!allowPointEdit()) return@iconBtn
                        val (cw, ch) = screenSize()
                        AppStore.addClickPoint(cw / 2f, ch / 2f)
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
                }
                SessionType.SINGLE -> { }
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

        // Soft stagger: mid buttons start slightly transparent (expand feel)
        if (enterAnim && expanded && row.childCount > 2) {
            for (i in 1 until row.childCount - 1) {
                row.getChildAt(i).alpha = 0f
            }
        }

        val content: View = when {
            expanded && vertical -> ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(row)
            }
            expanded && !vertical -> HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(row)
            }
            else -> row
        }

        val host = DragShell(this).apply { addView(content) }

        val lp = baseLp(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        ).apply {
            x = (barCenterX - dp(60)).toInt()
            y = (barCenterY - dp(24)).toInt()
        }
        wireBarDrag(host, lp)
        try {
            if (enterAnim) {
                host.alpha = 0f
                host.scaleX = if (vertical) 1f else 0.94f
                host.scaleY = if (vertical) 0.94f else 1f
            }
            windowManager.addView(host, lp)
            barView = host
            barParams = lp
            host.post {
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

    private fun removeBar() {
        barAnimating = false
        barView?.animate()?.cancel()
        barView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        barView = null
        barParams = null
    }

    /**
     * Center-anchored drag via [DragShell] intercept: children keep clicks/scroll until
     * finger moves past touch slop, then shell steals the gesture and moves the bar.
     */
    private fun wireBarDrag(shell: DragShell, params: WindowManager.LayoutParams) {
        shell.onDrag = { dx, dy ->
            barCenterX = shell.downCenterX + dx
            barCenterY = shell.downCenterY + dy
            applyBarCenter(shell, params)
        }
        shell.captureDownCenter = {
            shell.downCenterX = barCenterX
            shell.downCenterY = barCenterY
        }
    }

    /**
     * Intercepts MOVE past slop so clickable icons cannot eat the drag gesture
     * (ViewGroup OnTouchListener is too late — kids receive DOWN first).
     */
    private class DragShell(context: android.content.Context) : FrameLayout(context) {
        var onDrag: ((dx: Float, dy: Float) -> Unit)? = null
        var captureDownCenter: (() -> Unit)? = null
        var downCenterX = 0f
        var downCenterY = 0f
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var dragging = false

        init {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    dragging = false
                    captureDownCenter?.invoke()
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) {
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
                    dragging = false
                    captureDownCenter?.invoke()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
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
                    dragging = false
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

    /** Popup container that dismisses cleanly on Back key or outside tap. */
    private class PopupHost(
        context: android.content.Context,
        private val onDismiss: () -> Unit
    ) : FrameLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                onDismiss()
                return true
            }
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
        AppStore.orderedNodes().forEach { addMarker(it) }
    }

    private fun addMarker(node: TouchNode) {
        val size = dp(44)
        val deleteMode = AppStore.deleteMode.value
        val locked = BarGesture.markerTouchLocked(ClickEngine.status.value.running)

        val wrap = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (deleteMode) Color.parseColor("#33FF3B30") else Color.TRANSPARENT)
                setStroke(dp(3), if (deleteMode) Color.parseColor("#FF3B30") else Color.WHITE)
            }
            alpha = MARKER_ALPHA
            addView(TextView(this@OverlayService).apply {
                layoutParams = FrameLayout.LayoutParams(size - dp(6), size - dp(6)).apply {
                    gravity = Gravity.CENTER
                }
                gravity = Gravity.CENTER
                text = when (node.kind) {
                    NodeKind.DRAG_START -> "↑${node.order}"
                    NodeKind.DRAG_END -> "↓${node.order}"
                    else -> "${node.order}"
                }
                setTextColor(Color.parseColor("#FF3B30"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), if (deleteMode) Color.parseColor("#FF3B30") else Color.BLACK)
                }
            })
        }

        val half = size / 2f
        val params = baseLp(size, size).apply {
            val (px, py) = OverlayGeometry.paramsFromScreen(node.x, node.y, half, layoutOffset)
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
                showNodePopup(node)
            }
            // Use DragShell-style: handle on the wrap via listener after making it the touch target
            wrap.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        draggingMarker = true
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
                        val dx = e.rawX - tx
                        val dy = e.rawY - ty
                        if (OverlayGeometry.exceededSlop(dx, dy, slop)) {
                            if (!followed) mainHandler.removeCallbacks(longRun)
                            followed = true
                            params.x = ix + dx.toInt()
                            params.y = iy + dy.toInt()
                            try { windowManager.updateViewLayout(wrap, params) } catch (_: Exception) {}
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        mainHandler.removeCallbacks(longRun)
                        val dx = e.rawX - tx
                        val dy = e.rawY - ty
                        val shouldCommit = OverlayGeometry.exceededSlop(dx, dy, commitSlop)
                        val liveNode = AppStore.nodes.value.find { it.id == node.id } ?: node
                        if (shouldCommit) {
                            // Prefer DOWN screen position + finger delta, not
                            // params + a possibly stale layoutOffset, and not
                            // a getLocationOnScreen taken after updateViewLayout.
                            val start = if (downLocUsable) {
                                OverlayGeometry.screenFromLocation(downLocX, downLocY, half)
                            } else {
                                liveNode.x to liveNode.y
                            }
                            val saved = if (downLocUsable) {
                                OverlayGeometry.committedScreenCenter(downLocX, downLocY, half, dx, dy)
                            } else {
                                start.first + dx to start.second + dy
                            }
                            val (sw, sh) = screenSize()
                            if (OverlayGeometry.isPlausibleMarkerCommit(
                                    saved.first, saved.second,
                                    start.first, start.second,
                                    liveNode.x, liveNode.y, sw, sh
                                )
                            ) {
                                AppStore.moveNode(liveNode.id, saved.first, saved.second)
                            } else if (params.x != ix || params.y != iy) {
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
                        true
                    }
                    else -> false
                }
            }
        }

        try {
            windowManager.addView(wrap, params)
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
        popupView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        popupView = null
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
            setPadding(0, dp(14), 0, 0)
            setOnClickListener { dismissPopup() }
        })
        val (sw, sh) = screenSize()
        val layout = OverlayGeometry.panelLayout(sw, sh, minMargin = dp(8))
        card.measure(
            View.MeasureSpec.makeMeasureSpec(layout.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(layout.maxHeight, View.MeasureSpec.AT_MOST)
        )
        val contentHeight = card.measuredHeight.coerceAtLeast(1).coerceAtMost(layout.maxHeight)
        val inner: View = if (card.measuredHeight > layout.maxHeight) {
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = true
                addView(
                    card,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        } else {
            card
        }
        val host = PopupHost(this) { dismissPopup() }.apply {
            addView(
                inner,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        val lp = baseLp(layout.width, contentHeight, focusable = true, watchOutside = true).apply {
            x = layout.x
            y = layout.y
        }
        try {
            windowManager.addView(host, lp)
            popupView = host
        } catch (_: Exception) {
            toast(s(R.string.toast_popup_fail, title))
        }
    }

    private fun fieldRow(label: String, value: String): Pair<LinearLayout, EditText> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#1D1D1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val et = EditText(this).apply {
            setText(value)
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(Color.parseColor("#1D1D1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setBackgroundColor(Color.parseColor("#E5E5EA"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            minWidth = dp(88)
        }
        row.addView(et)
        return row to et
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
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.node_rhythm_hint)
                setTextColor(Color.parseColor("#6E6E73"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, 0, 0, dp(6))
            })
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
                setPadding(0, dp(12), 0, 0)
                setOnClickListener {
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
                    AppStore.setNodeTiming(live.id, edit.intervalMs, edit.tapDurationMs, edit.clickCount)
                    dismissPopup()
                    toast(s(R.string.toast_node_updated, live.order))
                }
            })
            if (AppStore.sessionType.value != SessionType.SINGLE) {
                addView(TextView(this@OverlayService).apply {
                    text = s(R.string.action_delete_node)
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#FF3B30"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setPadding(0, dp(12), 0, 0)
                    setOnClickListener {
                        AppStore.removeNodeOrGroup(live.id)
                        dismissPopup()
                        rebuildBar()
                    }
                })
            }
        }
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
            val (r3, etTap) = fieldRow(s(R.string.params_global_tap), p.tapDurationMs.toString())
            addView(r3)
            val (r4, etSwipe) = fieldRow(s(R.string.params_swipe_duration), p.swipeDurationMs.toString())
            addView(r4)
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
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    jitter = !jitter
                    text = if (jitter) s(R.string.jitter_on) else s(R.string.jitter_off)
                }
            }
            addView(jitterTv)
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.apply)
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1D1D1F"))
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(8), 0, 0)
                setOnClickListener {
                    when (
                        val parsed = FormParse.parseParams(
                            cyclesRaw = etCycles.text.toString(),
                            stopRaw = etStop.text.toString(),
                            tapRaw = etTap.text.toString(),
                            swipeRaw = etSwipe.text.toString(),
                            jitter = jitter,
                            previous = p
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

    private fun showSaveScheme() {
        showPanel(s(R.string.save_scheme_title)) {
            val et = EditText(this@OverlayService).apply {
                hint = s(R.string.scheme_name_hint)
                setText(AppStore.sessionType.value.label())
                setTextColor(Color.parseColor("#1D1D1F"))
                setHintTextColor(Color.parseColor("#8E8E93"))
                setBackgroundColor(Color.parseColor("#E5E5EA"))
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            addView(et)
            addView(TextView(this@OverlayService).apply {
                text = s(R.string.action_save)
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#1D1D1F"))
                setPadding(0, dp(12), 0, 0)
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
                    text = s(
                        R.string.scheme_item,
                        name,
                        scheme.type.label(),
                        scheme.nodes.size
                    )
                    setTextColor(Color.parseColor("#1D1D1F"))
                    setPadding(0, dp(8), dp(8), dp(8))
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
                    setPadding(dp(10), dp(6), dp(6), dp(6))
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

    override fun onDestroy() {
        screenReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        screenReceiver = null
        displayManager?.unregisterDisplayListener(displayListener)
        displayManager = null
        observeJob?.cancel()
        scope?.cancel()
        dismissPopup()
        removeBar()
        clearMarkers()
        mainHandler.removeCallbacksAndMessages(null)
        _running.value = false
        super.onDestroy()
    }
}
