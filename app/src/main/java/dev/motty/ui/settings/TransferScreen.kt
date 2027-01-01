package dev.motty.ui.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.motty.transfer.ExportFile
import dev.motty.transfer.ExportFileException
import dev.motty.transfer.ImportChoice
import dev.motty.transfer.ImportPlan
import dev.motty.transfer.Match
import dev.motty.transfer.Transfer
import dev.motty.transfer.exportPassphraseProblem
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Spinner
import dev.motty.ui.design.SwitchRow
import dev.motty.ui.design.Text
import dev.motty.ui.design.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

/** The steps of an export or import; only one dialog shows at a time. */
private sealed interface TransferStep {
    data object ExportPassphrase : TransferStep

    data class Working(val text: String) : TransferStep

    /** The file picked for import, waiting for its passphrase; [error] after a failed try. */
    class ImportPassphrase(val data: ByteArray, val error: String? = null) : TransferStep

    class Review(val plan: ImportPlan) : TransferStep
}

/**
 * Settings › Export & import: settings, hosts, trusted host keys and SSH keys in one file,
 * always encrypted with a passphrase. The file goes wherever the system file picker saves it.
 */
@Composable
fun TransferScreen(onImported: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transfer = remember(context) { Transfer.create(context) }
    var step by remember { mutableStateOf<TransferStep?>(null) }
    // The encrypted export, held only until the picker returns a place for it
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME_TYPE)) { uri ->
        val data = pendingExport
        pendingExport = null
        if (uri == null || data == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { write(context, uri, data) } }
            toast(context, if (saved.isSuccess) "Export saved" else "Could not save the file")
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val data = withContext(Dispatchers.IO) { runCatching { read(context, uri) } }.getOrElse { error ->
                toast(context, error.message ?: "Could not read the file")
                return@launch
            }
            if (!ExportFile.looksLikeExport(data)) {
                toast(context, ExportFile.NOT_AN_EXPORT)
                return@launch
            }
            step = TransferStep.ImportPassphrase(data)
        }
    }

    PageScaffold("Export & import", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionLabel("Export")
            CardGroup(
                footer = "One file with your settings, hosts, trusted host keys and SSH keys, private keys included. " +
                    "It is always encrypted with a passphrase you choose; without it the file is useless.",
            ) {
                ListRow(
                    "Export to a file…",
                    icon = Icons.Outlined.Upload,
                    modifier = Modifier.testTag("export"),
                    onClick = { step = TransferStep.ExportPassphrase },
                )
            }
            SectionLabel("Import")
            CardGroup(
                footer = "Open an export from another device. You see what it holds before anything changes; " +
                    "keys go into this device's Keystore.",
            ) {
                ListRow(
                    "Import from a file…",
                    icon = Icons.Outlined.Download,
                    modifier = Modifier.testTag("import"),
                    onClick = { openLauncher.launch(arrayOf("*/*")) },
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    when (val current = step) {
        null -> Unit
        TransferStep.ExportPassphrase -> ExportPassphraseDialog(
            onDismiss = { step = null },
            onConfirm = { passphrase ->
                step = TransferStep.Working("Encrypting…")
                scope.launch {
                    val result = withContext(Dispatchers.Default) { runCatching { transfer.export(passphrase) } }
                    passphrase.fill(' ')
                    step = null
                    result
                        .onSuccess { data ->
                            pendingExport = data
                            saveLauncher.launch("motty-export-${LocalDate.now()}.$FILE_EXTENSION")
                        }
                        .onFailure { toast(context, "Export failed") }
                }
            },
        )
        is TransferStep.Working -> AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text(current.text, color = MottyColors.text) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Spinner(size = 20.dp)
                    Text("This takes a moment.", color = MottyColors.textSecondary)
                }
            },
            shape = MottyShapes.card,
            containerColor = MottyColors.raised,
        )
        is TransferStep.ImportPassphrase -> ImportPassphraseDialog(
            error = current.error,
            onDismiss = { step = null },
            onConfirm = { passphrase ->
                step = TransferStep.Working("Decrypting…")
                scope.launch {
                    val result = withContext(Dispatchers.Default) { runCatching { transfer.open(current.data, passphrase) } }
                    passphrase.fill(' ')
                    step = result.fold(
                        onSuccess = { TransferStep.Review(it) },
                        onFailure = { error ->
                            val message = (error as? ExportFileException)?.message ?: ExportFile.DAMAGED
                            TransferStep.ImportPassphrase(current.data, message)
                        },
                    )
                }
            },
        )
        is TransferStep.Review -> ImportReviewDialog(
            plan = current.plan,
            onDismiss = { step = null },
            onConfirm = { choice ->
                step = TransferStep.Working("Importing…")
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { transfer.apply(current.plan, choice) } }
                    step = null
                    onImported()
                    toast(context, result.map { it.summary }.getOrElse { "Import failed" })
                }
            },
        )
    }
}

