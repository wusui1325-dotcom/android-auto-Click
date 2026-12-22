package com.wusui.androidautoclick.root

import kotlin.math.roundToInt

/**
 * Line protocol for the persistent root injector.
 *
 * CONFIG nativeW nativeH [rotation]
 *   nativeW/H are the display's natural (ROTATION_0) pixel size — the
 *   helper's stable ABS range. rotation is Surface.getRotation() (0/1/2/3).
 *   A two-argument CONFIG is accepted as rotation 0 (backward-safe).
 *
 * TAP / SWIPE coordinates are in that same natural axis space (Kotlin
 * converts from screen pixels before sending).
 */
object RootProtocol {
    data class ConfigCmd(val nativeWidth: Int, val nativeHeight: Int, val rotation: Int)

    fun config(nativeWidth: Int, nativeHeight: Int, rotation: Int = 0): String =
        "CONFIG ${nativeWidth.coerceAtLeast(1)} ${nativeHeight.coerceAtLeast(1)} ${normalizeRotation(rotation)}"

    fun coordsUsable(vararg values: Float): Boolean = values.all { it.isFinite() }

    /** Finite coordinates only. Non-finite input becomes 0 so formatting cannot throw. */
    fun roundCoord(v: Float): Int {
        if (!v.isFinite()) return 0
        return v.coerceIn(-1_000_000f, 1_000_000f).roundToInt()
    }

    fun tap(x: Float, y: Float, durationMs: Long): String =
        "TAP ${roundCoord(x)} ${roundCoord(y)} ${durationMs.coerceIn(1L, 60_000L)}"

    fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): String =
        "SWIPE ${roundCoord(x1)} ${roundCoord(y1)} ${roundCoord(x2)} ${roundCoord(y2)} ${durationMs.coerceIn(1L, 60_000L)}"

    const val PING = "PING"
    const val QUIT = "QUIT"

    fun normalizeRotation(rotation: Int): Int {
        val r = rotation % 4
        return if (r < 0) r + 4 else r
    }

    /**
     * Parse a CONFIG line. Accepts "CONFIG w h" (rotation defaults to 0)
     * and "CONFIG w h rotation". Returns null if the line is not CONFIG
     * or the first two integers are missing.
     */
    fun parseConfig(line: String): ConfigCmd? {
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.isEmpty() || parts[0] != "CONFIG") return null
        if (parts.size < 3) return null
        val w = parts[1].toIntOrNull() ?: return null
        val h = parts[2].toIntOrNull() ?: return null
        val rot = if (parts.size >= 4) parts[3].toIntOrNull() ?: 0 else 0
        return ConfigCmd(w.coerceAtLeast(1), h.coerceAtLeast(1), normalizeRotation(rot))
    }

    fun isOk(reply: String?): Boolean {
        if (reply == null) return false
        val t = reply.trim()
        return t == "OK" || t.startsWith("OK ")
    }

    /** "ERROR …" is not a protocol error. Only the helper's "ERR" token is. */
    fun isErr(reply: String?): Boolean {
        if (reply == null) return false
        val t = reply.trim()
        return t == "ERR" || t.startsWith("ERR ")
    }

    fun isTerminal(reply: String?): Boolean = isOk(reply) || isErr(reply)

    private val INT_TOKEN = Regex("-?\\d+")

    /**
     * `input` argv for the slow fallback. Tokens are only the word `input` /
     * `swipe` and integer strings. Anything else (a scheme name, `;`, quotes)
     * is rejected so it cannot be parsed as shell syntax.
     */
    fun inputArgv(protocolLine: String): List<String>? {
        val parts = protocolLine.trim().split(Regex("\\s+"))
        if (parts.isEmpty()) return null
        fun integer(token: String): String? {
            if (!INT_TOKEN.matches(token)) return null
            token.toLongOrNull() ?: return null
            return token
        }
        fun duration(token: String): String? {
            val n = integer(token)?.toLongOrNull() ?: return null
            return n.coerceIn(1L, 60_000L).toString()
        }
        return when (parts[0]) {
            "TAP" -> {
                if (parts.size != 4) return null
                val x = integer(parts[1]) ?: return null
                val y = integer(parts[2]) ?: return null
                val d = duration(parts[3]) ?: return null
                listOf("input", "swipe", x, y, x, y, d)
            }
            "SWIPE" -> {
                if (parts.size != 6) return null
                val x1 = integer(parts[1]) ?: return null
                val y1 = integer(parts[2]) ?: return null
                val x2 = integer(parts[3]) ?: return null
                val y2 = integer(parts[4]) ?: return null
                val d = duration(parts[5]) ?: return null
                listOf("input", "swipe", x1, y1, x2, y2, d)
            }
            else -> null
        }
    }

    /**
     * Fixed shell script. The numbers are the shell's positional parameters,
     * not text spliced into the `input` command.
     */
    fun shellFromArgv(argv: List<String>): String? {
        if (argv.size != 7 || argv[0] != "input" || argv[1] != "swipe") return null
        val nums = argv.drop(2)
        if (nums.any { !INT_TOKEN.matches(it) || it.toLongOrNull() == null }) return null
        return "set -- ${nums.joinToString(" ")}; input swipe \"\$1\" \"\$2\" \"\$3\" \"\$4\" \"\$5\""
    }
}
