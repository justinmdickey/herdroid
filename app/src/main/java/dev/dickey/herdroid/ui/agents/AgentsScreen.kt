package dev.dickey.herdroid.ui.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.saveable.rememberSaveable
import dev.dickey.herdroid.backend.SortMode
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.GitStatusCache
import dev.dickey.herdroid.backend.FolderGroup
import dev.dickey.herdroid.backend.FolderGroups
import dev.dickey.herdroid.ui.components.DiffStat
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.backend.Nesting
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.EmptyState
import dev.dickey.herdroid.ui.components.MutedMark
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.ui.components.asksPermission
import androidx.compose.ui.semantics.role
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.first
import androidx.compose.ui.text.withStyle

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
    /** Swipe a row left to end it (the caller shows Undo); null = no swipe. */
    onSwipeEnd: ((AgentRow) -> Unit)? = null,
    /** Act from the list: Approve / Deny on a permission card, Reply on a question card; swipe right approves. Null = no buttons. */
    actions: RowActions? = null,
    /** Search and chips: shown when [onFilter] is given and there is something to filter. */
    filter: AgentFilter = AgentFilter(),
    machines: List<MachineChip> = emptyList(),
    canFilter: Boolean = false,
    onFilter: ((AgentFilter) -> Unit)? = null,
    sort: SortMode = SortMode.Priority,
    onSort: ((SortMode) -> Unit)? = null,
    /** Git state by [GitStatusCache.key]; a folder that is not in it shows nothing. */
    git: Map<String, GitInfo> = emptyMap(),
    /** Folder groups the user folded (keys from [FolderGroup.key]). */
    folded: Set<String> = emptySet(),
    onFold: ((String) -> Unit)? = null,
    /** Parents whose helpers the user folded (keys from [AgentRef.encode]); null = kept here for this screen only. */
    helperFolds: Set<String>? = null,
    onHelperFold: ((String) -> Unit)? = null,
    /** Pull down on the list = retry every machine now. Null = no pull-to-refresh. */
    onRefresh: (() -> Unit)? = null,
    /** The session the user just left: scrolled into view when off screen, pulsed once, and marked until another one opens. */
    marked: AgentRef? = null,
    /** The session open in the wide two-pane layout (its [AgentRef.encode]): its row is marked. */
    open: String? = null,
    /** Changes each time a session is left, so leaving the same one twice pulses twice. */
    markNonce: Int = 0,
    /** What each waiting agent asks for. */
    approvals: Map<AgentRef, dev.dickey.herdroid.backend.approval.Approval> = emptyMap(),
    /** Asks about the finished terminals of the group, then clears exactly those. Null hides the action. */
    onClearFinished: ((List<AgentRef>) -> Unit)? = null,
) = androidx.compose.runtime.CompositionLocalProvider(LocalApprovals provides approvals) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val order = remember { ArrayList<String>() }   // item keys in list order, filled while the list builds its items
    val mark = RowMark(marked?.encode(), markNonce)
    ScrollToMarked(listState, order, mark)
    // Helpers are open unless the user folded the parent; the fold is kept by the caller (one set for every list).
    val (folds, toggle) = rememberHelperFolds(helperFolds, onHelperFold)
    val place = RowPlace(manyMachines = machines.size > 1)
    Column(Modifier.fillMaxSize()) {
        var sortMenu by remember { mutableStateOf(false) }
        var searching by rememberSaveable { mutableStateOf(false) }
        val canSearch = onFilter != null && canFilter
        if (canSearch && (searching || filter.query.isNotEmpty())) {
            SearchHeader(filter.query, { onFilter!!(filter.copy(query = it)) }, { searching = false; onFilter!!(filter.copy(query = "")) })
        } else ScreenHeader(if (needsYou > 0) "Agents · $needsYou waiting" else "Agents") {
            if (canSearch && view is InboxView.Items) IconAction(HerdroidIcons.Search, "Search agents") { searching = true }
            if (onSort != null && view is InboxView.Items) Box {
                IconAction(HerdroidIcons.Sort, "Sort") { sortMenu = true }
                DropdownMenu(sortMenu, { sortMenu = false }, containerColor = Raised) {
                    SortMode.entries.forEach { m -> DropdownMenuItem(text = { Text(m.label, color = if (m == sort) AccentText else TextPrimary) }, onClick = { sortMenu = false; onSort(m) }) }
                }
            }
        }
        when (view) {
            InboxView.NoMachines -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No machines yet", "Add a computer running Herdr to see its agents here.") {
                    Column(Modifier.width(240.dp)) {
                        PillButton("Add a machine", onClick = onAddMachine)
                        Spacer(Modifier.height(4.dp))
                        dev.dickey.herdroid.ui.components.TextAction("Try the demo", Modifier.fillMaxWidth(), onClick = onDemo)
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
            is InboxView.Items -> PullRefresh(onRefresh) { LazyColumn(
                Modifier.fillMaxSize(), state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = if (onNewSession != null) 88.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                order.clear()
                if (canSearch) tracked(order, "chips") { FilterChips(filter, machines, needsYou, onFilter!!) }
                if (sort == SortMode.Folder) {
                    FolderGroups.of(view.reporting + view.other).forEach { g ->
                        val closed = g.key in folded
                        tracked(order, "folder-" + g.key) {
                            FolderHeader(g, git[g.key], closed, Modifier.animateItem()) { onFold?.invoke(g.key) }
                        }
                        if (!closed) g.rows.forEach { r -> agentItems(r, 0, view, folds, toggle, nowMs, previews, onMore, onOpen, onSwipeEnd, emptyMap(), actions, place = null, mark = mark, order = order, open = open) }   // the header already shows the folder's changes
                    }
                    return@LazyColumn
                }
                view.reporting.forEachIndexed { i, r ->
                    // Grouped: a header at each change of machine, among the unpinned rows (pinned ones lead, above every header).
                    if (sort == SortMode.Grouped && !r.agent.pinned && (i == 0 || view.reporting[i - 1].agent.pinned || view.reporting[i - 1].machineName != r.machineName)) {
                        tracked(order, "machine-" + r.machineName + "-" + i) { Text(r.machineName, color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = if (i == 0) 4.dp else 8.dp)) }
                    }
                    agentItems(r, 0, view, folds, toggle, nowMs, previews, onMore, onOpen, onSwipeEnd, git, actions, place, mark = mark, order = order, open = open)
                }
                if (view.other.isNotEmpty()) {
                    val finished = view.other.filter { !it.agent.live }.map { it.ref }
                    tracked(order, "other-header") {
                        Row(Modifier.padding(start = 4.dp, top = if (view.reporting.isEmpty()) 4.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Other terminals", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            if (onClearFinished != null && finished.isNotEmpty()) dev.dickey.herdroid.ui.components.TextAction("Clear finished") { onClearFinished(finished) }
                        }
                    }
                    view.other.forEach { r -> agentItems(r, 0, view, folds, toggle, nowMs, previews, onMore, onOpen, onSwipeEnd, git, actions, place, mark = mark, order = order, open = open) }
                }
            } }
        }
    }
}

