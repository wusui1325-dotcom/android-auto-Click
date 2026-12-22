package com.wusui.androidautoclick.data

import android.content.Context
import android.content.SharedPreferences
import com.wusui.androidautoclick.content.PlayLogCodec
import com.wusui.androidautoclick.content.PlayRecord
import com.wusui.androidautoclick.content.SchemeCodec
import com.wusui.androidautoclick.content.SchemeLibrary
import com.wusui.androidautoclick.engine.ClickBackend
import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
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

    /** Name of the scheme currently on screen. Empty when the points are unsaved. */
    private val _activeSchemeName = MutableStateFlow("")
    val activeSchemeName: StateFlow<String> = _activeSchemeName.asStateFlow()

    private val _playLog = MutableStateFlow<List<PlayRecord>>(emptyList())
    val playLog: StateFlow<List<PlayRecord>> = _playLog.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        loadSchemes()
        loadParams()
        loadPlayLog()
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
        _activeSchemeName.value = ""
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
    }

    fun endSession() {
        _sessionOpen.value = false
        _deleteMode.value = false
        _nodes.value = emptyList()
        _activeSchemeName.value = ""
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
    }

    fun updateNode(id: String, transform: (TouchNode) -> TouchNode) {
        _nodes.update { list -> list.map { if (it.id == id) transform(it) else it } }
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
    }

    private fun renumber() {
        _nodes.update { list ->
            list.sortedBy { it.order }.mapIndexed { i, n -> n.copy(order = i + 1) }
        }
    }

    fun orderedNodes(): List<TouchNode> = _nodes.value.sortedBy { it.order }

    // ── Schemes ────────────────────────────────────────────────

    fun saveScheme(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        if (_nodes.value.isEmpty() && _type.value != SessionType.RECORD) return false
        val previous = _schemes.value[trimmed]
        val scheme = Scheme(
            name = trimmed,
            type = _type.value,
            nodes = _nodes.value.map { it.copy() },
            params = _params.value,
            note = previous?.note.orEmpty(),
            lastUsedAt = System.currentTimeMillis()
        )
        replaceSchemes(SchemeLibrary.upsert(schemeList(), scheme))
        _activeSchemeName.value = trimmed
        return true
    }

    fun useScheme(name: String): Boolean {
        val s = _schemes.value[name] ?: return false
        val used = s.copy(lastUsedAt = System.currentTimeMillis())
        replaceSchemes(SchemeLibrary.upsert(schemeList(), used))
        _type.value = used.type
        _nodes.value = used.nodes.map { it.copy(id = UUID.randomUUID().toString()) }
        _params.value = used.params
        _sessionOpen.value = true
        _deleteMode.value = false
        _activeSchemeName.value = used.name
        persistParams()
        return true
    }

    fun deleteScheme(name: String) {
        replaceSchemes(SchemeLibrary.delete(schemeList(), name))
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

    /** @return the name the scheme was stored under. Empty if it could not be restored. */
    fun restoreScheme(scheme: Scheme): String {
        val (next, name) = SchemeLibrary.restore(schemeList(), scheme)
        if (name.isEmpty()) return ""
        replaceSchemes(next)
        return name
    }

    /** Store a new scheme without touching the points currently on screen. */
    fun storeScheme(scheme: Scheme, markUsed: Boolean): String {
        val usedAt = if (markUsed) System.currentTimeMillis() else null
        val (next, name) = SchemeLibrary.adding(schemeList(), scheme, usedAt)
        if (name.isEmpty()) return ""
        replaceSchemes(next)
        return name
    }

    fun openPrepared(type: SessionType, nodes: List<TouchNode>, params: GlobalParams, schemeName: String) {
        _type.value = type
        _nodes.value = nodes.map { it.copy() }
        setParams(params)
        _sessionOpen.value = true
        _deleteMode.value = false
        _activeSchemeName.value = schemeName
    }

    fun renameScheme(from: String, rawTo: String): SchemeLibrary.Rename {
        return when (val edit = SchemeLibrary.rename(schemeList(), from, rawTo)) {
            is SchemeLibrary.Rename.Ok -> {
                replaceSchemes(edit.schemes)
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
        replaceSchemes(copied.first)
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

    fun exportText(): String = SchemeCodec.exportEnvelope(sortedSchemes())

    fun appendPlay(record: PlayRecord) {
        _playLog.update { (listOf(record) + it).take(12) }
        persistPlayLog()
    }

    fun clearPlayLog() {
        _playLog.value = emptyList()
        persistPlayLog()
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

    private fun schemeList(): List<Scheme> = _schemes.value.values.toList()

    private fun replaceSchemes(schemes: List<Scheme>) {
        val map = linkedMapOf<String, Scheme>()
        schemes.forEach { map[it.name] = it }
        _schemes.value = map
        persistSchemes()
    }

    private fun loadSchemes() {
        val raw = prefs?.getString("schemes", null) ?: return
        when (val decoded = SchemeCodec.decodeStored(raw)) {
            is SchemeCodec.Stored.Ok -> {
                val map = linkedMapOf<String, Scheme>()
                decoded.schemes.forEach { map[it.name] = it }
                _schemes.value = map
            }
            SchemeCodec.Stored.Bad -> Unit
        }
    }

    private fun persistSchemes() {
        prefs?.edit()?.putString("schemes", SchemeCodec.encodeStored(schemeList()))?.apply()
    }

    private fun loadPlayLog() {
        val raw = prefs?.getString("playLog", null) ?: return
        PlayLogCodec.decode(raw)?.let { _playLog.value = it.take(12) }
    }

    private fun persistPlayLog() {
        prefs?.edit()?.putString("playLog", PlayLogCodec.encode(_playLog.value))?.apply()
    }
}
