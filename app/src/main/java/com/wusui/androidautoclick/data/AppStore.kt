package com.wusui.androidautoclick.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.PlaybackPlan
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode
import com.wusui.androidautoclick.overlay.ScreenMetrics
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
        when (type) {
            SessionType.SINGLE -> {
                val (cx, cy) = defaultCenter(metricsContext)
                val tap = _params.value.tapDurationMs.coerceAtLeast(1)
                _nodes.value = listOf(
                    TouchNode(order = 1, x = cx, y = cy, intervalToNextMs = 200, clickCount = 1, tapDurationMs = tap)
                )
            }
            SessionType.MULTI -> {
                val (cx, cy) = defaultCenter(metricsContext)
                val tap = _params.value.tapDurationMs.coerceAtLeast(1)
                _nodes.value = listOf(
                    TouchNode(order = 1, x = cx, y = cy, intervalToNextMs = 200, clickCount = 1, tapDurationMs = tap)
                )
            }
            SessionType.RECORD -> {
                _nodes.value = emptyList()
            }
        }
        persistLiveSession(durable = true)
    }

    fun endSession() {
        _sessionOpen.value = false
        _deleteMode.value = false
        _nodes.value = emptyList()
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
        persistLiveSession()
    }

    fun updateNode(id: String, transform: (TouchNode) -> TouchNode) {
        _nodes.update { list -> list.map { if (it.id == id) transform(it) else it } }
        persistLiveSession()
    }

    fun moveNode(id: String, x: Float, y: Float) {
        updateNode(id) { it.copy(x = x, y = y) }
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
        persistLiveSession()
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
        val scheme = Scheme(
            name = name.trim(),
            type = _type.value,
            nodes = _nodes.value.map { it.copy() },
            params = _params.value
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
        persistParams()
        persistLiveSession(durable = true)
        return true
    }

    fun deleteScheme(name: String) {
        _schemes.update { it - name }
        persistSchemes()
    }

    fun snapshotScheme(name: String = "目前"): Scheme =
        Scheme(name, _type.value, _nodes.value, _params.value)

    private fun defaultCenter(metricsContext: Context? = null): Pair<Float, Float> {
        val ctx = metricsContext ?: appContext ?: return 540f to 960f
        return try {
            val (w, h) = ScreenMetrics.realSize(ctx)
            w / 2f to h / 2f
        } catch (_: Exception) {
            540f to 960f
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

    private fun loadSchemes() {
        _schemes.value = SchemeJson.decodeSchemes(prefs?.getString("schemes", null))
    }

    private fun persistSchemes() {
        prefs?.edit()?.putString("schemes", SchemeJson.encodeSchemes(_schemes.value.values))?.apply()
    }

    private fun loadLiveSession() {
        val session = SchemeJson.decodeLive(prefs?.getString(KEY_LIVE, null)) ?: return
        if (!session.open) return
        _type.value = session.type
        _nodes.value = session.nodes
        _sessionOpen.value = true
    }

    /**
     * [durable] waits for the write. Use it when opening, closing, or loading a
     * session so a quick process kill cannot resurrect a closed bar or drop a
     * brand-new one. Point drags and recorded clicks stay asynchronous so they
     * do not stall the gesture or stretch the measured gap.
     */
    @SuppressLint("ApplySharedPref")
    private fun persistLiveSession(durable: Boolean = false) {
        val session = SchemeJson.LiveSession(
            open = _sessionOpen.value,
            type = _type.value,
            nodes = _nodes.value
        )
        val editor = prefs?.edit()?.putString(KEY_LIVE, SchemeJson.encodeLive(session)) ?: return
        if (durable) editor.commit() else editor.apply()
    }
}
