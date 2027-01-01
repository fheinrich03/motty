package dev.motty.theme

import java.io.File
import java.security.MessageDigest

/** A theme that was downloaded: its [id] is the cache file's name, [name] what the library calls it. */
class CachedTheme(val id: String, val name: String)

/**
 * The downloaded themes, one file each in [dir],.
 * A file is the theme as downloaded with one comment line on top that holds its name; the file
 * name is a hash of the library name, since names have spaces, emoji and dashes in them.
 */
class ThemeCache(private val dir: File) {
    fun idFor(name: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(name.toByteArray())
        return LIBRARY_PREFIX + hash.take(ID_BYTES).joinToString("") { "%02x".format(it) }
    }

    /** Stores [text], a theme in Ghostty's format, under [name] and returns its id. */
    fun save(name: String, text: String): String {
        val id = idFor(name)
        dir.mkdirs()
        val target = file(id)
        val partial = File(dir, "$id.part")
        partial.writeText("$NAME_PREFIX$name\n$text")
        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
        return id
    }

    /** The cached theme [id] as tokens, or null if it is not cached or its file is damaged. */
    fun load(id: String): ThemeTokens? {
        if (!isLibraryId(id)) return null
        val file = file(id)
        if (!file.isFile) return null
        val lines = file.readText()
        val name = nameOf(lines) ?: return null
        val terminal = GhosttyThemeParser.parse(lines) ?: return null
        return ThemeMapper.tokens(id, name, terminal)
    }

    fun list(): List<CachedTheme> = dir.listFiles { file -> file.name.endsWith(THEME_SUFFIX) }.orEmpty()
        .mapNotNull { file -> nameOf(file.readText())?.let { CachedTheme(file.name.removeSuffix(THEME_SUFFIX), it) } }
        .sortedBy { it.name.lowercase() }

    fun remove(id: String) {
        if (isLibraryId(id)) file(id).delete()
    }

    private fun file(id: String): File {
        require(isLibraryId(id)) { "not a library theme id: $id" }
        return File(dir, id + THEME_SUFFIX)
    }

    private fun nameOf(text: String): String? =
        text.lineSequence().firstOrNull()?.takeIf { it.startsWith(NAME_PREFIX) }?.removePrefix(NAME_PREFIX)?.takeIf { it.isNotBlank() }

    companion object {
        const val LIBRARY_PREFIX = "lib-"
        private const val NAME_PREFIX = "# motty-theme-name: "
        private const val THEME_SUFFIX = ".theme"

        fun isLibraryId(id: String) = id.startsWith(LIBRARY_PREFIX) && id.all { it.isLetterOrDigit() || it == '-' }

        private const val ID_BYTES = 12
    }
}
