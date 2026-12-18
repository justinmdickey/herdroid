package dev.dickey.herdroid.ui.spaces

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.ui.tabmap.TabWayIn
import dev.dickey.herdroid.ui.agent.sayOnList
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.GitStatusCache
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.backend.SpaceRef
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.withUnread
import dev.dickey.herdroid.ui.agent.NextPill
import dev.dickey.herdroid.ui.agents.LocalApprovals
import dev.dickey.herdroid.ui.agents.RowActions
import dev.dickey.herdroid.ui.agents.RowMark
import dev.dickey.herdroid.ui.agents.agentItems
import dev.dickey.herdroid.ui.agents.rememberHelperFolds
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import dev.dickey.herdroid.ui.agents.listActions
import dev.dickey.herdroid.ui.components.EmptyState
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.TextMuted

/** "Laptop · main · 3 changed": what sits under the space's name. Machine first, then the branch when git knows it. */
internal fun spaceSubtitle(machineName: String, git: GitInfo?): String =
    listOfNotNull(machineName.takeIf { it.isNotBlank() }, git?.branch, git?.dirty?.takeIf { it > 0 }?.let { "$it changed" }).joinToString(" · ")

/**
 * One space: its name as the title, "Machine · branch" under it, then the usual agent cards with helpers under their agent. The plus
 * starts a session in this space. Stateless: [view] holds only this space's rows (and the helpers under them).
 */
@Composable
fun SpaceContent(
    group: SpaceGroup,
    view: InboxView.Items?,
    git: GitInfo?,
    nowMs: Long,
    onBack: () -> Unit,
    onOpen: (AgentRef) -> Unit,
    onNewSession: () -> Unit,
    onMore: ((AgentRow) -> Unit)? = null,
    actions: RowActions? = null,
    approvals: Map<AgentRef, Approval> = emptyMap(),
    /** Opens the changes of the space's folder; null hides the button. */
    onChanges: (() -> Unit)? = null,
    /** Opens the files of the space's folder; null hides the button. */
    onFiles: (() -> Unit)? = null,
    /** Opens the worktrees of the space's folder; null hides the button. */
    onWorktrees: (() -> Unit)? = null,
    /** Takes the space out of the machine's layout; null hides the button (a Herdr TUI machine has no spaces to delete). */
    onDeleteSpace: (() -> Unit)? = null,
    helperFolds: Set<String>? = null,
    onHelperFold: ((String) -> Unit)? = null,
    /** Tabs of two or more panes, each with a way to open its map; empty hides them. */
    tabMaps: List<dev.dickey.herdroid.ui.tabmap.TabWayIn> = emptyList(),
    onOpenTabMap: ((String) -> Unit)? = null,
) = CompositionLocalProvider(LocalApprovals provides approvals) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(group.name, subtitle = spaceSubtitle(group.machineName, git), onBack = onBack) {
            if (onFiles != null) IconAction(HerdroidIcons.Folder, "Files", onClick = onFiles)
            if (onChanges != null) IconAction(HerdroidIcons.Changes, "Changes", onClick = onChanges)
            if (onWorktrees != null) IconAction(HerdroidIcons.Worktree, "Worktrees", onClick = onWorktrees)
            IconAction(HerdroidIcons.Plus, "New session in ${group.name}", onClick = onNewSession)
            if (onDeleteSpace != null) IconAction(HerdroidIcons.Trash, "Delete ${group.name}", tint = TextSecondary, onClick = onDeleteSpace)
        }
        if (view == null || group.rows.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No agents here", "Start a session in this space.") {
                    Column(Modifier.width(240.dp)) { PillButton("New session", onClick = onNewSession) }
                }
            }
        } else {
            if (tabMaps.isNotEmpty() && onOpenTabMap != null) {
                tabMaps.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable { onOpenTabMap(t.tabId) }
                            .padding(start = 12.dp, end = 12.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(HerdroidIcons.Spaces, null, tint = TextSecondary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(t.name, color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${t.panes} panes", color = TextSecondary, fontSize = 13.sp, maxLines = 1, softWrap = false)
                        Icon(HerdroidIcons.ChevronRight, null, tint = TextMuted, modifier = Modifier.padding(start = 8.dp).size(20.dp))
                    }
                }
            }
            val (folds, toggle) = rememberHelperFolds(helperFolds, onHelperFold)
            val order = remember { ArrayList<String>() }
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                order.clear()
                val scoped = view.copy(reporting = group.rows, other = emptyList())
                group.rows.forEach { r ->
                    agentItems(r, 0, scoped, folds, toggle, nowMs, emptyMap(), onMore, onOpen, null, emptyMap(), actions, place = null, mark = RowMark(null, 0), order = order)
                }
            }
        }
    }
}

