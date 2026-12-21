package com.bepinex.android

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Restrict the temporary override to [IL2CPP]. Other plugin settings must survive a save. */
internal class UnityLibraryConfig(private val file: File) {
    private val text = if (file.isFile) file.readText() else ""
    private val section = Regex("""(?im)^[ \t]*\[IL2CPP][ \t]*\r?$""").find(text)
    private val nextSection = section?.let {
        Regex("""(?m)^[ \t]*\[""").find(text, it.range.last + 1)?.range?.first
    } ?: text.length
    private val entry = section?.let {
        Regex("""(?im)^[ \t]*UnityBaseLibrariesSource[ \t]*=([^\r\n]*)""")
            .find(text, it.range.last + 1)?.takeIf { match -> match.range.first < nextSection }
    }

    val source = entry?.groupValues?.get(1)?.trim() ?: DEFAULT_SOURCE
    val originalLine = entry?.value.orEmpty()

    fun disable() {
        if (source.isEmpty()) return
        val disabled = "UnityBaseLibrariesSource ="
        update(when {
            entry != null -> text.replaceRange(entry.range, disabled)
            section != null -> text.substring(0, nextSection).trimEnd() + "\n$disabled\n" + text.substring(nextSection)
            else -> "$text\n[IL2CPP]\n$disabled\n"
        })
    }

    fun restore(line: String) {
        if (entry != null && source.isEmpty()) update(text.replaceRange(entry.range, line))
    }

    private fun update(contents: String) {
        file.parentFile!!.mkdirs()
        val tmp = File.createTempFile(".unity-", ".tmp", file.parentFile)
        try {
            tmp.writeText(contents)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    companion object {
        const val DEFAULT_SOURCE = "https://unity.bepinex.dev/libraries/{VERSION}.zip"
    }
}
