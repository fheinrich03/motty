package dev.motty.update

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A file of a release, downloadable without a GitHub account. */
data class ReleaseAsset(val name: String, val url: String, val size: Long)

/**
 * One GitHub release of motty. Stable releases come from `v*` tags; snapshots are the pre-releases
 * CI publishes for every push to main. [versionCode] is read from the release notes, where CI
 * writes it; releases from before that carry none and were all built with versionCode 1.
 */
data class Release(
    val tag: String,
    val title: String,
    val prerelease: Boolean,
    val published: Instant,
    val pageUrl: String,
    val versionCode: Long?,
    val apk: ReleaseAsset?,
    val checksums: ReleaseAsset?,
) {
    val stable: Boolean get() = !prerelease

    /** The short commit sha at the end of a snapshot tag, e.g. `de3ed94`. */
    val sha: String? get() = SHA_SUFFIX.find(tag)?.groupValues?.get(1)

    /** Builds without the versionCode line all had versionCode 1. */
    val effectiveVersionCode: Long get() = versionCode ?: LEGACY_VERSION_CODE

    /** An APK whose checksum can be verified; older snapshots have no SHA256SUMS. */
    val installable: Boolean get() = apk != null && checksums != null

    fun isInstalled(build: InstalledBuild): Boolean = build.versionName == tag || "v${build.versionName}" == tag

    fun relationTo(build: InstalledBuild): Relation = when {
        isInstalled(build) -> Relation.INSTALLED
        !installable -> Relation.NOT_INSTALLABLE
        effectiveVersionCode < build.versionCode -> Relation.OLDER
        else -> Relation.NEWER
    }

    companion object {
        private val SHA_SUFFIX = Regex("-([0-9a-f]{7,40})$")
        private val VERSION_CODE = Regex("motty-version-code:\\s*(\\d+)")
        const val LEGACY_VERSION_CODE = 1L
        const val CHECKSUMS = "SHA256SUMS"

        fun fromJson(json: JSONObject): Release {
            val assets = json.optJSONArray("assets") ?: JSONArray()
            val files = (0 until assets.length()).map { index ->
                val asset = assets.getJSONObject(index)
                ReleaseAsset(asset.getString("name"), asset.getString("browser_download_url"), asset.optLong("size"))
            }
            val tag = json.getString("tag_name")
            return Release(
                tag = tag,
                title = json.text("name").ifBlank { tag },
                prerelease = json.optBoolean("prerelease"),
                published = Instant.parse(json.text("published_at").ifBlank { json.getString("created_at") }),
                pageUrl = json.text("html_url"),
                versionCode = VERSION_CODE.find(json.text("body"))?.groupValues?.get(1)?.toLongOrNull(),
                apk = files.firstOrNull { it.name.endsWith(".apk") },
                checksums = files.firstOrNull { it.name == CHECKSUMS },
            )
        }

        /** A page of `GET /releases`, without drafts (only visible with a token anyway). */
        fun listFromJson(json: JSONArray): List<Release> = (0 until json.length())
            .map { json.getJSONObject(it) }
            .filterNot { it.optBoolean("draft") }
            .map(::fromJson)
    }
}

/** A string field, empty when missing or null (optString would turn null into "null"). */
private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

/** How a release stands to the build on this phone. */
enum class Relation {
    INSTALLED,
    NEWER,

    /** Android refuses a lower versionCode over a higher one: going back needs an uninstall. */
    OLDER,

    /** No APK or no checksums to verify it with. */
    NOT_INSTALLABLE,
}

/** The build that runs now, from the package manager. */
data class InstalledBuild(val versionName: String, val versionCode: Long) {
    /** A local build, not one from a release: CI sets the versionName to the release tag. */
    val fromSource: Boolean get() = versionName == "dev"
}

/** sha256sum output: `<hex>  <name>` per line, `*` before the name in binary mode. */
fun parseChecksums(text: String): Map<String, String> = text.lineSequence()
    .map { it.trim().split(Regex("\\s+")) }
    .filter { it.size == 2 && it[0].length == 64 && it[0].all { char -> char.isLetterOrDigit() } }
    .associate { it[1].removePrefix("*") to it[0].lowercase() }

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** The publish time in the phone's zone, e.g. `2026-12-31 12:08`. */
fun Release.dateText(zone: ZoneId = ZoneId.systemDefault()): String = DATE_FORMAT.format(published.atZone(zone))

/**
 * Fuzzy search over releases: every word of the query has to match the tag, the title or the
 * date, as a substring or else as letters in order (`1231 de3` finds
 * `snapshot-main-20261231-110853-de3ed94`). Substring matches rank first, newer releases next.
 */
object ReleaseSearch {
    fun search(query: String, releases: List<Release>, zone: ZoneId = ZoneId.systemDefault()): List<Release> {
        val terms = terms(query)
        if (terms.isEmpty()) return releases
        return releases
            .mapNotNull { release -> score(terms, haystack(release, zone))?.let { release to it } }
            .sortedWith(compareByDescending<Pair<Release, Int>> { it.second }.thenByDescending { it.first.published })
            .map { it.first }
    }

    /**
     * Whether a release matches every word of [query] as a substring. Letters in order match
     * almost any date or sha, so only this says the build searched for is loaded.
     */
    fun hasExactMatch(query: String, releases: List<Release>, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val terms = terms(query)
        return releases.any { release -> haystack(release, zone).let { text -> terms.all { it in text } } }
    }

    private fun terms(query: String): List<String> = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun haystack(release: Release, zone: ZoneId): String {
        val date = release.dateText(zone)
        return listOf(release.tag, release.title, date, date.filter { it.isDigit() }).joinToString(" ").lowercase()
    }

    /** Null if a term does not match; otherwise 2 per substring and 1 per in-order match. */
    private fun score(terms: List<String>, haystack: String): Int? {
        var total = 0
        for (term in terms) {
            total += when {
                haystack.contains(term) -> 2
                isSubsequence(term, haystack) -> 1
                else -> return null
            }
        }
        return total
    }

    private fun isSubsequence(term: String, haystack: String): Boolean {
        var next = 0
        for (char in haystack) {
            if (next < term.length && char == term[next]) next++
        }
        return next == term.length
    }
}
