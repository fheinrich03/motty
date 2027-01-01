package dev.motty.ui

import dev.motty.ui.design.NOT_ACTIVE
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import dev.motty.ui.design.Icon
import dev.motty.ui.design.NotActiveLabel
import dev.motty.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.MottyViewModel
import dev.motty.features.Features
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.chief
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.agents.AgentDetailContent
import dev.motty.ui.home.openAgentChat
import dev.motty.ui.home.openAgentTerminal
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottySheet
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.PrimaryButton
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.SheetHeader
import dev.motty.ui.design.previewToast
import dev.motty.ui.design.toast
import dev.motty.ui.preview.DevicesSheetContent
import dev.motty.ui.preview.PreviewSheetContent
import dev.motty.ui.preview.WebServersSheetContent
import dev.motty.ui.settings.Page
import dev.motty.ui.usage.UsageSheetContent

/** Shows the bottom sheet the navigator asks for, if any. */
@Composable
fun SheetHost(model: MottyViewModel) {
    val sheet = model.nav.sheet ?: return
    val context = LocalContext.current
    MottySheet(onDismissRequest = { model.nav.sheet = null }, modifier = Modifier.testTag("sheet"), fullHeight = sheet !is Sheet.AgentDetail) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            when (sheet) {
                Sheet.NewHost -> NewHostSheet(model)
                is Sheet.AgentDetail -> AgentDetailContent(
                    sheet.agentId,
                    onTerminal = { openAgentTerminal(model, context, it) },
                    onChat = { openAgentChat(model, it) },
                )
                is Sheet.NewAgent -> NewAgentSheet(model, sheet.workspace)
                Sheet.ChiefSetup -> ChiefSetupSheet(model)
                Sheet.Usage -> UsageSheetContent()
                Sheet.WebServers -> WebServersSheetContent(onOpen = { model.nav.push(Route.Browser(it)) })
                Sheet.Devices -> DevicesSheetContent()
                Sheet.Preview -> PreviewSheetContent(onOpen = { model.nav.push(Route.Browser(it)) })
                Sheet.History -> HistorySheet(model)
            }
        }
    }
}

/** Add a host: pair with the QR code motty-host shows, or enter SSH details by hand. */
@Composable
private fun NewHostSheet(model: MottyViewModel) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChoiceCard(
            kicker = "FASTEST",
            title = "Pair with a QR code",
            text = "Run one command on your Mac or Linux machine and scan the code. motty creates the SSH key for you.",
            meta = "Recommended · ~1 min",
            icon = Icons.Outlined.QrCodeScanner,
            highlighted = true,
            inactive = false,
            onClick = { model.nav.push(Route.PairHost) },
            modifier = Modifier.testTag("new-host-qr"),
        )
        ChoiceCard(
            kicker = "KNOW SSH",
            title = "Set up your own SSH",
            text = "Enter host name, user and key or password. Mosh keeps the session alive across networks.",
            meta = "~2 min",
            icon = Icons.Outlined.Dns,
            highlighted = false,
            inactive = false,
            onClick = { model.nav.push(Route.EditHost(null)) },
            modifier = Modifier.testTag("new-host-ssh"),
        )
        ReachabilityNote(Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun ChoiceCard(
    kicker: String,
    title: String,
    text: String,
    meta: String,
    icon: ImageVector,
    highlighted: Boolean,
    inactive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MottyShapes.card)
            .background(if (highlighted) MottyColors.accentContainer else MottyColors.card)
            .clickable(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(52.dp).clip(MottyShapes.card).background(MottyColors.accentContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = MottyColors.accent, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(kicker, style = MottyType.meta.copy(fontSize = 12.sp, letterSpacing = 1.5.sp), color = MottyColors.accent)
                if (inactive) NotActiveLabel(Modifier.padding(start = 8.dp))
            }
            Text(title, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text, modifier = Modifier.padding(vertical = 4.dp))
            Text(text, style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
            MetaText(meta, Modifier.padding(top = 8.dp))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MottyColors.accent)
    }
}

/** Pick an agent to start in a workspace (sample: nothing is started). */
@Composable
private fun NewAgentSheet(model: MottyViewModel, workspace: String) {
    val context = LocalContext.current
    SheetHeader("Agent…", preview = true)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        for (kind in AgentKind.entries) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        model.nav.sheet = null
                        previewToast(context, "start ${kind.label} in ${workspace.substringAfter('/')}")
                    }
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AgentAvatar(kind, size = 26.dp)
                Spacer(Modifier.width(16.dp))
                Text(kind.label, style = MottyType.rowTitle, color = MottyColors.text)
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { model.nav.sheet = null; previewToast(context, "open a plain shell") }.padding(horizontal = 22.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Terminal, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(16.dp))
            Text("Shell", style = MottyType.rowTitle, color = MottyColors.text)
        }
    }
}

