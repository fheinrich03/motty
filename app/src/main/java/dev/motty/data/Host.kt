package dev.motty.data

import org.json.JSONObject
import java.util.UUID

enum class AuthMethod { PASSWORD, KEY }

/** A saved SSH host. Passwords are never stored; motty asks for them on connect. */
data class Host(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val hostname: String,
    val port: Int = 22,
    val username: String,
    val auth: AuthMethod = AuthMethod.PASSWORD,
    val keyId: String? = null,
) {
    val label: String get() = name.ifBlank { hostname }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("hostname", hostname)
        .put("port", port)
        .put("username", username)
        .put("auth", auth.name)
        .put("keyId", keyId ?: JSONObject.NULL)

    companion object {
        fun fromJson(json: JSONObject) = Host(
            id = json.getString("id"),
            name = json.optString("name"),
            hostname = json.getString("hostname"),
            port = json.optInt("port", 22),
            username = json.getString("username"),
            auth = runCatching { AuthMethod.valueOf(json.optString("auth")) }.getOrDefault(AuthMethod.PASSWORD),
            keyId = if (json.isNull("keyId")) null else json.optString("keyId"),
        )
    }
}
