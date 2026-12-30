package dev.motty.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.push.PushActivity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostListScreen(
    hosts: List<Host>,
    onConnect: (Host) -> Unit,
    onEdit: (Host) -> Unit,
    onAdd: () -> Unit,
    onKeys: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("motty", fontFamily = FontFamily.Monospace) },
                actions = {
                    val context = LocalContext.current
                    TextButton(onClick = { context.startActivity(PushActivity.intent(context)) }) { Text("Push") }
                    TextButton(onClick = onKeys) { Text("Keys") }
                    TextButton(onClick = { context.startActivity(AboutActivity.intent(context)) }) { Text("About") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add host") },
            )
        },
    ) { padding ->
        if (hosts.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No hosts yet. Add your dev machine to connect over SSH.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            items(hosts, key = { it.id }) { host ->
                ListItem(
                    modifier = Modifier.clickable { onConnect(host) },
                    headlineContent = { Text(host.label) },
                    supportingContent = {
                        val auth = if (host.auth == AuthMethod.KEY) "key" else "password"
                        Text("${host.username}@${host.hostname}:${host.port} · $auth", fontFamily = FontFamily.Monospace)
                    },
                    trailingContent = { TextButton(onClick = { onEdit(host) }) { Text("Edit") } },
                )
                HorizontalDivider()
            }
        }
    }
}
