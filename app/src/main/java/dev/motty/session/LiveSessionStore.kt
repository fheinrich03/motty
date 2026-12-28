package dev.motty.session

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** The tmux session that was live on a host, so a restarted app can attach it again. */
data class LiveSessionRecord(val hostId: String, val tmuxSession: String)

/** Remembers the live tmux session across app kills; cleared when the user closes it. */
class LiveSessionStore(dir: File) {
    private val file = AtomicFile(File(dir, "live-session.json"))

    @Synchronized
    fun load(): LiveSessionRecord? {
        if (!file.baseFile.exists()) return null
        return runCatching {
            val json = JSONObject(file.readFully().decodeToString())
            LiveSessionRecord(json.getString("hostId"), json.getString("tmuxSession"))
        }.getOrNull()
    }

    @Synchronized
    fun save(record: LiveSessionRecord) {
        val json = JSONObject().put("hostId", record.hostId).put("tmuxSession", record.tmuxSession)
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
}
