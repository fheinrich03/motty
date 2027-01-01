package dev.motty.theme

import java.io.IOException
import java.net.URLEncoder

/** Fetches a text over HTTP; the app's one is [HttpTextFetcher], tests bring their own. */
fun interface TextFetcher {
    /** The body at [url], at most [maxBytes] of it. Throws [IOException] on any failure. */
    fun get(url: String, maxBytes: Int): String
}

/** The library's list of themes; [failure] says why it came from the cache only, else null. */
class ThemeList(val names: List<String>, val failure: String? = null) {
    val online: Boolean get() = failure == null
}

/**
 * The online theme library: the `ghostty/` folder of the iTerm2-Color-Schemes repository
 * (https://github.com/mbadolato/iTerm2-Color-Schemes, MIT), which holds more than 1300 themes,
 * Catppuccin's four flavours and Tokyo Night among them, in Ghostty's format.
 */
class ThemeCatalog(private val fetcher: TextFetcher, private val cache: ThemeCache) {
    /**
     * The names in the library. Offline, or if GitHub does not answer as expected, only the
     * downloaded themes, and [ThemeList.failure] says why.
     */
    fun list(): ThemeList = try {
        val names = parseTree(fetcher.get(TREE_URL, MAX_LIST_BYTES))
        if (names.isEmpty()) throw IOException("the theme list is empty")
        ThemeList(names)
    } catch (failure: IOException) {
        ThemeList(cache.list().map { it.name }, failure.message ?: "no connection")
    }

    /** Downloads the theme called [name], keeps it in the cache and returns it. */
    fun download(name: String): ThemeTokens {
        if (name.isBlank() || '/' in name || '\n' in name) throw IOException("not a theme name: $name")
        val text = fetcher.get(RAW_URL + URLEncoder.encode(name, "UTF-8").replace("+", "%20"), GhosttyThemeParser.MAX_CHARS * 2)
        GhosttyThemeParser.parse(text) ?: throw IOException("$name is not a theme motty can read")
        val id = cache.save(name, text)
        return cache.load(id) ?: throw IOException("$name could not be saved")
    }

    companion object {
        const val RAW_URL = "https://raw.githubusercontent.com/mbadolato/iTerm2-Color-Schemes/master/ghostty/"

        /** The git tree of the folder: one request for all names (the contents API stops at 1000). */
        const val TREE_URL = "https://api.github.com/repos/mbadolato/iTerm2-Color-Schemes/git/trees/master:ghostty"

        private const val MAX_LIST_BYTES = 2 * 1024 * 1024

        private val FILE_ENTRY = Regex(""""path"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"mode"\s*:\s*"[0-7]+"\s*,\s*"type"\s*:\s*"blob"""")

        /** The file names in a GitHub git-tree answer, sorted without regard to case. */
        fun parseTree(json: String): List<String> =
            FILE_ENTRY.findAll(json).map { unescape(it.groupValues[1]) }.filter { it.isNotBlank() }.sortedBy { it.lowercase() }.toList()

        private fun unescape(text: String): String {
            if ('\\' !in text) return text
            val out = StringBuilder()
            var i = 0
            while (i < text.length) {
                val char = text[i]
                if (char != '\\' || i + 1 >= text.length) {
                    out.append(char)
                    i++
                    continue
                }
                when (val next = text[i + 1]) {
                    'u' -> {
                        val code = text.substring(i + 2, minOf(i + 6, text.length)).toIntOrNull(16)
                        if (code == null) out.append('u') else out.append(code.toChar())
                        i += if (code == null) 2 else 6
                    }
                    'n' -> { out.append('\n'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    else -> { out.append(next); i += 2 }
                }
            }
            return out.toString()
        }
    }
}
