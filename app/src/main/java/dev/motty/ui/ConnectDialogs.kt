package dev.motty.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import dev.motty.data.Host
import dev.motty.ssh.HostKeyPrompt
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog

@Composable
fun PasswordDialog(host: Host, onAnswer: (String?) -> Unit) {
    var password by remember { mutableStateOf("") }
    MottyDialog(
        title = "Password for ${host.username}@${host.hostname}",
        onDismissRequest = { onAnswer(null) },
        confirm = DialogAction("Connect") { onAnswer(password) },
        dismiss = DialogAction("Cancel") { onAnswer(null) },
    ) {
        FilledField(
            password,
            { password = it },
            label = "Password",
            container = MottyColors.high,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
    }
}

@Composable
fun HostKeyDialog(prompt: HostKeyPrompt, onAnswer: (Boolean) -> Unit) {
    MottyDialog(
        title = "Unknown host key",
        onDismissRequest = { onAnswer(false) },
        confirm = DialogAction("Trust and connect") { onAnswer(true) },
        dismiss = DialogAction("Cancel") { onAnswer(false) },
    ) {
        DialogText("This is the first connection to ${prompt.address}. Check that the fingerprint matches the host's key:")
        DialogText("${prompt.keyType}\n${prompt.fingerprint}", mono = true)
        DialogText("On the host: ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub", mono = true)
    }
}
