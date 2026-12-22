package com.wusui.androidautoclick.content

import com.wusui.androidautoclick.content.FixTarget
import com.wusui.androidautoclick.content.PermissionGap
import com.wusui.androidautoclick.engine.GlobalParams
import com.wusui.androidautoclick.engine.NodeKind
import com.wusui.androidautoclick.engine.Scheme
import com.wusui.androidautoclick.engine.SessionType
import com.wusui.androidautoclick.engine.TouchNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ExperienceContentTest {

    @Test
    fun roundTripKeepsChineseNameDragAndNote() {
        val scheme = sampleDrag("每日領取\"A\"")
        val raw = SchemeCodec.exportEnvelope(listOf(scheme))
        val imported = SchemeCodec.preview(raw, emptySet()) as SchemeCodec.Import.Ok
        assertEquals(1, imported.schemes.size)
        assertTrue(imported.renamed.isEmpty())
        assertEquals(0, imported.skipped)
        val back = imported.schemes.single()
        assertEquals(scheme.name, back.name)
        assertEquals(scheme.note, back.note)
        assertEquals(scheme.type, back.type)
        assertEquals(scheme.params, back.params)
        assertEquals(scheme.lastUsedAt, back.lastUsedAt)
        assertEquals(2, back.nodes.size)
        assertEquals(NodeKind.DRAG_START, back.nodes[0].kind)
        assertEquals(NodeKind.DRAG_END, back.nodes[1].kind)
        assertEquals(back.nodes[0].groupId, back.nodes[1].groupId)
        assertEquals(scheme.nodes[0].x, back.nodes[0].x)
        assertEquals(scheme.nodes[1].y, back.nodes[1].y)
    }

    @Test
    fun legacyArrayWithoutNoteStillLoads() {
        val raw = """
            [{"name":"舊方案","type":"single","cycleCount":0,"stopAfter":0,"jitter":true,
              "tapDur":16,"swipeDur":280,"nodes":[
                {"order":1,"x":10,"y":20,"interval":200,"clicks":0,"tapDur":16,"kind":"CLICK","groupId":null}
              ]}]
        """.trimIndent()
        val stored = SchemeCodec.decodeStored(raw) as SchemeCodec.Stored.Ok
        val scheme = stored.schemes.single()
        assertEquals("舊方案", scheme.name)
        assertEquals(SessionType.SINGLE, scheme.type)
        assertEquals(-1, scheme.params.cycleCount)
        assertTrue(scheme.params.jitter)
        assertEquals("", scheme.note)
        assertEquals(1, scheme.nodes.single().clickCount)
        assertNull(scheme.nodes.single().groupId)
    }

    @Test
    fun importAcceptsBareArraySingleObjectAndEscapes() {
        val scheme = sampleClick("換行\n與\\反斜線")
        val array = SchemeCodec.encodeStored(listOf(scheme))
        val fromArray = SchemeCodec.preview(array, emptySet()) as SchemeCodec.Import.Ok
        assertEquals(scheme.name, fromArray.schemes.single().name)

        val one = array.trim().removePrefix("[").removeSuffix("]")
        val fromOne = SchemeCodec.preview(one, emptySet()) as SchemeCodec.Import.Ok
        assertEquals(scheme.name, fromOne.schemes.single().name)
    }

    @Test
    fun importRejectsEmptyGarbageAndHugeText() {
        assertProblem("", SchemeCodec.Problem.EMPTY)
        assertProblem("   \n", SchemeCodec.Problem.EMPTY)
        assertProblem("{", SchemeCodec.Problem.UNREADABLE)
        assertProblem("{\"foo\":1}", SchemeCodec.Problem.UNREADABLE)
        assertProblem("{\"autoclick\":1,\"schemes\":[]}", SchemeCodec.Problem.NOTHING)
        assertProblem("{\"autoclick\":2}", SchemeCodec.Problem.UNREADABLE)
        assertProblem("not json", SchemeCodec.Problem.UNREADABLE)
        assertProblem("x".repeat(SchemeCodec.MAX_CHARS + 1), SchemeCodec.Problem.TOO_LARGE)
    }

    @Test
    fun importRenamesCollisionsAndSkipsBlank() {
        val raw = """
            {"autoclick":1,"schemes":[
              {"name":"A","type":"MULTI","nodes":[{"x":1,"y":2}]},
              {"name":"A","type":"MULTI","nodes":[{"x":3,"y":4}]},
              {"name":"  ","type":"MULTI","nodes":[{"x":1,"y":1}]},
              {"name":"壞掉","type":"NOPE","nodes":[{"x":1,"y":1}]},
              {"name":"空的","type":"MULTI","nodes":[]},
              {"name":"錄","type":"RECORD","nodes":[]}
            ]}
        """.trimIndent()
        val result = SchemeCodec.preview(raw, setOf("A")) as SchemeCodec.Import.Ok
        assertEquals(listOf("A 2", "A 3", "錄"), result.schemes.map { it.name })
        assertEquals(listOf("A" to "A 2", "A" to "A 3"), result.renamed)
        assertEquals(3, result.skipped)
        assertEquals(SessionType.RECORD, result.schemes.last().type)
    }

    @Test
    fun importTruncatesLongNamesAndCapsSchemeCount() {
        val long = "名".repeat(50)
        val raw = """{"name":"$long","type":"MULTI","nodes":[{"x":1,"y":1}]}"""
        val result = SchemeCodec.preview(raw, emptySet()) as SchemeCodec.Import.Ok
        assertEquals(SchemeLibrary.NAME_MAX, result.schemes.single().name.length)
        assertEquals(long to result.schemes.single().name, result.renamed.single())

        val many = (1..SchemeCodec.MAX_SCHEMES + 1).joinToString(",") {
            """{"name":"S$it","type":"MULTI","nodes":[{"x":1,"y":1}]}"""
        }
        assertProblem("[$many]", SchemeCodec.Problem.TOO_LARGE)
        val note = "備".repeat(100)
        val noted = """{"name":"N","type":"MULTI","note":"$note","nodes":[{"x":1,"y":1}]}"""
        val kept = SchemeCodec.preview(noted, emptySet()) as SchemeCodec.Import.Ok
        assertEquals(SchemeLibrary.NOTE_MAX, kept.schemes.single().note.length)
    }

    @Test
    fun bomAndUnknownNodeAreTolerated() {
        val raw = "\uFEFF{\"autoclick\":1,\"schemes\":[{\"name\":\"B\",\"type\":\"MULTI\",\"nodes\":[{\"x\":1},{\"x\":8,\"y\":9,\"kind\":\"drag_end\",\"groupId\":\"g\"}]}]}"
        val result = SchemeCodec.preview(raw, emptySet()) as SchemeCodec.Import.Ok
        val node = result.schemes.single().nodes.single()
        assertEquals(8f, node.x)
        assertEquals(NodeKind.DRAG_END, node.kind)
        assertEquals("g", node.groupId)
    }

    @Test
    fun corruptPrefsAreRejectedWithoutThrowing() {
        assertTrue(SchemeCodec.decodeStored("{") is SchemeCodec.Stored.Bad)
        assertTrue((SchemeCodec.decodeStored("[]") as SchemeCodec.Stored.Ok).schemes.isEmpty())
        val dup = SchemeCodec.decodeStored(
            """[{"name":"A","type":"MULTI","nodes":[{"x":1,"y":1}]},{"name":"A","type":"MULTI","nodes":[{"x":2,"y":2}]}]"""
        ) as SchemeCodec.Stored.Ok
        assertEquals(1, dup.schemes.size)
        assertEquals(2f, dup.schemes.single().nodes.single().x)
    }

    @Test
    fun libraryRenameDuplicateAndNote() {
        val schemes = listOf(sampleClick("甲"), sampleClick("乙"))
        assertTrue(SchemeLibrary.rename(schemes, "甲", "  ") is SchemeLibrary.Rename.Empty)
        assertTrue(SchemeLibrary.rename(schemes, "甲", "名".repeat(41)) is SchemeLibrary.Rename.TooLong)
        assertTrue(SchemeLibrary.rename(schemes, "沒有", "丙") is SchemeLibrary.Rename.Missing)
        assertTrue(SchemeLibrary.rename(schemes, "甲", "甲") is SchemeLibrary.Rename.Unchanged)
        assertTrue(SchemeLibrary.rename(schemes, "甲", "乙") is SchemeLibrary.Rename.Duplicate)
        val renamed = SchemeLibrary.rename(schemes, "甲", " 丙 ") as SchemeLibrary.Rename.Ok
        assertEquals(listOf("丙", "乙"), renamed.schemes.map { it.name })

        val copied = SchemeLibrary.duplicate(renamed.schemes, "丙")
        assertEquals("丙 2", copied?.second)
        assertEquals(3, copied?.first?.size)

        val noted = SchemeLibrary.withNote(renamed.schemes, "丙", "  只在直向  ") as SchemeLibrary.NoteEdit.Ok
        assertEquals("只在直向", noted.schemes.first().note)
        assertTrue(SchemeLibrary.withNote(renamed.schemes, "丙", "字".repeat(81)) is SchemeLibrary.NoteEdit.TooLong)

        val replaced = SchemeLibrary.upsert(noted.schemes, noted.schemes.first().copy(note = "留下"))
        assertEquals("留下", replaced.first { it.name == "丙" }.note)
        assertEquals(listOf("丙", "乙"), replaced.map { it.name })
    }

    @Test
    fun displayOrderPrefersRecentlyUsed() {
        val older = sampleClick("B").copy(lastUsedAt = 10)
        val newer = sampleClick("A").copy(lastUsedAt = 20)
        val unused = sampleClick("C")
        assertEquals(listOf("A", "B", "C"), SchemeLibrary.sortedForDisplay(listOf(unused, older, newer)).map { it.name })
    }

    @Test
    fun startersStayInsideTheScreenAndAreFinite() {
        val sizes = listOf(1080 to 2400, 2400 to 1080, 320 to 480)
        for ((w, h) in sizes) {
            for (id in StarterRecipes.Id.entries) {
                val draft = StarterRecipes.materialize(id, w, h)!!
                assertTrue(draft.params.cycleCount > 0)
                assertTrue(draft.params.stopAfterMs > 0)
                assertEquals(0, Placement.outsideCount(draft.nodes, w, h))
                draft.nodes.forEach { node ->
                    assertTrue(node.x in 0f..(w - 1f))
                    assertTrue(node.y in 0f..(h - 1f))
                }
            }
        }
        assertNull(StarterRecipes.materialize(StarterRecipes.Id.CENTER_REPEAT, 80, 200))
        val center = StarterRecipes.materialize(StarterRecipes.Id.CENTER_REPEAT, 1080, 2400)!!
        assertEquals(SessionType.SINGLE, center.type)
        assertEquals(1, center.nodes.size)
        assertEquals(540f, center.nodes.single().x, 1f)
        val scroll = StarterRecipes.materialize(StarterRecipes.Id.SCROLL_UP, 1080, 2400)!!
        assertTrue(scroll.nodes[0].y > scroll.nodes[1].y)
        assertEquals(scroll.nodes[0].groupId, scroll.nodes[1].groupId)
        assertNotEquals(scroll.nodes[0].groupId, StarterRecipes.materialize(StarterRecipes.Id.SCROLL_UP, 1080, 2400)!!.nodes[0].groupId)
        val triple = StarterRecipes.materialize(StarterRecipes.Id.TRIPLE_TAP, 1000, 2000)!!
        assertEquals(3, triple.nodes.size)
        assertEquals(triple.nodes[0].x, triple.nodes[2].x)
        assertEquals(800L, triple.nodes[2].intervalToNextMs)
        val sides = StarterRecipes.materialize(StarterRecipes.Id.TWO_BUTTONS, 1000, 2000)!!
        assertTrue(sides.nodes[0].x < sides.nodes[1].x)
        val burst = StarterRecipes.materialize(StarterRecipes.Id.BURST, 1080, 2400)!!
        val careful = StarterRecipes.materialize(StarterRecipes.Id.CAREFUL, 1080, 2400)!!
        assertTrue(burst.nodes.single().tapDurationMs < careful.nodes.single().tapDurationMs)
        assertTrue(burst.nodes.single().intervalToNextMs < careful.nodes.single().intervalToNextMs)
        assertTrue(burst.params.stopAfterMs < careful.params.stopAfterMs)
        val paging = StarterRecipes.materialize(StarterRecipes.Id.LIST_SETTLE, 1080, 2400)!!
        assertTrue(paging.nodes[0].y > paging.nodes[1].y)
        assertTrue(paging.params.swipeDurationMs > scroll.params.swipeDurationMs)
        assertTrue(paging.nodes[0].intervalToNextMs > scroll.nodes[0].intervalToNextMs)
        val checkIn = StarterRecipes.materialize(StarterRecipes.Id.CHECK_IN, 1000, 2000)!!
        assertEquals(2, checkIn.nodes.size)
        assertEquals(checkIn.nodes[0].x, checkIn.nodes[1].x)
        assertEquals(checkIn.nodes[0].y, checkIn.nodes[1].y)
        assertTrue(checkIn.nodes[0].y > 2000 * 0.65f)
        assertTrue(checkIn.nodes[0].intervalToNextMs > checkIn.nodes[1].intervalToNextMs)
    }

    @Test
    fun librarySearchMatchesNameAndNoteAndSorts() {
        val daily = sampleClick("每日").copy(lastUsedAt = 5, note = "直向領取")
        val alpha = sampleClick("Alpha").copy(lastUsedAt = 20, note = "")
        val side = sampleClick("左右").copy(lastUsedAt = 0, note = "技能")
        val all = listOf(daily, alpha, side)
        val recent = SchemeLibrary.query(all, "  ", SchemeLibrary.Sort.RECENT)
        assertEquals(listOf("Alpha", "每日", "左右"), recent.matches.map { it.name })
        assertEquals(3, recent.total)
        val named = SchemeLibrary.query(all, "", SchemeLibrary.Sort.NAME)
        assertEquals(listOf("Alpha", "左右", "每日"), named.matches.map { it.name })
        val byNote = SchemeLibrary.query(all, "領取", SchemeLibrary.Sort.NAME)
        assertEquals(listOf("每日"), byNote.matches.map { it.name })
        val byName = SchemeLibrary.query(all, "alp", SchemeLibrary.Sort.RECENT)
        assertEquals(listOf("Alpha"), byName.matches.map { it.name })
        val none = SchemeLibrary.query(all, "沒有這個", SchemeLibrary.Sort.RECENT)
        assertTrue(none.matches.isEmpty())
        assertEquals(3, none.total)
    }

    @Test
    fun permissionGapFollowsOverlayThenClickMethod() {
        assertEquals(FixTarget.OVERLAY, PermissionGap.firstMissing(false, true, false, false))
        assertEquals(FixTarget.ROOT, PermissionGap.firstMissing(true, true, true, false))
        assertEquals(FixTarget.ACCESSIBILITY, PermissionGap.firstMissing(true, false, false, true))
        assertEquals(FixTarget.NONE, PermissionGap.firstMissing(true, false, true, false))
        assertEquals(FixTarget.NONE, PermissionGap.firstMissing(true, true, false, true))
    }

    @Test
    fun elapsedNeverGoesNegative() {
        val record = record(StopReason.USER, 3, 1, "")
        assertEquals(1500L, elapsedMs(record.copy(startedAtEpochMs = 1_000, endedAtEpochMs = 2_500)))
        assertEquals(0L, elapsedMs(record.copy(startedAtEpochMs = 5_000, endedAtEpochMs = 1_000)))
    }

    @Test
    fun unsavedPointsMustBeConfirmedBeforeReplace() {
        val saved = sampleClick("每日").copy(note = "直向")
        val live = LiveSession(
            type = saved.type,
            nodes = saved.nodes,
            params = saved.params,
            activeName = saved.name
        )
        assertTrue(unsavedWork(live, saved) is UnsavedWork.None)
        assertFalse(mustConfirmReplace(unsavedWork(live, saved), replacesLive = true))
        val moved = live.copy(nodes = listOf(saved.nodes.single().copy(x = saved.nodes.single().x + 12f)))
        val edits = unsavedWork(moved, saved)
        assertTrue(edits is UnsavedWork.Edits && edits.savedName == "每日")
        assertTrue(mustConfirmReplace(edits, replacesLive = true))
        assertFalse(mustConfirmReplace(edits, replacesLive = false))
        val fresh = live.copy(activeName = "")
        assertTrue(unsavedWork(fresh, saved) is UnsavedWork.NewPoints)
        assertTrue(unsavedWork(live.copy(nodes = emptyList()), null) is UnsavedWork.None)
        assertFalse(applyReplacesLive(SessionPlans.ApplyPlan.SAVE_ONLY))
        assertFalse(applyReplacesLive(SessionPlans.ApplyPlan.SAVE_AND_WAIT))
        assertTrue(applyReplacesLive(SessionPlans.ApplyPlan.START_SERVICE))
        assertFalse(loadReplacesLive(SessionPlans.LoadPlan.BLOCKED))
        assertTrue(loadReplacesLive(SessionPlans.LoadPlan.STAGE_AND_START))
    }

    @Test
    fun undoRestoresTheDeletedSchemeAndKeepsANameCollision() {
        val daily = sampleClick("每日").copy(note = "直向領取", lastUsedAt = 9)
        val other = sampleClick("其他")
        val deleted = SchemeLibrary.delete(listOf(daily, other), "每日")
        assertEquals(listOf("其他"), deleted.map { it.name })
        val (back, name) = SchemeLibrary.restore(deleted, daily)
        assertEquals("每日", name)
        assertEquals(listOf("其他", "每日"), back.map { it.name })
        assertEquals("直向領取", back.last().note)
        assertEquals(daily.nodes.single().x, back.last().nodes.single().x)
        val occupied = deleted + sampleClick("每日")
        val (both, renamed) = SchemeLibrary.restore(occupied, daily)
        assertEquals("每日 2", renamed)
        assertEquals("", both.first { it.name == "每日" }.note)
        assertEquals("直向領取", both.first { it.name == "每日 2" }.note)
    }

    @Test
    fun importKeepsTheExistingSchemeAndRenamesTheIncomingCopy() {
        val existing = listOf(sampleClick("A").copy(note = "原本"))
        val incoming = sampleClick("A").copy(note = "新的")
        val (merged, name) = SchemeLibrary.adding(existing, incoming, null)
        assertEquals("A 2", name)
        assertEquals(listOf("A", "A 2"), merged.map { it.name })
        assertEquals("原本", merged.first().note)
        assertEquals("新的", merged.last().note)
    }

    @Test
    fun placementBandsAndOffscreenCount() {
        assertEquals(Placement.Band.LOW, Placement.band(10f, 100))
        assertEquals(Placement.Band.MID, Placement.band(50f, 100))
        assertEquals(Placement.Band.HIGH, Placement.band(90f, 100))
        assertEquals(Placement.Band.OFF_LOW, Placement.band(-1f, 100))
        assertEquals(Placement.Band.OFF_HIGH, Placement.band(100f, 100))
        val nodes = listOf(
            TouchNode(order = 1, x = 10f, y = 10f),
            TouchNode(order = 2, x = -5f, y = 10f),
            TouchNode(order = 3, x = 200f, y = 10f)
        )
        assertEquals(2, Placement.outsideCount(nodes, 100, 100))
        assertEquals(-1, Placement.outsideCount(nodes, 0, 100))
        val facts = Placement.describe(
            TouchNode(order = 4, x = 10f, y = 80f, kind = NodeKind.DRAG_START, clickCount = 0, intervalToNextMs = -3),
            100,
            100
        )
        assertEquals(Placement.Role.DRAG_START, facts.role)
        assertEquals(1, facts.clicks)
        assertEquals(0L, facts.waitMs)
        val (shown, hidden) = Placement.listed(List(32) { TouchNode(order = it + 1, x = 1f, y = 1f) })
        assertEquals(30, shown.size)
        assertEquals(2, hidden)
    }

    @Test
    fun applyAndLoadPlans() {
        for (gate in SessionPlans.Gate.entries) {
            val save = SessionPlans.decideApply(saveOnly = true, gate = gate, overlayRunning = true)
            assertEquals(SessionPlans.ApplyPlan.SAVE_ONLY, save.plan)
        }
        assertEquals(
            SessionPlans.ApplyPlan.BLOCKED,
            SessionPlans.decideApply(false, SessionPlans.Gate.PLAYING, true).plan
        )
        assertEquals(
            SessionPlans.ApplyPlan.BLOCKED,
            SessionPlans.decideApply(false, SessionPlans.Gate.RECORDING, false).plan
        )
        assertEquals(
            SessionPlans.ApplyPlan.UPDATE_LIVE,
            SessionPlans.decideApply(false, SessionPlans.Gate.READY, true).plan
        )
        assertEquals(
            SessionPlans.ApplyPlan.START_SERVICE,
            SessionPlans.decideApply(false, SessionPlans.Gate.READY, false).plan
        )
        assertEquals(
            SessionPlans.ApplyPlan.SAVE_AND_WAIT,
            SessionPlans.decideApply(false, SessionPlans.Gate.NEED_ROOT, false).plan
        )
        assertEquals(SessionPlans.LoadPlan.BLOCKED, SessionPlans.decideLoad(SessionPlans.Gate.PLAYING, true))
        assertEquals(SessionPlans.LoadPlan.STAGE_ONLY, SessionPlans.decideLoad(SessionPlans.Gate.NEED_OVERLAY, false))
        assertEquals(SessionPlans.LoadPlan.STAGE_AND_SHOW, SessionPlans.decideLoad(SessionPlans.Gate.READY, true))
        assertEquals(SessionPlans.LoadPlan.STAGE_AND_START, SessionPlans.decideLoad(SessionPlans.Gate.READY, false))
        assertEquals(SessionPlans.StartChoice.RESUME_STAGED, SessionPlans.startChoice(true, 2))
        assertEquals(SessionPlans.StartChoice.PICK_TYPE, SessionPlans.startChoice(true, 0))
        assertEquals(SessionPlans.StartChoice.PICK_TYPE, SessionPlans.startChoice(false, 3))
        assertEquals(
            SessionPlans.Gate.NEED_ROOT,
            SessionPlans.gate(false, false, true, rootMode = true, accessibilityOn = true, rootAuthorized = false)
        )
        assertEquals(
            SessionPlans.Gate.READY,
            SessionPlans.gate(false, false, true, rootMode = false, accessibilityOn = true, rootAuthorized = false)
        )
        assertEquals(
            SessionPlans.Gate.PLAYING,
            SessionPlans.gate(true, true, false, rootMode = false, accessibilityOn = false, rootAuthorized = false)
        )
    }

    @Test
    fun playFactsAndTimeWords() {
        assertEquals(StopReason.ERROR, PlaybackFacts.resolveStopReason(StopReason.USER, "失敗"))
        assertEquals(StopReason.TIME_LIMIT, PlaybackFacts.resolveStopReason(StopReason.TIME_LIMIT, "舊錯誤"))
        assertEquals(StopReason.USER, PlaybackFacts.resolveStopReason(StopReason.USER, "  "))
        val failed = PlaybackFacts.viewOf(record(StopReason.ERROR, actions = 0, cycle = 0, error = "沒有權限"))
        assertEquals(PlaybackFacts.Kind.FAILED, failed.kind)
        assertEquals(1, failed.cycle)
        assertEquals("沒有權限", failed.error)
        assertEquals(PlaybackFacts.Kind.CYCLES_DONE, PlaybackFacts.viewOf(record(StopReason.CYCLE_LIMIT, 40, 40, "")).kind)
        assertEquals(PlaybackFacts.Kind.CLEARED, PlaybackFacts.viewOf(record(StopReason.EMPTY, 0, 1, "")).kind)
        assertEquals(SpanWords.Unlimited, spanWords(0))
        assertEquals(SpanWords.Millis(16), spanWords(16))
        assertEquals(SpanWords.Millis(1500), spanWords(1500))
        assertEquals(SpanWords.Seconds(30), spanWords(30_000))
        assertEquals(SpanWords.Minutes(2), spanWords(120_000))
        assertEquals(SpanWords.MinutesSeconds(1, 5), spanWords(65_000))
        assertTrue(PlaybackCaps.isPreset(PlaybackCaps.NONE))
        assertTrue(!PlaybackCaps.isPreset(5_000))

        val zone = ZoneOffset.UTC
        val today = java.time.LocalDate.of(2024, 6, 15).atTime(15, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(WhenKind.JUST_NOW, whenFact(today, today + 30_000, zone).kind)
        assertEquals(WhenKind.MINUTES, whenFact(today - 40 * 60_000, today, zone).kind)
        assertEquals(WhenKind.TODAY, whenFact(today - 2 * 60 * 60_000, today, zone).kind)
        val yesterday = java.time.LocalDate.of(2024, 6, 14).atTime(23, 10).toInstant(ZoneOffset.UTC).toEpochMilli()
        val yesterdayFact = whenFact(yesterday, today, zone)
        assertEquals(WhenKind.YESTERDAY, yesterdayFact.kind)
        assertEquals(23, yesterdayFact.hour)
        assertEquals(10, yesterdayFact.minute)
        val older = java.time.LocalDate.of(2024, 6, 10).atTime(8, 5).toInstant(ZoneOffset.UTC).toEpochMilli()
        val olderFact = whenFact(older, today, zone)
        assertEquals(WhenKind.OLDER, olderFact.kind)
        assertEquals(6, olderFact.month)
        assertEquals(10, olderFact.day)
        val encoded = PlayLogCodec.encode(listOf(record(StopReason.TIME_LIMIT, 8, 2, "")))
        val decoded = PlayLogCodec.decode(encoded)!!.single()
        assertEquals(StopReason.TIME_LIMIT, decoded.reason)
        assertEquals(8, decoded.actions)
        assertNull(PlayLogCodec.decode("{"))
    }

    private fun assertProblem(raw: String, problem: SchemeCodec.Problem) {
        val result = SchemeCodec.preview(raw, emptySet())
        assertTrue(result.toString(), result is SchemeCodec.Import.Err && result.problem == problem)
    }

    private fun sampleClick(name: String) = Scheme(
        name = name,
        type = SessionType.SINGLE,
        nodes = listOf(TouchNode(order = 1, x = 10f, y = 20f, intervalToNextMs = 120, clickCount = 1)),
        params = GlobalParams(cycleCount = 4, stopAfterMs = 30_000, jitter = false, tapDurationMs = 16, swipeDurationMs = 280),
        note = "",
        lastUsedAt = 0
    )

    private fun sampleDrag(name: String) = Scheme(
        name = name,
        type = SessionType.MULTI,
        nodes = listOf(
            TouchNode(order = 1, x = 100f, y = 800f, intervalToNextMs = 400, kind = NodeKind.DRAG_START, groupId = "g1"),
            TouchNode(order = 2, x = 100f, y = 300f, intervalToNextMs = 400, kind = NodeKind.DRAG_END, groupId = "g1")
        ),
        params = GlobalParams(cycleCount = 12, stopAfterMs = 45_000, jitter = false, tapDurationMs = 16, swipeDurationMs = 320),
        note = "略過對話",
        lastUsedAt = 42L
    )

    private fun record(reason: StopReason, actions: Int, cycle: Int, error: String) = PlayRecord(
        id = "1",
        startedAtEpochMs = 1,
        endedAtEpochMs = 2,
        actions = actions,
        cycleOrdinal = cycle,
        finishedAllCycles = reason == StopReason.CYCLE_LIMIT,
        reason = reason,
        error = error,
        label = "",
        backend = PlayRecord.BACKEND_ACCESSIBILITY
    )
}
