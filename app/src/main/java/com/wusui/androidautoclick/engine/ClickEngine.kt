package com.wusui.androidautoclick.engine

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.i18n.LocaleHelper
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.root.RootStatus
import com.wusui.androidautoclick.service.ClickAccessibilityService
import com.wusui.androidautoclick.service.ClickNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.random.Random

/**
 * Plays ordered TouchNodes in cycles. Gestures strictly serial via
 * [GestureDispatcher] (Accessibility) or [RootClickBackend] (optional root).
 * Never silently falls back from a chosen Root backend to Accessibility.
 */
object ClickEngine {

    private fun msg(id: Int): String {
        val ctx = AppStore.appContext ?: return ""
        return LocaleHelper.str(ctx, id)
    }

    private fun msg(id: Int, vararg args: Any): String {
        val ctx = AppStore.appContext ?: return ""
        return LocaleHelper.str(ctx, id, *args)
    }

    private val main = Handler(Looper.getMainLooper())
    private val dispatcher = GestureDispatcher()
    /** Pre-roll only. [onFire] is what calls [tick]; cancel never injects. */
    private val countdown = StartCountdown { delayMs, block ->
        if (delayMs <= 0L) main.post(block) else main.postDelayed(block, delayMs)
    }
    private var playbackFromOverlay = false

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private var generation = 0
    private var cycleIndex = 0
    private var playIndex = 0 // index in flattened play list
    private var startElapsed = 0L
    private var lastRecordStamp = 0L
    private var consecutiveFails = 0

    private data class PlayItem(
        val node: TouchNode,
        val end: TouchNode? = null // for drag
    )

    private fun useRootBackend(): Boolean =
        AppStore.clickBackend.value == ClickBackend.ROOT

    fun start(fromOverlay: Boolean = false): Boolean {
        if (_status.value.running) return true
        if (_status.value.recording) {
            setError(msg(R.string.err_stop_recording))
            return false
        }
        val root = useRootBackend()
        if (!root) {
            if (ClickAccessibilityService.instance == null) {
                setError(msg(R.string.err_need_a11y))
                return false
            }
        } else if (RootClickBackend.status.value == RootStatus.NOT_DETECTED && !RootClickBackend.isReady()) {
            setError(msg(R.string.err_root_missing))
            return false
        } else if (RootClickBackend.status.value == RootStatus.DENIED && !RootClickBackend.isReady()) {
            setError(msg(R.string.err_root_denied))
            return false
        }
        val items = buildPlayList()
        if (items.isEmpty()) {
            setError(msg(R.string.err_no_points))
            return false
        }
        generation++
        val gen = generation
        cycleIndex = 0
        playIndex = 0
        consecutiveFails = 0
        playbackFromOverlay = fromOverlay
        dispatcher.reset()
        RootClickBackend.resetQueue()
        val seconds = StartCountdown.normalize(AppStore.params.value.startCountdownSec)
        val deferForRoot = root && !RootClickBackend.isReady()
        val showCountdownNow = !deferForRoot && seconds > 0
        _status.value = EngineStatus(
            running = true,
            countingDown = showCountdownNow,
            countdownSec = if (showCountdownNow) seconds else 0,
            message = if (showCountdownNow) msg(R.string.status_countdown, seconds) else msg(R.string.status_running),
            lastError = ""
        )
        AppStore.appContext?.let { ClickNotification.showRunning(it, _status.value.message) }
        if (deferForRoot) {
            val ctx = AppStore.appContext
            if (ctx == null) {
                setError(msg(R.string.err_need_root))
                stop()
                return false
            }
            Thread({
                val st = RootClickBackend.ensureReadyBlocking(ctx)
                main.post {
                    if (gen != generation || !_status.value.running) return@post
                    when (st) {
                        RootStatus.AUTHORIZED -> launchCountdown(gen, seconds)
                        RootStatus.NOT_DETECTED -> {
                            setError(msg(R.string.err_root_missing)); stop()
                        }
                        RootStatus.DENIED -> {
                            setError(msg(R.string.err_root_denied)); stop()
                        }
                        RootStatus.NEED_GRANT -> {
                            setError(msg(R.string.err_need_root)); stop()
                        }
                    }
                }
            }, "root-click-start").start()
            return true
        }
        launchCountdown(gen, seconds)
        return true
    }

