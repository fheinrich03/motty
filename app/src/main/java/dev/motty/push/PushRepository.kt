package dev.motty.push

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Push state of one host. The UnifiedPush instance is the host's id, so each host has its own
 * endpoint (and random ntfy topic).
 */
data class PushRegistration(
    val hostId: String,
    /** The endpoint the distributor gave for this host, once it did. */
    val endpoint: String? = null,
    /** The endpoint the host's motty-host last accepted with `pair`. */
    val pairedEndpoint: String? = null,
    /** motty-host's absolute path on the host, from `pair`; SSH exec shells often lack it in PATH. */
    val helperPath: String? = null,
    /** The newest event the app has shown, so a wake only shows what is new. */
    val lastEventId: String? = null,
    /** The last pairing or registration problem, for the push screen. */
    val error: String? = null,
) {
    val isPaired: Boolean get() = endpoint != null && endpoint == pairedEndpoint

    fun toJson(): JSONObject = JSONObject()
        .put("hostId", hostId)
        .putOpt("endpoint", endpoint)
        .putOpt("pairedEndpoint", pairedEndpoint)
        .putOpt("helperPath", helperPath)
        .putOpt("lastEventId", lastEventId)
        .putOpt("error", error)

    companion object {
        fun fromJson(json: JSONObject) = PushRegistration(
            hostId = json.getString("hostId"),
            endpoint = json.optStringOrNull("endpoint"),
            pairedEndpoint = json.optStringOrNull("pairedEndpoint"),
            helperPath = json.optStringOrNull("helperPath"),
            lastEventId = json.optStringOrNull("lastEventId"),
            error = json.optStringOrNull("error"),
        )

        private fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null
    }
}

/** Push registrations by host, stored as JSON in the app's private files and observable. */
class PushRepository(dir: File) {
    private val file = AtomicFile(File(dir, "push.json"))
    private val state = MutableStateFlow(read())

    val registrations: StateFlow<Map<String, PushRegistration>> = state.asStateFlow()

    fun get(hostId: String): PushRegistration? = state.value[hostId]

    /** Applies [change] to the host's registration (a new one if there is none) and saves it. */
    @Synchronized
    fun update(hostId: String, change: (PushRegistration) -> PushRegistration): PushRegistration {
        val updated = change(state.value[hostId] ?: PushRegistration(hostId))
        write(state.value + (hostId to updated))
        return updated
    }

    @Synchronized
    fun remove(hostId: String) = write(state.value - hostId)

    private fun read(): Map<String, PushRegistration> {
        if (!file.baseFile.exists()) return emptyMap()
        val array = runCatching { JSONArray(file.readFully().decodeToString()) }.getOrDefault(JSONArray())
        return (0 until array.length())
            .map { PushRegistration.fromJson(array.getJSONObject(it)) }
            .associateBy { it.hostId }
    }

    private fun write(registrations: Map<String, PushRegistration>) {
        val array = JSONArray(registrations.values.map { it.toJson() })
        val stream = file.startWrite()
        try {
            stream.write(array.toString().toByteArray())
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        state.value = registrations
    }

    companion object {
        @Volatile
        private var instance: PushRepository? = null

        /** The app-wide repository, shared by the push service, the worker and the push screen. */
        fun get(context: Context): PushRepository = instance ?: synchronized(this) {
            instance ?: PushRepository(context.applicationContext.filesDir).also { instance = it }
        }
    }
}
