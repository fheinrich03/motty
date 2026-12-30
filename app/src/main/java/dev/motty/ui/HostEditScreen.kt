package dev.motty.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.SshKey
import dev.motty.ui.design.DestructiveButton
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.Icon
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PrimaryButton
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction

/**
 * The host form, laid out like Moshi's "own SSH" form: name with a server tile, host and port,
 * user, authentication and connection as segment pills, then save at the bottom.
 */
@Composable
fun HostEditScreen(
    host: Host?,
    keys: List<SshKey>,
    onSave: (Host) -> Unit,
    onDelete: (Host) -> Unit,
    onForgetHostKey: (Host) -> Unit,
    onManageKeys: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var name by rememberSaveable { mutableStateOf(host?.name.orEmpty()) }
    var hostname by rememberSaveable { mutableStateOf(host?.hostname.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((host?.port ?: 22).toString()) }
    var username by rememberSaveable { mutableStateOf(host?.username.orEmpty()) }
    var auth by rememberSaveable { mutableStateOf(host?.auth ?: AuthMethod.PASSWORD) }
    var keyId by rememberSaveable { mutableStateOf(host?.keyId ?: keys.firstOrNull()?.id) }
    var useMosh by rememberSaveable { mutableStateOf(host?.useMosh ?: false) }
    var moreOptions by rememberSaveable { mutableStateOf(host != null) }

    val portNumber = port.toIntOrNull()
    val valid = hostname.isNotBlank() && username.isNotBlank() && portNumber != null && portNumber in 1..65535 &&
        (auth == AuthMethod.PASSWORD || keys.any { it.id == keyId })
    fun save() {
        val base = host ?: Host(name = "", hostname = "", username = "")
        onSave(
            base.copy(
                name = name.trim(),
                hostname = hostname.trim(),
                port = portNumber ?: 22,
                username = username.trim(),
                auth = auth,
                keyId = if (auth == AuthMethod.KEY) keyId else null,
                useMosh = useMosh,
            ),
        )
    }

    PageScaffold(if (host == null) "New host" else "Edit host", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column {
                Text("Name", style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(52.dp).clip(MottyShapes.card).background(MottyColors.card),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Dns, contentDescription = null, tint = MottyColors.text, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    FilledField(name, { name = it }, Modifier.weight(1f), placeholder = "My Mac", mono = true)
                }
            }
            Row {
                FilledField(
                    hostname,
                    { hostname = it },
                    Modifier.weight(1f),
                    label = "Host",
                    placeholder = "192.168.1.100",
                    mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.width(12.dp))
                FilledField(
                    port,
                    { port = it.filter(Char::isDigit) },
                    Modifier.width(92.dp),
                    label = "Port",
                    mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            FilledField(username, { username = it }, label = "Username", placeholder = "your-username", mono = true)

            LabeledSegment(
                "Authentication",
                listOf(Segment("Password"), Segment("Key")),
                selected = if (auth == AuthMethod.KEY) 1 else 0,
                onSelect = { auth = if (it == 1) AuthMethod.KEY else AuthMethod.PASSWORD },
            )
            if (auth == AuthMethod.PASSWORD) {
                Footnote("motty asks for the password when it connects and does not store it.")
            } else {
                Column {
                    Column(Modifier.fillMaxWidth().clip(MottyShapes.card).background(MottyColors.card)) {
                        if (keys.isEmpty()) {
                            ListRow("No keys yet", titleColor = MottyColors.textSecondary)
                        }
                        keys.forEachIndexed { index, key ->
                            if (index > 0) RowDivider()
                            ListRow(
                                key.name,
                                icon = Icons.Outlined.Key,
                                onClick = { keyId = key.id },
                                trailing = {
                                    if (keyId == key.id) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MottyColors.accent)
                                },
                            )
                        }
                    }
                    TextAction("Manage keys", onManageKeys, Modifier.padding(top = 8.dp))
                }
            }

            if (!moreOptions) {
                Text(
                    "More options",
                    style = MottyType.rowTitle,
                    color = MottyColors.text,
                    modifier = Modifier.align(Alignment.CenterHorizontally).clip(MottyShapes.small).clickable { moreOptions = true }.padding(8.dp),
                )
            } else {
                LabeledSegment(
                    "Connection",
                    listOf(Segment("SSH"), Segment("Mosh")),
                    selected = if (useMosh) 1 else 0,
                    onSelect = { useMosh = it == 1 },
                )
                Footnote(
                    if (useMosh) {
                        "Mosh survives network changes and sleep. Needs mosh-server on the host and open UDP ports 60000-61000."
                    } else {
                        "A plain SSH session. Switch to Mosh to keep it alive across networks."
                    },
                )
            }

            if (host != null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Forget saved host key", { onForgetHostKey(host) }, contentColor = MottyColors.text)
                    DestructiveButton("Delete host", { onDelete(host) })
                }
            }

            Footnote("Credentials stay in this device's protected storage.", Modifier.align(Alignment.CenterHorizontally))
            PrimaryButton("Save", ::save, enabled = valid)
            Spacer(Modifier.size(8.dp))
        }
    }
}

/** A bold label on the left with a segment pill on the right, as in Moshi's host form. */
@Composable
private fun LabeledSegment(label: String, options: List<Segment>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.weight(1f))
        SegmentPill(options, selected, onSelect)
    }
}