    /**
     * Countdown shares the playback handler and generation. Stop from the bar,
     * the notification, or closing the overlay bumps [generation] and drops
     * queued callbacks, so a cancelled countdown never reaches [tick].
     * Screen-off does not pause a run today; the countdown keeps the same clock.
     */
    private fun launchCountdown(gen: Int, seconds: Int) {
        if (gen != generation || !_status.value.running) return
        countdown.start(
            seconds = seconds,
            onTick = { left ->
                if (gen != generation || !_status.value.running) return@start
                val text = msg(R.string.status_countdown, left)
                _status.update {
                    it.copy(
                        running = true,
                        countingDown = true,
                        countdownSec = left,
                        message = text
                    )
                }
                AppStore.appContext?.let { ctx -> ClickNotification.showRunning(ctx, text) }
            },
            onFire = {
                if (gen != generation || !_status.value.running) return@start
                beginPlayback(gen)
            }
        )
    }

    /** Existing arm delay, then the current playback loop. Countdown is already over. */
    private fun beginPlayback(gen: Int) {
        if (gen != generation || !_status.value.running) return
        // Stop-after is measured from the first gesture, not from the countdown.
        startElapsed = SystemClock.elapsedRealtime()
        publishUpcoming(finishedIndex = -1, cycle = 0)
        AppStore.appContext?.let { ClickNotification.showRunning(it, _status.value.message) }
        val arm = if (playbackFromOverlay) 160L else 0L
        if (arm > 0) main.postDelayed({ if (gen == generation && _status.value.running) tick(gen) }, arm)
        else tick(gen)
    }

    fun stop() {
        val was = _status.value.running
        generation++
        countdown.cancel()
        dispatcher.reset()
        RootClickBackend.resetQueue()
        main.removeCallbacksAndMessages(null)
        consecutiveFails = 0
        _status.update {
            it.copy(
                running = false,
                countingDown = false,
                countdownSec = 0,
                nextOrder = 0,
                remainingPoints = 0,
                message = if (was) msg(R.string.status_stopped) else it.message
            )
        }
        AppStore.appContext?.let { ClickNotification.cancel(it) }
    }

    fun toggle(fromOverlay: Boolean = false): Boolean =
        if (_status.value.running) {
            stop(); false
        } else start(fromOverlay)

    fun clearError() {
        _status.update { it.copy(lastError = "") }
    }

    // ── Recording ──────────────────────────────────────────────

    fun startRecording(clear: Boolean = false): Boolean {
        if (_status.value.running) {
            setError(msg(R.string.err_stop_running))
            return false
        }
        if (ClickAccessibilityService.instance == null) {
            setError(msg(R.string.err_need_a11y))
            return false
        }
        if (clear) AppStore.clearNodes()
        lastRecordStamp = SystemClock.elapsedRealtime()
        _status.update { it.copy(recording = true, lastError = "", message = msg(R.string.status_recording)) }
        return true
    }

    fun stopRecording() {
        _status.update { it.copy(recording = false, message = msg(R.string.status_record_done)) }
    }

    fun toggleRecording(): Boolean {
        return if (_status.value.recording) {
            stopRecording(); false
        } else startRecording(clear = AppStore.nodes.value.isEmpty())
    }

    fun onAccessibilityClick(x: Float, y: Float) {
        if (!_status.value.recording) return
        val now = SystemClock.elapsedRealtime()
        val gap = if (AppStore.nodes.value.isEmpty()) 0L
        else (now - lastRecordStamp).coerceAtLeast(0).coerceAtMost(60_000)
        lastRecordStamp = now
        AppStore.appendRecordedClick(x, y, gap)
    }

    // ── Playback ───────────────────────────────────────────────

    private fun buildPlayList(): List<PlayItem> {
        val ordered = AppStore.orderedNodes()
        val out = mutableListOf<PlayItem>()
        val seenGroups = mutableSetOf<String>()
        for (n in ordered) {
            when (n.kind) {
                NodeKind.CLICK -> out += PlayItem(n)
                NodeKind.DRAG_START -> {
                    val gid = n.groupId ?: continue
                    if (!seenGroups.add(gid)) continue
                    val end = ordered.find { it.groupId == gid && it.kind == NodeKind.DRAG_END }
                    out += PlayItem(n, end)
                }
                NodeKind.DRAG_END -> { /* paired with start */ }
            }
        }
        return out
    }

