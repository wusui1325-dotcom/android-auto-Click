package com.wusui.androidautoclick.data

import java.io.File
import java.io.FileOutputStream

/**
 * Replace a text file by writing a temp file, keeping the previous complete
 * file as `.bak`, then renaming. A crash or a full disk leaves the last good
 * copy in place. A torn primary is ignored in favor of that backup.
 */
object DurableText {
    fun save(
        directory: File,
        name: String,
        text: String,
        wellFormed: (String) -> Boolean
    ): Boolean {
        if (!directory.isDirectory && !directory.mkdirs()) return false
        if (!wellFormed(text)) return false
        val dest = File(directory, name)
        val bak = File(directory, "$name.bak")
        val tmp = File(directory, "$name.tmp")
        return try {
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (dest.isFile) {
                val current = try {
                    dest.readText(Charsets.UTF_8)
                } catch (_: Exception) {
                    null
                }
                if (current != null && wellFormed(current)) {
                    dest.copyTo(bak, overwrite = true)
                }
            }
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                return false
            }
            true
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    fun load(directory: File, name: String, wellFormed: (String) -> Boolean): String? {
        val primary = readIfWellFormed(File(directory, name), wellFormed)
        if (primary != null) return primary
        return readIfWellFormed(File(directory, "$name.bak"), wellFormed)
    }

    private fun readIfWellFormed(file: File, wellFormed: (String) -> Boolean): String? {
        if (!file.isFile) return null
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return null
        }
        return if (wellFormed(text)) text else null
    }
}
