package dev.motty.session

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** The tmux or herdr session that was live on a host, so a restarted app can attach it again. */
data class LiveSessionRecord(val hostId: String, val target: SessionTarget)

/** Remembers the live session across app kills; cleared when the user closes it. */
class LiveSessionStore(dir: File) {
    private val file = AtomicFile(File(dir, "live-session.json"))

    @Synchronized
    fun load(): LiveSessionRecord? {
        if (!file.baseFile.exists()) return null
        return runCatching {
            val json = JSONObject(file.readFully().decodeToString())
            val target = when {
                json.has(TMUX_KEY) -> SessionTarget.Tmux(json.getString(TMUX_KEY))
                else -> SessionTarget.Herdr(json.getString(HERDR_KEY))
            }
            LiveSessionRecord(json.getString("hostId"), target)
        }.getOrNull()
    }

    /** Stores the session only, never a workspace or tab to focus: herdr keeps the user's focus. */
    @Synchronized
    fun save(record: LiveSessionRecord) {
        val json = JSONObject().put("hostId", record.hostId)
        when (val target = record.target) {
            is SessionTarget.Tmux -> json.put(TMUX_KEY, target.name)
            is SessionTarget.Herdr -> json.put(HERDR_KEY, target.name)
        }
        val stream = file.startWrite()
        try {
            stream.write(json.toString().toByteArray())
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    @Synchronized
    fun clear() = file.delete()

    private companion object {
        const val TMUX_KEY = "tmuxSession"
        const val HERDR_KEY = "herdrSession"
    }
}
