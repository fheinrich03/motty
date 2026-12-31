package dev.motty.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import java.io.File
import java.security.MessageDigest

/**
 * Downloads a release's APK into the cache, checks it against the release's SHA256SUMS and hands
 * it to Android's package installer, which asks the user to confirm. The verified APK stays in
 * the cache under its tag, so a second attempt (after granting "Install unknown apps", which can
 * restart motty) does not download it again.
 */
object ApkInstaller {
    private const val DIR = "updates"

    /** Whether Android lets motty install APKs; the user grants it once in the system settings. */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Android's "Install unknown apps" page for motty. */
    fun unknownSourcesSettings(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * The verified APK of [release], downloaded unless the cache has it already. [onProgress]
     * gets bytes read and the total (-1 if unknown). Blocking.
     */
    fun fetchVerified(context: Context, release: Release, onProgress: (Long, Long) -> Unit): File {
        val apk = release.apk ?: throw UpdateException("${release.tag} has no APK.")
        val checksums = release.checksums ?: throw UpdateException("${release.tag} has no SHA256SUMS, so its APK cannot be verified.")
        var sumsText = ""
        GithubReleases.download(checksums.url) { stream, _ -> sumsText = stream.bufferedReader().readText() }
        val expected = parseChecksums(sumsText)[apk.name]
            ?: throw UpdateException("SHA256SUMS of ${release.tag} does not list ${apk.name}.")

        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        val target = File(dir, "${release.tag}.apk")
        if (target.exists() && sha256(target) == expected) return target
        // Only one APK is kept: an update replaces the build, older downloads are of no use.
        dir.listFiles()?.forEach { it.delete() }

        val partial = File(dir, "${release.tag}.apk.part")
        val digest = MessageDigest.getInstance("SHA-256")
        GithubReleases.download(apk.url) { stream, length ->
            val total = if (length > 0) length else apk.size
            partial.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var read = 0L
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    read += count
                    onProgress(read, total)
                }
            }
        }
        val actual = digest.digest().toHex()
        if (actual != expected) {
            partial.delete()
            throw UpdateException("The downloaded APK does not match its checksum (got ${actual.take(12)}…, expected ${expected.take(12)}…). Nothing was installed.")
        }
        if (!partial.renameTo(target)) throw UpdateException("Could not store the APK in motty's cache.")
        return target
    }

    /** Hands [apk] to the package installer; the result arrives at [InstallResultReceiver]. */
    fun install(context: Context, apk: File, tag: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("motty.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val result = Intent(context, InstallResultReceiver::class.java).putExtra(InstallResultReceiver.EXTRA_TAG, tag)
            // Mutable: the installer adds the status and the confirmation intent.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(context, sessionId, result, flags)
            session.commit(pending.intentSender)
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

/**
 * The package installer's answer to [ApkInstaller.install]: opens its confirmation screen, then
 * reports success or why Android refused. On success Android replaces motty, so this process ends.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val tag = intent.getStringExtra(EXTRA_TAG).orEmpty()
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.installFinished(tag, null)
            else -> Updater.installFinished(tag, failureText(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
        }
    }

    private fun failureText(status: Int, detail: String?): String {
        val reason = when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> return "Installation cancelled."
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                "Android refused the APK: it is signed with another key or is older than the installed build. " +
                    "Uninstall motty first to switch (hosts, keys and settings are deleted with it)."
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage to install the update."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android blocked the installation."
            else -> "Installation failed."
        }
        return if (detail.isNullOrBlank()) reason else "$reason ($detail)"
    }

    companion object {
        const val EXTRA_TAG = "dev.motty.update.TAG"
    }
}
