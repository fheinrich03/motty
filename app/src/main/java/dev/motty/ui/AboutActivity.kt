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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.motty.terminal.GhosttyTerminal
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyTheme
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Text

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

@Composable
private fun AboutScreen(version: String, notices: String, license: String, onBack: () -> Unit) {
    PageScaffold("About motty", onBack = onBack) { padding ->
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item {
                    CardGroup(Modifier.padding(top = 8.dp)) {
                        ListRow("Version", value = version)
                        RowDivider()
                        ListRow("License", value = "GPL-3.0-or-later")
                        RowDivider()
                        ListRow("Source code", subtitle = "https://github.com/fheinrich03/motty", subtitleMono = true)
                        RowDivider()
                        ListRow("Terminal emulation", subtitle = "libghostty-vt ${GhosttyTerminal.libraryVersion}", subtitleMono = true)
                    }
                    Text(
                        "motty is free software under the GNU General Public License, version 3 or later.",
                        style = MottyType.rowSubtitle,
                        color = MottyColors.textSecondary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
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
    item { SectionLabel(title) }
    items(text.split("\n\n")) { paragraph ->
        Text(
            paragraph,
            style = MottyType.meta,
            color = MottyColors.textSecondary,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
        )
    }
}