/** The space screen wired to the app: reads the rows and layouts itself, so it stays right while agents come and go. */
@Composable
fun SpaceRoute(ref: SpaceRef, onBack: () -> Unit, onOpen: (AgentRef) -> Unit, onNewSession: (SpaceRef) -> Unit, onChanges: (String) -> Unit = {}, onFiles: (String) -> Unit = {}, onWorktrees: (String) -> Unit = {}, onOpenTabMap: (String) -> Unit = {}) {
    val c = LocalContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val rows by c.connections.rows.collectAsState()
    val layouts by c.connections.layouts.collectAsState()
    val machines by c.connections.machines.collectAsState()
    val showAll by c.settings.showAll.collectAsState(initial = false)
    val board = remember(rows, layouts, machines, showAll) { SpaceBoard.of(rows, layouts, machines, showAll) }
    val group = board.groups.firstOrNull { it.ref == ref }
    if (group == null) { LaunchedEffect(Unit) { onBack() }; return }
    val gitMap by c.git.infos.collectAsState()
    val key = GitStatusCache.key(group.machineId, group.dir)
    LaunchedEffect(key) { while (group.dir.isNotBlank()) { c.git.refresh(group.machineId, group.dir, maxAgeMs = 25_000); kotlinx.coroutines.delay(30_000) } }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(15_000) } }
    val approvals by c.approvals.all.collectAsState()
    val folds by c.settings.foldedHelpers.collectAsState(initial = emptySet())
    val foldScope = rememberCoroutineScope()
    val acts = listActions(onOpen)
    var deleteAsk by remember { mutableStateOf(false) }
    // A space belongs to herdr-core's layout; the TUI has none to delete.
    val canDelete = layouts[ref.machineId] != null
    // A tab is worth a map when it holds more than one pane; an unnamed tab is called after its place in the space.
    val tabMaps = remember(layouts, ref) {
        layouts[ref.machineId]?.spaces?.firstOrNull { it.id == ref.spaceId }?.tabs.orEmpty()
            .mapIndexedNotNull { i, t -> if (t.terminals.size >= 2) TabWayIn(t.id, t.name.ifBlank { "Tab ${i + 1}" }, t.terminals.size) else null }
    }
    Box(Modifier.fillMaxSize()) {
        SpaceContent(group, board.view, gitMap[key], now, onBack, onOpen, { onNewSession(ref) }, onMore = acts.onMore, actions = acts.answers, approvals = approvals.withUnread(rows),
            tabMaps = tabMaps, onOpenTabMap = onOpenTabMap,
            onDeleteSpace = if (canDelete) ({ deleteAsk = true }) else null,
            helperFolds = folds, onHelperFold = { k -> foldScope.launch { c.settings.toggleHelperFold(k) } },
            // Only once git answered for the folder: many spaces have none.
            onChanges = if (gitMap[key] != null) ({ onChanges(group.dir) }) else null,
            onFiles = if (group.dir.isNotBlank()) ({ onFiles(group.dir) }) else null,
            onWorktrees = if (group.dir.isNotBlank()) ({ onWorktrees(group.dir) }) else null)
        if (deleteAsk) DeleteSpaceAsk(group, { c.connections.awaitBackend(ref.machineId, RELINK_MS) }, c.scope, { sayOnList(context, it) }, { deleteAsk = false })
        NextPill(c.next, onHop = onOpen, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }
}
