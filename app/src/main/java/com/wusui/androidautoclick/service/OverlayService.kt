package com.wusui.androidautoclick.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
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
import com.wusui.androidautoclick.engine.ClickEngine
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode
import com.wusui.androidautoclick.i18n.LocaleHelper
import com.wusui.androidautoclick.overlay.LayoutOffset
import com.wusui.androidautoclick.overlay.OverlayGeometry
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.ui.FlatIconView
import com.wusui.androidautoclick.ui.OverlayChrome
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
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            mainHandler.post { handleDisplayChanged() }
        }
    }

    private val pulse = object : Runnable {
        override fun run() {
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
        when (intent?.action) {
            ACTION_HIDE -> closeAll()
            else -> {
                startFg()
                val typeName = intent?.getStringExtra(EXTRA_TYPE)
                if (typeName != null && !AppStore.sessionOpen.value) {
                    val type = try {
                        SessionType.valueOf(typeName)
                    } catch (_: Exception) {
                        SessionType.SINGLE
                    }
                    AppStore.beginSession(type, metricsContext = this)
                }
                if (!AppStore.sessionOpen.value) {
                    AppStore.beginSession(SessionType.SINGLE, metricsContext = this)
                }
                showBar()
                markersDirty = true
                mainHandler.removeCallbacks(pulse)
                mainHandler.post(pulse)
            }
        }
        return START_STICKY
    }

    private fun closeAll() {
        ClickEngine.stop()
        ClickEngine.stopRecording()
        AppStore.endSession()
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

    private fun showBar() {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            closeAll(); return
        }
        rebuildBar(animated = barView == null)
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
        if (animated && oldHost != null && motionAllowed()) {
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

    private fun motionAllowed(): Boolean {
        val scale = try {
            Settings.Global.getFloat(
                contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        } catch (_: Exception) {
            1f
        }
        return scale > 0f
    }

    private fun mountBar(enterAnim: Boolean) {
        val st = ClickEngine.status.value
        val vertical = AppStore.barVertical.value
        val sizeIdx = AppStore.barSize.value
        val scale = when (sizeIdx) { 0 -> 0.82f; 2 -> 1.22f; else -> 1f }
        fun sdp(v: Int) = (dp(v) * scale).toInt().coerceAtLeast(1)
        val animate = enterAnim && motionAllowed()

        if (!barCenterInited) {
            barCenterX = dp(12) + dp(120).toFloat()
            barCenterY = dp(140) + dp(28).toFloat()
            barCenterInited = true
        }

        fun roundRect(color: Int): GradientDrawable = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(color)
        }

        fun buttonBackground(rest: Int, pressed: Int): StateListDrawable {
            return StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), roundRect(pressed))
                addState(intArrayOf(), roundRect(rest))
            }
        }

        fun iconBtn(
            kind: FlatIconView.Kind,
            label: String,
            primary: Boolean = false,
            danger: Boolean = false,
            highlighted: Boolean = false,
            badge: OverlayChrome.PrimaryBadge = OverlayChrome.PrimaryBadge.CIRCLE,
            onClick: () -> Unit
        ): LinearLayout {
            val rest = if (highlighted) Color.parseColor("#33FF3B30") else Color.TRANSPARENT
            val pressed = if (highlighted) Color.parseColor("#55FF3B30") else Color.parseColor("#E5E5EA")
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(sdp(4), sdp(4), sdp(4), sdp(4))
                minimumWidth = sdp(56)
                isClickable = true
                isFocusable = true
                contentDescription = label
                background = buttonBackground(rest, pressed)
                setOnClickListener { onClick() }
            }
            val slot = sdp(36)
            val iconSize = sdp(22)
            val slotBox = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(slot, slot).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
            val ring = primary && badge == OverlayChrome.PrimaryBadge.RING
            val icon = FlatIconView(this).apply {
                this.kind = kind
                ink = when {
                    ring -> Color.parseColor("#1D1D1F")
                    primary -> Color.WHITE
                    danger -> Color.parseColor("#FF3B30")
                    else -> Color.parseColor("#1D1D1F")
                }
            }
            if (primary) {
                val badgeView = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        when (badge) {
                            OverlayChrome.PrimaryBadge.SQUARE -> {
                                cornerRadius = dp(8).toFloat()
                                setColor(Color.parseColor("#1D1D1F"))
                            }
                            OverlayChrome.PrimaryBadge.RING -> {
                                shape = GradientDrawable.OVAL
                                setColor(Color.TRANSPARENT)
                                setStroke(dp(2), Color.parseColor("#1D1D1F"))
                            }
                            OverlayChrome.PrimaryBadge.CIRCLE -> {
                                shape = GradientDrawable.OVAL
                                setColor(Color.parseColor("#1D1D1F"))
                            }
                        }
                    }
                }
                badgeView.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
                slotBox.addView(badgeView, FrameLayout.LayoutParams(slot, slot, Gravity.CENTER))
            } else {
                slotBox.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
            }
            col.addView(slotBox)
            col.addView(TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                maxLines = 2
                maxWidth = sdp(76)
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (danger) Color.parseColor("#FF3B30") else Color.parseColor("#6E6E73"))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, sdp(11).toFloat().coerceAtLeast(8f))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = sdp(2) }
            })
            return col
        }

        fun vDivider(): View = View(this).apply {
            setBackgroundColor(Color.parseColor("#D1D1D6"))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(1), sdp(28)).apply {
                leftMargin = sdp(6)
                rightMargin = sdp(2)
                gravity = Gravity.CENTER_VERTICAL
            }
        }

        fun hDivider(widthPx: Int): View = View(this).apply {
            setBackgroundColor(Color.parseColor("#E5E5EA"))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(widthPx.coerceAtLeast(1), dp(1)).apply {
                topMargin = sdp(2)
                bottomMargin = sdp(2)
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }

        fun gap(px: Int): View = View(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            minimumWidth = px
            minimumHeight = 1
            layoutParams = LinearLayout.LayoutParams(px, 1)
        }

        fun measureWrap(v: View): Int {
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
            val widthHint = if (lp != null && lp.width > 0) lp.width else 0
            val specW = if (widthHint > 0) {
                View.MeasureSpec.makeMeasureSpec(widthHint, View.MeasureSpec.EXACTLY)
            } else {
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            }
            v.measure(specW, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val margins = if (lp != null) lp.leftMargin + lp.rightMargin else 0
            return v.measuredWidth + margins
        }

        fun hScroll(child: View, viewport: Int): View {
            return HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                isHorizontalFadingEdgeEnabled = true
                setFadingEdgeLength(dp(16))
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                setBackgroundColor(Color.parseColor("#F7F7F8"))
                addView(child)
                layoutParams = LinearLayout.LayoutParams(
                    viewport.coerceAtLeast(1),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
        }

        val type = AppStore.sessionType.value
        val primaryControl = OverlayChrome.primaryControl(st.running, st.recording)
        val playKind = when (primaryControl.icon) {
            OverlayChrome.PrimaryIcon.STOP -> FlatIconView.Kind.STOP
            OverlayChrome.PrimaryIcon.RECORD -> FlatIconView.Kind.RECORD_ON
            OverlayChrome.PrimaryIcon.PLAY -> FlatIconView.Kind.PLAY
        }
        val playLabel = s(primaryControl.labelRes)
        val play = iconBtn(
            playKind,
            playLabel,
            primary = true,
            badge = primaryControl.badge
        ) {
            if (st.recording && !st.running) ClickEngine.toggleRecording()
            else ClickEngine.toggle(fromOverlay = true)
            toastEngineError()
            rebuildBar(animated = false)
        }
        val close = iconBtn(
            FlatIconView.Kind.CLOSE,
            s(R.string.action_close),
            danger = true
        ) { closeAll() }

        val primary = mutableListOf<View>()
        val library = mutableListOf<View>()
        if (expanded) {
            when (type) {
                SessionType.MULTI -> {
                    primary += iconBtn(FlatIconView.Kind.PLUS, s(R.string.action_add_point)) {
                        val (cw, ch) = screenSize()
                        AppStore.addClickPoint(cw / 2f, ch / 2f)
                    }
                    primary += iconBtn(FlatIconView.Kind.DRAG, s(R.string.action_drag)) {
                        val (cw, ch) = screenSize()
                        AppStore.addDragGroup(cw * 0.35f, ch / 2f, cw * 0.65f, ch / 2f)
                    }
                    val deleting = AppStore.deleteMode.value
                    primary += iconBtn(
                        FlatIconView.Kind.DELETE,
                        if (deleting) s(R.string.action_delete_pick) else s(R.string.action_delete),
                        danger = deleting,
                        highlighted = deleting
                    ) {
                        AppStore.setDeleteMode(!AppStore.deleteMode.value)
                        toast(
                            if (AppStore.deleteMode.value) s(R.string.toast_delete_hint)
                            else s(R.string.toast_delete_cancel)
                        )
                        rebuildBar(animated = false)
                    }
                }
                SessionType.RECORD -> {
                    val recording = st.recording
                    primary += iconBtn(
                        if (recording) FlatIconView.Kind.RECORD_ON else FlatIconView.Kind.RECORD,
                        if (recording) s(R.string.action_record_stop) else s(R.string.action_record),
                        danger = recording,
                        highlighted = recording
                    ) {
                        ClickEngine.toggleRecording()
                        toastEngineError()
                        rebuildBar(animated = false)
                    }
                    primary += iconBtn(FlatIconView.Kind.PLUS, s(R.string.action_add_point)) {
                        val (cw, ch) = screenSize()
                        AppStore.addClickPoint(cw / 2f, ch / 2f)
                    }
                }
                SessionType.SINGLE -> Unit
            }
            library += iconBtn(FlatIconView.Kind.SAVE, s(R.string.action_save)) { showSaveScheme() }
            library += iconBtn(FlatIconView.Kind.SCHEME, s(R.string.action_scheme)) { showUseScheme() }
            library += iconBtn(FlatIconView.Kind.PARAMS, s(R.string.action_params)) { showParamsPopup() }
            library += iconBtn(FlatIconView.Kind.COLLAPSE, s(R.string.action_collapse)) {
                expanded = false
                rebuildBar(animated = true)
            }
        } else {
            primary += iconBtn(FlatIconView.Kind.EXPAND, s(R.string.action_expand)) {
                expanded = true
                rebuildBar(animated = true)
            }
        }

        val stagger = primary + library
        val (sw, sh) = screenSize()
        val pad = sdp(4) * 2
        val budgetW = OverlayChrome.contentBudget(
            OverlayChrome.outerBudget(sw, dp(24), dp(160)),
            pad
        )
        val budgetH = OverlayChrome.contentBudget(
            OverlayChrome.outerBudget(sh, dp(24), dp(160)),
            pad
        )

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(sdp(4), sdp(4), sdp(4), sdp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F7F7F8"))
                setStroke(dp(1), Color.parseColor("#D1D1D6"))
            }
            clipToOutline = true
        }

        if (!vertical) {
            val divider = vDivider()
            val groupGap = if (primary.isNotEmpty() && library.isNotEmpty()) gap(sdp(8)) else null
            var singleW = measureWrap(play) + measureWrap(close) + measureWrap(divider)
            primary.forEach { singleW += measureWrap(it) }
            library.forEach { singleW += measureWrap(it) }
            if (groupGap != null) singleW += measureWrap(groupGap)

            if (OverlayChrome.fits(singleW, budgetW)) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(play)
                primary.forEach { row.addView(it) }
                if (groupGap != null) row.addView(groupGap)
                library.forEach { row.addView(it) }
                row.addView(divider)
                row.addView(close)
                shell.addView(row)
            } else {
                val tools = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                primary.forEach { tools.addView(it) }
                val toolsW = if (primary.isEmpty()) 0 else measureWrap(tools)
                val divW = measureWrap(divider)
                val pinned = measureWrap(play) + divW + measureWrap(close)
                val toolViewport = OverlayChrome.scrollBudget(budgetW, pinned, dp(48))
                val toolsFit = primary.isNotEmpty() && OverlayChrome.fits(pinned + toolsW, budgetW)
                val toolsView: View? = when {
                    primary.isEmpty() -> null
                    toolsFit -> tools
                    else -> hScroll(tools, toolViewport)
                }
                val top = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(play)
                    if (toolsView != null) addView(toolsView)
                    addView(View(this@OverlayService).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        layoutParams = LinearLayout.LayoutParams(0, 0, 1f)
                    })
                    addView(divider)
                    addView(close)
                }
                val visibleToolsW = when {
                    toolsView == null -> 0
                    toolsFit -> toolsW
                    else -> toolViewport
                }
                val bottom = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                library.forEach { bottom.addView(it) }
                val bottomW = if (library.isEmpty()) 0 else measureWrap(bottom)
                val bandW = maxOf(pinned + visibleToolsW, bottomW).coerceAtMost(budgetW).coerceAtLeast(1)
                top.layoutParams = LinearLayout.LayoutParams(
                    bandW,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                shell.addView(top)
                if (library.isNotEmpty()) {
                    shell.addView(hDivider(bandW))
                    if (OverlayChrome.fits(bottomW, bandW)) {
                        bottom.layoutParams = LinearLayout.LayoutParams(
                            bandW,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                        shell.addView(bottom)
                    } else {
                        shell.addView(hScroll(bottom, bandW))
                    }
                }
            }
        } else {
            val middle = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            primary.forEach { middle.addView(it) }
            if (library.isNotEmpty()) {
                val w = maxOf(
                    measureWrap(play),
                    if (primary.isEmpty()) 0 else primary.maxOf { measureWrap(it) },
                    library.maxOf { measureWrap(it) }
                )
                middle.addView(hDivider(w))
                library.forEach { middle.addView(it) }
            }
            middle.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            fun measuredHeight(v: View): Int {
                v.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
                return v.measuredHeight
            }
            val chrome = measuredHeight(play) + measuredHeight(close) + sdp(10)
            shell.addView(play)
            if (middle.childCount == 0 || OverlayChrome.fits(middle.measuredHeight + chrome, budgetH)) {
                shell.addView(middle)
            } else {
                val viewport = OverlayChrome.scrollBudget(budgetH, chrome, dp(48))
                shell.addView(ScrollView(this).apply {
                    isVerticalFadingEdgeEnabled = true
                    setFadingEdgeLength(dp(16))
                    isVerticalScrollBarEnabled = true
                    overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                    setBackgroundColor(Color.parseColor("#F7F7F8"))
                    addView(middle)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        viewport
                    ).apply { gravity = Gravity.CENTER_HORIZONTAL }
                })
            }
            shell.addView(hDivider(maxOf(measureWrap(play), measureWrap(close), dp(36))))
            shell.addView(close)
        }

        if (animate && expanded && stagger.isNotEmpty()) {
            stagger.forEach { it.alpha = 0f }
        }

        val host = DragShell(this).apply { addView(shell) }
        val lp = baseLp(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        ).apply {
            x = (barCenterX - dp(60)).toInt()
            y = (barCenterY - dp(24)).toInt()
        }
        wireBarDrag(host, lp)
        try {
            if (animate) {
                host.alpha = 0f
                host.scaleX = if (vertical) 1f else 0.94f
                host.scaleY = if (vertical) 0.94f else 1f
            }
            windowManager.addView(host, lp)
            barView = host
            barParams = lp
            host.post {
                if (host.width > 0) {
                    barW = host.width
                    barH = host.height
                }
                applyBarCenter(host, lp)
                calibrateFrom(host, lp)
                if (animate) {
                    host.animate().cancel()
                    host.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(180L)
                        .setInterpolator(DecelerateInterpolator())
                        .withEndAction {
                            barAnimating = false
                            if (expanded) {
                                stagger.forEachIndexed { i, child ->
                                    child.animate().cancel()
                                    child.animate()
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
                    stagger.forEach { it.alpha = 1f }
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
     * A scrollable descendant that can still move on that axis keeps the gesture,
     * so overflow tools stay reachable. Play, Close, and the padding still drag the bar.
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
        private var yieldedToScroll = false

        init {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    dragging = false
                    yieldedToScroll = false
                    captureDownCenter?.invoke()
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (yieldedToScroll) return false
                    if (!dragging) {
                        val dx = ev.rawX - downRawX
                        val dy = ev.rawY - downRawY
                        if (abs(dx) > slop || abs(dy) > slop) {
                            if (descendantCanScroll(this, ev.x, ev.y, dx, dy)) {
                                yieldedToScroll = true
                                return false
                            }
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
                    yieldedToScroll = false
                    return was
                }
            }
            return false
        }

        /** True when the finger is on a scroller that can still move along [dx]/[dy]. */
        private fun descendantCanScroll(root: View, localX: Float, localY: Float, dx: Float, dy: Float): Boolean {
            if (root is HorizontalScrollView && abs(dx) >= abs(dy)) {
                return root.canScrollHorizontally(if (dx > 0) -1 else 1)
            }
            if (root is ScrollView && abs(dy) >= abs(dx)) {
                return root.canScrollVertically(if (dy > 0) -1 else 1)
            }
            if (root is ViewGroup) {
                for (i in root.childCount - 1 downTo 0) {
                    val child = root.getChildAt(i)
                    if (child.visibility != View.VISIBLE) continue
                    val left = child.left.toFloat()
                    val top = child.top.toFloat()
                    if (localX >= left && localX < left + child.width &&
                        localY >= top && localY < top + child.height
                    ) {
                        if (descendantCanScroll(child, localX - left, localY - top, dx, dy)) return true
                    }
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
        val nodes = AppStore.orderedNodes()
        val slots = OverlayChrome.overlapSlots(
            nodes.map { it.x to it.y },
            dp(40).toFloat()
        )
        nodes.forEachIndexed { index, node -> addMarker(node, slots[index]) }
    }

    private fun addMarker(node: TouchNode, overlapSlot: Int = 0) {
        val base = dp(48)
        val badgePx = dp(30)
        val (shiftX, shiftY) = OverlayChrome.badgeShift(overlapSlot, dp(28))
        val size = OverlayChrome.markerWindowPx(base, shiftX, shiftY, badgePx)
        val deleteMode = AppStore.deleteMode.value
        val locked = ClickEngine.status.value.running && !deleteMode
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
                val badgeLeft = size / 2 + shiftX - badgePx / 2
                val badgeTop = size / 2 + shiftY - badgePx / 2
                addView(TextView(this@OverlayService).apply {
                    layoutParams = FrameLayout.LayoutParams(badgePx, badgePx).apply {
                        leftMargin = badgeLeft
                        topMargin = badgeTop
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
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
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

    private enum class PanelAction { Primary, Danger, Quiet }

    private fun panelButton(label: String, kind: PanelAction, onClick: () -> Unit): TextView {
        fun fill(color: Int) = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(color)
        }
        val rest = when (kind) {
            PanelAction.Primary -> Color.parseColor("#1D1D1F")
            PanelAction.Danger -> Color.parseColor("#FFF1F0")
            PanelAction.Quiet -> Color.parseColor("#E5E5EA")
        }
        val pressed = when (kind) {
            PanelAction.Primary -> Color.parseColor("#3A3A3C")
            PanelAction.Danger -> Color.parseColor("#FFD6D3")
            PanelAction.Quiet -> Color.parseColor("#D1D1D6")
        }
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (kind == PanelAction.Quiet) 15f else 16f)
            typeface = if (kind == PanelAction.Quiet) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
            setTextColor(
                when (kind) {
                    PanelAction.Primary -> Color.WHITE
                    PanelAction.Danger -> Color.parseColor("#FF3B30")
                    PanelAction.Quiet -> Color.parseColor("#1D1D1F")
                }
            )
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), fill(pressed))
                addState(intArrayOf(), fill(rest))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
    }

    private fun hintText(message: String): TextView = TextView(this).apply {
        text = message
        setTextColor(Color.parseColor("#6E6E73"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setLineSpacing(dp(3).toFloat(), 1f)
        setPadding(0, dp(2), 0, dp(8))
    }

    private fun hairline(): View = View(this).apply {
        setBackgroundColor(Color.parseColor("#E5E5EA"))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun fieldRow(label: String, value: String, numeric: Boolean = true): Pair<LinearLayout, EditText> {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val labelView = TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#6E6E73"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        col.addView(labelView)
        val et = EditText(this).apply {
            id = View.generateViewId()
            setText(value)
            contentDescription = label
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
            setTextColor(Color.parseColor("#1D1D1F"))
            setHintTextColor(Color.parseColor("#8E8E93"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            minHeight = dp(44)
            minimumWidth = 0
            minWidth = 0
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#E5E5EA"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        labelView.labelFor = et.id
        col.addView(
            et,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        )
        return col to et
    }

    private fun textField(value: String, hint: String): EditText {
        return EditText(this).apply {
            setText(value)
            this.hint = hint
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Color.parseColor("#1D1D1F"))
            setHintTextColor(Color.parseColor("#8E8E93"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            minHeight = dp(44)
            minimumWidth = 0
            minWidth = 0
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#E5E5EA"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun switchRow(
        labelFor: (Boolean) -> String,
        initial: Boolean,
        onChange: (Boolean) -> Unit
    ): LinearLayout {
        var on = initial
        val label = TextView(this).apply {
            setTextColor(Color.parseColor("#1D1D1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            text = labelFor(on)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val track = FrameLayout(this)
        fun render() {
            label.text = labelFor(on)
            track.background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                if (on) {
                    setColor(Color.parseColor("#1D1D1F"))
                } else {
                    setColor(Color.parseColor("#E5E5EA"))
                    setStroke(dp(1), Color.parseColor("#C7C7CC"))
                }
            }
            track.removeAllViews()
            val knob = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.parseColor("#D1D1D6"))
                }
            }
            val pad = dp(3)
            track.addView(knob, FrameLayout.LayoutParams(dp(22), dp(22)).apply {
                gravity = Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START
                if (on) marginEnd = pad else marginStart = pad
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(0, dp(8), 0, dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isClickable = true
            isFocusable = true
            contentDescription = labelFor(initial)
            setOnClickListener {
                on = !on
                contentDescription = labelFor(on)
                render()
                onChange(on)
            }
            addView(label)
            addView(track, LinearLayout.LayoutParams(dp(46), dp(28)).apply { marginStart = dp(12) })
            render()
        }
    }

    private fun showPanel(
        title: String,
        body: LinearLayout.() -> Unit,
        footer: (LinearLayout.() -> Unit)? = null,
        clearOf: IntArray? = null
    ) {
        dismissPopup()
        val (sw, sh) = screenSize()
        val layout = OverlayGeometry.panelLayout(sw, sh, minMargin = dp(16))
        val width = OverlayChrome.cappedWidth(layout.width, dp(440))
        val x = OverlayChrome.centeredX(layout.x, layout.width, width)

        val header = TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#1D1D1F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }
        val bodyCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            body()
        }
        val footerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(12))
            footer?.invoke(this)
            addView(panelButton(s(R.string.action_close), PanelAction.Quiet) { dismissPopup() })
        }

        var panelW = width
        var panelX = x
        val hUnspec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        fun measureChrome(atWidth: Int): Int {
            val spec = View.MeasureSpec.makeMeasureSpec(atWidth, View.MeasureSpec.EXACTLY)
            header.measure(spec, hUnspec)
            footerCol.measure(spec, hUnspec)
            return header.measuredHeight + footerCol.measuredHeight + dp(1) * 2
        }
        fun measureBody(atWidth: Int) {
            bodyCol.measure(
                View.MeasureSpec.makeMeasureSpec(atWidth, View.MeasureSpec.EXACTLY),
                hUnspec
            )
        }
        var chrome = measureChrome(panelW)
        measureBody(panelW)
        var desiredBody = bodyCol.measuredHeight
        val bodyMax: Int
        val windowHeight: Int
        val y: Int
        if (clearOf != null && clearOf.size >= 4) {
            val placed = OverlayChrome.placeClearOf(
                screenW = sw,
                screenH = sh,
                preferredW = panelW,
                desiredH = chrome + desiredBody,
                avoidL = clearOf[0],
                avoidT = clearOf[1],
                avoidR = clearOf[2],
                avoidB = clearOf[3],
                margin = dp(8)
            )
            if (placed.width != panelW) {
                panelW = placed.width
                chrome = measureChrome(panelW)
                measureBody(panelW)
                desiredBody = bodyCol.measuredHeight
            }
            val capped = (chrome + desiredBody).coerceAtMost(placed.height).coerceAtLeast(1)
            windowHeight = capped
            bodyMax = (windowHeight - chrome).coerceAtLeast(1)
            panelX = placed.x
            y = if (placed.pinTop) placed.y else (placed.y + placed.height - windowHeight).coerceAtLeast(0)
        } else {
            val limit = layout.maxHeight.coerceAtMost((sh - dp(16)).coerceAtLeast(1))
            val viewport = OverlayChrome.bodyViewport(layout.maxHeight, chrome, dp(48))
            val fitted = desiredBody.coerceAtMost(viewport).coerceAtLeast(1)
            windowHeight = (chrome + fitted).coerceAtMost(limit).coerceAtLeast(1)
            bodyMax = (windowHeight - chrome).coerceAtLeast(1)
            val maxY = (sh - windowHeight).coerceAtLeast(0)
            y = if (windowHeight < sh / 2) {
                ((sh - windowHeight) / 2).coerceIn(0, maxY)
            } else {
                layout.y.coerceIn(0, maxY)
            }
        }
        val bodyH = desiredBody.coerceAtMost(bodyMax).coerceAtLeast(1)
        val bodyView: View = if (desiredBody > bodyMax) {
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = true
                isVerticalFadingEdgeEnabled = true
                setFadingEdgeLength(dp(12))
                addView(
                    bodyCol,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        } else {
            bodyCol
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.parseColor("#D1D1D6"))
            }
            clipToOutline = true
            addView(
                header,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, header.measuredHeight)
            )
            addView(hairline())
            addView(bodyView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, bodyH))
            addView(hairline())
            addView(
                footerCol,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val host = PopupHost(this) { dismissPopup() }.apply {
            addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        val lp = baseLp(panelW, windowHeight, focusable = true, watchOutside = true).apply {
            this.x = panelX.coerceAtLeast(0)
            this.y = y
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        try {
            windowManager.addView(host, lp)
            popupView = host
        } catch (_: Exception) {
            toast(s(R.string.toast_popup_fail, title))
        }
    }

    private fun showNodePopup(node: TouchNode) {
        val live = AppStore.nodes.value.find { it.id == node.id } ?: node
        val ordered = AppStore.orderedNodes()
        val isLast = ordered.lastOrNull()?.id == live.id
        val intervalLabel = if (isLast) {
            s(R.string.node_interval_cycle)
        } else {
            s(R.string.node_interval)
        }
        val (r1, etInterval) = fieldRow(intervalLabel, live.intervalToNextMs.toString())
        val (rTap, etTap) = fieldRow(s(R.string.node_tap_duration), live.tapDurationMs.toString())
        val (r2, etClicks) = fieldRow(s(R.string.node_click_count), live.clickCount.toString())
        showPanel(
            s(R.string.node_popup_title, live.order),
            body = {
                addView(hintText(s(R.string.node_rhythm_hint)))
                addView(r1)
                if (live.kind == NodeKind.CLICK) addView(rTap)
                if (live.kind == NodeKind.CLICK) addView(r2)
            },
            footer = {
                addView(panelButton(s(R.string.apply), PanelAction.Primary) {
                    val interval = etInterval.text.toString().toLongOrNull()?.coerceAtLeast(0)
                        ?: live.intervalToNextMs
                    val taps = etTap.text.toString().toLongOrNull()?.coerceAtLeast(1)
                        ?: live.tapDurationMs
                    val clicks = etClicks.text.toString().toIntOrNull()?.coerceAtLeast(1)
                        ?: live.clickCount
                    AppStore.updateNode(live.id) {
                        it.copy(
                            intervalToNextMs = interval,
                            tapDurationMs = taps,
                            clickCount = clicks
                        )
                    }
                    dismissPopup()
                    toast(s(R.string.toast_node_updated, live.order))
                })
                if (AppStore.sessionType.value != SessionType.SINGLE) {
                    addView(panelButton(s(R.string.action_delete_node), PanelAction.Danger) {
                        AppStore.removeNodeOrGroup(live.id)
                        dismissPopup()
                        rebuildBar()
                    })
                }
            }
        )
    }

    private fun showParamsPopup() {
        val p = AppStore.params.value
        val (r1, etCycles) = fieldRow(
            s(R.string.params_cycles),
            if (p.cycleCount <= 0) "" else p.cycleCount.toString()
        )
        val (r2, etStop) = fieldRow(s(R.string.params_stop_after), p.stopAfterMs.toString())
        val (r3, etTap) = fieldRow(s(R.string.params_global_tap), p.tapDurationMs.toString())
        val (r4, etSwipe) = fieldRow(s(R.string.params_swipe_duration), p.swipeDurationMs.toString())
        var jitter = p.jitter
        showPanel(
            s(R.string.params_title),
            body = {
                addView(r1)
                addView(r2)
                addView(r3)
                addView(r4)
                addView(hintText(s(R.string.params_speed_hint)))
                addView(switchRow(
                    labelFor = { on -> s(if (on) R.string.jitter_on else R.string.jitter_off) },
                    initial = jitter
                ) { jitter = it })
            },
            footer = {
                addView(panelButton(s(R.string.apply), PanelAction.Primary) {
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
                    dismissPopup()
                    toast(s(R.string.toast_params_applied, tap))
                })
            },
            clearOf = runningBarRect()
        )
    }

    /** LayoutParams rect of the bar while a run is active, so Stop stays uncovered. */
    private fun runningBarRect(): IntArray? {
        if (!ClickEngine.status.value.running) return null
        val params = barParams ?: return null
        val w = if (barW > 0) barW else barView?.width ?: 0
        val h = if (barH > 0) barH else barView?.height ?: 0
        if (w <= 0 || h <= 0) return null
        return intArrayOf(params.x, params.y, params.x + w, params.y + h)
    }

    private fun showSaveScheme() {
        val et = textField(AppStore.sessionType.value.label(), s(R.string.scheme_name_hint))
        val error = TextView(this).apply {
            text = s(R.string.toast_save_fail)
            setTextColor(Color.parseColor("#FF3B30"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        showPanel(
            s(R.string.save_scheme_title),
            body = {
                addView(et)
                addView(error)
            },
            footer = {
                addView(panelButton(s(R.string.action_save), PanelAction.Primary) {
                    val name = et.text.toString().trim()
                    if (AppStore.saveScheme(name)) {
                        dismissPopup()
                        toast(s(R.string.toast_saved, name))
                    } else {
                        error.visibility = View.VISIBLE
                    }
                })
            }
        )
    }

    private fun showUseScheme() {
        val names = AppStore.schemes.value.keys.sorted()
        showPanel(s(R.string.use_scheme_title), body = {
            if (names.isEmpty()) {
                addView(hintText(s(R.string.empty_schemes_hint)))
            } else {
                names.forEachIndexed { index, name ->
                    val scheme = AppStore.schemes.value[name] ?: return@forEachIndexed
                    if (index > 0) addView(hairline())
                    val row = LinearLayout(this@OverlayService).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(52)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    }
                    row.addView(TextView(this@OverlayService).apply {
                        text = s(R.string.scheme_item, name, scheme.type.label(), scheme.nodes.size)
                        setTextColor(Color.parseColor("#1D1D1F"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        setLineSpacing(dp(2).toFloat(), 1f)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(4), dp(10), dp(8), dp(10))
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f
                        )
                        background = StateListDrawable().apply {
                            val pressed = GradientDrawable().apply {
                                cornerRadius = dp(10).toFloat()
                                setColor(Color.parseColor("#E5E5EA"))
                            }
                            val rest = GradientDrawable().apply {
                                cornerRadius = dp(10).toFloat()
                                setColor(Color.TRANSPARENT)
                            }
                            addState(intArrayOf(android.R.attr.state_pressed), pressed)
                            addState(intArrayOf(), rest)
                        }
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
                        contentDescription = s(R.string.action_delete)
                        setTextColor(Color.parseColor("#FF3B30"))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                        typeface = Typeface.DEFAULT_BOLD
                        minWidth = dp(44)
                        minHeight = dp(44)
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                        background = StateListDrawable().apply {
                            fun oval(color: Int) = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(color)
                            }
                            addState(intArrayOf(android.R.attr.state_pressed), oval(Color.parseColor("#33FF3B30")))
                            addState(intArrayOf(), oval(Color.TRANSPARENT))
                        }
                        setOnClickListener {
                            AppStore.deleteScheme(name)
                            toast(s(R.string.toast_scheme_deleted, name))
                            showUseScheme()
                        }
                    })
                    addView(row)
                }
            }
        })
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

    override fun onDestroy() {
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
