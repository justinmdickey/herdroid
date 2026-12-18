package dev.dickey.herdroid.ui.spaces

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.GitStatusCache
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.backend.SpaceRef
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.agents.CardActions
import dev.dickey.herdroid.ui.agents.LocalApprovals
import dev.dickey.herdroid.ui.agents.openMark
import dev.dickey.herdroid.ui.agents.PullRefresh
import dev.dickey.herdroid.ui.agents.RequestText
import dev.dickey.herdroid.ui.agents.RowActions
import dev.dickey.herdroid.ui.components.DiffStat
import dev.dickey.herdroid.ui.components.EmptyState
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.MutedMark
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

/**
 * The Spaces tab: three levels at a glance. The machine is a small muted label above its spaces (only when there is more than one machine);
 * each space is a card whose header is the heaviest thing on screen (folder, 17 sp name, count, how many wait); the agents are plain
 * 48 dp rows inside the card, and one that waits on you also says what it asks and can be answered there ([actions], [approvals]), a helper
 * ([helpers]) too. The last card, "No space", holds sessions that belong to none.
 */
@Composable
fun SpacesContent(
    groups: List<SpaceGroup>,
    hasMachines: Boolean,
    git: Map<String, GitInfo>,
    onOpenSpace: (SpaceRef) -> Unit,
    onOpenAgent: (AgentRef) -> Unit,
    onNewSpace: () -> Unit,
    onAddMachine: () -> Unit,
    onDemo: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    helpers: Map<AgentRef, List<AgentRow>> = emptyMap(),
    /** Parents whose helpers the user folded: their helpers are left off the cards (unless they wait on you). */
    helperFolds: Set<String> = emptySet(),
    approvals: Map<AgentRef, Approval> = emptyMap(),
    actions: RowActions? = null,
    /** Long-press on an agent. */
    onMore: ((AgentRow) -> Unit)? = null,
    /** Long-press on a space card: deletes that space. Null (a Herdr TUI machine) hides it. */
    onDeleteSpace: ((SpaceGroup) -> Unit)? = null,
    /** The space open in the wide two-pane layout: its card is marked. */
    open: SpaceRef? = null,
    /** Search: shown when [onFilter] is given and there is something to filter. [groups] and [helpers] arrive already filtered. */
    filter: dev.dickey.herdroid.ui.agents.AgentFilter = dev.dickey.herdroid.ui.agents.AgentFilter(),
    canFilter: Boolean = false,
    onFilter: ((dev.dickey.herdroid.ui.agents.AgentFilter) -> Unit)? = null,
) = CompositionLocalProvider(LocalApprovals provides approvals) {
    Column(Modifier.fillMaxSize()) {
        val waiting = groups.sumOf { it.needsYou }
        var searching by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        val canSearch = onFilter != null && canFilter
        if (canSearch && (searching || filter.query.isNotEmpty())) {
            dev.dickey.herdroid.ui.agents.SearchHeader(filter.query, { onFilter!!(filter.copy(query = it)) }, { searching = false; onFilter!!(filter.copy(query = "")) }, "Search spaces")
        } else ScreenHeader(if (waiting > 0) "Spaces · $waiting waiting" else "Spaces") {
            if (canSearch) IconAction(HerdroidIcons.Search, "Search spaces") { searching = true }
            if (hasMachines) IconAction(HerdroidIcons.Plus, "New space", onClick = onNewSpace)
        }
        when {
            !hasMachines -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No machines yet", "Add a computer running Herdr to see its spaces here.") {
                    Column(Modifier.width(240.dp)) {
                        PillButton("Add a machine", onClick = onAddMachine)
                        Spacer(Modifier.height(4.dp))
                        dev.dickey.herdroid.ui.components.TextAction("Try the demo", Modifier.fillMaxWidth(), onClick = onDemo)
                    }
                }
            }
            groups.isEmpty() && filter.active -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No matches", "Nothing fits the search. Clear it to see every space.") {
                    if (onFilter != null) Column(Modifier.width(240.dp)) { PillButton("Clear filters", onClick = { onFilter(dev.dickey.herdroid.ui.agents.AgentFilter()) }) }
                }
            }
            groups.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No spaces yet", "A space groups the agents of one project on one machine.") {
                    Column(Modifier.width(240.dp)) { PillButton("New space", onClick = onNewSpace) }
                }
            }
            else -> PullRefresh(onRefresh) {
                val showMachines = groups.map { it.machineId }.filter { it.isNotEmpty() }.distinct().size > 1
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    groups.forEachIndexed { i, g ->
                        val newMachine = g.id != null && (i == 0 || groups[i - 1].machineId != g.machineId)
                        if (showMachines && newMachine) item(key = "machine-" + g.machineId) { MachineLabel(g.machineName, first = i == 0) }
                        item(key = "space-" + (g.ref?.encode() ?: "none")) {
                            SpaceCard(g, helpers, helperFolds, git[GitStatusCache.key(g.machineId, g.dir)], showMachines, actions, onMore, onOpenSpace, onOpenAgent, open, onDeleteSpace)
                        }
                    }
                }
            }
        }
    }
}

