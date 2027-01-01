package dev.motty.transfer

import dev.motty.data.HomeView
import dev.motty.data.Host
import dev.motty.data.KnownHost
import dev.motty.input.InputSettings
import org.json.JSONArray
import org.json.JSONObject

/** The device settings an export carries: [AppSettings][dev.motty.data.AppSettings] values, Home view, input settings. */
data class DeviceSettings(
    /** Setting key to Boolean or Int, as stored. */
    val values: Map<String, Any>,
    val homeView: HomeView,
    val input: InputSettings,
)

/** An SSH key with its private key in plain text; it only ever leaves motty inside an [ExportFile]. */
class ExportedKey(val id: String, val name: String, val publicKey: String, val privateKey: String) {
    override fun toString() = "ExportedKey(id=$id, name=$name)"
}

/** Everything an export file holds, decrypted. */
class ExportBundle(
    val settings: DeviceSettings,
    val hosts: List<Host>,
    val knownHosts: List<KnownHost>,
    val keys: List<ExportedKey>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("format", FORMAT)
        .put(
            "settings",
            JSONObject()
                .put("values", JSONObject(settings.values))
                .put("homeView", settings.homeView.name)
                .put("input", settings.input.toJson()),
        )
        .put("hosts", JSONArray(hosts.map { it.toJson() }))
        .put(
            "knownHosts",
            JSONArray(knownHosts.map { JSONObject().put("address", it.address).put("keyType", it.keyType).put("fingerprint", it.fingerprint) }),
        )
        .put(
            "keys",
            JSONArray(keys.map { JSONObject().put("id", it.id).put("name", it.name).put("publicKey", it.publicKey).put("privateKey", it.privateKey) }),
        )

    override fun toString() = "ExportBundle(hosts=${hosts.size}, knownHosts=${knownHosts.size}, keys=${keys.size})"

    companion object {
        private const val FORMAT = 1

        /**
         * Reads the decrypted payload. Errors never carry the parser's message: it quotes the
         * input, and the input holds private keys.
         */
        fun parse(plain: ByteArray): ExportBundle {
            val json = try {
                JSONObject(plain.decodeToString())
            } catch (malformed: Exception) {
                throw ExportFileException(ExportFile.DAMAGED)
            }
            if (json.optInt("format", -1) != FORMAT) throw ExportFileException(ExportFile.NEWER_FORMAT)
            return try {
                fromJson(json)
            } catch (malformed: Exception) {
                throw ExportFileException(ExportFile.DAMAGED)
            }
        }

        private fun fromJson(json: JSONObject): ExportBundle {
            val settings = json.getJSONObject("settings")
            val saved = settings.getJSONObject("values")
            val values = saved.keys().asSequence().mapNotNull { key ->
                when (val value = saved.get(key)) {
                    is Boolean, is Int -> key to value
                    else -> null
                }
            }.toMap()
            return ExportBundle(
                settings = DeviceSettings(
                    values = values,
                    // Files from before MT-31 carry the Home style instead.
                    homeView = HomeView.fromName(settings.optString("homeView")) ?: HomeView.fromName(settings.optString("homeStyle")) ?: HomeView.SPACES,
                    input = InputSettings.fromJson(settings.getJSONObject("input")),
                ),
                hosts = json.getJSONArray("hosts").objects().map { Host.fromJson(it) },
                knownHosts = json.getJSONArray("knownHosts").objects().map {
                    KnownHost(it.getString("address"), it.getString("keyType"), it.getString("fingerprint"))
                },
                keys = json.getJSONArray("keys").objects().map {
                    ExportedKey(it.getString("id"), it.getString("name"), it.getString("publicKey"), it.getString("privateKey"))
                },
            )
        }

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    }
}
