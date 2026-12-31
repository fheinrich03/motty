package dev.motty.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneOffset

/** Release parsing, checksums, fuzzy search and what a release means for the installed build. */
@RunWith(AndroidJUnit4::class)
class ReleasesTest {
    private fun releaseJson(
        tag: String,
        published: String,
        prerelease: Boolean = true,
        versionCode: Long? = null,
        assets: List<String> = listOf("motty-debug.apk", "motty-host-linux-amd64", "SHA256SUMS"),
        draft: Boolean = false,
    ): JSONObject = JSONObject()
        .put("tag_name", tag)
        .put("name", if (prerelease) "Snapshot main $published" else "motty $tag")
        .put("prerelease", prerelease)
        .put("draft", draft)
        .put("published_at", published)
        .put("html_url", "https://github.com/fheinrich03/motty/releases/tag/$tag")
        .put("body", "Not a release.\n" + (versionCode?.let { "<!-- motty-version-code: $it -->" } ?: ""))
        .put(
            "assets",
            JSONArray(
                assets.map { name ->
                    JSONObject().put("name", name).put("browser_download_url", "https://example.invalid/$tag/$name").put("size", 1234)
                },
            ),
        )

    private val page = JSONArray()
        .put(releaseJson("snapshot-main-20270103-090000-ccccccc", "2027-01-03T09:00:00Z", versionCode = 130))
        .put(releaseJson("v0.3.0", "2027-01-02T12:00:00Z", prerelease = false, versionCode = 129, draft = true))
        .put(releaseJson("v0.2.0", "2027-01-02T10:00:00Z", prerelease = false, versionCode = 125))
        .put(releaseJson("snapshot-main-20270101-080000-aaaaaaa", "2027-01-01T08:00:00Z", versionCode = 120))
        .put(releaseJson("snapshot-main-20261231-110853-de3ed94", "2026-12-31T11:09:11Z"))
        .put(releaseJson("snapshot-main", "2026-12-31T06:42:58Z", assets = listOf("motty-snapshot-main.apk")))

    private val releases = Release.listFromJson(page)

    private fun release(tag: String) = releases.single { it.tag == tag }

    @Test
    fun parsesAPageWithoutDrafts() {
        assertEquals(5, releases.size)
        val stable = release("v0.2.0")
        assertTrue(stable.stable)
        assertEquals(125L, stable.versionCode)
        assertEquals("motty-debug.apk", stable.apk?.name)
        assertEquals("SHA256SUMS", stable.checksums?.name)
        assertEquals("de3ed94", release("snapshot-main-20261231-110853-de3ed94").sha)
        assertNull(stable.sha)
    }

    @Test
    fun releasesWithoutVersionCodeCountAsTheFirstBuilds() {
        val legacy = release("snapshot-main-20261231-110853-de3ed94")
        assertNull(legacy.versionCode)
        assertEquals(Release.LEGACY_VERSION_CODE, legacy.effectiveVersionCode)
        assertFalse(release("snapshot-main").installable)
    }

    @Test
    fun relationToTheInstalledBuild() {
        val installed = InstalledBuild("snapshot-main-20270101-080000-aaaaaaa", 120)
        assertEquals(Relation.INSTALLED, release("snapshot-main-20270101-080000-aaaaaaa").relationTo(installed))
        assertEquals(Relation.NEWER, release("snapshot-main-20270103-090000-ccccccc").relationTo(installed))
        assertEquals(Relation.NEWER, release("v0.2.0").relationTo(installed))
        assertEquals(Relation.OLDER, release("snapshot-main-20261231-110853-de3ed94").relationTo(installed))
        assertEquals(Relation.NOT_INSTALLABLE, release("snapshot-main").relationTo(installed))
        // Stable builds carry the tag without its "v".
        assertEquals(Relation.INSTALLED, release("v0.2.0").relationTo(InstalledBuild("0.2.0", 125)))
        assertTrue(InstalledBuild("dev", 1).fromSource)
    }

    @Test
    fun parsesChecksums() {
        val sums = parseChecksums("${"ab".repeat(32)}  motty-debug.apk\n${"CD".repeat(32)} *motty-host-linux-amd64\nnot a line\n\n")
        assertEquals(mapOf("motty-debug.apk" to "ab".repeat(32), "motty-host-linux-amd64" to "cd".repeat(32)), sums)
    }

    @Test
    fun fuzzySearchMatchesTagDateAndCommit() {
        val snapshots = releases.filter { it.prerelease }
        fun search(query: String) = ReleaseSearch.search(query, snapshots, ZoneOffset.UTC).map { it.tag }

        assertEquals(snapshots.map { it.tag }, search(""))
        assertEquals(listOf("snapshot-main-20261231-110853-de3ed94"), search("de3ed94"))
        assertEquals(listOf("snapshot-main-20261231-110853-de3ed94"), search("de3"))
        // Words match independently: "1231" as a substring, "e94" as letters in order (e…d94).
        assertEquals(listOf("snapshot-main-20261231-110853-de3ed94"), search("1231 e94"))
        assertTrue(search("zzz").isEmpty())
        // A substring hit ranks above an in-order one: 2027-01-03's text also holds 2…0…2…7-0…1-0…1.
        assertEquals(listOf("snapshot-main-20270101-080000-aaaaaaa", "snapshot-main-20270103-090000-ccccccc"), search("2027-01-01"))
    }

    @Test
    fun onlyExactMatchesStopTheSearchForOlderBuilds() {
        val snapshots = releases.filter { it.prerelease }
        assertTrue(ReleaseSearch.hasExactMatch("2027-01-01", snapshots, ZoneOffset.UTC))
        assertTrue(ReleaseSearch.hasExactMatch("main de3ed94", snapshots, ZoneOffset.UTC))
        // The texts of 2027-01-03 and 2027-01-01 hold 2027-01-02 letter by letter, but no build of that day is loaded.
        assertEquals(
            listOf("snapshot-main-20270103-090000-ccccccc", "snapshot-main-20270101-080000-aaaaaaa"),
            ReleaseSearch.search("2027-01-02", snapshots, ZoneOffset.UTC).map { it.tag },
        )
        assertFalse(ReleaseSearch.hasExactMatch("2027-01-02", snapshots, ZoneOffset.UTC))
        assertFalse(ReleaseSearch.hasExactMatch("fffffff", snapshots, ZoneOffset.UTC))
    }
}
