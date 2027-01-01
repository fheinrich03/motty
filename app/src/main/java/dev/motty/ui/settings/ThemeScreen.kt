package dev.motty.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.nav.Route
import dev.motty.theme.BuiltInThemes
import dev.motty.theme.CachedTheme
import dev.motty.theme.ThemeList
import dev.motty.theme.ThemeSlot
import dev.motty.theme.ThemeTokens
import dev.motty.theme.Themes
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Icon
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.SmallButton
import dev.motty.ui.design.Spinner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Settings › Appearance › Theme: the two built-in themes, the themes downloaded before and the
 * online library (the iTerm2-Color-Schemes themes). A tap on a library theme downloads it, keeps
 * it on the phone and turns it on for [Route.ThemePicker.slot]; offline only downloaded themes are listed.
 */
@Composable
fun ThemeScreen(route: Route.ThemePicker, onBack: () -> Unit) {
    val slot = route.slot
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var library by remember { mutableStateOf<ThemeList?>(null) }
    var reload by remember { mutableStateOf(0) }
    var downloaded by remember { mutableStateOf(Themes.downloaded()) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        library = null
        library = withContext(Dispatchers.IO) { Themes.listLibrary() }
    }

    fun download(name: String) {
        if (downloading != null) return
        downloading = name
        failure = null
        scope.launch {
            try {
                val theme = withContext(Dispatchers.IO) { Themes.download(name) }
                downloaded = Themes.downloaded()
                Themes.select(slot, theme)
            } catch (error: IOException) {
                failure = "Could not download $name: ${error.message}"
            } finally {
                downloading = null
            }
        }
    }

    val needle = query.trim()
    fun matches(name: String) = needle.isEmpty() || name.contains(needle, ignoreCase = true)
    val downloadedIds = downloaded.map { it.id }.toSet()
    val available = library?.names.orEmpty().filter { Themes.idFor(it) !in downloadedIds && matches(it) }
    val shownBuiltIn = BuiltInThemes.all.filter { matches(it.name) }
    val shownDownloaded = downloaded.filter { matches(it.name) }

    PageScaffold(route.title, onBack = onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                FilledField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search themes",
                    leading = Icons.Outlined.Search,
                    trailing = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp).testTag("theme-search"),
                )
            }
            failure?.let { message ->
                item { ThemeRowFrame { ListRow(message, titleColor = MottyColors.destructive, modifier = Modifier.testTag("theme-failure")) } }
            }
            if (shownBuiltIn.isNotEmpty()) {
                item { SectionLabel("Built in") }
                items(shownBuiltIn, key = { it.id }) { theme ->
                    ThemeRow(theme.name, theme, slot) { Themes.select(slot, theme) }
                }
            }
            if (shownDownloaded.isNotEmpty()) {
                item { SectionLabel("Downloaded") }
                items(shownDownloaded, key = { it.id }) { cached ->
                    DownloadedRow(cached, slot) {
                        Themes.removeDownload(cached.id)
                        downloaded = Themes.downloaded()
                    }
                }
            }
            item {
                val list = library
                Column {
                    SectionLabel(if (list != null && list.online) "Library · ${list.names.size} themes" else "Library")
                    when {
                        list == null -> ThemeRowFrame { ListRow("Loading the theme library…", trailing = { Spinner() }) }
                        !list.online -> ThemeRowFrame {
                            ListRow(
                                "Offline: only downloaded themes",
                                subtitle = "The library could not be loaded: ${list.failure}",
                                trailing = { SmallButton("Retry", { reload++ }) },
                                modifier = Modifier.testTag("theme-offline"),
                            )
                        }
                        available.isEmpty() -> ThemeRowFrame {
                            ListRow(if (needle.isEmpty()) "Every theme is downloaded" else "No theme matches “$needle”")
                        }
                    }
                }
            }
            items(available, key = { "library-$it" }) { name ->
                ThemeRowFrame {
                    ListRow(
                        name,
                        onClick = { download(name) },
                        trailing = {
                            if (downloading == name) Spinner(size = 16.dp) else Icon(Icons.Outlined.CloudDownload, contentDescription = "Download")
                        },
                        modifier = Modifier.testTag("theme-library-$name"),
                    )
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

/** A downloaded theme; [onRemove] deletes its file, which the theme in use cannot do. */
@Composable
private fun DownloadedRow(cached: CachedTheme, slot: ThemeSlot, onRemove: () -> Unit) {
    val theme = Themes.cached(cached.id)
    if (theme == null) {
        ThemeRowFrame { ListRow(cached.name, subtitle = "The file is damaged", trailing = { SmallButton("Remove", onRemove) }) }
        return
    }
    ThemeRow(cached.name, theme, slot, onRemove = if (Themes.isChosen(slot, cached.id)) null else onRemove) {
        Themes.select(slot, theme)
    }
}

@Composable
private fun ThemeRow(name: String, theme: ThemeTokens, slot: ThemeSlot, onRemove: (() -> Unit)? = null, onSelect: () -> Unit) {
    val chosen = Themes.isChosen(slot, theme.id)
    ThemeRowFrame {
        ListRow(
            name,
            onClick = onSelect,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ThemeSwatch(theme)
                    Spacer(Modifier.width(8.dp))
                    when {
                        chosen -> Icon(Icons.Filled.Check, contentDescription = "In use", tint = MottyColors.accent)
                        onRemove != null -> SmallButton("Remove", onRemove, contentColor = MottyColors.textSecondary)
                    }
                }
            },
            modifier = Modifier.testTag("theme-row-$name"),
        )
    }
}

/** The theme's terminal background with its red to cyan ANSI colours as dots, a preview of what it looks like. */
@Composable
private fun ThemeSwatch(theme: ThemeTokens) {
    val terminal = theme.terminal
    Row(
        Modifier.clip(MottyShapes.small).background(Color(terminal.background or OPAQUE)).padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 1..6) {
            Box(Modifier.padding(horizontal = 1.5.dp).size(8.dp).clip(CircleShape).background(Color(terminal.ansi[index] or OPAQUE)))
        }
    }
}

/** A list row on a card, for lists that scroll lazily and so cannot sit in one [dev.motty.ui.design.CardGroup]. */
@Composable
private fun ThemeRowFrame(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(MottyColors.card)) {
        content()
        RowDivider(inset = 0.dp)
    }
}

private const val OPAQUE = 0xFF000000.toInt()
