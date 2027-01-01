package dev.motty.transfer

import android.content.Context
import dev.motty.data.AppSettings
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHost
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.data.UiPrefs
import dev.motty.input.InputSettingsStore
import java.io.File
import java.util.UUID

/** Reads and replaces the device settings; [AppSettingsStore] is the app's, tests bring their own. */
interface SettingsStore {
    fun read(): DeviceSettings

    fun write(settings: DeviceSettings)
}

/** The settings of the running app: [AppSettings], the Home style and the input settings. */
class AppSettingsStore(private val context: Context) : SettingsStore {
    override fun read() = DeviceSettings(AppSettings.snapshot(), UiPrefs(context).homeStyle, InputSettingsStore.get(context).settings)

    override fun write(settings: DeviceSettings) {
        AppSettings.replaceAll(settings.values)
        UiPrefs(context).homeStyle = settings.homeStyle
        InputSettingsStore.get(context).update { settings.input }
    }
}

/** How an imported entry relates to this device's entries with the same name or address. */
enum class Match {
    /** Nothing here has its name. */
    NEW,

    /** The same entry is already here; importing changes nothing. */
    SAME,

    /** An entry with the same name (or host key address) differs. */
    CONFLICT,
}

/** What an import would do, entry by entry, before anything is written. */
class ImportPlan(
    val bundle: ExportBundle,
    val keys: List<Pair<ExportedKey, Match>>,
    val hosts: List<Pair<Host, Match>>,
    val knownHosts: List<Pair<KnownHost, Match>>,
) {
    val conflicts: Int get() = (keys + hosts).count { it.second == Match.CONFLICT }
}

/** Which parts to import, and whether an imported host or key replaces a different one with its name. */
data class ImportChoice(
    val settings: Boolean = true,
    val hosts: Boolean = true,
    val knownHosts: Boolean = true,
    val keys: Boolean = true,
    val replaceConflicts: Boolean = false,
)

/** What an import did, for the message afterwards. */
data class ImportResult(val added: Int, val replaced: Int, val skipped: Int, val settings: Boolean) {
    val summary: String
        get() = buildList {
            add("$added added")
            if (replaced > 0) add("$replaced replaced")
            if (skipped > 0) add("$skipped kept as they were")
            if (settings) add("settings applied")
        }.joinToString(", ").replaceFirstChar { it.uppercase() }
}

/**
 * Export and import of settings, hosts, trusted host keys and SSH keys. The export is always an
 * encrypted [ExportFile]; on import, private keys go straight into this device's Keystore.
 */
class Transfer(dir: File, private val settings: SettingsStore) {
    private val hostRepository = HostRepository(dir)
    private val keyRepository = SshKeyRepository(dir)
    private val knownHostRepository = KnownHostRepository(dir)

    /** Everything on this device, encrypted with [passphrase]. */
    fun export(passphrase: CharArray): ByteArray {
        val keys = keyRepository.all().mapNotNull { key ->
            keyRepository.privateKey(key.id)?.let { ExportedKey(key.id, key.name, key.publicKey, it) }
        }
        val bundle = ExportBundle(settings.read(), hostRepository.all(), knownHostRepository.all(), keys)
        val plain = bundle.toJson().toString().toByteArray()
        try {
            return ExportFile.seal(plain, passphrase)
        } finally {
            plain.fill(0)
        }
    }

    /** Decrypts an export file and compares it with this device; writes nothing. */
    fun open(data: ByteArray, passphrase: CharArray): ImportPlan {
        val plain = ExportFile.open(data, passphrase)
        val bundle = try {
            ExportBundle.parse(plain)
        } finally {
            plain.fill(0)
        }
        return plan(bundle)
    }