/** Pull-to-refresh around a list: shows the spinner for a moment (the retry itself is fire-and-forget). No-op without [onRefresh]. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PullRefresh(onRefresh: (() -> Unit)?, content: @Composable () -> Unit) {
    if (onRefresh == null) { content(); return }
    var refreshing by remember { mutableStateOf(false) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    androidx.compose.runtime.LaunchedEffect(refreshing) { if (refreshing) { kotlinx.coroutines.delay(900); refreshing = false } }
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm); refreshing = true; onRefresh() },
    ) { content() }
}

/** The folded parents and the switch for one: the caller's, or (without one) a set of this screen's own. */
@Composable
fun rememberHelperFolds(folds: Set<String>?, onFold: ((String) -> Unit)?): Pair<Set<String>, (String) -> Unit> {
    var own by remember { mutableStateOf(emptySet<String>()) }
    return if (folds != null && onFold != null) folds to onFold else own to { k -> own = if (k in own) own - k else own + k }
}

/** One row of the list and, when it is unfolded, its helpers below it, each one step further in. */
internal fun androidx.compose.foundation.lazy.LazyListScope.agentItems(
    r: AgentRow, depth: Int, view: InboxView.Items, folds: Set<String>, toggle: (String) -> Unit, nowMs: Long,
    previews: Map<String, String>, onMore: ((AgentRow) -> Unit)?, onOpen: (AgentRef) -> Unit, onSwipeEnd: ((AgentRow) -> Unit)?,
    git: Map<String, GitInfo>, actions: RowActions?, place: RowPlace?, mark: RowMark, order: MutableList<String>,
    /** The encoded ref of the row open in the two-pane layout; it is marked. */
    open: String? = null,
) {
    val key = r.ref.encode()
    val kids = view.helpers[r.ref].orEmpty()
    val longClick = onMore?.let { m -> { m(r) } }
    val diff = git[GitStatusCache.key(r.agent.machineId, r.agent.cwd)]?.takeIf { it.added > 0 || it.removed > 0 }
    tracked(order, key) {
        val nest = HelperLine(kids.size, view.promoted[r.ref], key !in folds) { toggle(key) }
        Box(Modifier.animateItem()) {
            SwipeToEnd(r, onSwipeEnd, actions) {
                Box(Modifier.rowMark(mark, key).openMark(open == key, key)) {
                    if (r.agent.live && r.agent.state != AgentState.None) AgentCard(r, nowMs, longClick, depth, nest, diff, actions, place) { onOpen(r.ref) }
                    else OtherCard(r, previews[key], longClick, depth, nest, diff, place) { onOpen(r.ref) }
                }
            }
        }
    }
    if (key !in folds) kids.forEach { agentItems(it, depth + 1, view, folds, toggle, nowMs, previews, onMore, onOpen, onSwipeEnd, git, actions, place, mark, order, open) }
}

