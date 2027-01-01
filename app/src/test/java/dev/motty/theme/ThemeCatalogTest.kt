package dev.motty.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ThemeCatalogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val requested = mutableListOf<String>()
    private var answers = mutableMapOf<String, String>()
    private var offline = false

    private val fetcher = TextFetcher { url, _ ->
        requested += url
        if (offline) throw IOException("no connection")
        answers[url] ?: throw IOException("GitHub answered 404")
    }

    private fun catalog(): Pair<ThemeCatalog, ThemeCache> {
        val cache = ThemeCache(folder.newFolder("themes"))
        return ThemeCatalog(fetcher, cache) to cache
    }

    @Test
    fun parsesTheNamesOutOfGitHubsTreeAnswer() {
        val names = ThemeCatalog.parseTree(ThemeFixtures.TREE_JSON)
        assertEquals(listOf("Catppuccin Mocha", "Rothko — No. 4", "TokyoNight", "🇺🇸 U.S. Navy"), names)
    }

    @Test
    fun parsesEscapedQuotes() {
        val json = """{"tree":[{"path":"a \"quoted\" name","mode":"100644","type":"blob","sha":"x"}]}"""
        assertEquals(listOf("a \"quoted\" name"), ThemeCatalog.parseTree(json))
    }

    @Test
    fun listsTheLibraryWhenOnline() {
        answers[ThemeCatalog.TREE_URL] = ThemeFixtures.TREE_JSON
        val (catalog, _) = catalog()
        val list = catalog.list()
        assertTrue(list.online)
        assertNull(list.failure)
        assertTrue("Catppuccin Mocha" in list.names)
        assertTrue("TokyoNight" in list.names)
    }

    @Test
    fun offlineOnlyTheDownloadedThemesAreListed() {
        answers[ThemeCatalog.TREE_URL] = ThemeFixtures.TREE_JSON
        answers[ThemeCatalog.RAW_URL + "Catppuccin%20Mocha"] = ThemeFixtures.CATPPUCCIN_MOCHA
        val (catalog, _) = catalog()
        catalog.download("Catppuccin Mocha")

        offline = true
        val list = catalog.list()
        assertFalse(list.online)
        assertEquals("no connection", list.failure)
        assertEquals(listOf("Catppuccin Mocha"), list.names)
    }

    @Test
    fun offlineWithNothingDownloadedListsNothing() {
        offline = true
        assertEquals(emptyList<String>(), catalog().first.list().names)
    }

    @Test
    fun anAnswerWithoutThemesCountsAsOffline() {
        answers[ThemeCatalog.TREE_URL] = "<html>Log in to the Wi-Fi</html>"
        val list = catalog().first.list()
        assertFalse(list.online)
    }

    @Test
    fun downloadsAThemeByItsPercentEncodedName() {
        answers[ThemeCatalog.RAW_URL + "Catppuccin%20Mocha"] = ThemeFixtures.CATPPUCCIN_MOCHA
        answers[ThemeCatalog.RAW_URL + "Rothko%20%E2%80%94%20No.%204"] = ThemeFixtures.MINIMAL
        val (catalog, _) = catalog()

        val mocha = catalog.download("Catppuccin Mocha")
        assertEquals("Catppuccin Mocha", mocha.name)
        assertEquals(0x1E1E2E, mocha.terminal.background)
        assertEquals("Rothko — No. 4", catalog.download("Rothko — No. 4").name)
        assertEquals(
            listOf(ThemeCatalog.RAW_URL + "Catppuccin%20Mocha", ThemeCatalog.RAW_URL + "Rothko%20%E2%80%94%20No.%204"),
            requested,
        )
    }

    @Test
    fun aDownloadedThemeIsLoadableWithoutTheNetwork() {
        answers[ThemeCatalog.RAW_URL + "TokyoNight"] = ThemeFixtures.CATPPUCCIN_LATTE
        val (catalog, cache) = catalog()
        val downloaded = catalog.download("TokyoNight")

        offline = true
        val again = cache.load(downloaded.id)!!
        assertEquals("TokyoNight", again.name)
        assertEquals(downloaded.ui.accent, again.ui.accent)
        assertEquals(listOf("TokyoNight"), cache.list().map { it.name })
    }

    @Test
    fun refusesAnAnswerThatIsNoTheme() {
        answers[ThemeCatalog.RAW_URL + "Broken"] = "<html>404</html>"
        val (catalog, cache) = catalog()
        try {
            catalog.download("Broken")
            fail("a page that is no theme must not be kept")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Broken"))
        }
        assertEquals(emptyList<CachedTheme>(), cache.list())
    }

    @Test
    fun refusesNamesThatCouldLeaveTheFolder() {
        val (catalog, _) = catalog()
        for (name in listOf("", "  ", "../secrets", "a/b")) {
            try {
                catalog.download(name)
                fail("'$name' is no theme name")
            } catch (expected: IOException) {
                // expected
            }
        }
        assertEquals(emptyList<String>(), requested)
    }

    @Test
    fun cacheFilesAreNamedByHashNotByTheLibraryName() {
        val cache = ThemeCache(folder.newFolder("themes"))
        val id = cache.save("Rothko — No. 4 / 🇺🇸", ThemeFixtures.MINIMAL)
        assertTrue(ThemeCache.isLibraryId(id))
        assertEquals(id, cache.idFor("Rothko — No. 4 / 🇺🇸"))
        assertNotNull(cache.load(id))
        assertEquals("Rothko — No. 4 / 🇺🇸", cache.load(id)!!.name)
    }

    @Test
    fun cacheIgnoresIdsThatAreNoLibraryIds() {
        val cache = ThemeCache(folder.newFolder("themes"))
        assertNull(cache.load("../../etc/passwd"))
        assertNull(cache.load(BuiltInThemes.DARK_ID))
        cache.remove("../../etc/passwd")
    }

    @Test
    fun aDamagedCacheFileIsSkipped() {
        val cache = ThemeCache(folder.newFolder("themes"))
        val id = cache.save("Broken", ThemeFixtures.MINIMAL)
        java.io.File(folder.root, "themes/$id.theme").writeText("# motty-theme-name: Broken\nnot a theme")
        assertNull(cache.load(id))
    }

    @Test
    fun removeDeletesTheFile() {
        val cache = ThemeCache(folder.newFolder("themes"))
        val id = cache.save("TokyoNight", ThemeFixtures.MINIMAL)
        cache.remove(id)
        assertNull(cache.load(id))
        assertEquals(emptyList<CachedTheme>(), cache.list())
    }
}
