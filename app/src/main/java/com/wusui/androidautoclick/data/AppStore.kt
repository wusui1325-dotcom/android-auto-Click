package com.wusui.androidautoclick.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import java.io.File
import com.wusui.androidautoclick.content.PlayLogCodec
import com.wusui.androidautoclick.content.PlayRecord
import com.wusui.androidautoclick.content.SchemeLibrary
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.ClickPresets
import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.NodeReorder
import com.wusui.androidautoclick.engine.PlaybackPlan
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.StartCountdown
import com.wusui.androidautoclick.engine.TargetApp
import com.wusui.androidautoclick.engine.TouchNode
import com.wusui.androidautoclick.overlay.OverlayGeometry
import com.wusui.androidautoclick.overlay.PointDuplicate
import com.wusui.androidautoclick.overlay.PointFrame
import com.wusui.androidautoclick.overlay.PointLock
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.overlay.ScreenSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Live session + saved schemes. Replaces the old SettingsRepository pile.
 */
object AppStore {

    private const val PREF = "autoclick_v3"
    private const val KEY_LIVE = "liveSession"
    private const val SCHEMES_FILE = "schemes.json"
    private const val LIVE_FILE = "live-session.json"
    private var prefs: SharedPreferences? = null
    var appContext: Context? = null
        private set

    private val _type = MutableStateFlow(SessionType.SINGLE)
    val sessionType: StateFlow<SessionType> = _type.asStateFlow()

    private val _nodes = MutableStateFlow<List<TouchNode>>(emptyList())
    val nodes: StateFlow<List<TouchNode>> = _nodes.asStateFlow()

    @Volatile
    private var cachedOrderSource: List<TouchNode>? = null
    @Volatile
    private var cachedOrdered: List<TouchNode> = emptyList()

