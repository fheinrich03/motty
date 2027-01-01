package dev.motty.data

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A stored SSH key. The private key is only kept encrypted (see [KeystoreCipher]). */
data class SshKey(
    val id: String,
    val name: String,
    /** OpenSSH public key line, for the host's authorized_keys. */
    val publicKey: String,
)

/** SSH keys, stored as JSON with each private key encrypted by a Keystore key. */
class SshKeyRepository(dir: File) {
    private val file = JsonFile(File(dir, "keys.json"))

    @Synchronized
    fun all(): List<SshKey> = file.read().mapObjects { it.toKey() }

    /** Stores [privateKey] (OpenSSH or PEM text) and returns the new key. */
    @Synchronized
    fun add(name: String, publicKey: String, privateKey: String, id: String = UUID.randomUUID().toString()): SshKey {
        val key = SshKey(id, name, publicKey)
        val sealed = KeystoreCipher.encrypt(privateKey.toByteArray())
        val entry = JSONObject()
            .put("id", key.id)
            .put("name", key.name)
            .put("publicKey", key.publicKey)
            .put("privateKey", Base64.encodeToString(sealed, Base64.NO_WRAP))
        val array = file.read().put(entry)
        file.write(array)
        return key
    }

    /** The decrypted private key text, or null if the key doesn't exist. */
    @Synchronized
    fun privateKey(id: String): String? {
        val entry = file.read().mapObjects { it }.firstOrNull { it.getString("id") == id } ?: return null
        val sealed = Base64.decode(entry.getString("privateKey"), Base64.NO_WRAP)
        return KeystoreCipher.decrypt(sealed).decodeToString()
    }

    @Synchronized
    fun delete(id: String) {
        val kept = file.read().mapObjects { it }.filter { it.getString("id") != id }
        file.write(JSONArray(kept))
    }

    private fun JSONObject.toKey() = SshKey(getString("id"), optString("name"), getString("publicKey"))
}
