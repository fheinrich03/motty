package dev.motty.ui

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.motty.data.Host
import dev.motty.nav.Route
import dev.motty.pair.PairingState
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PopoverCaption
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.PrimaryButton
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.Spinner
import dev.motty.ui.design.Text
import dev.motty.ui.design.toast

/**
 * Pair with a QR code: run `motty-host pair` on the computer, scan its code (or paste it), and
 * confirm this phone's key there. The result is a host with a key login.
 */
@Composable
fun PairHostScreen(
    state: PairingState,
    onCode: (String) -> Unit,
    onConnect: (Host) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    // A finished pairing from an earlier visit starts over.
    LaunchedEffect(Unit) { if (state is PairingState.Paired || state is PairingState.Failed) onReset() }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(onCode) }
    fun scan() = scanner.launch(
        ScanOptions()
            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt("Scan the code motty-host pair shows")
            .setBeepEnabled(false)
            .setOrientationLocked(false),
    )
    fun paste() {
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (text.isNullOrBlank() || !text.trim().startsWith("motty://pair")) {
            toast(context, "No pairing code in the clipboard: run motty-host pair --text and copy the code")
            return
        }
        onCode(text)
    }

    PageScaffold(Route.PairHost.title, onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state) {
                is PairingState.Connecting -> Progress("Connecting to ${state.address}…") {
                    Footnote("motty logs in with the one-time key from the code.")
                }
                is PairingState.Waiting -> Progress("Confirm on ${state.hostName}") {
                    Footnote("Type y in the terminal where motty-host pair runs. It shows this phone's key:")
                    Text(state.fingerprint, style = MottyType.meta, color = MottyColors.text, modifier = Modifier.testTag("pair-fingerprint"))
                }
                is PairingState.Paired -> Paired(state.host, onConnect = { onConnect(state.host) }, onDone = onBack)
                PairingState.Idle, is PairingState.Failed -> {
                    Steps()
                    if (state is PairingState.Failed) Problem(state.message)
                    PrimaryButton("Scan QR code", ::scan, Modifier.testTag("pair-scan"))
                    SecondaryButton("Paste code", ::paste, Modifier.testTag("pair-paste"))
                    ReachabilityNote()
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}

@Composable
private fun Steps() {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Step(1, "On your Mac or Linux machine, run") {
            Text(
                "motty-host pair",
                style = MottyType.meta,
                color = MottyColors.text,
                modifier = Modifier.padding(top = 6.dp).clip(MottyShapes.small).background(MottyColors.card).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Step(2, "Scan the QR code it shows")
        Step(3, "Type y there to allow this phone's key")
    }
    Footnote("motty creates its own SSH key; the code works once and only for a few minutes. motty-host: see host/README.md in the motty repository.")
}

@Composable
private fun Step(number: Int, text: String, extra: @Composable () -> Unit = {}) {
    Row {
        Box(Modifier.size(26.dp).clip(MottyShapes.pill).background(MottyColors.accentContainer), contentAlignment = Alignment.Center) {
            Text("$number", style = MottyType.rowSubtitle, color = MottyColors.accent, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(top = 2.dp)) {
            Text(text, style = MottyType.rowTitle, color = MottyColors.text)
            extra()
        }
    }
}

@Composable
private fun Progress(title: String, details: @Composable () -> Unit) {
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spinner(size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MottyType.rowTitle, color = MottyColors.text, fontWeight = FontWeight.SemiBold)
        }
        details()
    }
}

@Composable
private fun Paired(host: Host, onConnect: () -> Unit, onDone: () -> Unit) {
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MottyColors.accent, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Text("Paired with ${host.label}", style = MottyType.rowTitle, color = MottyColors.text, fontWeight = FontWeight.SemiBold)
        }
        Footnote("${host.username}@${host.hostname} is saved with this phone's own key. Enable push on the host's page to hear from its agents.")
        PrimaryButton("Connect", onConnect, Modifier.testTag("pair-connect"))
        SecondaryButton("Done", onDone)
    }
}

@Composable
private fun Problem(message: String) {
    Row(
        Modifier.fillMaxWidth().clip(MottyShapes.card).background(MottyColors.destructiveContainer).padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MottyColors.destructive, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(message, style = MottyType.rowSubtitle, color = MottyColors.text, modifier = Modifier.testTag("pair-error"))
    }
}

/**
 * The host must be reachable from the phone over SSH: one line, and on tap the ways to get there.
 * Shown where hosts are added.
 */
@Composable
fun ReachabilityNote(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(MottyShapes.small).clickable { open = true }.padding(vertical = 6.dp).testTag("reachability"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "The host must be reachable from this phone over SSH. Tailscale is recommended.",
                style = MottyType.rowSubtitle,
                color = MottyColors.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Outlined.Info, contentDescription = "How the phone reaches the host", tint = MottyColors.accent, modifier = Modifier.size(20.dp))
        }
        PopoverMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(max = 340.dp)) {
            PopoverCaption("How the phone reaches the host")
            ReachOption(Icons.Outlined.Wifi, "Same Wi-Fi", "With the computer's LAN address. Works at home only.")
            ReachOption(Icons.Outlined.VpnLock, "Tailscale on both devices", "Works from anywhere. Recommended.")
            ReachOption(Icons.Outlined.Public, "Public address", "With the SSH port open to the internet.")
            ReachOption(Icons.Outlined.Block, "Not possible", "Away from home with neither Tailscale nor an open port.", MottyColors.destructive)
        }
    }
}

@Composable
private fun ReachOption(icon: ImageVector, title: String, text: String, tint: Color = MottyColors.accent) {
    Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MottyType.rowTitle, color = MottyColors.text)
            Text(text, style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
        }
    }
}
