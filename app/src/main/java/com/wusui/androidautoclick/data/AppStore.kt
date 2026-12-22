package com.wusui.androidautoclick.data

import android.content.Context
import android.content.SharedPreferences
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.ClickPresets
import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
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
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Live session + saved schemes. Replaces the old SettingsRepository pile.
 */
object AppStore {

    private const val PREF = "autoclick_v3"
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
    }

    fun endSession() {
        _sessionOpen.value = false
        _deleteMode.value = false
        _nodes.value = emptyList()
        _pointFrame.value = PointFrame.UNKNOWN
    }

    fun setParams(p: GlobalParams) {
        _params.value = p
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
        return node
    }

    fun addDragGroup(x1: Float, y1: Float, x2: Float, y2: Float) {
        val gid = UUID.randomUUID().toString()
        val base = (_nodes.value.maxOfOrNull { it.order } ?: 0)
        val start = TouchNode(
            order = base + 1, x = x1, y = y1,
            kind = NodeKind.DRAG_START, groupId = gid, intervalToNextMs = 300, clickCount = 1
        )
        val end = TouchNode(
            order = base + 2, x = x2, y = y2,
            kind = NodeKind.DRAG_END, groupId = gid, intervalToNextMs = 200, clickCount = 1
        )
        _nodes.update { it + start + end }
        renumber()
        notePointWrittenOn()
    }

    fun updateNode(id: String, transform: (TouchNode) -> TouchNode) {
        _nodes.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    fun moveNode(id: String, x: Float, y: Float) {
        updateNode(id) { it.copy(x = x, y = y) }
        notePointWrittenOn()
    }

    fun removeNodeOrGroup(id: String) {
        val target = _nodes.value.find { it.id == id } ?: return
        _nodes.update { list ->
            if (target.groupId != null) list.filter { it.groupId != target.groupId }
            else list.filter { it.id != id }
        }
        renumber()
        _deleteMode.value = false
    }

    fun clearNodes() {
        _nodes.value = emptyList()
    }

    fun appendRecordedClick(x: Float, y: Float, gapMs: Long) {
        val next = (_nodes.value.maxOfOrNull { it.order } ?: 0) + 1
        // Apply gap to previous node's interval if present
        if (_nodes.value.isNotEmpty()) {
            val last = _nodes.value.last()
            _nodes.update { list ->
                val tap = _params.value.tapDurationMs.coerceAtLeast(1)
                list.dropLast(1) + last.copy(intervalToNextMs = gapMs.coerceAtLeast(0)) +
                    TouchNode(order = next, x = x, y = y, tapDurationMs = tap)
            }
        } else {
            val tap = _params.value.tapDurationMs.coerceAtLeast(1)
            _nodes.update { it + TouchNode(order = next, x = x, y = y, tapDurationMs = tap) }
        }
        renumber()
        notePointWrittenOn()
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
        return moved
    }

    private fun renumber() {
        _nodes.update { list ->
            list.sortedBy { it.order }.mapIndexed { i, n -> n.copy(order = i + 1) }
        }
    }

    fun orderedNodes(): List<TouchNode> = _nodes.value.sortedBy { it.order }

    // ── Schemes ────────────────────────────────────────────────

    fun saveScheme(name: String): Boolean {
        if (name.isBlank()) return false
        if (_nodes.value.isEmpty() && _type.value != SessionType.RECORD) return false
        val frame = _pointFrame.value
        val scheme = Scheme(
            name = name.trim(),
            type = _type.value,
            nodes = _nodes.value.map { it.copy() },
            params = _params.value,
            frameW = if (frame.known) frame.width else 0,
            frameH = if (frame.known) frame.height else 0
        )
        _schemes.update { it + (scheme.name to scheme) }
        persistSchemes()
        return true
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
        return true
    }

    fun deleteScheme(name: String) {
        _schemes.update { it - name }
        persistSchemes()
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
        )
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

    private fun loadSchemes() {
        val raw = prefs?.getString("schemes", null) ?: return
        try {
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, Scheme>()
            for (i in 0 until arr.length()) {
                parseScheme(arr.getJSONObject(i))?.let { map[it.name] = it }
            }
            _schemes.value = map
        } catch (_: Exception) {
        }
    }

    private fun persistSchemes() {
        val arr = JSONArray()
        _schemes.value.values.forEach { arr.put(schemeToJson(it)) }
        prefs?.edit()?.putString("schemes", arr.toString())?.apply()
    }

    private fun schemeToJson(s: Scheme): JSONObject = JSONObject().apply {
        put("name", s.name)
        put("type", s.type.name)
        put("cycleCount", s.params.cycleCount)
        put("stopAfter", s.params.stopAfterMs)
        put("jitter", s.params.jitter)
        put("tapDur", s.params.tapDurationMs)
        put("swipeDur", s.params.swipeDurationMs)
        if (s.frameW > 1 && s.frameH > 1) {
            put("frameW", s.frameW)
            put("frameH", s.frameH)
        }
        val nodes = JSONArray()
        s.nodes.forEach { n ->
            nodes.put(JSONObject().apply {
                put("order", n.order)
                put("x", n.x.toDouble())
                put("y", n.y.toDouble())
                put("interval", n.intervalToNextMs)
                put("clicks", n.clickCount)
                put("tapDur", n.tapDurationMs)
                put("kind", n.kind.name)
                put("groupId", n.groupId ?: JSONObject.NULL)
            })
        }
        put("nodes", nodes)
    }

    private fun parseScheme(o: JSONObject): Scheme? {
        val name = o.optString("name").ifBlank { return null }
        val type = try {
            SessionType.valueOf(o.optString("type", "MULTI"))
        } catch (_: Exception) {
            SessionType.MULTI
        }
        val params = GlobalParams(
            cycleCount = o.optInt("cycleCount", -1),
            stopAfterMs = o.optLong("stopAfter", 0),
            jitter = o.optBoolean("jitter", false),
            tapDurationMs = o.optLong("tapDur", 16),
            swipeDurationMs = o.optLong("swipeDur", 280)
        )
        val arr = o.optJSONArray("nodes") ?: JSONArray()
        val nodes = mutableListOf<TouchNode>()
        for (i in 0 until arr.length()) {
            val n = arr.getJSONObject(i)
            val gid = if (n.isNull("groupId")) null else n.optString("groupId").ifBlank { null }
            val kind = try {
                NodeKind.valueOf(n.optString("kind", "CLICK"))
            } catch (_: Exception) {
                NodeKind.CLICK
            }
            nodes += TouchNode(
                order = n.optInt("order", i + 1),
                x = n.optDouble("x", 0.0).toFloat(),
                y = n.optDouble("y", 0.0).toFloat(),
                intervalToNextMs = n.optLong("interval", 200),
                clickCount = n.optInt("clicks", 1).coerceAtLeast(1),
                tapDurationMs = n.optLong("tapDur", 16).coerceAtLeast(1),
                kind = kind,
                groupId = gid
            )
        }
        return Scheme(
            name, type, nodes, params,
            frameW = o.optInt("frameW", 0),
            frameH = o.optInt("frameH", 0)
        )
    }
}
