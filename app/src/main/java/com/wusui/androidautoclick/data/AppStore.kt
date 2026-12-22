package com.wusui.androidautoclick.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import java.io.File
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.ClickPresets
import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.PlaybackPlan
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode
import com.wusui.androidautoclick.overlay.OverlayGeometry
import com.wusui.androidautoclick.overlay.PointFrame
import com.wusui.androidautoclick.overlay.ScreenMetrics
import com.wusui.androidautoclick.overlay.ScreenSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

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

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        loadSchemes()
        loadParams()
        loadLiveSession()
        _barVertical.value = prefs?.getBoolean("barVertical", false) ?: false
        _barSize.value = (prefs?.getInt("barSize", 1) ?: 1).coerceIn(0, 2)
        val savedLang = prefs?.getString("appLanguage", null)
        _language.value = com.wusui.androidautoclick.i18n.AppLang.fromTag(savedLang).tag
        _clickBackend.value = parseBackend(prefs?.getString("clickBackend", null))
        _orientationHintDismissed.value = prefs?.getBoolean("orientationHintDismissed", false) ?: false
    }

    fun dismissOrientationHint() {
        _orientationHintDismissed.value = true
        prefs?.edit()?.putBoolean("orientationHintDismissed", true)?.apply()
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
        persistLiveSession(durable = true)
    }

    fun endSession() {
        _sessionOpen.value = false
        _deleteMode.value = false
        _nodes.value = emptyList()
        _pointFrame.value = PointFrame.UNKNOWN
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

    fun addClickPoint(x: Float, y: Float): TouchNode {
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
        updateNode(id) { it.copy(x = x, y = y) }
        notePointWrittenOn()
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
        persistLiveSession()
    }

    fun clearNodes() {
        _nodes.value = emptyList()
        persistLiveSession()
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

    fun orderedNodes(): List<TouchNode> = _nodes.value.sortedBy { it.order }

    // ── Schemes ────────────────────────────────────────────────

    enum class SaveSchemeResult { SAVED, REJECTED, NOT_WRITTEN }

    fun saveScheme(name: String): SaveSchemeResult {
        if (name.isBlank()) return SaveSchemeResult.REJECTED
        if (_nodes.value.isEmpty() && _type.value != SessionType.RECORD) return SaveSchemeResult.REJECTED
        val frame = _pointFrame.value
        val scheme = Scheme(
            name = name.trim(),
            type = _type.value,
            nodes = _nodes.value.map { it.copy() },
            params = _params.value,
            frameW = if (frame.known) frame.width else 0,
            frameH = if (frame.known) frame.height else 0
        )
        val previous = _schemes.value
        _schemes.value = previous + (scheme.name to scheme)
        if (!persistSchemes()) {
            _schemes.value = previous
            return SaveSchemeResult.NOT_WRITTEN
        }
        return SaveSchemeResult.SAVED
    }

    fun useScheme(name: String): Boolean {
        val s = _schemes.value[name] ?: return false
        _type.value = s.type
        _nodes.value = s.nodes.map { it.copy(id = UUID.randomUUID().toString()) }
        _params.value = s.params
        _sessionOpen.value = true
        _deleteMode.value = false
        _pointFrame.value = if (s.frameW > 1 && s.frameH > 1) {
            PointFrame(s.frameW, s.frameH)
        } else {
            PointFrame.UNKNOWN
        }
        persistParams()
        persistLiveSession(durable = true)
        return true
    }

    fun deleteScheme(name: String) {
        val previous = _schemes.value
        if (name !in previous) return
        _schemes.value = previous - name
        if (!persistSchemes()) _schemes.value = previous
    }

    fun snapshotScheme(name: String = "目前"): Scheme {
        val frame = _pointFrame.value
        return Scheme(
            name,
            _type.value,
            _nodes.value,
            _params.value,
            frameW = if (frame.known) frame.width else 0,
            frameH = if (frame.known) frame.height else 0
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
            swipeDurationMs = p.getLong("swipeDur", 280)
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
        val text = SchemeJson.encodeLive(
            SchemeJson.LiveSession(
                open = _sessionOpen.value,
                type = _type.value,
                nodes = _nodes.value,
                frameW = if (frame.known) frame.width else 0,
                frameH = if (frame.known) frame.height else 0,
                frameMixed = frame.mixed
            )
        )
        val dir = storeDir()
        if (dir != null && !DurableText.save(dir, LIVE_FILE, text, SchemeJson::isWellFormedLive)) {
            return
        }
        val editor = prefs?.edit()?.putString(KEY_LIVE, text) ?: return
        if (durable) editor.commit() else editor.apply()
    }
}