    private val persistExec = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "autoclick-store").apply { isDaemon = true }
    }
    private val liveWriteLock = Any()
    private var pendingLiveWrite: ScheduledFuture<*>? = null

    private val _params = MutableStateFlow(GlobalParams())
    val params: StateFlow<GlobalParams> = _params.asStateFlow()

    private val _schemes = MutableStateFlow<Map<String, Scheme>>(emptyMap())
    val schemes: StateFlow<Map<String, Scheme>> = _schemes.asStateFlow()

    private val _sessionOpen = MutableStateFlow(false)
    val sessionOpen: StateFlow<Boolean> = _sessionOpen.asStateFlow()

    private val _deleteMode = MutableStateFlow(false)
    val deleteMode: StateFlow<Boolean> = _deleteMode.asStateFlow()

    /** true = vertical control bar */
    private val _barVertical = MutableStateFlow(false)
    val barVertical: StateFlow<Boolean> = _barVertical.asStateFlow()

    /** App UI language tag: zh-Hant / zh-Hans / en */
    private val _language = MutableStateFlow("zh-TW")
    val language: StateFlow<String> = _language.asStateFlow()

    /** Click injection backend. Default is Accessibility; Root is opt-in. */
    private val _clickBackend = MutableStateFlow(ClickBackend.ACCESSIBILITY)
    val clickBackend: StateFlow<ClickBackend> = _clickBackend.asStateFlow()

    /** Screen the live points were written on. MIXED disables a whole-set scale. */
    private val _pointFrame = MutableStateFlow(PointFrame.UNKNOWN)
    val pointFrame: StateFlow<PointFrame> = _pointFrame.asStateFlow()

    private val _orientationHintDismissed = MutableStateFlow(false)
    val orientationHintDismissed: StateFlow<Boolean> = _orientationHintDismissed.asStateFlow()

    /** Name of the scheme currently on screen. Empty when the points are unsaved. */
    private val _activeSchemeName = MutableStateFlow("")
    val activeSchemeName: StateFlow<String> = _activeSchemeName.asStateFlow()

    private val _playLog = MutableStateFlow<List<PlayRecord>>(emptyList())
    val playLog: StateFlow<List<PlayRecord>> = _playLog.asStateFlow()

    /**
     * When true, volume-down during an active run stops playback and recording
     * and that press does not change the media volume. Default off.
     */
    private val _volumeDownStop = MutableStateFlow(false)
    val volumeDownStop: StateFlow<Boolean> = _volumeDownStop.asStateFlow()

    /** Null means no target: a run injects exactly as it does without this gate. */
    private val _targetApp = MutableStateFlow<TargetApp?>(null)
    val targetApp: StateFlow<TargetApp?> = _targetApp.asStateFlow()

    /**
     * When true, dragging a marker does not change that point's coordinates.
     * Process-scoped so hide/show of the overlay keeps the toggle.
     * Default unlocked.
     */
    private val _pointsLocked = MutableStateFlow(PointLock.DEFAULT_LOCKED)
    val pointsLocked: StateFlow<Boolean> = _pointsLocked.asStateFlow()

    /** Short tick when a click actually injects. Default on. */
    private val _clickHaptic = MutableStateFlow(true)
    val clickHaptic: StateFlow<Boolean> = _clickHaptic.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        loadSchemes()
        loadParams()
        loadLiveSession()
        loadPlayLog()
        _barVertical.value = prefs?.getBoolean("barVertical", false) ?: false
        _barSize.value = (prefs?.getInt("barSize", 1) ?: 1).coerceIn(0, 2)
        val savedLang = prefs?.getString("appLanguage", null)
        _language.value = com.wusui.androidautoclick.i18n.AppLang.fromTag(savedLang).tag
        _clickBackend.value = parseBackend(prefs?.getString("clickBackend", null))
        _orientationHintDismissed.value = prefs?.getBoolean("orientationHintDismissed", false) ?: false
        _volumeDownStop.value = prefs?.getBoolean("volumeDownStop", false) ?: false
        _targetApp.value = loadTargetApp()
        _clickHaptic.value = prefs?.getBoolean("clickHaptic", true) ?: true
    }

    fun dismissOrientationHint() {
        _orientationHintDismissed.value = true
        prefs?.edit()?.putBoolean("orientationHintDismissed", true)?.apply()
    }

    fun setVolumeDownStop(enabled: Boolean) {
        _volumeDownStop.value = enabled
        prefs?.edit()?.putBoolean("volumeDownStop", enabled)?.apply()
    }

    fun setTargetApp(app: TargetApp?) {
        val clean = app?.let {
            val pkg = it.packageName.trim()
            if (pkg.isEmpty()) null else TargetApp(pkg, it.label.trim().ifBlank { pkg })
        }
        _targetApp.value = clean
        prefs?.edit()?.apply {
            if (clean == null) {
                remove("targetPkg")
                remove("targetLabel")
            } else {
                putString("targetPkg", clean.packageName)
                putString("targetLabel", clean.label)
            }
        }?.apply()
    }

    private fun loadTargetApp(): TargetApp? {
        val pkg = prefs?.getString("targetPkg", null)?.trim().orEmpty()
        if (pkg.isEmpty()) return null
        val label = prefs?.getString("targetLabel", null)?.trim().orEmpty().ifBlank { pkg }
        return TargetApp(pkg, label)
    }

    fun setClickHaptic(on: Boolean) {
        _clickHaptic.value = on
        prefs?.edit()?.putBoolean("clickHaptic", on)?.apply()
    }

    fun applyPreset(preset: ClickPresets.Preset) {
        updateParams { ClickPresets.applyParams(it, preset) }
        if (_nodes.value.isNotEmpty()) {
            _nodes.update { list -> list.map { ClickPresets.applyNode(it, preset) } }
            persistLiveSession()
        }
    }

    fun setClickBackend(backend: ClickBackend) {
        _clickBackend.value = backend
        prefs?.edit()?.putString("clickBackend", backend.name)?.apply()
    }

    private fun parseBackend(raw: String?): ClickBackend =
        if (raw == ClickBackend.ROOT.name) ClickBackend.ROOT else ClickBackend.ACCESSIBILITY

    fun setLanguage(tag: String) {
        val normalized = com.wusui.androidautoclick.i18n.AppLang.fromTag(tag).tag
        _language.value = normalized
        prefs?.edit()?.putString("appLanguage", normalized)?.apply()
        com.wusui.androidautoclick.i18n.LocaleHelper.apply(normalized)
    }


    fun setBarVertical(vertical: Boolean) {
        _barVertical.value = vertical
        prefs?.edit()?.putBoolean("barVertical", vertical)?.apply()
    }

    /** 0=小 1=中 2=大 */
    private val _barSize = MutableStateFlow(1)
    val barSize: StateFlow<Int> = _barSize.asStateFlow()

    fun setBarSize(size: Int) {
        val s = size.coerceIn(0, 2)
        _barSize.value = s
        prefs?.edit()?.putInt("barSize", s)?.apply()
    }

    fun beginSession(type: SessionType, metricsContext: Context? = null) {
        _type.value = type
        _deleteMode.value = false
        _sessionOpen.value = true
        _activeSchemeName.value = ""
        val (sw, sh) = currentScreen(metricsContext)
        val cx = if (sw > 1) sw / 2f else 540f
        val cy = if (sh > 1) sh / 2f else 960f
        when (type) {
            SessionType.SINGLE -> {
                val tap = _params.value.tapDurationMs.coerceAtLeast(1)
                _nodes.value = listOf(
                    TouchNode(order = 1, x = cx, y = cy, intervalToNextMs = 200, clickCount = 1, tapDurationMs = tap)
                )
            }
            SessionType.MULTI -> {
                val tap = _params.value.tapDurationMs.coerceAtLeast(1)
                _nodes.value = listOf(
                    TouchNode(order = 1, x = cx, y = cy, intervalToNextMs = 200, clickCount = 1, tapDurationMs = tap)
                )
            }
            SessionType.RECORD -> {
                _nodes.value = emptyList()
            }
        }
        _pointFrame.value = if (sw > 1 && sh > 1) PointFrame(sw, sh) else PointFrame.UNKNOWN
        lastAddedPointUndo.clear()
        persistLiveSession(durable = true)
    }

    fun endSession() {
        _sessionOpen.value = false
        _deleteMode.value = false
        _nodes.value = emptyList()
        _pointFrame.value = PointFrame.UNKNOWN
        _activeSchemeName.value = ""
        lastAddedPointUndo.clear()
        persistLiveSession(durable = true)
    }

    fun setParams(p: GlobalParams) {
        _params.value = p.sanitized()
        persistParams()
    }

    fun updateParams(transform: (GlobalParams) -> GlobalParams) {
        setParams(transform(_params.value))
    }

    fun setDeleteMode(on: Boolean) {
        _deleteMode.value = on
    }

    fun setPointsLocked(on: Boolean) {
        _pointsLocked.value = on
    }

    private val lastAddedPointUndo = LastAddedPointUndo()

    fun canUndoLastAddedPoint(): Boolean = lastAddedPointUndo.canUndo

    /**
     * Append a copy of [id] with the same interval, tap duration, click count,
     * and kind. The copy is offset +24,+24 and clamped inside [screenW]×[screenH].
     * The original and every other point stay put.
     */
    fun duplicateNode(id: String, screenW: Int, screenH: Int): TouchNode? {
        val source = _nodes.value.find { it.id == id } ?: return null
        lastAddedPointUndo.rememberBeforeAdd(_nodes.value)
        val next = (_nodes.value.maxOfOrNull { it.order } ?: 0) + 1
        val copy = PointDuplicate.copyOf(source, screenW, screenH, next)
        _nodes.update { it + copy }
        renumber()
        notePointWrittenOn(screenW, screenH)
        persistLiveSession()
        return _nodes.value.find { it.id == copy.id } ?: copy
    }

    fun addClickPoint(x: Float, y: Float): TouchNode {
        lastAddedPointUndo.rememberBeforeAdd(_nodes.value)
        val next = (_nodes.value.maxOfOrNull { it.order } ?: 0) + 1
        val node = TouchNode(
            order = next, x = x, y = y,
            tapDurationMs = _params.value.tapDurationMs.coerceAtLeast(1)
        )
        _nodes.update { it + node }
        renumber()
        notePointWrittenOn()
        persistLiveSession()
        return node
    }

    fun addDragGroup(x1: Float, y1: Float, x2: Float, y2: Float) {
        lastAddedPointUndo.rememberBeforeAdd(_nodes.value)
        val gid = UUID.randomUUID().toString()
        val base = (_nodes.value.maxOfOrNull { it.order } ?: 0)
        val gap = PlaybackPlan.DEFAULT_DRAG_START_GAP
        val start = TouchNode(
            order = base + 1, x = x1, y = y1,
            kind = NodeKind.DRAG_START, groupId = gid, intervalToNextMs = gap, clickCount = 1
        )
        val end = TouchNode(
            order = base + 2, x = x2, y = y2,
            kind = NodeKind.DRAG_END, groupId = gid, intervalToNextMs = gap, clickCount = 1
        )
        _nodes.update { it + start + end }
        renumber()
        notePointWrittenOn()
        persistLiveSession()
    }

    fun updateNode(id: String, transform: (TouchNode) -> TouchNode) {
        _nodes.update { list -> list.map { if (it.id == id) transform(it) else it } }
        persistLiveSession()
    }

    fun moveNode(id: String, x: Float, y: Float) {
        _nodes.update { list -> list.map { if (it.id == id) it.copy(x = x, y = y) else it } }
        notePointWrittenOn()
        persistLiveSession()
    }

    /** Swap this point (or its drag group) with the previous play unit. No-op while a run is active. */
    fun moveNodeUp(id: String, runActive: Boolean) {
        if (runActive) return
        _nodes.value = NodeReorder.moveUp(_nodes.value, id, runActive)
        persistLiveSession()
    }

    /** Swap this point (or its drag group) with the next play unit. No-op while a run is active. */
    fun moveNodeDown(id: String, runActive: Boolean) {
        if (runActive) return
        _nodes.value = NodeReorder.moveDown(_nodes.value, id, runActive)
        persistLiveSession()
    }

    fun removeNodeOrGroup(id: String) {
        val target = _nodes.value.find { it.id == id } ?: return
        _nodes.update { list ->
            if (target.groupId != null) list.filter { it.groupId != target.groupId }
            else list.filter { it.id != id }
        }
        renumber()
        _deleteMode.value = false
        lastAddedPointUndo.clear()
        persistLiveSession()
    }

    fun clearNodes() {
        _nodes.value = emptyList()
        lastAddedPointUndo.clear()
        persistLiveSession()
    }

    /**
     * Restore the node list to the state before the most recent add.
     * No-op when there is nothing to undo, or [runActive] is true.
     */
    fun undoLastAddedPoint(runActive: Boolean): Boolean {
        val restored = lastAddedPointUndo.undo(runActive) ?: return false
        _nodes.value = restored
        persistLiveSession()
        return true
    }

    /**
     * Writes the wait after [id] (and its drag partner, if any) plus this
     * marker's own tap length and repeat count.
     */
    fun setNodeTiming(id: String, intervalMs: Long, tapDurationMs: Long, clickCount: Int) {
        _nodes.update { list ->
            val withGap = PlaybackPlan.writeInterval(list, id, intervalMs)
            withGap.map { n ->
                if (n.id == id) {
                    n.copy(
                        tapDurationMs = tapDurationMs.coerceAtLeast(1L),
                        clickCount = clickCount.coerceAtLeast(1)
                    )
                } else {
                    n
                }
            }
        }
        persistLiveSession()
    }

    fun appendRecordedClick(x: Float, y: Float, gapMs: Long) {
        lastAddedPointUndo.rememberBeforeAdd(_nodes.value)
        val tap = _params.value.tapDurationMs.coerceAtLeast(1)
        val gap = gapMs.coerceAtLeast(0)
        _nodes.update { list ->
            val base = if (list.isEmpty()) {
                list
            } else {
                val anchor = PlaybackPlan.trailingGapAnchorId(list)
                if (anchor == null) list else PlaybackPlan.writeInterval(list, anchor, gap)
            }
            val next = (base.maxOfOrNull { it.order } ?: 0) + 1
            base + TouchNode(order = next, x = x, y = y, tapDurationMs = tap)
        }
        renumber()
        notePointWrittenOn()
        persistLiveSession()
    }

    /**
     * Scale every point from the screen they were written on into [screenW]×[screenH].
     * Refuses when that would move points the user already dragged after a rotation.
     */
    fun reflowPointsTo(screenW: Int, screenH: Int): Boolean {
        if (screenW <= 1 || screenH <= 1) return false
        val nodes = _nodes.value
        if (nodes.isEmpty()) return false
        val source = reflowSource(screenW, screenH) ?: return false
        _nodes.value = nodes.map { n ->
            val (x, y) = OverlayGeometry.reflowPoint(n.x, n.y, source.first, source.second, screenW, screenH)
            n.copy(x = x, y = y)
        }
        _pointFrame.value = PointFrame(screenW, screenH)
        persistLiveSession()
        return true
    }

    fun reflowSource(screenW: Int, screenH: Int): Pair<Int, Int>? {
        val frame = _pointFrame.value
        return OverlayGeometry.frameForReflow(
            frame.width,
            frame.height,
            _nodes.value.map { it.x to it.y },
            screenW,
            screenH
        )
    }

    /** Move one point to the nearest pixel still inside the current screen. */
    fun pullNodeOnto(id: String, screenW: Int, screenH: Int, margin: Int = 28): Boolean {
        if (screenW <= 1 || screenH <= 1) return false
        val node = _nodes.value.find { it.id == id } ?: return false
        val (x, y) = OverlayGeometry.pullIntoScreen(node.x, node.y, ScreenSize(screenW, screenH), margin)
        if (x == node.x && y == node.y) return false
        updateNode(id) { it.copy(x = x, y = y) }
        notePointWrittenOn(screenW, screenH)
        persistLiveSession()
        return true
    }

    /** Pull every out-of-range point onto the nearest in-screen edge. Returns how many moved. */
    fun pullAllOnto(screenW: Int, screenH: Int, margin: Int = 28): Int {
        if (screenW <= 1 || screenH <= 1) return 0
        val screen = ScreenSize(screenW, screenH)
        val current = _nodes.value
        val updated = current.map { n ->
            val (x, y) = OverlayGeometry.pullIntoScreen(n.x, n.y, screen, margin)
            if (x != n.x || y != n.y) n.copy(x = x, y = y) else n
        }
        val moved = updated.indices.count { updated[it].x != current[it].x || updated[it].y != current[it].y }
        if (moved == 0) return 0
        _nodes.value = updated
        notePointWrittenOn(screenW, screenH)
        persistLiveSession()
        return moved
    }

    private fun renumber() {
        _nodes.update { list ->
            list.sortedBy { it.order }.mapIndexed { i, n -> n.copy(order = i + 1) }
        }
    }

    fun orderedNodes(): List<TouchNode> {
        val current = _nodes.value
        if (current === cachedOrderSource) return cachedOrdered
        val sorted = if (current.size <= 1) current else current.sortedBy { it.order }
        cachedOrdered = sorted
        cachedOrderSource = current
        return sorted
    }

    // ── Schemes ────────────────────────────────────────────────

    enum class SaveSchemeResult { SAVED, REJECTED, NOT_WRITTEN }

    fun saveScheme(name: String): SaveSchemeResult {
        if (name.isBlank()) return SaveSchemeResult.REJECTED
        if (_nodes.value.isEmpty() && _type.value != SessionType.RECORD) return SaveSchemeResult.REJECTED
        val frame = _pointFrame.value
        val trimmed = name.trim()
        val existing = _schemes.value[trimmed]
        val scheme = Scheme(
            name = trimmed,
            type = _type.value,
            nodes = _nodes.value.map { it.copy() },
            params = _params.value,
            frameW = if (frame.known) frame.width else 0,
            frameH = if (frame.known) frame.height else 0,
            note = existing?.note.orEmpty(),
            lastUsedAt = System.currentTimeMillis()
        )
        val previous = _schemes.value
        _schemes.value = previous + (scheme.name to scheme)
        if (!persistSchemes()) {
            _schemes.value = previous
            return SaveSchemeResult.NOT_WRITTEN
        }
        _activeSchemeName.value = trimmed
        return SaveSchemeResult.SAVED
    }

    fun useScheme(name: String): Boolean {
        val s = _schemes.value[name] ?: return false
        val used = s.copy(lastUsedAt = System.currentTimeMillis())
        val previous = _schemes.value
        _schemes.value = previous + (used.name to used)
        if (!persistSchemes()) {
            _schemes.value = previous
        }
        _type.value = used.type
        _nodes.value = used.nodes.map { it.copy(id = UUID.randomUUID().toString()) }
        // Countdown is an app setting. Loading a scheme must not reset it.
        val countdown = _params.value.startCountdownSec
        _params.value = used.params.copy(startCountdownSec = countdown)
        _sessionOpen.value = true
        _deleteMode.value = false
        _pointFrame.value = if (used.frameW > 1 && used.frameH > 1) {
            PointFrame(used.frameW, used.frameH)
        } else {
            PointFrame.UNKNOWN
        }
        _activeSchemeName.value = used.name
        lastAddedPointUndo.clear()
        persistParams()
        persistLiveSession(durable = true)
        return true
    }

    fun deleteScheme(name: String) {
        val previous = _schemes.value
        if (name !in previous) return
        _schemes.value = previous - name
        if (!persistSchemes()) _schemes.value = previous
        if (_activeSchemeName.value == name) _activeSchemeName.value = ""
    }

    /** Held only so the scheme screen can undo a delete. Not written to disk. */
    private var undoScheme: Scheme? = null

    fun holdUndo(scheme: Scheme) {
        undoScheme = scheme
    }

    fun peekUndo(): Scheme? = undoScheme

    fun takeUndo(): Scheme? = undoScheme.also { undoScheme = null }

    fun discardUndo() {
        undoScheme = null
    }

    private fun schemeList(): List<Scheme> = _schemes.value.values.toList()

    private fun replaceSchemes(schemes: List<Scheme>): Boolean {
        val previous = _schemes.value
        val map = linkedMapOf<String, Scheme>()
        schemes.forEach { map[it.name] = it }
        _schemes.value = map
        if (!persistSchemes()) {
            _schemes.value = previous
            return false
        }
        return true
    }

    /** @return the name the scheme was stored under. Empty if it could not be restored. */
    fun restoreScheme(scheme: Scheme): String {
        val (next, name) = SchemeLibrary.restore(schemeList(), scheme)
        if (name.isEmpty()) return ""
        if (!replaceSchemes(next)) return ""
        return name
    }

    /** Store a new scheme without touching the points currently on screen. */
    fun storeScheme(scheme: Scheme, markUsed: Boolean): String {
        val usedAt = if (markUsed) System.currentTimeMillis() else null
        val (next, name) = SchemeLibrary.adding(schemeList(), scheme, usedAt)
        if (name.isEmpty()) return ""
        if (!replaceSchemes(next)) return ""
        return name
    }

    fun openPrepared(type: SessionType, nodes: List<TouchNode>, params: GlobalParams, schemeName: String) {
        _type.value = type
        _nodes.value = nodes.map { it.copy() }
        setParams(params)
        _sessionOpen.value = true
        _deleteMode.value = false
        _activeSchemeName.value = schemeName
        persistLiveSession(durable = true)
    }

    fun renameScheme(from: String, rawTo: String): SchemeLibrary.Rename {
        return when (val edit = SchemeLibrary.rename(schemeList(), from, rawTo)) {
            is SchemeLibrary.Rename.Ok -> {
                if (!replaceSchemes(edit.schemes)) return edit
                if (_activeSchemeName.value == from) _activeSchemeName.value = edit.name
                edit
            }
            else -> edit
        }
    }

    fun updateSchemeNote(name: String, rawNote: String): SchemeLibrary.NoteEdit {
        return when (val edit = SchemeLibrary.withNote(schemeList(), name, rawNote)) {
            is SchemeLibrary.NoteEdit.Ok -> {
                replaceSchemes(edit.schemes)
                edit
            }
            else -> edit
        }
    }

    fun duplicateScheme(name: String): String? {
        val copied = SchemeLibrary.duplicate(schemeList(), name) ?: return null
        if (!replaceSchemes(copied.first)) return null
        return copied.second
    }

    fun commitImport(schemes: List<Scheme>) {
        if (schemes.isEmpty()) return
        var next = schemeList()
        schemes.forEach { incoming ->
            val (added, _) = SchemeLibrary.adding(next, incoming, incoming.lastUsedAt.takeIf { it > 0L })
            next = added
        }
        replaceSchemes(next)
    }

    fun sortedSchemes(): List<Scheme> = SchemeLibrary.sortedForDisplay(_schemes.value.values)

    fun exportText(): String = com.wusui.androidautoclick.content.SchemeCodec.exportEnvelope(sortedSchemes())

    fun appendPlay(record: PlayRecord) {
        _playLog.update { (listOf(record) + it).take(12) }
        persistPlayLog()
    }

    fun clearPlayLog() {
        _playLog.value = emptyList()
        persistPlayLog()
    }

    fun snapshotScheme(name: String = "目前"): Scheme {
        val frame = _pointFrame.value
        return Scheme(
            name,
            _type.value,
            _nodes.value,
            _params.value,
            frameW = if (frame.known) frame.width else 0,
            frameH = if (frame.known) frame.height else 0,
            note = _schemes.value[_activeSchemeName.value]?.note.orEmpty(),
            lastUsedAt = System.currentTimeMillis()
        )
    }

    private fun currentScreen(metricsContext: Context? = null): Pair<Int, Int> {
        val ctx = metricsContext ?: appContext ?: return 0 to 0
        return try {
            ScreenMetrics.realSize(ctx)
        } catch (_: Exception) {
            0 to 0
        }
    }

    /**
     * A point was just written in the current screen's pixel space.
     * If older points still belong to another orientation, mark the set mixed
     * so a later scale does not drag the hand-placed point away.
     */
    private fun notePointWrittenOn(screenW: Int = 0, screenH: Int = 0) {
        val (sw, sh) = if (screenW > 1 && screenH > 1) screenW to screenH else currentScreen()
        if (sw <= 1 || sh <= 1) return
        val frame = _pointFrame.value
        when {
            frame.mixed -> Unit
            !frame.known -> _pointFrame.value = PointFrame(sw, sh)
            OverlayGeometry.sameScreen(frame.width, frame.height, sw, sh) ->
                _pointFrame.value = PointFrame(sw, sh)
            else -> _pointFrame.value = PointFrame.MIXED
        }
    }

    private fun loadParams() {
        val p = prefs ?: return
        _params.value = GlobalParams(
            cycleCount = p.getInt("cycleCount", -1),
            stopAfterMs = p.getLong("stopAfter", 0),
            jitter = p.getBoolean("jitter", false),
            tapDurationMs = p.getLong("tapDur", 16),
            swipeDurationMs = p.getLong("swipeDur", 280),
            startCountdownSec = StartCountdown.normalize(
                p.getInt("startCountdown", StartCountdown.DEFAULT_SEC)
            )
        ).sanitized()
    }

    private fun persistParams() {
        val c = _params.value
        prefs?.edit()
            ?.putInt("cycleCount", c.cycleCount)
            ?.putLong("stopAfter", c.stopAfterMs)
            ?.putBoolean("jitter", c.jitter)
            ?.putLong("tapDur", c.tapDurationMs)
            ?.putLong("swipeDur", c.swipeDurationMs)
            ?.putInt("startCountdown", StartCountdown.normalize(c.startCountdownSec))
            ?.apply()
    }

    private fun storeDir(): File? = appContext?.filesDir

    private fun loadSchemes() {
        val dir = storeDir()
        val fromFile = dir?.let { DurableText.load(it, SCHEMES_FILE, SchemeJson::isWellFormedList) }
        val raw = fromFile ?: prefs?.getString("schemes", null)?.takeIf(SchemeJson::isWellFormedList)
        _schemes.value = SchemeJson.decodeSchemes(raw)
        if (fromFile == null && raw != null && dir != null) {
            DurableText.save(dir, SCHEMES_FILE, raw, SchemeJson::isWellFormedList)
        }
    }

    /** False when the new text could not be stored. The previous file is left intact. */
    private fun persistSchemes(): Boolean {
        val text = SchemeJson.encodeSchemes(_schemes.value.values)
        val dir = storeDir()
        if (dir != null && !DurableText.save(dir, SCHEMES_FILE, text, SchemeJson::isWellFormedList)) {
            return false
        }
        prefs?.edit()?.putString("schemes", text)?.apply()
        return true
    }

    private fun loadLiveSession() {
        val dir = storeDir()
        val fromFile = dir?.let { DurableText.load(it, LIVE_FILE, SchemeJson::isWellFormedLive) }
        val raw = fromFile ?: prefs?.getString(KEY_LIVE, null)?.takeIf(SchemeJson::isWellFormedLive)
        if (fromFile == null && raw != null && dir != null) {
            DurableText.save(dir, LIVE_FILE, raw, SchemeJson::isWellFormedLive)
        }
        val session = SchemeJson.decodeLive(raw) ?: return
        if (!session.open) return
        _type.value = session.type
        _nodes.value = session.nodes
        _sessionOpen.value = true
        _pointFrame.value = when {
            session.frameMixed -> PointFrame.MIXED
            session.frameW > 1 && session.frameH > 1 -> PointFrame(session.frameW, session.frameH)
            else -> PointFrame.UNKNOWN
        }
    }

    /**
     * [durable] waits for the write. Use it when opening, closing, or loading a
     * session so a quick process kill cannot resurrect a closed bar or drop a
     * brand-new one. Point drags and recorded clicks stay asynchronous so they
     * do not stall the gesture or stretch the measured gap.
     */
    @SuppressLint("ApplySharedPref")
    private fun persistLiveSession(durable: Boolean = false) {
        val frame = _pointFrame.value
        val snapshot = SchemeJson.LiveSession(
            open = _sessionOpen.value,
            type = _type.value,
            nodes = _nodes.value,
            frameW = if (frame.known) frame.width else 0,
            frameH = if (frame.known) frame.height else 0,
            frameMixed = frame.mixed
        )
        val dir = storeDir()
        if (durable) {
            synchronized(liveWriteLock) {
                pendingLiveWrite?.cancel(false)
                pendingLiveWrite = null
            }
            val text = SchemeJson.encodeLive(snapshot)
            if (dir != null && !DurableText.save(dir, LIVE_FILE, text, SchemeJson::isWellFormedLive)) {
                return
            }
            prefs?.edit()?.putString(KEY_LIVE, text)?.commit()
            return
        }
        synchronized(liveWriteLock) {
            pendingLiveWrite?.cancel(false)
            pendingLiveWrite = persistExec.schedule({
                try {
                    val text = SchemeJson.encodeLive(snapshot)
                    if (dir != null && !DurableText.save(dir, LIVE_FILE, text, SchemeJson::isWellFormedLive)) {
                        return@schedule
                    }
                    prefs?.edit()?.putString(KEY_LIVE, text)?.apply()
                } catch (_: Exception) {
                }
            }, 220L, TimeUnit.MILLISECONDS)
        }
    }

    private fun loadPlayLog() {
        val raw = prefs?.getString("playLog", null) ?: return
        PlayLogCodec.decode(raw)?.let { _playLog.value = it.take(12) }
    }

    private fun persistPlayLog() {
        prefs?.edit()?.putString("playLog", PlayLogCodec.encode(_playLog.value))?.apply()
    }
}
