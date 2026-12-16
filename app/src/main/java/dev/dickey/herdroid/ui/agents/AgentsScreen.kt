package dev.dickey.herdroid.ui.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.dickey.herdroid.ui.theme.Accent
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.backend.SortMode
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.EmptyState
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.StatePill
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

/**
 * The Agents tab across all machines: what needs you first, then a quieter group of terminals that report no status.
 * Stateless: the shell feeds it, tests and previews pass data. [previews] holds the last screen line of quiet terminals by ref.
 * [onNewSession] is null while starting sessions is not wired (then the empty state shows no button).
 */
@Composable
fun AgentsContent(
    view: InboxView,
    needsYou: Int,
    nowMs: Long,
    onOpen: (AgentRef) -> Unit,
    onAddMachine: () -> Unit,
    onDemo: () -> Unit,
    previews: Map<String, String> = emptyMap(),
    onNewSession: (() -> Unit)? = null,
    onMore: ((AgentRow) -> Unit)? = null,
    /** Search and chips: shown when [onFilter] is given and there is something to filter. */
    filter: AgentFilter = AgentFilter(),
    machines: List<MachineChip> = emptyList(),
    canFilter: Boolean = false,
    onFilter: ((AgentFilter) -> Unit)? = null,
    sort: SortMode = SortMode.Priority,
    onSort: ((SortMode) -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize()) {
        var sortMenu by remember { mutableStateOf(false) }
        ScreenHeader(if (needsYou > 0) "Agents · $needsYou waiting" else "Agents") {
            if (onSort != null && view is InboxView.Items) Box {
                IconAction(HerdroidIcons.Sort, "Sort") { sortMenu = true }
                DropdownMenu(sortMenu, { sortMenu = false }, containerColor = Raised) {
                    SortMode.entries.forEach { m -> DropdownMenuItem(text = { Text(m.label, color = if (m == sort) AccentText else TextPrimary) }, onClick = { sortMenu = false; onSort(m) }) }
                }
            }
        }
        if (onFilter != null && canFilter) FilterBar(filter, machines, onFilter)
        when (view) {
            InboxView.NoMachines -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No machines yet", "Add a computer running Herdr to see its agents here.") {
                    Column(Modifier.width(240.dp)) {
                        PillButton("Add a machine", onClick = onAddMachine)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Try the demo", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.fillMaxWidth().clickable(onClick = onDemo).padding(vertical = 14.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
            InboxView.Empty -> if (filter.active) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No matches", "Nothing fits the search or the chips. Clear them to see every agent.") {
                    if (onFilter != null) Column(Modifier.width(240.dp)) { PillButton("Clear filters", onClick = { onFilter(AgentFilter()) }) }
                }
            } else Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No sessions yet", "Start a shell or an agent on one of your machines. Agents that report a status show up at the top.") {
                    if (onNewSession != null) Column(Modifier.width(240.dp)) { PillButton("New session", onClick = onNewSession) }
                }
            }
            is InboxView.Items -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = if (onNewSession != null) 88.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                view.reporting.forEachIndexed { i, r ->
                    // Grouped: a header at each change of machine, among the unpinned rows (pinned ones lead, above every header).
                    if (sort == SortMode.Grouped && !r.agent.pinned && (i == 0 || view.reporting[i - 1].agent.pinned || view.reporting[i - 1].machineName != r.machineName)) {
                        item(key = "machine-" + r.machineName + "-" + i) { Text(r.machineName, color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = if (i == 0) 4.dp else 8.dp)) }
                    }
                    item(key = r.ref.encode()) { AgentCard(r, nowMs, onLongClick = onMore?.let { m -> { m(r) } }) { onOpen(r.ref) } }
                }
                if (view.other.isNotEmpty()) {
                    item(key = "other-header") {
                        Text(
                            "Other terminals", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 4.dp, top = if (view.reporting.isEmpty()) 4.dp else 12.dp),
                        )
                    }
                    items(view.other, key = { it.ref.encode() }) { OtherCard(it, previews[it.ref.encode()], onLongClick = onMore?.let { m -> { m(it) } }) { onOpen(it.ref) } }
                }
            }
        }
    }
}

/** A terminal that reports no status: quieter than an agent card. Name (or command), machine, and the last line on its screen. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun OtherCard(row: AgentRow, lastLine: String?, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val a = row.agent
    val line = lastLine?.takeIf { it.isNotBlank() } ?: a.task
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.name, color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (!a.live) {
                Spacer(Modifier.width(8.dp))
                Text("Finished", color = TextMuted, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
        }
        Text(row.machineName, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(line, color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AgentCard(row: AgentRow, nowMs: Long, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val a = row.agent
    val color = stateColor(a.state)
    val loud = a.state == AgentState.Blocked || a.state == AgentState.Error
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (a.unread) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Accent).semantics { contentDescription = "Unread" })
                Spacer(Modifier.width(8.dp))
            }
            Text(a.name, color = TextPrimary, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (a.pinned) Text("Pinned", color = AccentText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
            Spacer(Modifier.weight(1f))
            Text(Format.ago(nowMs, a.sinceMs), color = TextMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatePill(Format.stateLabel(a), color)
            Spacer(Modifier.width(8.dp))
            Text(row.machineName, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val body = if (loud) a.message.ifBlank { a.task } else a.task
        if (body.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(body, color = if (loud) TextPrimary else TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