/** The machine's name: the quietest text on the screen, above everything of its own. */
@Composable
private fun MachineLabel(name: String, first: Boolean) {
    Text(
        name.uppercase(), color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, top = if (first) 4.dp else 12.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceCard(
    g: SpaceGroup, helpers: Map<AgentRef, List<AgentRow>>, helperFolds: Set<String>, git: GitInfo?, showMachine: Boolean, actions: RowActions?, onMore: ((AgentRow) -> Unit)?,
    onOpenSpace: (SpaceRef) -> Unit, onOpenAgent: (AgentRef) -> Unit, open: SpaceRef? = null, onDeleteSpace: ((SpaceGroup) -> Unit)? = null,
) {
    val ref = g.ref
    Column(Modifier.fillMaxWidth().openMark(open != null && open == ref, "space-" + (ref?.encode() ?: "none"), 16.dp).clip(RoundedCornerShape(16.dp)).background(Surface)) {
        // The header: heavier than anything under it (Raised fill, 17 sp name, folder icon, chevron).
        Row(
            Modifier.fillMaxWidth().background(Raised)
                .then(if (ref != null && onDeleteSpace != null) Modifier.combinedClickable(onClick = { onOpenSpace(ref) }, onLongClick = { onDeleteSpace(g) })
                    else if (ref != null) Modifier.clickable { onOpenSpace(ref) } else Modifier)
                .defaultMinSize(minHeight = 64.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                .semantics { contentDescription = g.name + ", " + g.rows.size + " agents" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ref != null) { Icon(HerdroidIcons.Folder, null, tint = AccentText, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, color = if (ref != null) TextPrimary else TextSecondary, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Text(g.rows.size.toString(), color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(CircleShape).background(Surface).padding(horizontal = 8.dp, vertical = 1.dp))
                    if (g.needsYou > 0) { Spacer(Modifier.width(8.dp)); Text("${g.needsYou} waiting", color = Warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
                }
                if (git != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(git.branch + if (git.dirty > 0) " · ${git.dirty} changed" else "", color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp)); DiffStat(git)
                }
            }
            if (ref != null) Icon(HerdroidIcons.ChevronRight, null, tint = TextMuted, modifier = Modifier.padding(horizontal = 8.dp).size(20.dp))
        }
        if (g.rows.isEmpty()) Text("No agents", color = TextMuted, fontSize = 14.sp, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp))
        val lines = SpaceLines.of(g.rows, helpers, helperFolds)
        lines.forEach { l -> key(l.row.ref) { AgentLine(l, showMachine && g.id == null, actions, onMore?.let { m -> { m(l.row) } }) { onOpenAgent(l.row.ref) } } }
        val more = g.rows.size - lines.count { !it.helper }
        if (more > 0 && ref != null) Text("$more more", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().clickable { onOpenSpace(ref) }.defaultMinSize(minHeight = 48.dp).padding(start = 16.dp, top = 13.dp))
    }
}

/** One agent inside a space card: 48 dp, logo, name, state. Under it, only while it waits on you, what it asks for and the answers. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AgentLine(l: SpaceLine, showMachine: Boolean, actions: RowActions?, onLongClick: (() -> Unit)?, onClick: () -> Unit) {
    val a = l.row.agent
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(start = if (l.helper) 32.dp else 16.dp, end = 16.dp, top = if (l.waits) 4.dp else 0.dp)) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = if (l.waits) 40.dp else 48.dp), verticalAlignment = Alignment.CenterVertically) {
            AgentLogo(a, size = 28.dp, stateDot = false)
            Spacer(Modifier.width(12.dp))
            Text(Format.displayName(a), color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            MutedMark(l.row.ref)
            Spacer(Modifier.width(8.dp))
            Text(Format.stateLabel(a) + if (showMachine) " · " + l.row.machineName else "", color = stateColor(a.state), fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
        if (l.waits) Column(Modifier.padding(start = 40.dp, bottom = 12.dp)) {
            RequestText(l.row)
            if (actions != null) CardActions(l.row, actions, onClick)
        }
    }
}
