package com.wusui.androidautoclick.engine

/**
 * Pull the resumed activity package out of `dumpsys activity activities`.
 *
 * Root (the uinput helper) and the shell `input` fallback both have su, so
 * they share this parse. Prefer the resumed-activity fields over anything
 * that might name an overlay or the IME.
 */
object ForegroundDump {
    private val patterns = listOf(
        Regex("""topResumedActivity=[^\n]*?\s([\w.]+\.[\w.]+)/"""),
        Regex("""\bmResumedActivity:[^\n]*?\s([\w.]+\.[\w.]+)/"""),
        Regex("""\bResumedActivity:[^\n]*?\s([\w.]+\.[\w.]+)/"""),
        Regex("""\bResumed:[^\n]*?\s([\w.]+\.[\w.]+)/""")
    )

    fun parseResumedPackage(dump: String): String? {
        if (dump.isBlank()) return null
        for (pattern in patterns) {
            val pkg = pattern.find(dump)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (pkg.contains('.')) return pkg
        }
        return null
    }
}
