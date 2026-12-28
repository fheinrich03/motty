package dev.motty.data

import android.util.AtomicFile
import org.json.JSONArray
import java.io.File

/** A JSON array in a file, written atomically. */
internal class JsonFile(file: File) {
    private val atomic = AtomicFile(file)

    fun read(): JSONArray {
        if (!atomic.baseFile.exists()) return JSONArray()
        return runCatching { JSONArray(atomic.readFully().decodeToString()) }.getOrDefault(JSONArray())
    }

    fun write(array: JSONArray) {
        val stream = atomic.startWrite()
        try {
            stream.write(array.toString().toByteArray())
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }
}

internal inline fun <T> JSONArray.mapObjects(transform: (org.json.JSONObject) -> T): List<T> =
    (0 until length()).map { transform(getJSONObject(it)) }
