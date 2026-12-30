package dev.motty.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.motty.data.SshKey
import dev.motty.ssh.SshKeys
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.toast

/** The saved SSH keys: tap one to copy, share or delete it; "Add key" generates or imports one. */
@Composable
fun KeysScreen(
    keys: List<SshKey>,
    onGenerate: (name: String) -> Unit,
    onImport: (name: String, privateKey: String, passphrase: String?) -> Unit,
    onDelete: (SshKey) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var generating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SshKey?>(null) }
    var addMenu by remember { mutableStateOf(false) }

    PageScaffold("SSH keys", onBack = onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                SectionLabel("Keys")
                CardGroup(
                    footer = "Private keys are encrypted with a key from the Android Keystore and never leave this device. " +
                        "Add the public key to ~/.ssh/authorized_keys on your host.",
                ) {
                    keys.forEachIndexed { index, key ->
                        if (index > 0) RowDivider()
                        KeyRow(key, onDelete = { deleting = key })
                    }
                    if (keys.isNotEmpty()) RowDivider()
                    Box {
                        ListRow(
                            "Add key",
                            icon = Icons.Outlined.Add,
                            iconTint = MottyColors.accent,
                            titleColor = MottyColors.accent,
                            onClick = { addMenu = true },
                            trailing = {},
                        )
                        PopoverMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                            PopoverItem("Generate Ed25519", { addMenu = false; generating = true }, Icons.Outlined.VpnKey)
                            PopoverItem("Import private key", { addMenu = false; importing = true }, Icons.Outlined.FileDownload)
                        }
                    }
                }
            }
        }
    }

    if (generating) {
        NameDialog(title = "Generate Ed25519 key", onDismiss = { generating = false }) { name ->
            generating = false
            onGenerate(name)
        }
    }
    if (importing) {
        ImportDialog(onDismiss = { importing = false }) { name, privateKey, passphrase ->
            importing = false
            onImport(name, privateKey, passphrase)
        }
    }
    deleting?.let { key ->
        MottyDialog(
            title = "Delete ${key.name}?",
            onDismissRequest = { deleting = null },
            confirm = DialogAction("Delete", destructive = true) {
                deleting = null
                onDelete(key)
            },
            dismiss = DialogAction("Cancel") { deleting = null },
        ) {
            DialogText("Hosts that use this key can't log in with it anymore.")
        }
    }
}

/** A key: name and type; a tap opens copy, share and delete. */
@Composable
private fun KeyRow(key: SshKey, onDelete: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val type = key.publicKey.substringBefore(' ').removePrefix("ssh-").uppercase()
    Box {
        ListRow(
            key.name,
            icon = Icons.Outlined.Key,
            subtitle = "$type · ${key.name}",
            subtitleMono = true,
            onClick = { menu = true },
            trailing = {},
        )
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Copy public key", {
                menu = false
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("SSH public key", key.publicKey))
                toast(context, "Public key copied")
            }, Icons.Outlined.ContentCopy)
            PopoverItem("Share public key", {
                menu = false
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, key.publicKey)
                context.startActivity(Intent.createChooser(send, "Share public key"))
            }, Icons.Outlined.Share)
            PopoverGap()
            PopoverItem("Delete", { menu = false; onDelete() }, Icons.Filled.Close, destructive = true)
        }
    }
}

@Composable
private fun NameDialog(title: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    MottyDialog(
        title = title,
        onDismissRequest = onDismiss,
        confirm = DialogAction("Create") { if (name.isNotBlank()) onConfirm(name.trim()) },
        dismiss = DialogAction("Cancel", onClick = onDismiss),
    ) {
        FilledField(name, { name = it }, label = "Name", container = MottyColors.high)
    }
}

@Composable
private fun ImportDialog(onDismiss: () -> Unit, onConfirm: (String, String, String?) -> Unit) {
    var name by remember { mutableStateOf("") }
    var privateKey by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    val encrypted = remember(privateKey) { SshKeys.isEncrypted(privateKey) }
    val ready = name.isNotBlank() && privateKey.isNotBlank() && (!encrypted || passphrase.isNotEmpty())
    MottyDialog(
        title = "Import private key",
        onDismissRequest = onDismiss,
        confirm = DialogAction("Import") { if (ready) onConfirm(name.trim(), privateKey, passphrase.takeIf { encrypted }) },
        dismiss = DialogAction("Cancel", onClick = onDismiss),
    ) {
        FilledField(name, { name = it }, label = "Name", container = MottyColors.high)
        FilledField(
            privateKey,
            { privateKey = it },
            Modifier.heightIn(max = 240.dp),
            label = "Private key (OpenSSH or PEM)",
            mono = true,
            singleLine = false,
            minLines = 4,
            container = MottyColors.high,
        )
        if (encrypted) {
            FilledField(
                passphrase,
                { passphrase = it },
                label = "Passphrase",
                container = MottyColors.high,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Footnote("The key is stored without it, encrypted by the Android Keystore.")
        }
    }
}