    private fun tick(gen: Int) {
        if (gen != generation || !_status.value.running) return
        val root = useRootBackend()
        if (root) {
            if (!RootClickBackend.isReady()) {
                setError(msg(R.string.err_root_disconnected)); stop(); return
            }
        } else if (ClickAccessibilityService.instance == null) {
            setError(msg(R.string.err_a11y_disconnected)); stop(); return
        }
        val params = AppStore.params.value
        if (params.stopAfterMs > 0) {
            val elapsed = SystemClock.elapsedRealtime() - startElapsed
            if (elapsed >= params.stopAfterMs) {
                stop(); return
            }
        }
        val items = buildPlayList()
        if (items.isEmpty()) {
            stop(); return
        }
        if (playIndex >= items.size) {
            cycleIndex++
            if (params.cycleCount > 0 && cycleIndex >= params.cycleCount) {
                stop(); return
            }
            playIndex = 0
        }
        val item = items[playIndex]
        publishUpcoming(finishedIndex = playIndex - 1, cycle = cycleIndex)
        playIndex++
        // After last play item, next-cycle wait = last ordered touch node's intervalToNextMs
        val wrapping = playIndex >= items.size
        val isFinalAction = wrapping && params.cycleCount > 0 && (cycleIndex + 1) >= params.cycleCount
        val gapAfter = if (wrapping) {
            AppStore.orderedNodes().lastOrNull()?.intervalToNextMs ?: item.node.intervalToNextMs
        } else {
            item.node.intervalToNextMs
        }
        _status.update {
            it.copy(currentOrder = item.node.order, cycleIndex = cycleIndex, countingDown = false)
        }

        when {
            item.node.kind == NodeKind.DRAG_START && item.end != null -> {
                val (x1, y1) = jitter(item.node.x, item.node.y, params)
                val (x2, y2) = jitter(item.end.x, item.end.y, params)
                injectSwipe(x1, y1, x2, y2, params.swipeDurationMs) { outcome ->
                    if (gen != generation) return@injectSwipe
                    if (!applyOutcome(outcome, bump = true)) return@injectSwipe
                    if (isFinalAction) stop() else {
                        notePointFinished()
                        scheduleAfter(gen, gapAfter)
                    }
                }
            }
            item.node.kind == NodeKind.DRAG_START -> {
                // Unpaired start (missing END): skip, do not play it as a tap.
                if (isFinalAction) stop() else {
                    notePointFinished()
                    scheduleAfter(gen, gapAfter)
                }
            }
            else -> {
                runClicks(gen, item.node, params, 0, gapAfter, isFinalAction)
            }
        }
    }

    private fun runClicks(
        gen: Int,
        node: TouchNode,
        params: GlobalParams,
        done: Int,
        gapAfter: Long,
        stopWhenDone: Boolean
    ) {
        if (gen != generation || !_status.value.running) return
        if (done >= node.clickCount.coerceAtLeast(1)) {
            if (stopWhenDone) stop() else {
                notePointFinished()
                scheduleAfter(gen, gapAfter)
            }
            return
        }
        val (x, y) = jitter(node.x, node.y, params)
        injectClick(x, y, node.tapDurationMs.coerceAtLeast(1L)) { outcome ->
            if (gen != generation) return@injectClick
            if (!applyOutcome(outcome, bump = true)) return@injectClick
            // No extra delay: injectors are strictly serial.
            // Next tap / interval waits only for completion + gapAfter.
            runClicks(gen, node, params, done + 1, gapAfter, stopWhenDone)
        }
    }

    private fun injectClick(x: Float, y: Float, durationMs: Long, onDone: (InjectOutcome) -> Unit) {
        if (useRootBackend()) {
            RootClickBackend.click(x, y, durationMs) { ok ->
                onDone(if (ok) InjectOutcome.SUCCESS else InjectOutcome.FAILED)
            }
            return
        }
        val service = ClickAccessibilityService.instance
        if (service == null) {
            onDone(InjectOutcome.FAILED)
            return
        }
        dispatcher.click(service, x, y, durationMs, onDone)
    }