@Composable
private fun ExportPassphraseDialog(onDismiss: () -> Unit, onConfirm: (CharArray) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }
    val problem = exportPassphraseProblem(passphrase, repeated)
    MottyDialog(
        title = "Choose a passphrase",
        onDismissRequest = onDismiss,
        confirm = DialogAction("Export") {
            tried = true
            if (problem == null) onConfirm(passphrase.toCharArray())
        },
        dismiss = DialogAction("Cancel", onClick = onDismiss),
    ) {
        DialogText("You need it to import the file. motty can't recover it. Use at least ${ExportFile.MIN_PASSPHRASE_LENGTH} characters.")
        PassphraseField(passphrase, { passphrase = it }, "Passphrase", "export-passphrase")
        PassphraseField(repeated, { repeated = it }, "Repeat passphrase", "export-passphrase-repeat")
        if (tried && problem != null) Text(problem, color = MottyColors.destructive, modifier = Modifier.testTag("passphrase-problem"))
    }
}

@Composable
private fun ImportPassphraseDialog(error: String?, onDismiss: () -> Unit, onConfirm: (CharArray) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    MottyDialog(
        title = "Passphrase of the export",
        onDismissRequest = onDismiss,
        confirm = DialogAction("Open") { if (passphrase.isNotEmpty()) onConfirm(passphrase.toCharArray()) },
        dismiss = DialogAction("Cancel", onClick = onDismiss),
    ) {
        PassphraseField(passphrase, { passphrase = it }, "Passphrase", "import-passphrase")
        if (error != null) Text(error, color = MottyColors.destructive, modifier = Modifier.testTag("import-error"))
    }
}

@Composable
private fun PassphraseField(value: String, onValueChange: (String) -> Unit, label: String, tag: String) = FilledField(
    value,
    onValueChange,
    Modifier.testTag(tag),
    label = label,
    container = MottyColors.high,
    visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
)

@Composable
private fun ImportReviewDialog(plan: ImportPlan, onDismiss: () -> Unit, onConfirm: (ImportChoice) -> Unit) {
    var choice by remember { mutableStateOf(ImportChoice()) }
    MottyDialog(
        title = "Import",
        onDismissRequest = onDismiss,
        confirm = DialogAction("Import") { onConfirm(choice) },
        dismiss = DialogAction("Cancel", onClick = onDismiss),
        modifier = Modifier.testTag("import-review"),
    ) {
        DialogText("Choose what to bring to this device.")
        SwitchRow("Settings", choice.settings, { choice = choice.copy(settings = it) }, subtitle = "Replaces this device's settings")
        RowDivider()
        SwitchRow("Hosts", choice.hosts, { choice = choice.copy(hosts = it) }, subtitle = describe(plan.hosts.map { it.second }))
        RowDivider()
        SwitchRow("SSH keys", choice.keys, { choice = choice.copy(keys = it) }, subtitle = describe(plan.keys.map { it.second }))
        RowDivider()
        SwitchRow(
            "Trusted host keys",
            choice.knownHosts,
            { choice = choice.copy(knownHosts = it) },
            subtitle = describe(plan.knownHosts.map { it.second }, conflictsKept = true),
        )
        if (plan.conflicts > 0) {
            RowDivider()
            SwitchRow(
                "Replace what differs",
                choice.replaceConflicts,
                { choice = choice.copy(replaceConflicts = it) },
                subtitle = "${plan.conflicts} hosts or keys have the name of a different one here. Off keeps this device's.",
            )
        }
    }
}

/** "3 new, 1 already here, 1 differs", for a row of the review. */
private fun describe(matches: List<Match>, conflictsKept: Boolean = false): String {
    if (matches.isEmpty()) return "None in the file"
    return buildList {
        matches.count { it == Match.NEW }.takeIf { it > 0 }?.let { add("$it new") }
        matches.count { it == Match.SAME }.takeIf { it > 0 }?.let { add("$it already here") }
        matches.count { it == Match.CONFLICT }.takeIf { it > 0 }?.let { add(if (conflictsKept) "$it differ, this device's are kept" else "$it differ") }
    }.joinToString(", ")
}

private fun write(context: Context, uri: Uri, data: ByteArray) {
    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open the file")
    stream.use { it.write(data) }
}

private fun read(context: Context, uri: Uri): ByteArray {
    val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Could not open the file")
    return stream.use { input ->
        val data = input.readNBytesCompat(ExportFile.MAX_FILE_SIZE + 1)
        if (data.size > ExportFile.MAX_FILE_SIZE) throw IOException(ExportFile.NOT_AN_EXPORT)
        data
    }
}

/** Reads at most [limit] bytes; `InputStream.readNBytes` needs API 33. */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

private const val MIME_TYPE = "application/octet-stream"
private const val FILE_EXTENSION = "motty"