/**
 * The header of one folder in the folder-grouped list, one 56 dp row: chevron (48 dp target), folder name, count, how many wait on you;
 * under it one line in the UI font: machine, branch, changed files, +N -N, with only the numbers coloured. Tap anywhere folds it.
 */
@Composable
private fun FolderHeader(g: FolderGroup, git: GitInfo?, folded: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val rot by androidx.compose.animation.core.animateFloatAsState(if (folded) -90f else 0f, label = "chevron")
    Row(
        modifier.fillMaxWidth().padding(top = 6.dp).defaultMinSize(minHeight = 56.dp).clip(RoundedCornerShape(12.dp))
            .clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onToggle() }
            .semantics { contentDescription = (if (folded) "Show " else "Hide ") + g.name + ", " + g.rows.size + " agents" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(HerdroidIcons.ChevronDown, null, tint = TextMuted, modifier = Modifier.size(20.dp).rotate(rot))
        }
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.name, color = TextPrimary, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Text(g.rows.size.toString(), color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(CircleShape).background(Raised).padding(horizontal = 8.dp, vertical = 1.dp))
                if (g.needsYou > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(g.needsYou.toString() + " waiting", color = Warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
            }
            Text(folderLine(g, git), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Laptop · main · 3 changed · +61 −9": muted, with the numbers in their own colours. Without git, the machine and the path. */
internal fun folderLine(g: FolderGroup, git: GitInfo?): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    val muted = androidx.compose.ui.text.SpanStyle(color = TextMuted)
    fun part(text: String) = withStyle(muted) { append(text) }
    fun num(text: String, c: androidx.compose.ui.graphics.Color) = withStyle(androidx.compose.ui.text.SpanStyle(color = c, fontWeight = FontWeight.Medium)) { append(text) }
    part(g.machineName)
    if (git == null) { if (g.path.isNotEmpty()) part(" · " + g.path); return@buildAnnotatedString }
    part(" · " + git.branch)
    if (git.dirty > 0) { part(" · "); num(git.dirty.toString(), TextSecondary); part(" changed") }
    if (git.added > 0 || git.removed > 0) { part(" · "); num("+" + git.added, Success); part(" "); num("\u2212" + git.removed, Error) }
}

/** What a parent card says about its helpers: how many, which one needs you, and whether they are unfolded. */
class HelperLine(val count: Int, val promotion: Nesting.Promotion?, val expanded: Boolean, val onToggle: () -> Unit)

@Composable
private fun HelperToggle(h: HelperLine) {
    val p = h.promotion
    val rot by androidx.compose.animation.core.animateFloatAsState(if (h.expanded) 0f else -90f, label = "helperChevron")
    Row(
        Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = h.onToggle).defaultMinSize(minHeight = 48.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(HerdroidIcons.ChevronDown, null, tint = TextSecondary, modifier = Modifier.size(18.dp).rotate(rot))
        Spacer(Modifier.width(6.dp))
        Text(if (h.count == 1) "1 helper" else "${h.count} helpers", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (p != null) {
            Text(" · ", color = TextMuted, fontSize = 13.sp)
            Text("${Format.displayName(p.helper.agent)}: ${Format.stateLabel(p.helper.agent)}", color = stateColor(p.state), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A terminal that reports no status: quieter than an agent card. Name (or command), machine, and the last line on its screen. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun OtherCard(row: AgentRow, lastLine: String?, onLongClick: (() -> Unit)? = null, depth: Int = 0, helpers: HelperLine? = null, diff: GitInfo? = null, place: RowPlace? = RowPlace(), onClick: () -> Unit) {
    val a = row.agent
    val line = (lastLine?.takeIf { it.isNotBlank() } ?: a.task).let { Format.taskLine(it) }
    Column(
        Modifier.padding(start = (depth * 16).dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            AgentLogo(a, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Format.displayName(a), color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    MutedMark(row.ref)
                    if (!a.live) {
                        Spacer(Modifier.width(8.dp))
                        Text("Finished", color = TextMuted, fontSize = 12.sp, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
                    }
                }
                if (place != null || diff != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    val space = if (place?.manyMachines == true) row.space?.name else null
                    if (place == null) Spacer(Modifier.weight(1f))
                    else PlaceLine(androidx.compose.ui.text.AnnotatedString(space ?: row.machineName), if (space != null) row.machineName else null, Modifier.weight(1f))
                    if (diff != null) { Spacer(Modifier.width(8.dp)); DiffStat(diff) }
                }
                if (line.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(line, color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (helpers != null && helpers.count > 0) HelperToggle(helpers)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AgentCard(row: AgentRow, nowMs: Long, onLongClick: (() -> Unit)? = null, depth: Int = 0, helpers: HelperLine? = null, diff: GitInfo? = null, actions: RowActions? = null, place: RowPlace? = RowPlace(), onClick: () -> Unit) {
    val a = row.agent
    val color = stateColor(a.state)
    Column(
        Modifier.padding(start = (depth * 16).dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            AgentLogo(a, size = 40.dp, stateDot = false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // Line 1: who and when. Line 2: the state once, in words, in its colour (amber only when it needs you), then the machine.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Format.displayName(a), color = TextPrimary, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    MutedMark(row.ref)
                    if (a.pinned) Text("Pinned", color = AccentText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                    Text(Format.ago(nowMs, a.sinceMs), color = TextMuted, fontSize = 12.sp, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val space = row.space?.name
                    PlaceLine(
                        androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(androidx.compose.ui.text.SpanStyle(color = color, fontWeight = FontWeight.Medium)) { append(Format.stateLabel(a)) }
                            // The space it lives in, else the machine. With more than one machine, both.
                            if (place != null) append(" · " + (space ?: row.machineName))
                        },
                        if (place?.manyMachines == true && space != null) row.machineName else null, Modifier.weight(1f),
                    )
                    if (diff != null) { Spacer(Modifier.width(8.dp)); DiffStat(diff) }
                }
                RequestText(row)
            }
        }
        if (actions != null) CardActions(row, actions, onClick)
        if (helpers != null && helpers.count > 0) HelperToggle(helpers)
    }
}

/** What a card says about where its agent runs: the space, else the machine; with [manyMachines] both. */
class RowPlace(val manyMachines: Boolean = false)

/** One line: [text], which gives way when there is no room, and the [machine], which stays. */
@Composable
private fun PlaceLine(text: androidx.compose.ui.text.AnnotatedString, machine: String?, modifier: Modifier) {
    Row(modifier) {
        Text(text, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (machine != null) Text(" · $machine", color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
    }
}

/** Under an agent's name in a list: what it asks for while it waits, else its error or what it works on. */
@Composable
internal fun RequestText(row: AgentRow) {
    val a = row.agent
    val loud = a.state == AgentState.Blocked || a.state == AgentState.Error
    val asks = if (a.state == AgentState.Blocked) LocalApprovals.current[row.ref] else null
    if (asks != null) { Spacer(Modifier.height(4.dp)); dev.dickey.herdroid.ui.approval.ApprovalBrief(asks); return }
    val body = Format.taskLine(if (loud) a.message.ifBlank { a.task } else a.task)
    if (body.isBlank()) return
    Spacer(Modifier.height(4.dp))
    Text(body, color = if (a.state == AgentState.Error && a.message.isNotBlank()) Error else if (loud) TextPrimary else TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (loud) 2 else 1, overflow = TextOverflow.Ellipsis)
}

/** The open prompts of the rows in the list, so a card finds its own without every layer in between handing them on. */
internal val LocalApprovals = androidx.compose.runtime.compositionLocalOf<Map<AgentRef, dev.dickey.herdroid.backend.approval.Approval>> { emptyMap() }

/** What the list can do to a row without opening it. */
class RowActions(val onApprove: (AgentRow) -> Unit, val onDeny: (AgentRow) -> Unit, val onReply: (AgentRow) -> Unit)

/**
 * The row's own answer buttons: Approve and Deny on a permission, Reply on a question. 44 dp tall, right-aligned. Where the list does not
 * show all of the command, or a line of it is risky, Review stands in the place of Approve and opens the agent ([onOpen]).
 */
@Composable
internal fun CardActions(row: AgentRow, actions: RowActions, onOpen: () -> Unit) {
    val a = row.agent
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val asked = LocalApprovals.current[row.ref]
    val ready = dev.dickey.herdroid.ui.approval.settled(asked?.let { listOf(it.screenKey, it.title, it.full) })
    when {
        asksPermission(a) && asked?.quick != false -> Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            CardButton("Deny", Error, null) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Reject); if (ready) actions.onDeny(row) }
            Spacer(Modifier.width(8.dp))
            if (asked?.lookFirst == true) CardButton("Review", AccentText, Accent.copy(alpha = 0.16f), onOpen)
            else CardButton("Approve", Success, Success.copy(alpha = 0.16f)) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm); if (ready) actions.onApprove(row) }
        }
        a.state == AgentState.Blocked && a.kind == BlockedKind.Question -> Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
            CardButton("Reply", AccentText, Accent.copy(alpha = 0.16f)) { actions.onReply(row) }
        }
    }
}

@Composable
private fun CardButton(label: String, color: androidx.compose.ui.graphics.Color, fill: androidx.compose.ui.graphics.Color?, onClick: () -> Unit) {
    Box(
        Modifier.height(44.dp).defaultMinSize(minWidth = 76.dp).clip(RoundedCornerShape(12.dp)).then(if (fill != null) Modifier.background(fill) else Modifier)
            .clickable(onClick = onClick).semantics { role = androidx.compose.ui.semantics.Role.Button }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
}

/** Swipe left to end: a red End action shows under the row, a tick at the threshold, and letting go past it ends (Undo is the caller's). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToEnd(row: AgentRow, onEnd: ((AgentRow) -> Unit)?, actions: RowActions?, content: @Composable () -> Unit) {
    if (onEnd == null) { content(); return }
    val asked = LocalApprovals.current[row.ref]
    val canApprove = actions != null && row.agent.live && asksPermission(row.agent) && asked?.quick != false && asked?.lookFirst != true && dev.dickey.herdroid.ui.approval.settled(asked?.let { listOf(it.screenKey, it.title, it.full) })
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            if (v == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart) {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                onEnd(row); true
            } else v == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd && actions != null && canApprove
        },
        positionalThreshold = { it * 0.4f },
    )
    // Swiped right past the threshold: approve once, then spring the row back (it shows its new state). Not in confirmValueChange, which can run more than once.
    androidx.compose.runtime.LaunchedEffect(state.currentValue) {
        if (state.currentValue == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
            actions?.onApprove?.invoke(row)
            state.reset()
        }
    }
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = actions != null,   // stays on while the row's state changes under the finger: dropping an anchor mid-drag crashes
        backgroundContent = {
            val active = state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart
            val approving = canApprove && state.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            androidx.compose.runtime.LaunchedEffect(state.targetValue) {
                if (state.targetValue != androidx.compose.material3.SwipeToDismissBoxValue.Settled) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            }
            if (approving) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Success.copy(alpha = 0.9f)).padding(start = 22.dp), contentAlignment = Alignment.CenterStart) {
                Text("Approve", color = if (dev.dickey.herdroid.ui.theme.ThemeState.isDark) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            if (active) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(dev.dickey.herdroid.ui.theme.Error.copy(alpha = 0.9f)).padding(end = 22.dp), contentAlignment = Alignment.CenterEnd) {
                Text(if (row.agent.live) "End" else "Remove", color = dev.dickey.herdroid.ui.theme.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        content = { content() },
    )
}


/** Which row is marked as the one just left ([key] null = none) and the counter that re-triggers its pulse. */
class RowMark(val key: String?, val nonce: Int)

/** An item of the list that also records its key, so the list knows each row's position without asking the layout. */
private fun androidx.compose.foundation.lazy.LazyListScope.tracked(order: MutableList<String>, key: String, content: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit) {
    order += key
    item(key = key, content = content)
}

/** Brings the marked row into view when it is not (the list starts at the top after a session closes), once the rows have arrived. */
@Composable
private fun ScrollToMarked(state: androidx.compose.foundation.lazy.LazyListState, order: List<String>, mark: RowMark) {
    androidx.compose.runtime.LaunchedEffect(mark.key, mark.nonce) {
        val key = mark.key ?: return@LaunchedEffect
        val ready = kotlinx.coroutines.withTimeoutOrNull(3_000) {
            androidx.compose.runtime.snapshotFlow { state.layoutInfo.totalItemsCount }.first { it > 0 && order.contains(key) }
        }
        if (ready == null) return@LaunchedEffect
        val info = state.layoutInfo
        val shown = info.visibleItemsInfo.firstOrNull { it.key == key }
        val whole = shown != null && shown.offset >= info.viewportStartOffset && shown.offset + shown.size <= info.viewportEndOffset
        if (!whole) state.scrollToItem(order.indexOf(key), -(info.viewportSize.height / 4))
    }
}

/** Reduced motion: the system animation scale is 0. */
@Composable
private fun rememberStill(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * The marker on the row just left: a faint accent tint and a thin bar on its leading edge that stay, plus a pulse of stronger tint
 * that fades over a second (not at all with reduced motion). Drawn over the card, so it moves with it when swiped.
 */
@Composable
private fun Modifier.rowMark(mark: RowMark, key: String): Modifier {
    if (mark.key != key) return this
    val pulse = remember(mark.nonce) { androidx.compose.animation.core.Animatable(if (mark.nonce > 0) 1f else 0f) }
    val still = rememberStill()
    androidx.compose.runtime.LaunchedEffect(mark.nonce) {
        if (still || mark.nonce == 0) pulse.snapTo(0f)
        else { pulse.snapTo(1f); pulse.animateTo(0f, androidx.compose.animation.core.tween(1000, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    }
    val accent = dev.dickey.herdroid.ui.theme.Accent
    return this.testTag(MARKED_ROW_TAG).drawWithContent {
        drawContent()
        val r = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx())
        drawRoundRect(accent.copy(alpha = 0.07f + 0.20f * pulse.value), cornerRadius = r)
        drawRoundRect(accent, topLeft = androidx.compose.ui.geometry.Offset(0f, 12.dp.toPx()), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height - 24.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
    }
}

const val MARKED_ROW_TAG = "last-exited-row"

/**
 * The row the two-pane layout has open: the same quiet mark as a row just left ([rowMark] without the pulse) - a faint accent tint and a
 * thin bar on the leading edge. Drawn over the card, so it moves with it when swiped.
 */
@Composable
internal fun Modifier.openMark(open: Boolean, key: String, radius: androidx.compose.ui.unit.Dp = 14.dp): Modifier {
    if (!open) return this
    val accent = dev.dickey.herdroid.ui.theme.Accent
    return this.testTag(OPEN_ROW_TAG).drawWithContent {
        drawContent()
        val r = androidx.compose.ui.geometry.CornerRadius(radius.toPx())
        drawRoundRect(accent.copy(alpha = 0.07f), cornerRadius = r)
        drawRoundRect(accent, topLeft = androidx.compose.ui.geometry.Offset(0f, 12.dp.toPx()), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height - 24.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
    }
}

const val OPEN_ROW_TAG = "open-row"