/** Start a Chief: one agent that hands work to the others and asks before risky steps. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChiefSetupSheet(model: MottyViewModel) {
    val agents = Features.agents
    val hosts = agents.workspaces.map { it.host }.distinct()
    var host by remember { mutableIntStateOf(0) }
    var kind by remember { mutableStateOf(AgentKind.CLAUDE) }
    val runIn = agents.workspaces.filter { it.host == hosts.getOrNull(host) }.map { it.multiplexer }.distinct().ifEmpty { listOf("tmux") }
    var target by remember { mutableIntStateOf(0) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SheetHeader("Chief", preview = true)
        Footnote(
            "An agent that hands tasks to your other agents and shells, reports results and asks before risky steps.",
            Modifier.padding(horizontal = 22.dp),
        )
        SectionLabel("Host")
        FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            hosts.forEachIndexed { index, name ->
                PillChip(name, selected = index == host, onClick = { host = index; target = 0 }, icon = Icons.Outlined.Dns, iconTint = MottyColors.host(name), outlined = true)
            }
        }
        SectionLabel("Agent")
        ChiefAgentChooser(kind, onSelect = { kind = it })
        SectionLabel("Run in")
        CardGroup {
            runIn.forEachIndexed { index, multiplexer ->
                if (index > 0) RowDivider()
                ListRow(
                    multiplexer,
                    icon = Icons.Outlined.Terminal,
                    onClick = { target = index },
                    trailing = { if (index == target) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MottyColors.accent) },
                )
            }
        }
        PrimaryButton(
            "Start Chief",
            onClick = {
                val candidate = agents.agents.firstOrNull { it.host == hosts.getOrNull(host) && it.kind == kind } ?: agents.agents.firstOrNull()
                candidate?.let { agents.setChief(it.id, true) }
                model.nav.sheet = null
                if (agents.chief != null) model.nav.push(Route.Chief)
            },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
        CardGroup {
            ListRow("Customize", icon = Icons.Outlined.Tune, onClick = { model.nav.push(Route.SettingsPage(Page.CHIEF)) })
        }
        Spacer(Modifier.size(8.dp))
    }
}

/** The Chief's agent, two cards per line; each name stays on one line whichever card is chosen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChiefAgentChooser(kind: AgentKind, onSelect: (AgentKind) -> Unit) {
    FlowRow(
        Modifier.padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        maxItemsInEachRow = 2,
    ) {
        for (option in AgentKind.entries) {
            val selected = option == kind
            // The check sits in the corner, so the name keeps its width and one line either way
            Box(
                Modifier
                    .weight(1f)
                    .clip(MottyShapes.card)
                    .background(if (selected) MottyColors.accentContainer else MottyColors.card)
                    .then(if (selected) Modifier.border(1.dp, MottyColors.accent, MottyShapes.card) else Modifier)
                    .clickable { onSelect(option) },
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    AgentAvatar(option)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        option.label,
                        style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                        color = MottyColors.text,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("chief-agent-${option.name}"),
                    )
                }
                if (selected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = MottyColors.accent,
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(14.dp),
                    )
                }
            }
        }
    }
}

/** Commands sent before, to send one again (sample entries). */
@Composable
private fun HistorySheet(model: MottyViewModel) {
    val context = LocalContext.current
    var favorites by remember { mutableIntStateOf(0) }
    val entries = listOf("git status", "./gradlew lint", "tmux attach -t motty", "claude --continue", "htop")
    SheetHeader("History", preview = true) {
        SegmentPill(listOf(Segment("All"), Segment("Favorites")), favorites, { favorites = it }, container = MottyColors.background)
    }
    Footnote("Tap an entry to send it straight to the terminal.", Modifier.padding(horizontal = 22.dp))
    Spacer(Modifier.size(12.dp))
    if (favorites == 1) {
        Footnote("No favorites yet. Long-press an entry to keep it here.", Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
        return
    }
    CardGroup {
        entries.forEachIndexed { index, entry ->
            if (index > 0) RowDivider()
            ListRow(
                entry,
                icon = Icons.Outlined.StarOutline,
                onClick = {
                    model.nav.sheet = null
                    toast(context, "$NOT_ACTIVE: send \"$entry\" to the terminal")
                },
            )
        }
    }
}