    private fun injectSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
        onDone: (InjectOutcome) -> Unit
    ) {
        if (useRootBackend()) {
            RootClickBackend.swipe(x1, y1, x2, y2, durationMs) { ok ->
                onDone(if (ok) InjectOutcome.SUCCESS else InjectOutcome.FAILED)
            }
            return
        }
        val service = ClickAccessibilityService.instance
        if (service == null) {
            onDone(InjectOutcome.FAILED)
            return
        }
        dispatcher.swipe(service, x1, y1, x2, y2, durationMs, onDone)
    }

    /**
     * Point at [finishedIndex] has finished (or -1 before the first).
     * The bar reads [EngineStatus.nextOrder] / [EngineStatus.remainingPoints].
     */
    private fun publishUpcoming(finishedIndex: Int, cycle: Int) {
        val items = buildPlayList()
        val snap = RunProgress.afterPointFinished(
            orders = items.map { it.node.order },
            finishedIndex = finishedIndex,
            cycleIndex = cycle,
            cycleCount = AppStore.params.value.cycleCount
        )
        if (snap.finished) return
        val text = msg(R.string.status_next_remaining, snap.nextOrder, snap.remaining)
        _status.update {
            it.copy(
                countingDown = false,
                countdownSec = 0,
                nextOrder = snap.nextOrder,
                remainingPoints = snap.remaining,
                message = text
            )
        }
    }

    /** After the play-list point that just ran. [playIndex] already points past it. */
    private fun notePointFinished() {
        if (!_status.value.running) return
        publishUpcoming(finishedIndex = playIndex - 1, cycle = cycleIndex)
    }

    private fun scheduleAfter(gen: Int, gap: Long) {
        if (gen != generation || !_status.value.running) return
        val wait = gap.coerceAtLeast(0)
        // Always post onto the main Looper (never recurse synchronously into tick)
        // so 0ms gaps cannot stack-overflow or starve touch events for the Stop button.
        if (wait == 0L) main.post { tick(gen) }
        else main.postDelayed({ tick(gen) }, wait)
    }

    private fun bumpAction() {
        _status.update { it.copy(totalActions = it.totalActions + 1) }
        val n = _status.value.totalActions
        // Avoid notifying every tap (binder cost) — every 8th + first
        if (n == 1 || n % 8 == 0) {
            AppStore.appContext?.let {
                ClickNotification.showRunning(it, msg(R.string.notif_executed, n))
            }
        }
    }

    /**
     * Apply an inject outcome. [SKIPPED] (Accessibility cancelled by a finger
     * after retries) continues the run and does not count as a successful action.
     * Only a hard [FAILED] stops playback.
     */
    private fun applyOutcome(outcome: InjectOutcome, bump: Boolean): Boolean {
        return when (outcome) {
            InjectOutcome.SUCCESS -> {
                consecutiveFails = 0
                if (bump) bumpAction()
                true
            }
            InjectOutcome.SKIPPED -> {
                consecutiveFails = 0
                true
            }
            InjectOutcome.FAILED -> {
                consecutiveFails++
                setError(
                    msg(if (useRootBackend()) R.string.err_root_inject else R.string.err_gesture_failed)
                )
                stop()
                false
            }
        }
    }

    private fun jitter(x: Float, y: Float, params: GlobalParams): Pair<Float, Float> {
        if (!params.jitter) return x to y
        val jx = x + Random.nextInt(-8, 9)
        val jy = y + Random.nextInt(-8, 9)
        val ctx = AppStore.appContext
        if (ctx != null) {
            try {
                val (sw, sh) = ScreenMetrics.realSize(ctx)
                val maxX = (sw - 1).coerceAtLeast(0).toFloat()
                val maxY = (sh - 1).coerceAtLeast(0).toFloat()
                return jx.coerceIn(0f, maxX) to jy.coerceIn(0f, maxY)
            } catch (_: Exception) {
            }
        }
        return jx.coerceAtLeast(0f) to jy.coerceAtLeast(0f)
    }

    private fun setError(msg: String) {
        _status.update { it.copy(lastError = msg) }
    }
}
