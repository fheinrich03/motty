package dev.motty.update

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** A failure with a message for the user: offline, rate-limited, or an unexpected answer. */
class UpdateException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * motty's releases from the public GitHub REST API, without an account. GitHub allows 60 such
 * requests an hour per network, so callers cache what they load. Blocking: call off the main thread.
 */
class GithubReleases(private val api: String = API) {
    /** GitHub's latest release, which is never a pre-release; null before the first stable one. */
    fun latestStable(): Release? = getOrNull("/releases/latest")?.let { parsed { Release.fromJson(JSONObject(it)) } }

    /** Page [number] (from 1) of all releases, newest first; empty after the last page. */
    fun page(number: Int): List<Release> =
        parsed { Release.listFromJson(JSONArray(getOrNull("/releases?per_page=$PER_PAGE&page=$number") ?: "[]")) }

    /** A Wi-Fi login page answers in place of GitHub with HTML, which is no JSON. */
    private fun <T> parsed(read: () -> T): T = try {
        read()
    } catch (error: JSONException) {
        throw UpdateException("GitHub's answer was not readable. Is the network asking you to log in?", error)
    } catch (error: DateTimeParseException) {
        throw UpdateException("GitHub's answer was not readable.", error)
    }

    private fun getOrNull(path: String): String? {
        val connection = open(api + path)
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        return try {
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> connection.inputStream.bufferedReader().use { it.readText() }
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw failure(connection, status)
            }
        } catch (error: IOException) {
            throw readable(error)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val API = "https://api.github.com/repos/fheinrich03/motty"
        const val RELEASES_PAGE = "https://github.com/fheinrich03/motty/releases"

        /** GitHub's maximum, so searching old snapshots takes few requests. */
        const val PER_PAGE = 100

        private val RESET_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            // A refresh must ask GitHub again, never a cached answer.
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "motty-android")
        }

        /** Streams [url] to [onStream] with its length (-1 if unknown), following GitHub's redirect to its download host. */
        fun download(url: String, onStream: (InputStream, Long) -> Unit) {
            val connection = open(url)
            try {
                val status = connection.responseCode
                if (status != HttpURLConnection.HTTP_OK) throw failure(connection, status)
                connection.inputStream.use { onStream(it, connection.contentLengthLong) }
            } catch (error: IOException) {
                throw readable(error)
            } finally {
                connection.disconnect()
            }
        }

        private fun failure(connection: HttpURLConnection, status: Int): UpdateException {
            val limited = (status == HttpURLConnection.HTTP_FORBIDDEN || status == 429) &&
                connection.getHeaderField("X-RateLimit-Remaining") == "0"
            if (!limited) return UpdateException("GitHub answered $status ${connection.responseMessage.orEmpty()}".trim())
            val reset = connection.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()
                ?.let { " until " + RESET_FORMAT.format(Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault())) }
                .orEmpty()
            return UpdateException("GitHub allows 60 requests an hour from this network without an account, and they are used up$reset. Try again later.")
        }

        private fun readable(error: IOException): UpdateException = when (error) {
            is UpdateException -> error
            is UnknownHostException -> UpdateException("No connection to GitHub. Check the network and try again.", error)
            else -> UpdateException("Could not reach GitHub: ${error.message ?: error.javaClass.simpleName}", error)
        }
    }
}
