package com.wusui.androidautoclick.content

/**
 * Small JSON reader/writer for scheme files. Unit tests run on the JVM, where
 * Android's org.json is a stub, so the on-disk format lives here.
 */
internal object JsonMini {

    class ParseException : Exception()

    internal sealed interface Jv {
        data class Obj(val fields: LinkedHashMap<String, Jv>) : Jv
        data class Arr(val items: List<Jv>) : Jv
        data class Str(val value: String) : Jv
        data class Num(val raw: String) : Jv
        data class Bool(val value: Boolean) : Jv
        data object Null : Jv
    }

    fun parse(input: String): Jv {
        val p = Parser(input)
        val v = p.parseValue()
        p.skip()
        if (!p.eof()) throw ParseException()
        return v
    }

    fun compact(v: Jv): String = buildString { write(v, pretty = false, indent = 0) }

    fun pretty(v: Jv): String = buildString { write(v, pretty = true, indent = 0) }

    fun obj(vararg pairs: Pair<String, Jv>): Jv.Obj {
        val fields = LinkedHashMap<String, Jv>()
        pairs.forEach { (k, value) -> fields[k] = value }
        return Jv.Obj(fields)
    }

    fun arr(items: List<Jv>): Jv.Arr = Jv.Arr(items)

    fun str(value: String): Jv = Jv.Str(value)

    fun num(value: Long): Jv = Jv.Num(value.toString())

    fun num(value: Double): Jv = Jv.Num(formatNumber(value))

    fun bool(value: Boolean): Jv = Jv.Bool(value)

    fun formatNumber(value: Double): String {
        if (!value.isFinite()) return "0"
        val asLong = value.toLong()
        return if (value == asLong.toDouble()) asLong.toString() else value.toString()
    }

    private fun StringBuilder.write(v: Jv, pretty: Boolean, indent: Int) {
        when (v) {
            Jv.Null -> append("null")
            is Jv.Bool -> append(if (v.value) "true" else "false")
            is Jv.Num -> append(v.raw)
            is Jv.Str -> append(escape(v.value))
            is Jv.Arr -> {
                append('[')
                if (v.items.isEmpty()) {
                    append(']')
                    return
                }
                v.items.forEachIndexed { index, item ->
                    if (pretty) append('\n').append(indentOf(indent + 1))
                    write(item, pretty, indent + 1)
                    if (index != v.items.lastIndex) append(',')
                }
                if (pretty) append('\n').append(indentOf(indent))
                append(']')
            }
            is Jv.Obj -> {
                append('{')
                if (v.fields.isEmpty()) {
                    append('}')
                    return
                }
                val entries = v.fields.entries.toList()
                entries.forEachIndexed { index, (key, value) ->
                    if (pretty) append('\n').append(indentOf(indent + 1))
                    append(escape(key)).append(if (pretty) ": " else ":")
                    write(value, pretty, indent + 1)
                    if (index != entries.lastIndex) append(',')
                }
                if (pretty) append('\n').append(indentOf(indent))
                append('}')
            }
        }
    }

    private fun indentOf(level: Int): String = "  ".repeat(level)

    private fun escape(value: String): String = buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }

    private class Parser(private val s: String) {
        private var i = 0

        fun eof(): Boolean = i >= s.length

        fun skip() {
            while (!eof()) {
                when (s[i]) {
                    ' ', '\n', '\r', '\t' -> i++
                    else -> return
                }
            }
        }

        fun parseValue(): Jv {
            skip()
            if (eof()) throw ParseException()
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> Jv.Str(string())
                't' -> literal("true", Jv.Bool(true))
                'f' -> literal("false", Jv.Bool(false))
                'n' -> literal("null", Jv.Null)
                else -> if (c == '-' || c.isDigit()) number() else throw ParseException()
            }
        }

        private fun literal(token: String, value: Jv): Jv {
            if (!s.startsWith(token, i)) throw ParseException()
            i += token.length
            return value
        }

        private fun obj(): Jv.Obj {
            i++
            val fields = LinkedHashMap<String, Jv>()
            skip()
            if (!eof() && s[i] == '}') {
                i++
                return Jv.Obj(fields)
            }
            while (!eof()) {
                skip()
                if (eof() || s[i] != '"') throw ParseException()
                val key = string()
                skip()
                if (eof() || s[i] != ':') throw ParseException()
                i++
                fields[key] = parseValue()
                skip()
                if (eof()) throw ParseException()
                when (s[i]) {
                    ',' -> i++
                    '}' -> {
                        i++
                        return Jv.Obj(fields)
                    }
                    else -> throw ParseException()
                }
            }
            throw ParseException()
        }

        private fun arr(): Jv.Arr {
            i++
            val items = mutableListOf<Jv>()
            skip()
            if (!eof() && s[i] == ']') {
                i++
                return Jv.Arr(items)
            }
            while (!eof()) {
                items += parseValue()
                skip()
                if (eof()) throw ParseException()
                when (s[i]) {
                    ',' -> i++
                    ']' -> {
                        i++
                        return Jv.Arr(items)
                    }
                    else -> throw ParseException()
                }
            }
            throw ParseException()
        }

        private fun string(): String {
            if (eof() || s[i] != '"') throw ParseException()
            i++
            val out = StringBuilder()
            while (!eof()) {
                val c = s[i++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (eof()) throw ParseException()
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw ParseException()
                                val hex = s.substring(i, i + 4)
                                val code = hex.toIntOrNull(16) ?: throw ParseException()
                                out.append(code.toChar())
                                i += 4
                            }
                            else -> throw ParseException()
                        }
                    }
                    else -> if (c < ' ') throw ParseException() else out.append(c)
                }
            }
            throw ParseException()
        }

        private fun number(): Jv {
            val start = i
            if (s[i] == '-') {
                i++
                if (eof() || !s[i].isDigit()) throw ParseException()
            }
            if (s[i] == '0') {
                i++
            } else {
                while (!eof() && s[i].isDigit()) i++
            }
            if (!eof() && s[i] == '.') {
                i++
                if (eof() || !s[i].isDigit()) throw ParseException()
                while (!eof() && s[i].isDigit()) i++
            }
            if (!eof() && (s[i] == 'e' || s[i] == 'E')) {
                i++
                if (!eof() && (s[i] == '+' || s[i] == '-')) i++
                if (eof() || !s[i].isDigit()) throw ParseException()
                while (!eof() && s[i].isDigit()) i++
            }
            val raw = s.substring(start, i)
            if (raw.toDoubleOrNull()?.isFinite() != true) throw ParseException()
            return Jv.Num(raw)
        }
    }
}

internal fun JsonMini.Jv.Obj.text(key: String): String? = (fields[key] as? JsonMini.Jv.Str)?.value

internal fun JsonMini.Jv.Obj.boolean(key: String): Boolean? = (fields[key] as? JsonMini.Jv.Bool)?.value

internal fun JsonMini.Jv.Obj.decimal(key: String): Double? =
    (fields[key] as? JsonMini.Jv.Num)?.raw?.toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun JsonMini.Jv.Obj.whole(key: String): Long? = decimal(key)?.toLong()

internal fun JsonMini.Jv.Obj.items(key: String): List<JsonMini.Jv>? =
    (fields[key] as? JsonMini.Jv.Arr)?.items

internal fun JsonMini.Jv.Obj.nil(key: String): Boolean =
    !fields.containsKey(key) || fields[key] is JsonMini.Jv.Null
