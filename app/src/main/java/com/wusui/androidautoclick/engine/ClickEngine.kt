package com.wusui.androidautoclick.engine

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.wusui.androidautoclick.R
import com.wusui.androidautoclick.content.PlayRecord
import com.wusui.androidautoclick.content.PlaybackFacts
import com.wusui.androidautoclick.content.StopReason
import com.wusui.androidautoclick.data.AppStore
import com.wusui.androidautoclick.i18n.LocaleHelper
import com.wusui.androidautoclick.overlay.OffscreenPoints
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.overlay.ScreenSize
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.root.RootStatus
import com.wusui.androidautoclick.service.ClickAccessibilityService
import com.wusui.androidautoclick.service.ClickNotification
import com.wusui.androidautoclick.service.PlaybackNotificationText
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
    private var cursor = PlaybackPlan.PlaybackCursor()
    /** 1-based step currently posted to the run notification; null if none. */
    private var playbackPointIndex: Int? = null
    private var playbackPointTotal: Int = 0
    private var startElapsed = 0L
    private var startWallMs = 0L
    private var lastRecordStamp = 0L
    private var consecutiveFails = 0
    private var screenInteractive = true
    /** Taps already finished on the held point, so a wait resumes that point. */
    private var heldClickDone = 0
    private var targetUnverifiedSaid = false
    private var lastNotifiedStatus = ""
    private var pendingDecision: PlaybackPlan.Decision.Run? = null
    private val pauseGate = RunPauseController()
    private var pausedContinuation: (() -> Unit)? = null
    /** True only while a full start() loop is playing. Step injects one point. */
    private var loopPlayback = false

    private var cachedPlanSource: List<TouchNode>? = null
    private var cachedPlan: List<PlaybackPlan.PlayItem> = emptyList()
    private var cachedFrame: ScreenSize? = null
    private var cachedFrameAt = 0L
    private var lastNotifKey = ""
    private var lastNotifAt = 0L

    fun invalidateFrameCache() {
        cachedFrame = null
        cachedFrameAt = 0L
    }

    private fun cachedPlayItems(): List<PlaybackPlan.PlayItem> {
        val ordered = AppStore.orderedNodes()
        if (ordered === cachedPlanSource) return cachedPlan
        val built = PlaybackPlan.build(ordered)
        cachedPlan = built
        cachedPlanSource = ordered
        return built
    }

    private val stepRun = StepPlayback(
        schedule = { delayMs, action ->
            val gen = generation
            val run = Runnable {
                if (gen != generation) return@Runnable
                action()
            }
            if (delayMs <= 0L) main.post(run) else main.postDelayed(run, delayMs)
        },
        cancelScheduled = { main.removeCallbacksAndMessages(null) },
        inject = { index, onDone -> playSteppedItem(index, onDone) }
    )

    private fun useRootBackend(): Boolean =
        AppStore.clickBackend.value == ClickBackend.ROOT

    fun start(fromOverlay: Boolean = false): Boolean {
        when (EngineSession.requestPlayback(_status.value.running, _status.value.recording)) {
            EngineSession.Start.ALREADY_RUNNING -> return true
            EngineSession.Start.BLOCKED_BY_RECORDING -> {
                setError(msg(R.string.err_stop_recording))
                return false
            }
            EngineSession.Start.PROCEED,
            EngineSession.Start.ALREADY_RECORDING,
            EngineSession.Start.BLOCKED_BY_PLAYBACK -> Unit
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
        val items = cachedPlayItems()
        if (items.isEmpty()) {
            setError(msg(R.string.err_no_points))
            return false
        }
        val outsideAtStart = firstOutsidePoint()
        if (outsideAtStart != null) {
            setError(offscreenMessage(outsideAtStart))
            return false
        }
        generation++
        val gen = generation
        cursor = PlaybackPlan.PlaybackCursor()
        playbackPointIndex = null
        playbackPointTotal = 0
        consecutiveFails = 0
        AppStore.setDeleteMode(false)
        heldClickDone = 0
        targetUnverifiedSaid = false
        lastNotifiedStatus = ""
        pendingDecision = null
        pausedContinuation = null
        pauseGate.beginRun()
        loopPlayback = true
        stepRun.reset()
        ForegroundMonitor.clear()
        invalidateFrameCache()
        lastNotifKey = ""
        lastNotifAt = 0L
        startElapsed = SystemClock.elapsedRealtime()
        startWallMs = System.currentTimeMillis()
        playbackFromOverlay = fromOverlay
        dispatcher.reset()
        RootClickBackend.resetQueue()
        val seconds = StartCountdown.normalize(AppStore.params.value.startCountdownSec)
        val deferForRoot = root && !RootClickBackend.isReady()
        val showCountdownNow = !deferForRoot && seconds > 0
        _status.value = EngineStatus(
            running = true,
            paused = false,
            countingDown = showCountdownNow,
            countdownSec = if (showCountdownNow) seconds else 0,
            message = if (showCountdownNow) msg(R.string.status_countdown, seconds) else msg(R.string.status_running),
            lastError = ""
        )
        refreshStatusNotification()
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
                if (holdIfPaused { launchCountdown(gen, left) }) return@start
                val text = msg(R.string.status_countdown, left)
                _status.update {
                    it.copy(
                        running = true,
                        countingDown = true,
                        countdownSec = left,
                        message = text
                    )
                }
                refreshStatusNotification()
            },
            onFire = {
                if (gen != generation || !_status.value.running) return@start
                if (holdIfPaused { beginPlayback(gen) }) return@start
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
        refreshStatusNotification()
        val arm = if (playbackFromOverlay) 160L else 0L
        if (arm > 0) main.postDelayed({ if (gen == generation && _status.value.running) tick(gen) }, arm)
        else tick(gen)
    }

    fun stop() {
        finish(StopReason.USER, finishedAllCycles = false)
    }

    private fun finish(reason: StopReason, finishedAllCycles: Boolean) {
        val was = _status.value.running
        val snap = _status.value
        val resolved = PlaybackFacts.resolveStopReason(reason, snap.lastError)
        generation++
        countdown.cancel()
        loopPlayback = false
        stepRun.reset()
        dispatcher.reset()
        RootClickBackend.resetQueue()
        main.removeCallbacksAndMessages(null)
        consecutiveFails = 0
        heldClickDone = 0
        targetUnverifiedSaid = false
        lastNotifiedStatus = ""
        pendingDecision = null
        pausedContinuation = null
        pauseGate.stop()
        playbackPointIndex = null
        playbackPointTotal = 0
        ForegroundMonitor.clear()
        _status.update {
            it.copy(
                running = false,
                paused = false,
                countingDown = false,
                countdownSec = 0,
                nextOrder = 0,
                remainingPoints = 0,
                banner = "",
                message = if (was) formatStopSummary(snap.totalActions, resolved) else it.message
            )
        }
        if (was) {
            try {
                AppStore.appendPlay(
                    PlayRecord(
                        id = java.util.UUID.randomUUID().toString(),
                        startedAtEpochMs = startWallMs,
                        endedAtEpochMs = System.currentTimeMillis(),
                        actions = snap.totalActions,
                        cycleOrdinal = (cursor.cycleIndex + 1).coerceAtLeast(1),
                        finishedAllCycles = finishedAllCycles,
                        reason = resolved,
                        error = if (resolved == StopReason.ERROR) snap.lastError else "",
                        label = AppStore.activeSchemeName.value,
                        backend = if (useRootBackend()) PlayRecord.BACKEND_ROOT else PlayRecord.BACKEND_ACCESSIBILITY
                    )
                )
            } catch (_: Exception) {
            }
        }
        refreshStatusNotification()
    }

    /**
     * Inject only the next play-list point, then pause. Does not start the
     * full loop. After the last point, injects nothing and reports finished.
     */
    fun step(fromOverlay: Boolean = false): StepPlayback.Result {
        if (loopPlayback && _status.value.running) return StepPlayback.Result.BUSY
        if (stepRun.busy) return StepPlayback.Result.BUSY
        if (_status.value.recording) {
            setError(msg(R.string.err_stop_recording))
            return StepPlayback.Result.BUSY
        }
        val root = useRootBackend()
        if (!root) {
            if (ClickAccessibilityService.instance == null) {
                setError(msg(R.string.err_need_a11y))
                return StepPlayback.Result.BUSY
            }
        } else if (RootClickBackend.status.value == RootStatus.NOT_DETECTED && !RootClickBackend.isReady()) {
            setError(msg(R.string.err_root_missing))
            return StepPlayback.Result.BUSY
        } else if (RootClickBackend.status.value == RootStatus.DENIED && !RootClickBackend.isReady()) {
            setError(msg(R.string.err_root_denied))
            return StepPlayback.Result.BUSY
        }
        val items = cachedPlayItems()
        if (items.isEmpty()) {
            setError(msg(R.string.err_no_points))
            return StepPlayback.Result.EMPTY
        }
        val outsideAtStart = firstOutsidePoint()
        if (outsideAtStart != null) {
            setError(offscreenMessage(outsideAtStart))
            return StepPlayback.Result.BUSY
        }
        if (stepRun.nextIndex >= items.size) {
            _status.update {
                it.copy(running = false, message = msg(R.string.status_list_finished), lastError = "")
            }
            refreshStatusNotification()
            return StepPlayback.Result.FINISHED
        }
        val item = items[stepRun.nextIndex]
        val delay = StepPlayback.delayBeforeInject(
            intervalToNextMs = item.node.intervalToNextMs,
            fromOverlay = fromOverlay,
            firstPoint = stepRun.nextIndex == 0
        )
        generation++
        val gen = generation
        loopPlayback = false
        consecutiveFails = 0
        heldClickDone = 0
        pausedContinuation = null
        pauseGate.beginRun()
        dispatcher.reset()
        RootClickBackend.resetQueue()
        startElapsed = SystemClock.elapsedRealtime()
        playbackPointTotal = items.size
        playbackPointIndex = stepRun.nextIndex + 1
        _status.value = EngineStatus(
            running = true,
            paused = false,
            message = msg(R.string.status_running),
            lastError = "",
            totalActions = _status.value.totalActions
        )
        refreshStatusNotification()

        fun armStep() {
            if (gen != generation || !_status.value.running) return
            val latest = cachedPlayItems()
            if (latest.isEmpty()) {
                stop(); return
            }
            val result = stepRun.step(latest.size, delay)
            if (result == StepPlayback.Result.FINISHED) {
                pauseAfterStep(finished = true)
            }
        }

        if (root && !RootClickBackend.isReady()) {
            val ctx = AppStore.appContext
            if (ctx == null) {
                setError(msg(R.string.err_need_root))
                stop()
                return StepPlayback.Result.BUSY
            }
            Thread({
                val st = RootClickBackend.ensureReadyBlocking(ctx)
                main.post {
                    if (gen != generation || !_status.value.running) return@post
                    when (st) {
                        RootStatus.AUTHORIZED -> armStep()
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
            }, "root-click-step").start()
            return StepPlayback.Result.SCHEDULED
        }
        armStep()
        return StepPlayback.Result.SCHEDULED
    }

    /**
     * Hold the run: no further point is injected. An in-flight click may
     * finish; the next point stays queued until [resume].
     */
    fun pause() {
        if (!_status.value.running || _status.value.paused) return
        if (!pauseGate.pause()) return
        _status.update { it.copy(paused = true, message = msg(R.string.status_paused)) }
        refreshStatusNotification()
    }

    /** Continue from the point that has not been injected yet. */
    fun resume() {
        if (!_status.value.running || !_status.value.paused) return
        if (!pauseGate.resume()) return
        _status.update { it.copy(paused = false, message = msg(R.string.status_running)) }
        refreshStatusNotification()
        val gen = generation
        val cont = pausedContinuation
        pausedContinuation = null
        main.post {
            if (gen != generation || !_status.value.running || _status.value.paused) return@post
            if (cont != null) cont() else if (loopPlayback) tick(gen)
        }
    }

    fun togglePause() {
        if (!_status.value.running) return
        if (_status.value.paused) resume() else pause()
    }

    private fun holdIfPaused(continuation: () -> Unit): Boolean {
        if (!_status.value.paused) return false
        pausedContinuation = continuation
        return true
    }

    fun toggle(fromOverlay: Boolean = false): Boolean =
        if (_status.value.running) {
            stop(); false
        } else start(fromOverlay)

    private fun formatStopSummary(clicks: Int, reason: StopReason): String {
        val ctx = AppStore.appContext ?: return msg(R.string.status_stopped)
        val summaryReason = when (reason) {
            StopReason.USER -> com.wusui.androidautoclick.engine.StopReason.USER
            StopReason.TIME_LIMIT -> com.wusui.androidautoclick.engine.StopReason.STOP_AFTER
            StopReason.CYCLE_LIMIT -> com.wusui.androidautoclick.engine.StopReason.whenCyclesComplete(
                AppStore.params.value.cycleCount
            )
            StopReason.ERROR, StopReason.EMPTY ->
                com.wusui.androidautoclick.engine.StopReason.UNKNOWN
        }
        val labels = RunStopLabels(
            user = LocaleHelper.str(ctx, R.string.status_stop_reason_user),
            listFinished = LocaleHelper.str(ctx, R.string.status_stop_reason_list),
            stopAfter = LocaleHelper.str(ctx, R.string.status_stop_reason_time),
            repeatFinished = LocaleHelper.str(ctx, R.string.status_stop_reason_repeat),
            withReason = LocaleHelper.str(ctx, R.string.status_stop_summary),
            withoutReason = LocaleHelper.str(ctx, R.string.status_stop_summary_unknown)
        )
        val text = RunStopSummaryFormatter.format(RunStopSummary(clicks, summaryReason), labels)
        return text.ifBlank { msg(R.string.status_stopped) }
    }

    fun clearError() {
        _status.update { it.copy(lastError = "") }
    }

    // ── Recording ──────────────────────────────────────────────

    fun startRecording(clear: Boolean = false): Boolean {
        when (EngineSession.requestRecording(_status.value.running, _status.value.recording)) {
            EngineSession.Start.ALREADY_RECORDING -> return true
            EngineSession.Start.BLOCKED_BY_PLAYBACK -> {
                setError(msg(R.string.err_stop_running))
                return false
            }
            EngineSession.Start.PROCEED,
            EngineSession.Start.ALREADY_RUNNING,
            EngineSession.Start.BLOCKED_BY_RECORDING -> Unit
        }
        if (ClickAccessibilityService.instance == null) {
            setError(msg(R.string.err_need_a11y))
            return false
        }
        if (clear) AppStore.clearNodes()
        lastRecordStamp = SystemClock.elapsedRealtime()
        playbackPointIndex = null
        playbackPointTotal = 0
        _status.update { it.copy(recording = true, lastError = "", message = msg(R.string.status_recording)) }
        refreshStatusNotification()
        return true
    }

    fun stopRecording() {
        if (!_status.value.recording) return
        _status.update { it.copy(recording = false, message = msg(R.string.status_record_done)) }
        refreshStatusNotification()
    }

    fun toggleRecording(): Boolean {
        return if (_status.value.recording) {
            stopRecording(); false
        } else startRecording(clear = AppStore.nodes.value.isEmpty())
    }

    /**
     * Screen off pauses injection so the run does not click the lock screen.
     * Pending delays are dropped. The run stays armed and continues on screen on.
     */
    fun setScreenInteractive(interactive: Boolean) {
        val transition = ScreenGate.onInteractiveChange(
            wasInteractive = screenInteractive,
            nowInteractive = interactive,
            running = _status.value.running
        )
        screenInteractive = interactive
        if (transition.cancelPending) {
            generation++
            countdown.cancel()
            stepRun.stop()
            main.removeCallbacksAndMessages(null)
            dispatcher.reset()
            RootClickBackend.resetQueue()
            if (!loopPlayback && _status.value.running) {
                pauseAfterStep(finished = false)
            }
        }
        if (transition.resumePlayback) {
            val gen = generation
            main.post {
                if (gen != generation || !_status.value.running || !screenInteractive) return@post
                if (!loopPlayback) return@post
                if (_status.value.countingDown) {
                    launchCountdown(gen, _status.value.countdownSec.coerceAtLeast(1))
                } else {
                    tick(gen)
                }
            }
        }
    }

    /** Accessibility went away. Root playback keeps running. Recording cannot. */
    fun onAccessibilityLost() {
        val loss = EngineSession.accessibilityLost(
            usingRoot = useRootBackend(),
            running = _status.value.running,
            recording = _status.value.recording
        )
        if (loss.reportDisconnect) setError(msg(R.string.err_a11y_disconnected))
        if (loss.stopPlayback) stop()
        if (loss.stopRecording) stopRecording()
    }

    fun onAccessibilityClick(x: Float, y: Float) {
        if (!_status.value.recording || !screenInteractive) return
        val now = SystemClock.elapsedRealtime()
        val gap = RecordGap.between(
            hasPrevious = AppStore.nodes.value.isNotEmpty(),
            nowMs = now,
            lastStampMs = lastRecordStamp
        )
        lastRecordStamp = now
        AppStore.appendRecordedClick(x, y, gap)
    }

    // ── Playback ───────────────────────────────────────────────

    private fun stillCurrent(gen: Int): Boolean =
        RunControl.callbackStillCurrent(gen, generation, _status.value.running && screenInteractive)

    private fun pauseAfterStep(finished: Boolean) {
        loopPlayback = false
        consecutiveFails = 0
        playbackPointIndex = null
        playbackPointTotal = 0
        _status.update {
            it.copy(
                running = false,
                countingDown = false,
                countdownSec = 0,
                banner = "",
                message = if (finished) msg(R.string.status_list_finished) else msg(R.string.status_stopped),
                lastError = ""
            )
        }
        refreshStatusNotification()
    }

    private var stepResumeIndex: Int? = null
    private var stepResumeDone: (() -> Unit)? = null

    private fun playSteppedItem(index: Int, onDone: () -> Unit) {
        val gen = generation
        stepResumeIndex = index
        stepResumeDone = onDone
        if (gen != generation || !_status.value.running || loopPlayback || !screenInteractive) return
        if (holdIfPaused { playSteppedItem(index, onDone) }) return
        val root = useRootBackend()
        if (root) {
            if (!RootClickBackend.isReady()) {
                setError(msg(R.string.err_root_disconnected)); stop(); return
            }
        } else if (ClickAccessibilityService.instance == null) {
            setError(msg(R.string.err_a11y_disconnected)); stop(); return
        }
        val items = cachedPlayItems()
        if (index !in items.indices) {
            stepRun.stop()
            pauseAfterStep(finished = true)
            return
        }
        val item = items[index]
        val outsideNow = firstOutsideForItem(item)
        if (outsideNow != null) {
            setError(offscreenMessage(outsideNow))
            stop()
            return
        }
        val params = AppStore.params.value
        playbackPointIndex = index + 1
        playbackPointTotal = items.size
        _status.update {
            it.copy(
                currentOrder = item.node.order,
                cycleIndex = 0,
                message = msg(R.string.status_cycle_order, 1, item.node.order)
            )
        }
        refreshStatusNotification()
        fun finishPoint() {
            if (gen != generation) return
            onDone()
            pauseAfterStep(finished = false)
        }
        when (item.action) {
            PlaybackPlan.Action.SWIPE -> {
                val end = item.end
                if (end == null) {
                    finishPoint()
                } else {
                    if (holdIfTargetBlocks(gen, clicksDone = 0)) return
                    val (x1, y1) = jitter(item.node.x, item.node.y, params)
                    val (x2, y2) = jitter(end.x, end.y, params)
                    injectSwipe(x1, y1, x2, y2, params.swipeDurationMs) { outcome ->
                        if (!stillCurrent(gen)) return@injectSwipe
                        if (!applyOutcome(outcome, bump = true)) return@injectSwipe
                        finishPoint()
                    }
                }
            }
            PlaybackPlan.Action.SKIP -> finishPoint()
            PlaybackPlan.Action.CLICKS -> {
                val resumeDone = heldClickDone
                heldClickDone = 0
                runStepClicks(gen, item.node, params, resumeDone, ::finishPoint)
            }
        }
    }

    private fun runStepClicks(
        gen: Int,
        node: TouchNode,
        params: GlobalParams,
        done: Int,
        onDone: () -> Unit
    ) {
        if (!stillCurrent(gen) || loopPlayback) return
        if (holdIfPaused { runStepClicks(gen, node, params, done, onDone) }) return
        if (done >= RepeatCount.resolve(node.clickCount)) {
            onDone()
            return
        }
        if (holdIfTargetBlocks(gen, clicksDone = done)) return
        val (x, y) = jitter(node.x, node.y, params)
        injectClick(x, y, node.tapDurationMs.coerceAtLeast(1L)) { outcome ->
            if (!stillCurrent(gen)) return@injectClick
            if (!applyOutcome(outcome, bump = true)) return@injectClick
            runStepClicks(gen, node, params, done + 1, onDone)
        }
    }

    private fun tick(gen: Int) {
        if (!stillCurrent(gen) || !loopPlayback) return
        if (holdIfPaused { tick(gen) }) return
        val root = useRootBackend()
        if (root) {
            if (!RootClickBackend.isReady()) {
                setError(msg(R.string.err_root_disconnected)); stop(); return
            }
        } else if (ClickAccessibilityService.instance == null) {
            setError(msg(R.string.err_a11y_disconnected)); stop(); return
        }
        val params = AppStore.params.value
        val elapsed = SystemClock.elapsedRealtime() - startElapsed
        if (RunTiming.deadlineReached(params.stopAfterMs, elapsed)) {
            finish(StopReason.TIME_LIMIT, finishedAllCycles = false); return
        }
        if (pendingDecision == null && holdIfTargetBlocks(gen, clicksDone = 0)) return
        val resumeDone = heldClickDone
        heldClickDone = 0
        val items = cachedPlayItems()
        var nextCursor = cursor
        val decision = pendingDecision ?: run {
            val (advancedCursor, advanced) = PlaybackPlan.advance(cursor, items, params.cycleCount)
            nextCursor = advancedCursor
            advanced
        }
        pendingDecision = null
        when (decision) {
            PlaybackPlan.Decision.StopEmpty -> {
                finish(StopReason.EMPTY, finishedAllCycles = false); return
            }
            PlaybackPlan.Decision.StopDone -> {
                finish(StopReason.CYCLE_LIMIT, finishedAllCycles = true); return
            }
            is PlaybackPlan.Decision.Run -> {
                cursor = nextCursor
                val item = decision.item
                val outsideNow = firstOutsideForItem(item)
                if (outsideNow != null) {
                    setError(offscreenMessage(outsideNow))
                    finish(StopReason.ERROR, finishedAllCycles = false)
                    return
                }
                playbackPointTotal = items.size
                val step = items.indexOfFirst { it.node.id == item.node.id }
                playbackPointIndex = if (step >= 0) step + 1 else null
                val unchecked = targetUnverifiedSaid &&
                    AppStore.targetApp.value != null &&
                    ForegroundMonitor.peek() is ForegroundSnapshot.Unknown
                _status.update {
                    it.copy(
                        currentOrder = item.node.order,
                        cycleIndex = decision.cycleIndex,
                        countingDown = false,
                        message = msg(R.string.status_cycle_order, decision.cycleIndex + 1, item.node.order),
                        banner = if (unchecked) msg(R.string.status_target_unchecked) else ""
                    )
                }
                refreshStatusNotification()
                when (item.action) {
                    PlaybackPlan.Action.SWIPE -> {
                        val end = item.end
                        if (end == null) {
                            finishStep(gen, decision)
                        } else {
                            val (x1, y1) = jitter(item.node.x, item.node.y, params)
                            val (x2, y2) = jitter(end.x, end.y, params)
                            if (holdIfTargetBlocks(gen, clicksDone = 0, decision = decision)) return
                            injectSwipe(x1, y1, x2, y2, params.swipeDurationMs) { outcome ->
                                if (!stillCurrent(gen)) return@injectSwipe
                                if (!applyOutcome(outcome, bump = true)) return@injectSwipe
                                finishStep(gen, decision)
                            }
                        }
                    }
                    PlaybackPlan.Action.SKIP -> finishStep(gen, decision)
                    PlaybackPlan.Action.CLICKS -> runClicks(gen, item.node, params, resumeDone, decision)
                }
            }
        }
    }

    private fun finishStep(gen: Int, decision: PlaybackPlan.Decision.Run) {
        if (!stillCurrent(gen)) return
        if (holdIfPaused { finishStep(gen, decision) }) return
        notePointFinished()
        if (decision.stopWhenDone) stop() else scheduleAfter(gen, decision.gapAfterMs)
    }

    private fun runClicks(
        gen: Int,
        node: TouchNode,
        params: GlobalParams,
        done: Int,
        decision: PlaybackPlan.Decision.Run
    ) {
        if (!stillCurrent(gen)) return
        if (holdIfPaused { runClicks(gen, node, params, done, decision) }) return
        val elapsed = SystemClock.elapsedRealtime() - startElapsed
        if (RunTiming.deadlineReached(AppStore.params.value.stopAfterMs, elapsed)) {
            finish(StopReason.TIME_LIMIT, finishedAllCycles = false); return
        }
        if (done >= RepeatCount.resolve(node.clickCount)) {
            finishStep(gen, decision)
            return
        }
        if (holdIfTargetBlocks(gen, clicksDone = done, decision = decision)) return
        val (x, y) = jitter(node.x, node.y, params)
        injectClick(x, y, node.tapDurationMs.coerceAtLeast(1L)) { outcome ->
            if (!stillCurrent(gen)) return@injectClick
            if (!applyOutcome(outcome, bump = true)) return@injectClick
            // No extra delay: injectors are strictly serial.
            // Next tap / interval waits only for completion + the step gap.
            runClicks(gen, node, params, done + 1, decision)
        }
    }

    private fun injectClick(x: Float, y: Float, durationMs: Long, onDone: (InjectOutcome) -> Unit) {
        if (InjectTarget.point(x, y) == null) {
            onDone(InjectOutcome.SKIPPED)
            return
        }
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
        if (InjectTarget.point(x1, y1) == null || InjectTarget.point(x2, y2) == null) {
            onDone(InjectOutcome.SKIPPED)
            return
        }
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
        val items = cachedPlayItems()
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
        val items = cachedPlayItems()
        val finished = items.indexOfLast { it.node.id in cursor.playedIds }
        publishUpcoming(finishedIndex = finished, cycle = cursor.cycleIndex)
    }

    private fun scheduleAfter(gen: Int, gap: Long) {
        if (!stillCurrent(gen)) return
        if (holdIfPaused { scheduleAfter(gen, gap) }) return
        val elapsed = SystemClock.elapsedRealtime() - startElapsed
        when (val plan = RunTiming.planGap(AppStore.params.value.stopAfterMs, elapsed, gap)) {
            RunTiming.GapPlan.StopNow -> stop()
            is RunTiming.GapPlan.StopAfter -> postEngine(gen, plan.waitMs) { stop() }
            is RunTiming.GapPlan.Continue -> postEngine(gen, plan.waitMs) { tick(gen) }
        }
    }

    /**
     * Always hop through the main looper so a 0ms gap cannot recurse into [tick].
     * Long waits are sliced so a single [Handler.postDelayed] delay cannot overflow.
     */
    private fun postEngine(gen: Int, waitMs: Long, block: () -> Unit) {
        if (!stillCurrent(gen)) return
        if (waitMs <= 0L) {
            main.post {
                if (stillCurrent(gen)) block()
            }
            return
        }
        val slice = minOf(waitMs, 60_000L)
        main.postDelayed({
            if (!stillCurrent(gen)) return@postDelayed
            val rest = waitMs - slice
            if (rest > 0L) postEngine(gen, rest, block) else block()
        }, slice)
    }

    private fun bumpAction() {
        _status.update { it.copy(totalActions = it.totalActions + 1) }
    }

    /**
     * Refresh the overlay foreground notification in place and, while a step
     * is running, the existing playback notification. Both keep their ids.
     * Stopping cancels the playback notification and puts the foreground
     * notification back on the overlay idle line.
     * Countdown and target-wait banners stay on the same notification ids.
     */
    fun refreshStatusNotification() {
        val ctx = AppStore.appContext ?: return
        val st = _status.value
        val now = SystemClock.elapsedRealtime()
        fun emitRunning(key: String, body: String, throttle: Boolean = false) {
            if (key == lastNotifKey) return
            if (throttle && now - lastNotifAt < 500L && lastNotifKey.startsWith("pt:")) return
            lastNotifKey = key
            lastNotifAt = now
            ClickNotification.showRunning(ctx, body)
            ClickNotification.updateForeground(ctx, body)
        }
        if (st.running && st.banner.isNotBlank()) {
            emitRunning("banner:${st.banner}", st.banner)
            return
        }
        if (st.running && st.paused) {
            val body = msg(R.string.status_paused)
            emitRunning("paused:$body", body)
            return
        }
        if (st.running && st.countingDown && st.countdownSec > 0) {
            val body = st.message.ifBlank { msg(R.string.status_countdown, st.countdownSec) }
            emitRunning("cd:${st.countdownSec}:$body", body)
            return
        }
        when (val decision = PlaybackNotificationText.decide(
            running = st.running,
            recording = st.recording,
            pointIndex = playbackPointIndex,
            pointTotal = playbackPointTotal
        )) {
            is PlaybackNotificationText.Decision.Point -> {
                val body = ClickNotification.progressText(ctx, decision)
                emitRunning("pt:${decision.index}/${decision.total}", body, throttle = true)
            }
            PlaybackNotificationText.Decision.Recording,
            PlaybackNotificationText.Decision.Idle -> {
                val body = ClickNotification.progressText(ctx, decision)
                val key = "idle:${st.recording}:$body"
                if (key == lastNotifKey) return
                lastNotifKey = key
                lastNotifAt = now
                ClickNotification.cancel(ctx)
                ClickNotification.updateForeground(ctx, body)
            }
            PlaybackNotificationText.Decision.Pending -> {
                val body = msg(R.string.status_running)
                emitRunning("pending:$body", body)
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
                if (ClickHapticPolicy.shouldRequestTick(AppStore.clickHaptic.value, outcome)) {
                    ClickHaptic.onSuccessfulInject()
                }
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

    private data class OutsideHit(
        val index: Int,
        val x: Float,
        val y: Float,
        val frame: ScreenSize
    )

    /**
     * First stored point outside the current frame, or null if every point
     * is inside or the frame cannot be read.
     */
    private fun firstOutsidePoint(): OutsideHit? {
        val screen = currentFrameOrNull() ?: return null
        for (node in AppStore.orderedNodes()) {
            if (!screen.containsPoint(node.x, node.y)) {
                return OutsideHit(node.order, node.x, node.y, screen)
            }
        }
        return null
    }

    /** Next inject target: the click node, or either end of a drag pair. */
    private fun firstOutsideForItem(item: PlaybackPlan.PlayItem): OutsideHit? {
        val screen = currentFrameOrNull() ?: return null
        if (!screen.containsPoint(item.node.x, item.node.y)) {
            return OutsideHit(item.node.order, item.node.x, item.node.y, screen)
        }
        val end = item.end
        if (end != null && !screen.containsPoint(end.x, end.y)) {
            return OutsideHit(end.order, end.x, end.y, screen)
        }
        return null
    }

    private fun offscreenMessage(hit: OutsideHit): String =
        OffscreenPoints.refusalMessage(
            AppStore.language.value,
            hit.index,
            hit.x,
            hit.y,
            hit.frame.width,
            hit.frame.height
        )

    private fun currentFrameOrNull(): ScreenSize? {
        val now = SystemClock.elapsedRealtime()
        val hit = cachedFrame
        if (hit != null && now - cachedFrameAt < 800L) return hit
        val ctx = AppStore.appContext ?: return null
        return try {
            val frame = ScreenMetrics.currentFrame(ctx)
            if (frame.width > 0 && frame.height > 0) {
                cachedFrame = frame
                cachedFrameAt = now
                frame
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun jitter(x: Float, y: Float, params: GlobalParams): Pair<Float, Float> {
        if (!params.jitter) return x to y
        val jx = x + Random.nextInt(-8, 9)
        val jy = y + Random.nextInt(-8, 9)
        val frame = currentFrameOrNull()
        if (frame != null) {
            val maxX = (frame.width - 1).coerceAtLeast(0).toFloat()
            val maxY = (frame.height - 1).coerceAtLeast(0).toFloat()
            return jx.coerceIn(0f, maxX) to jy.coerceIn(0f, maxY)
        }
        return jx.coerceAtLeast(0f) to jy.coerceAtLeast(0f)
    }

    /**
     * @return true when the point is held and a slow re-check is scheduled.
     * Stop, screen-off, and cancel still drop the callback immediately.
     */
    private fun holdIfTargetBlocks(
        gen: Int,
        clicksDone: Int,
        decision: PlaybackPlan.Decision.Run? = null
    ): Boolean {
        if (!stillCurrent(gen)) return true
        val target = AppStore.targetApp.value ?: return false
        return when (TargetWait.permission(target.packageName, ForegroundMonitor.latest(useRootBackend()))) {
            TargetWait.Permission.ALLOW -> false
            TargetWait.Permission.UNVERIFIED -> {
                if (!targetUnverifiedSaid) noteTargetUnchecked()
                false
            }
            TargetWait.Permission.WAIT -> {
                heldClickDone = clicksDone
                pendingDecision = decision
                showWaiting(target)
                scheduleTargetRecheck(gen)
                true
            }
        }
    }

    /**
     * Re-check on a slow poll. Stop-after still fires at its deadline, which may
     * be sooner than [TargetWait.WAIT_MS]; that tick stops before injecting.
     */
    private fun scheduleTargetRecheck(gen: Int) {
        val params = AppStore.params.value
        val wait = if (params.stopAfterMs > 0) {
            val remain = params.stopAfterMs - (SystemClock.elapsedRealtime() - startElapsed)
            if (remain <= 0L) {
                finish(StopReason.TIME_LIMIT, finishedAllCycles = false)
                return
            }
            remain.coerceAtMost(TargetWait.WAIT_MS)
        } else {
            TargetWait.WAIT_MS
        }
        main.postDelayed({
            if (!stillCurrent(gen)) return@postDelayed
            if (loopPlayback) {
                tick(gen)
            } else {
                val index = stepResumeIndex
                val done = stepResumeDone
                if (index != null && done != null) playSteppedItem(index, done)
            }
        }, wait.coerceAtLeast(1L))
    }

    private fun showWaiting(target: TargetApp?) {
        val label = target?.label?.trim().orEmpty().ifBlank { target?.packageName.orEmpty() }
        val text = msg(R.string.status_waiting_app, label)
        _status.update { it.copy(message = text, banner = text) }
        notifyStatus(text)
    }

    private fun noteTargetUnchecked() {
        targetUnverifiedSaid = true
        val text = msg(R.string.status_target_unchecked)
        _status.update { it.copy(message = text, banner = text) }
        notifyStatus(text)
    }

    private fun notifyStatus(text: String) {
        if (text.isEmpty() || text == lastNotifiedStatus) return
        lastNotifiedStatus = text
        refreshStatusNotification()
    }

    private fun setError(msg: String) {
        _status.update { it.copy(lastError = msg) }
    }
}
