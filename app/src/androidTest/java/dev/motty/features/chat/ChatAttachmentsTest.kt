package dev.motty.features.chat

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.push.HostHelper
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ui.agents.ChatActions
import dev.motty.ui.agents.LiveChatScreen
import dev.motty.ui.design.MottyTheme
import net.schmizz.sshj.SSHClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Attachments in Chat View against motty-host on the CI runner: the attach menu (the system
 * pickers are replaced by an [ActivityResultRegistry] that answers with test files) puts a photo
 * and a file in the composer, Send uploads both over SSH to the runner's uploads folder, and the
 * prompt typed into the tmux pane carries their paths. The pane runs `cat`, so what Claude Code
 * would see as pasted text shows on its screen.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ChatAttachmentsTest {
    @get:Rule
    val rule = createComposeRule()

    private class FakePickers(private val photos: List<Uri>, private val documents: List<Uri>) : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            @Suppress("UNCHECKED_CAST")
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                when (contract) {
                    is ActivityResultContracts.PickMultipleVisualMedia -> dispatchResult(requestCode, photos as O)
                    is ActivityResultContracts.OpenMultipleDocuments -> dispatchResult(requestCode, documents as O)
                    else -> fail("unexpected launch of $contract")
                }
            }
        }
    }

    /** A file the app's FileProvider shares (the camera's folder), like a photo the camera just took. */
    private fun shared(name: String, write: (File) -> Unit): Uri {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "camera/$name")
        file.parentFile!!.mkdirs()
        file.delete()
        write(file)
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    @Test
    fun aPhotoAndAFileAreUploadedAndTheirPathsTypedIntoThePane() {
        val args = InstrumentationRegistry.getArguments()
        val sshHost = args.getString("sshHost")
        assumeTrue("no sshd configured", sshHost != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = context.filesDir
        val pair = SshKeys.generateEd25519("chat-attach-test@motty")

        val imageBytes = ByteArrayOutputStream().also {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val noteBytes = "notes for the agent\n".toByteArray()
        val photo = shared("red photo.png") { it.writeBytes(imageBytes) }
        val note = shared("notes.txt") { it.writeBytes(noteBytes) }
        val huge = shared("huge.bin") { RandomAccessFile(it, "rw").use { file -> file.setLength(51L shl 20) } }

        val transcript = "/home/$user/.claude/projects/-home-$user-motty/$AGENT_SESSION.jsonl"
        val statusFile = "~/.local/state/motty-host/agents/claude-$AGENT_SESSION.json"
        SshConnector.connect(sshHost!!, port, user, SshAuth.Password(password), TofuHostKeyVerifier(KnownHostRepository(dir)) { true }).use { client ->
            exec(client, "mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
            exec(client, "tmux kill-session -t $SESSION 2>/dev/null; tmux new-session -d -s $SESSION -x 200 -y 30 cat")
            write(
                client,
                transcript,
                """{"type":"user","uuid":"u1","timestamp":"2026-12-31T10:00:00Z","cwd":"/home/$user/motty","message":{"role":"user","content":"Hello"}}
{"type":"ai-title","aiTitle":"Attachment test","sessionId":"$AGENT_SESSION"}
""",
            )
            exec(
                client,
                "P=\$(tmux display-message -p -t $SESSION '#{pane_id}'); mkdir -p ~/.local/state/motty-host/agents && " +
                    "printf '{\"agent\":\"claude\",\"agent_session\":\"$AGENT_SESSION\",\"status\":\"waiting_input\"," +
                    "\"category\":\"input_required\",\"cwd\":\"/home/$user/motty\",\"updated\":\"%s\"," +
                    "\"tmux\":{\"session\":\"$SESSION\",\"window\":\"0\",\"pane\":\"%s\"},\"transcript_path\":\"$transcript\"}' " +
                    "\"\$(date -u +%Y-%m-%dT%H:%M:%SZ)\" \"\$P\" > $statusFile",
            )
        }
        val keys = SshKeyRepository(dir)
        val hosts = HostRepository(dir)
        val key = keys.add("chat-attach-test", pair.publicKey, pair.privateKey)
        val host = Host(name = "chat-attach-test", hostname = sshHost, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        hosts.save(host)
        val target = ChatTarget(host.id, tmuxSession = SESSION)
        val chat = LiveChat.get(context, target)
        try {
            val pickers = FakePickers(listOf(photo), listOf(note))
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickers) {
                    MottyTheme {
                        LiveChatScreen(target, ChatActions(back = {}, open = {}, webServers = {}, terminal = null))
                    }
                }
            }
            rule.waitUntilAtLeastOneExists(hasTestTag("chat-title") and hasText("Attachment test"), 30_000)

            // A file over the host's limit is refused at once and says so; nothing joins the draft.
            assertEquals(
                "huge.bin is 51 MB, more than the 50 MB limit",
                Attachments.refusal(AttachmentSource.describe(context.contentResolver, huge)),
            )
            rule.runOnIdle { chat.attach(listOf(huge)) }
            assertTrue(chat.draft.isEmpty())

            // Photos and File from the attach menu each add a tile with a remove button.
            rule.onNodeWithTag("chat-attach").performClick()
            rule.onNodeWithText("Photos").performClick()
            rule.waitUntilAtLeastOneExists(hasTestTag("chat-attachments") and hasAnyDescendant(hasContentDescription("Attachment red photo.png")), 10_000)
            rule.onNodeWithTag("chat-attach").performClick()
            rule.onNodeWithText("File").performClick()
            rule.waitUntilAtLeastOneExists(hasTestTag("chat-attachments") and hasAnyDescendant(hasContentDescription("Attachment notes.txt")), 10_000)
            assertEquals(listOf("red photo.png", "notes.txt"), chat.draft.map { it.name })
            assertEquals(listOf(true, false), chat.draft.map { it.isImage })
            assertEquals(listOf(imageBytes.size.toLong(), noteBytes.size.toLong()), chat.draft.map { it.size })

            // A tile can be taken out again, and picking the same file twice adds it once.
            rule.onNode(hasContentDescription("Remove notes.txt")).performClick()
            rule.waitForIdle()
            assertEquals(listOf("red photo.png"), chat.draft.map { it.name })
            rule.onNodeWithTag("chat-attach").performClick()
            rule.onNodeWithText("File").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("chat-attach").performClick()
            rule.onNodeWithText("File").performClick()
            rule.waitForIdle()
            assertEquals(listOf("red photo.png", "notes.txt"), chat.draft.map { it.name })

            rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("chat-composer"))).performTextInput("what is this?")
            rule.onNodeWithTag("chat-send").performClick()
            // The composer is empty again and the greyed bubble carries the tiles.
            rule.waitUntilAtLeastOneExists(hasTestTag("pending-message") and hasAnyDescendant(hasText("what is this?")), 10_000)
            assertTrue(chat.draft.isEmpty())
            assertEquals(0, rule.onAllNodesWithTag("chat-attachments").fetchSemanticsNodes().size)
            rule.waitUntilAtLeastOneExists(hasTestTag("pending-message") and hasAnyDescendant(hasContentDescription("Attachment red photo.png")), 10_000)

            SshConnector.connect(sshHost, port, user, SshAuth.PrivateKey(pair.privateKey), TofuHostKeyVerifier(KnownHostRepository(dir)) { false }).use { client ->
                try {
                    // cat echoes what was pasted: both paths, then the text. Wrapped lines are joined.
                    val deadline = System.currentTimeMillis() + 30_000
                    var line: String? = null
                    var screen = ""
                    while (System.currentTimeMillis() < deadline && line == null) {
                        screen = output(client, "tmux capture-pane -p -J -t $SESSION")
                        line = screen.lines().firstOrNull { PATHS.containsMatchIn(it) }
                        if (line == null) Thread.sleep(250)
                    }
                    assertNotNull("pane shows:\n$screen", line)
                    val match = PATHS.find(line!!)!!
                    val imagePath = match.groupValues[1]
                    val notePath = match.groupValues[2]
                    assertEquals("what is this?", match.groupValues[3])
                    assertTrue(imagePath, imagePath.startsWith("/home/$user/.cache/motty/uploads/") && imagePath.endsWith("/red_photo.png"))
                    assertTrue(notePath, notePath.startsWith("/home/$user/.cache/motty/uploads/") && notePath.endsWith("/notes.txt"))

                    // The bytes that arrived are the ones that were picked.
                    assertEquals(sha256(imageBytes), output(client, "sha256sum '$imagePath'").substringBefore(' '))
                    assertEquals(sha256(noteBytes), output(client, "sha256sum '$notePath'").substringBefore(' '))
                    assertEquals("600", output(client, "stat -c %a '$imagePath'").trim())
                } finally {
                    exec(client, "tmux kill-session -t $SESSION; rm -f $statusFile; rm -rf ~/.claude/projects/-home-$user-motty ~/.cache/motty/uploads")
                }
            }
        } finally {
            hosts.delete(host.id)
            keys.delete(key.id)
        }
    }

    @Test
    fun uploadsStopAtTheLimitAndReportProgress() {
        val args = InstrumentationRegistry.getArguments()
        val sshHost = args.getString("sshHost")
        assumeTrue("no sshd configured", sshHost != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        SshConnector.connect(sshHost!!, port, user, SshAuth.Password(password), TofuHostKeyVerifier(KnownHostRepository(dir)) { true }).use { client ->
            val data = ByteArray(300_000) { (it % 251).toByte() }
            val progress = mutableListOf<Long>()
            val uploaded = HostHelper.upload(client, null, "Some Data.bin", 2L shl 20, { data.inputStream() }, { progress += it })
            assertEquals(data.size.toLong(), uploaded.size)
            assertTrue(uploaded.path, uploaded.path.startsWith("/home/$user/.cache/motty/uploads/") && uploaded.path.endsWith("/Some_Data.bin"))
            assertEquals(data.size.toLong(), progress.last())
            assertTrue("progress only grows: $progress", progress.zipWithNext().all { (a, b) -> a < b })
            assertEquals(sha256(data), output(client, "sha256sum '${uploaded.path}'").substringBefore(' '))

            // More than the limit fails with the reason, and the host keeps nothing of it.
            val before = output(client, "find ~/.cache/motty/uploads -type f | wc -l").trim()
            try {
                HostHelper.upload(client, null, "big.bin", 2L shl 20, { ByteArray(3 shl 20).inputStream() }, {})
                fail("an upload over the limit went through")
            } catch (e: IOException) {
                assertTrue(e.message, e.message!!.contains("file too large"))
            }
            // The host saw more than its limit, refused it and deleted what it had.
            assertEquals(before, output(client, "find ~/.cache/motty/uploads -type f | wc -l").trim())
            exec(client, "rm -rf ~/.cache/motty/uploads")
        }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun exec(client: SSHClient, command: String) {
        client.startSession().use { session ->
            val cmd = session.exec(command)
            val error = cmd.errorStream.readBytes().decodeToString()
            cmd.join(20, TimeUnit.SECONDS)
            assertEquals("`$command` failed: $error", 0, cmd.exitStatus)
        }
    }

    private fun output(client: SSHClient, command: String): String = client.startSession().use { session ->
        val cmd = session.exec(command)
        val text = cmd.inputStream.readBytes().decodeToString()
        cmd.join(20, TimeUnit.SECONDS)
        text
    }

    private fun write(client: SSHClient, path: String, text: String) {
        client.startSession().use { session ->
            val cmd = session.exec("mkdir -p \"\$(dirname '$path')\" && cat > '$path'")
            cmd.outputStream.use { it.write(text.toByteArray()) }
            cmd.join(20, TimeUnit.SECONDS)
            assertEquals(0, cmd.exitStatus)
        }
    }

    private companion object {
        const val SESSION = "chat-attach-test"
        const val AGENT_SESSION = "9d2e4f60-0000-4000-8000-00000000c4a9"

        // <image path><file path> <text>: the image is pasted as it is, the file with a space after it.
        val PATHS = Regex("(/\\S+/red_photo\\.png)(/\\S+/notes\\.txt) (what is this\\?)")
    }
}
