package com.wusui.androidautoclick.content

import com.wusui.androidautoclick.engine.Scheme

/** Naming and list edits for the scheme library. No Android APIs. */
object SchemeLibrary {

    const val NAME_MAX = 40
    const val NOTE_MAX = 80

    sealed interface NameCheck {
        data class Ok(val name: String) : NameCheck
        data object Empty : NameCheck
        data object TooLong : NameCheck
    }

    sealed interface NoteCheck {
        data class Ok(val note: String) : NoteCheck
        data object TooLong : NoteCheck
    }

    sealed interface Rename {
        data class Ok(val schemes: List<Scheme>, val name: String) : Rename
        data object Empty : Rename
        data object TooLong : Rename
        data object Missing : Rename
        data object Duplicate : Rename
        data object Unchanged : Rename
    }

    sealed interface NoteEdit {
        data class Ok(val schemes: List<Scheme>, val note: String) : NoteEdit
        data object TooLong : NoteEdit
        data object Missing : NoteEdit
    }

    fun checkName(raw: String): NameCheck {
        val name = raw.trim()
        return when {
            name.isEmpty() -> NameCheck.Empty
            name.length > NAME_MAX -> NameCheck.TooLong
            else -> NameCheck.Ok(name)
        }
    }

    fun checkNote(raw: String): NoteCheck {
        val note = raw.trim()
        return if (note.length > NOTE_MAX) NoteCheck.TooLong else NoteCheck.Ok(note)
    }

    fun uniqueName(desired: String, taken: Set<String>): String {
        val base = desired.trim()
        if (base.isEmpty()) return ""
        if (base !in taken) return base
        var n = 2
        while ("$base $n" in taken) {
            n++
            if (n > 10_000) break
        }
        return "$base $n"
    }

    fun adding(schemes: List<Scheme>, scheme: Scheme, usedAt: Long?): Pair<List<Scheme>, String> {
        val name = uniqueName(scheme.name, schemes.map { it.name }.toSet())
        if (name.isEmpty()) return schemes to ""
        val stored = scheme.copy(
            name = name,
            nodes = scheme.nodes.map { it.copy() },
            lastUsedAt = usedAt ?: 0L
        )
        return (schemes + stored) to name
    }

    /** Replace the scheme with this name, or append it. Keeps the original slot. */
    fun upsert(schemes: List<Scheme>, scheme: Scheme): List<Scheme> {
        var replaced = false
        val next = schemes.map {
            if (it.name == scheme.name) {
                replaced = true
                scheme
            } else {
                it
            }
        }
        return if (replaced) next else next + scheme
    }

    fun rename(schemes: List<Scheme>, from: String, rawTo: String): Rename {
        return when (val check = checkName(rawTo)) {
            NameCheck.Empty -> Rename.Empty
            NameCheck.TooLong -> Rename.TooLong
            is NameCheck.Ok -> {
                if (schemes.none { it.name == from }) return Rename.Missing
                if (check.name == from) return Rename.Unchanged
                if (schemes.any { it.name == check.name }) return Rename.Duplicate
                val next = schemes.map { if (it.name == from) it.copy(name = check.name) else it }
                Rename.Ok(next, check.name)
            }
        }
    }

    fun withNote(schemes: List<Scheme>, name: String, rawNote: String): NoteEdit {
        val check = checkNote(rawNote)
        if (check is NoteCheck.TooLong) return NoteEdit.TooLong
        val note = (check as NoteCheck.Ok).note
        if (schemes.none { it.name == name }) return NoteEdit.Missing
        return NoteEdit.Ok(schemes.map { if (it.name == name) it.copy(note = note) else it }, note)
    }

    fun duplicate(schemes: List<Scheme>, name: String): Pair<List<Scheme>, String>? {
        val src = schemes.find { it.name == name } ?: return null
        val (next, copyName) = adding(schemes, src.copy(lastUsedAt = 0L), usedAt = null)
        if (copyName.isEmpty()) return null
        return next to copyName
    }

    fun delete(schemes: List<Scheme>, name: String): List<Scheme> = schemes.filterNot { it.name == name }

    /**
     * Put a deleted scheme back. The original name is reused when it is free;
     * otherwise the copy is stored under a new name and the occupant stays.
     */
    fun restore(schemes: List<Scheme>, scheme: Scheme): Pair<List<Scheme>, String> {
        if (scheme.name.isBlank()) return schemes to ""
        if (schemes.none { it.name == scheme.name }) return (schemes + scheme) to scheme.name
        return adding(schemes, scheme, scheme.lastUsedAt.takeIf { it > 0L })
    }

    fun sortedForDisplay(schemes: Collection<Scheme>): List<Scheme> =
        schemes.sortedWith(compareByDescending<Scheme> { it.lastUsedAt }.thenBy { it.name })

    /** Show search once the library is long enough that scanning the list is the slow part. */
    const val FIND_WHEN_AT_LEAST = 5

    enum class Sort { RECENT, NAME }

    data class Query(val matches: List<Scheme>, val total: Int)

    fun query(schemes: Collection<Scheme>, rawQuery: String, sort: Sort): Query {
        val sorted = when (sort) {
            Sort.RECENT -> sortedForDisplay(schemes)
            Sort.NAME -> schemes.sortedWith(
                compareBy<Scheme> { it.name.lowercase(java.util.Locale.ROOT) }
                    .thenByDescending { it.lastUsedAt }
            )
        }
        val needle = rawQuery.trim().lowercase(java.util.Locale.ROOT)
        if (needle.isEmpty()) return Query(sorted, sorted.size)
        val matches = sorted.filter { scheme ->
            scheme.name.lowercase(java.util.Locale.ROOT).contains(needle) ||
                scheme.note.lowercase(java.util.Locale.ROOT).contains(needle)
        }
        return Query(matches, sorted.size)
    }
}