    fun plan(bundle: ExportBundle): ImportPlan {
        val localKeys = keyRepository.all()
        val localHosts = hostRepository.all()
        val localKnownHosts = knownHostRepository.all()
        return ImportPlan(
            bundle,
            keys = bundle.keys.map { key ->
                key to when {
                    localKeys.any { it.publicKey == key.publicKey } -> Match.SAME
                    localKeys.any { it.name == key.name } -> Match.CONFLICT
                    else -> Match.NEW
                }
            },
            hosts = bundle.hosts.map { host ->
                val local = localHosts.firstOrNull { it.label == host.label }
                host to when {
                    local == null -> Match.NEW
                    isSameConnection(local, host) -> Match.SAME
                    else -> Match.CONFLICT
                }
            },
            knownHosts = bundle.knownHosts.map { known ->
                val local = localKnownHosts.firstOrNull { it.address == known.address }
                known to when {
                    local == null -> Match.NEW
                    local.keyType == known.keyType && local.fingerprint == known.fingerprint -> Match.SAME
                    else -> Match.CONFLICT
                }
            },
        )
    }

    /**
     * Writes the chosen parts of [plan]. Keys come first, so imported hosts point at the key's id
     * on this device. A trusted host key that differs from this device's is always kept.
     */
    fun apply(plan: ImportPlan, choice: ImportChoice): ImportResult {
        var added = 0
        var replaced = 0
        var skipped = 0
        val localKeys = keyRepository.all()
        // Exported key id to the id of the same key on this device
        val keyIds = mutableMapOf<String, String>()
        for ((key, match) in plan.keys) {
            val sameKey = localKeys.firstOrNull { it.publicKey == key.publicKey }
            val sameName = localKeys.firstOrNull { it.name == key.name }
            when {
                match == Match.SAME && sameKey != null -> keyIds[key.id] = sameKey.id
                !choice.keys -> sameName?.let { keyIds[key.id] = it.id }
                match == Match.CONFLICT && sameName != null && choice.replaceConflicts -> {
                    keyRepository.delete(sameName.id)
                    keyRepository.add(key.name, key.publicKey, key.privateKey, sameName.id)
                    keyIds[key.id] = sameName.id
                    replaced++
                }
                match == Match.CONFLICT && sameName != null -> {
                    keyIds[key.id] = sameName.id
                    skipped++
                }
                else -> {
                    val id = key.id.takeIf { id -> localKeys.none { it.id == id } } ?: UUID.randomUUID().toString()
                    keyIds[key.id] = keyRepository.add(key.name, key.publicKey, key.privateKey, id).id
                    added++
                }
            }
        }

        if (choice.hosts) {
            val localHosts = hostRepository.all()
            for ((host, match) in plan.hosts) {
                val imported = host.copy(keyId = host.keyId?.let { keyIds[it] })
                val local = localHosts.firstOrNull { it.label == host.label }
                when {
                    match == Match.SAME -> Unit
                    match == Match.CONFLICT && local != null && choice.replaceConflicts -> {
                        hostRepository.save(imported.copy(id = local.id))
                        replaced++
                    }
                    match == Match.CONFLICT -> skipped++
                    else -> {
                        val id = host.id.takeIf { id -> localHosts.none { it.id == id } } ?: UUID.randomUUID().toString()
                        hostRepository.save(imported.copy(id = id))
                        added++
                    }
                }
            }
        }

        if (choice.knownHosts) {
            for ((known, match) in plan.knownHosts) {
                when (match) {
                    Match.NEW -> {
                        knownHostRepository.trust(known)
                        added++
                    }
                    Match.CONFLICT -> skipped++
                    Match.SAME -> Unit
                }
            }
        }

        if (choice.settings) settings.write(plan.bundle.settings)
        return ImportResult(added, replaced, skipped, choice.settings)
    }

    private fun isSameConnection(local: Host, imported: Host) =
        local.hostname == imported.hostname &&
            local.port == imported.port &&
            local.username == imported.username &&
            local.auth == imported.auth &&
            local.useMosh == imported.useMosh

    companion object {
        fun create(context: Context) = Transfer(context.applicationContext.filesDir, AppSettingsStore(context.applicationContext))
    }
}

/** Why a passphrase can't protect an export, or null when it can. */
fun exportPassphraseProblem(passphrase: String, repeated: String): String? = when {
    passphrase.length < ExportFile.MIN_PASSPHRASE_LENGTH -> "Use at least ${ExportFile.MIN_PASSPHRASE_LENGTH} characters"
    passphrase != repeated -> "The passphrases don't match"
    else -> null
}
