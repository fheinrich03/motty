package dev.motty.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A host key the user trusted, by `host:port`. */
data class KnownHost(val address: String, val keyType: String, val fingerprint: String)

/** Trusted host keys (trust on first use), stored as JSON. */
class KnownHostRepository(dir: File) {
    private val file = JsonFile(File(dir, "known_hosts.json"))

    @Synchronized
    fun find(address: String): KnownHost? = all().firstOrNull { it.address == address }

    @Synchronized
    fun trust(host: KnownHost) {
        val hosts = all().filter { it.address != host.address } + host
        file.write(JSONArray(hosts.map { JSONObject().put("address", it.address).put("keyType", it.keyType).put("fingerprint", it.fingerprint) }))
    }

    @Synchronized
    fun forget(address: String) {
        val hosts = all().filter { it.address != address }
        file.write(JSONArray(hosts.map { JSONObject().put("address", it.address).put("keyType", it.keyType).put("fingerprint", it.fingerprint) }))
    }

    @Synchronized
    fun all(): List<KnownHost> = file.read().mapObjects {
        KnownHost(it.getString("address"), it.getString("keyType"), it.getString("fingerprint"))
    }

    companion object {
        fun address(hostname: String, port: Int) = if (port == 22) hostname else "[$hostname]:$port"
    }
}
