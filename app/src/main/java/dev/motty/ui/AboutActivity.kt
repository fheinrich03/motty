package dev.motty.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.motty.ui.design.enableMottyEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.terminal.GhosttyTerminal
import dev.motty.ui.design.MottyTheme

/** Version, license and third-party notices. Opened from Settings › About. */
class AboutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableMottyEdgeToEdge()
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        val notices = readAsset(this, NOTICES_ASSET)
        val license = readAsset(this, LICENSE_ASSET)
        setContent {
            MottyTheme {
                AboutScreen(version, notices, license, onBack = ::finish)
            }
        }
    }

    companion object {
        /** Copied from the repository root by the licenseAssets task in app/build.gradle.kts. */
        const val LICENSE_ASSET = "licenses/LICENSE"
        const val NOTICES_ASSET = "licenses/THIRD_PARTY_NOTICES.md"

        fun intent(context: Context) = Intent(context, AboutActivity::class.java)

        fun readAsset(context: Context, name: String): String =
            context.assets.open(name).bufferedReader().use { it.readText() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AboutScreen(version: String, notices: String, license: String, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About motty") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { padding ->
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                item {
                    Text("motty $version", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Free software under the GNU General Public License, version 3 or later. " +
                            "Source code: https://github.com/fheinrich03/motty\n" +
                            "Terminal emulation: libghostty-vt ${GhosttyTerminal.libraryVersion}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                licenseText("Third-party notices", notices)
                licenseText("GNU General Public License v3.0", license)
            }
        }
    }
}

/** A long text as one item per paragraph, so the list only lays out what is on screen. */
private fun LazyListScope.licenseText(title: String, text: String) {
    item {
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 8.dp))
    }
    items(text.split("\n\n")) { paragraph ->
        Text(
            paragraph,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}
