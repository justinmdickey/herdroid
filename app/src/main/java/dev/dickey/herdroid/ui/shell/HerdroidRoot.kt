package dev.dickey.herdroid.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.rememberLocalNetworkAsker
import dev.dickey.herdroid.ui.rememberNotificationAsker
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.AppContainer
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.backend.SpaceRef
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.ui.agents.LastLine
import androidx.compose.runtime.mutableStateMapOf
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.ui.agent.AgentRoute
import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.ui.agent.AgentActions
import dev.dickey.herdroid.ui.agent.DelayedEnd
import dev.dickey.herdroid.ui.agents.AgentFilter
import dev.dickey.herdroid.backend.approval.withUnread
import dev.dickey.herdroid.ui.agents.MachineChip
import dev.dickey.herdroid.ui.agents.AgentsContent
import dev.dickey.herdroid.ui.newsession.NewSessionRoute
import dev.dickey.herdroid.ui.machines.KeyChangedDialog
import dev.dickey.herdroid.ui.machines.MachineEditScreen
import dev.dickey.herdroid.ui.machines.MachinesContent
import dev.dickey.herdroid.ui.machines.TrustDialog
import dev.dickey.herdroid.ui.settings.KeyScreen
import dev.dickey.herdroid.ui.settings.SettingsRoute
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.OnAccent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.Hairline
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.TextMuted
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_PREVIEWS = 8
private const val MAX_GIT_FOLDERS = 12

private enum class Tab(val label: String, val icon: ImageVector) {
    Spaces("Spaces", HerdroidIcons.Spaces), Agents("Agents", HerdroidIcons.Agents), Machines("Machines", HerdroidIcons.Machines), Settings("Settings", HerdroidIcons.Settings)
}

/** Flat navigation: three tabs, and pushed screens (an agent, a machine form, the SSH key) over them. */
@Composable
fun HerdroidRoot(container: AppContainer, deepLink: AgentRef?, onDeepLinkHandled: () -> Unit) {
    val mutes by container.mutes.active.collectAsState(initial = dev.dickey.herdroid.notify.Mutes.NONE)
    CompositionLocalProvider(LocalContainer provides container, dev.dickey.herdroid.ui.components.LocalMuted provides mutes.until.keys) {
        Shell(container, deepLink, onDeepLinkHandled)
    }
}

/** Keeps a pushed form's typed-in state while another screen is pushed over it (the form leaves composition meanwhile). */
@Composable
internal fun KeptForm(holder: SaveableStateHolder, route: String, content: @Composable () -> Unit) {
    holder.SaveableStateProvider(route, content)
}

@Composable
private fun Shell(c: AppContainer, deepLink: AgentRef?, onDeepLinkHandled: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    // Back in the app (after installing a key on a machine, say): try every machine that is down once, and check the others.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { c.connections.opened() } }
    var tab by rememberSaveable { mutableStateOf(Tab.Spaces) }
    // Pushed screen, saved as text: "agent:<ref>", "machine:<id>", "machine:new", "key". Null = a tab.
    var pushed by rememberSaveable { mutableStateOf<String?>(null) }
    var launcher by rememberSaveable { mutableStateOf(false) }   // the New session sheet over the list
    // The space the New session sheet starts in ("<machine>|<space>"), or null for none. And the space screen an agent was opened from, so Back returns to it.
    var launcherSpace by rememberSaveable { mutableStateOf<String?>(null) }
    var underSpace by rememberSaveable { mutableStateOf<String?>(null) }
    // The agent or space the changes or files screen ("changes:<machine>|<folder>", "files:...") was opened from, so Back returns to it.
    var underChanges by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(pushed) { if (pushed == null) underSpace?.let { pushed = it; underSpace = null } }
    var settingsSub by remember { mutableStateOf(false) }
    // The terminal opened by "New session": Back from it returns to the list.
    var liveFromNew by rememberSaveable { mutableStateOf<String?>(null) }
    // A notification opens the view that session was last used in (the agent screen for one never opened).
    LaunchedEffect(deepLink) {
        if (deepLink != null) {
            val ref = deepLink.encode()
            val remembered = runCatching { c.settings.sessionView(ref) }.getOrNull()
            // After a cold start the link may not be up yet: give it a moment before deciding there is no live terminal.
            val canAttach = if (remembered == dev.dickey.herdroid.data.SessionView.Terminal) c.connections.awaitBackend(deepLink.machineId, 5_000)?.canAttach == true else true
            val view = dev.dickey.herdroid.data.ViewRoute.pick(remembered, canAttach, dev.dickey.herdroid.data.SessionView.Agent)
            tab = Tab.Agents; underSpace = null
            liveFromNew = if (view == dev.dickey.herdroid.data.SessionView.Terminal) ref else null
            pushed = dev.dickey.herdroid.data.ViewRoute.route(view, ref)
            onDeepLinkHandled()
        }
    }
    // The machine form that opened the key screen, so Back returns to it with its typed fields instead of a blank form.
    var formRoute by rememberSaveable { mutableStateOf<String?>(null) }
    val formState = rememberSaveableStateHolder()
    // The live terminal is the main view where the server can attach; the agent screen is the second view (and the fallback).
    // The view it was last used in comes first (remembered per session); a session never opened starts in the terminal.
    // The session just left, for the Agents list to scroll to and mark; cleared when another opens or the list is left.
    var exited by remember { mutableStateOf<AgentRef?>(null) }
    var exitNonce by remember { mutableIntStateOf(0) }
    val leave: (AgentRef) -> Unit = { r -> exited = r; exitNonce++ }
    val openAgent: (AgentRef) -> Unit = { r ->
        exited = null
        scope.launch {
            val view = dev.dickey.herdroid.data.ViewRoute.pick(
                runCatching { c.settings.sessionView(r.encode()) }.getOrNull(), c.connections.backend(r.machineId)?.canAttach == true,
                dev.dickey.herdroid.data.ViewRoute.firstView(c.connections.rows.value.firstOrNull { it.agent.machineId == r.machineId && it.agent.id == r.agentId }?.agent?.programKind),
            )
            liveFromNew = if (view == dev.dickey.herdroid.data.SessionView.Terminal) r.encode() else null
            pushed = dev.dickey.herdroid.data.ViewRoute.route(view, r.encode())
        }
    }
    BackHandler(enabled = pushed != null) {
        val cur = pushed
        if (cur == "key") { pushed = formRoute; formRoute = null }
        else if (cur?.startsWith("changes:") == true || cur?.startsWith("files:") == true || cur?.startsWith("worktrees:") == true) { pushed = underChanges; underChanges = null }
        else { if (cur != null) formState.removeState(cur); pushed = null }
    }

    // The session on screen ended: back to the list, saying so.
    val endedToList = { m: String -> pushed = null; liveFromNew = null; dev.dickey.herdroid.ui.agent.sayOnList(context, m) }
    // The New session sheet: over a tab, and over a space screen.
    val launcherSheet: @Composable () -> Unit = {
        if (launcher) dev.dickey.herdroid.ui.newsession.NewSessionSheet(onDismiss = { launcher = false; launcherSpace = null }) {
            NewSessionRoute(initialMachineId = null, initialSpace = launcherSpace?.let { SpaceRef.decode(it) }, creating = launcherSpace == "new", onBack = { launcher = false; launcherSpace = null }, onStarted = { r, program ->
                launcher = false; launcherSpace = null
                // A program with a chat view opens in it; the rest in the live terminal (as before).
                val view = dev.dickey.herdroid.data.ViewRoute.firstView(program?.let { AgentProgram.fromName(it) })
                if (pushed?.startsWith("space:") == true) underSpace = pushed
                liveFromNew = r.encode(); pushed = dev.dickey.herdroid.data.ViewRoute.route(view, r.encode())
            })
        }
    }
    val p = pushed
    // The pushed screens. Drawn over the whole window when narrow, beside the list when wide (only the pane kinds get there).
    val pushedScreen: @Composable () -> Unit = pushedScreen@{
        val q = p ?: return@pushedScreen
        when {
            q.startsWith("agent:") || q.startsWith("terminal:") -> AgentRef.decode(q.substringAfter(':'))?.let { r ->
                val terminalMode = q.startsWith("terminal:")
                val pagerRows by c.connections.rows.collectAsState()
                // Back from a terminal opened from the list returns to the list; from the agent screen's "Live terminal" it returns there.
                val back = { cur: AgentRef -> if (!terminalMode || liveFromNew != null) { liveFromNew = null; pushed = null; leave(cur) } else pushed = "agent:" + cur.encode() }
                androidx.compose.runtime.key(q) {
                    SessionPager(
                        r, pagerRows, onBack = back, onEmpty = { pushed = null; liveFromNew = null; leave(r) },
                        page = { pr, hop, goTo ->
                            // A swipe on the header steps to the neighbouring pane of the same tab; nothing at a tab's ends or outside one.
                            val paneSwipe: (Int) -> Unit = { dir ->
                                val next = dev.dickey.herdroid.backend.TabMap.neighbour(pr.agentId, dir, c.connections.layouts.value[pr.machineId])
                                val target = next?.let { n -> pagerRows.firstOrNull { it.agent.machineId == pr.machineId && it.agent.id == n } }
                                if (target != null && !goTo(target.ref)) openAgent(target.ref)
                            }
                            // The page the pager has settled on records which view it is shown in, so the next open comes back to it.
                            val live = terminalMode && c.connections.backend(pr.machineId)?.canAttach == true
                            if (hop.current == pr && (live || !terminalMode)) LaunchedEffect(pr, live) {
                                runCatching { c.settings.setSessionView(pr.encode(), if (live) dev.dickey.herdroid.data.SessionView.Terminal else dev.dickey.herdroid.data.SessionView.Agent) }
                            }
                            dev.dickey.herdroid.ui.links.LinkHost(pr, pagerRows, onAgent = { n -> if (!goTo(n)) openAgent(n) }) { if (terminalMode && c.connections.backend(pr.machineId)?.canAttach == true) {
                                Box(hop.swipe) { dev.dickey.herdroid.ui.terminal.TerminalRoute(
                                    pr, onBack = { back(pr) }, onAgentScreen = { liveFromNew = null; pushed = "agent:" + pr.encode() },
                                    focusComposer = hop.focusComposer && hop.current == pr, onEnded = {}, onNext = { n -> if (!goTo(n)) openAgent(n) },
                                    inPager = true, keepKeyboard = hop.keepKeyboard, onPaneSwipe = paneSwipe,
                                ) }
                            } else AgentRoute(pr, onBack = { back(pr) }, onSpace = { s -> underSpace = null; liveFromNew = null; pushed = "space:" + s.encode() }, onHop = { n -> if (!goTo(n)) openAgent(n) }, onChanges = { d -> underChanges = "agent:" + pr.encode(); pushed = "changes:" + pr.machineId + "|" + d }, onFiles = { d -> underChanges = "agent:" + pr.encode(); pushed = "files:" + pr.machineId + "|" + d }, onWorktrees = { d -> underChanges = "agent:" + pr.encode(); pushed = "worktrees:" + pr.machineId + "|" + d }, onTerminal = { pushed = "terminal:" + pr.encode() }, onEnded = {}, onPaneSwipe = paneSwipe) }
                        },
                    )
                }
            } ?: run { pushed = null }
            q.startsWith("machine:") -> KeptForm(formState, q) {
                MachineEditScreen(q.removePrefix("machine:").takeIf { it != "new" }, onBack = { formState.removeState(q); pushed = null }, onShowKey = { formRoute = q; pushed = "key" })
            }
            q.startsWith("space:") -> SpaceRef.decode(q.removePrefix("space:"))?.let { sr ->
                dev.dickey.herdroid.ui.spaces.SpaceRoute(
                    sr, onBack = { pushed = null }, onOpen = { r -> underSpace = q; openAgent(r) },
                    onNewSession = { launcherSpace = it.encode(); launcher = true },
                    onChanges = { d -> underChanges = q; pushed = "changes:" + sr.machineId + "|" + d },
                    onFiles = { d -> underChanges = q; pushed = "files:" + sr.machineId + "|" + d },
                    // Back from a tile returns to this map (it is restored as "under"), then to the space.
                    onOpenTabMap = { tabId -> underSpace = q; pushed = dev.dickey.herdroid.ui.tabmap.TabMapRef.encode(sr.machineId, sr.spaceId, tabId) },
                    onWorktrees = { d -> underChanges = q; pushed = "worktrees:" + sr.machineId + "|" + d },
                )
            } ?: run { pushed = null }
            q.startsWith("tabmap:") -> dev.dickey.herdroid.ui.tabmap.TabMapRef.decode(q)?.let { (mid, sid, tid) ->
                dev.dickey.herdroid.ui.tabmap.TabMapRoute(mid, sid, tid, onBack = { pushed = null }, onOpen = { r -> underSpace = q; openAgent(r) })
            } ?: run { pushed = null }
            q.startsWith("changes:") -> dev.dickey.herdroid.ui.changes.ChangesRoute(q.removePrefix("changes:").substringBefore('|'), q.substringAfter('|')) { pushed = underChanges; underChanges = null }
            q.startsWith("files:") -> dev.dickey.herdroid.ui.files.FilesRoute(q.removePrefix("files:").substringBefore('|'), q.substringAfter('|')) { pushed = underChanges; underChanges = null }
            q.startsWith("worktrees:") -> dev.dickey.herdroid.ui.worktrees.WorktreesRoute(q.removePrefix("worktrees:").substringBefore('|'), q.substringAfter('|')) { pushed = underChanges; underChanges = null }
            q == "diagnostics" -> dev.dickey.herdroid.ui.settings.DiagnosticsRoute { pushed = null }
            q == "key" -> KeyScreen { pushed = formRoute; formRoute = null }
        }
    }

    // The row the list marks as open when the two-pane layout shows it beside the list (wide only; narrow covers the list).
    val openAgentRef = p?.let { if (it.startsWith("agent:") || it.startsWith("terminal:")) it.substringAfter(':') else null }
    val openSpaceRef = p?.takeIf { it.startsWith("space:") }?.let { SpaceRef.decode(it.removePrefix("space:")) }

    // The tab's list, the bottom bar under it, and the dialogs the list opens. The left column of the wide layout, the whole window when narrow.
    val listTab: @Composable () -> Unit = {
    val machines by c.connections.machines.collectAsState()
    // Saved machines on a phone with Android 17: ask for LAN access once, so reconnecting after an update just works.
    val askLocalNetwork = rememberLocalNetworkAsker(androidx.compose.ui.platform.LocalContext.current)
    val hasRealMachine = machines.any { !it.demo }
    // Then, once, the notification permission, if alerts are on (the default).
    val askNotifications = rememberNotificationAsker(androidx.compose.ui.platform.LocalContext.current)
    val alertsOn by c.settings.alerts.collectAsState(initial = false)
    LaunchedEffect(hasRealMachine, alertsOn) {
        if (hasRealMachine) askLocalNetwork {
            scope.launch { if (alertsOn && !c.settings.notificationsAsked()) { c.settings.setNotificationsAsked(); askNotifications() } }
        }
    }
    val status by c.connections.status.collectAsState()
    val rows by c.connections.rows.collectAsState()
    val showAll by c.settings.showAll.collectAsState(initial = false)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }
    var fQuery by rememberSaveable { mutableStateOf("") }
    var fNeeds by rememberSaveable { mutableStateOf(false) }
    var fMachine by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = AgentFilter(fQuery, fNeeds, fMachine)
    var sQuery by rememberSaveable { mutableStateOf("") }
    val spacesFilter = AgentFilter(sQuery)
    val sortMode by c.settings.sortMode.collectAsState(initial = dev.dickey.herdroid.backend.SortMode.Priority)
    val layouts by c.connections.layouts.collectAsState()
    val board = remember(rows, layouts, machines, showAll) { dev.dickey.herdroid.ui.spaces.SpaceBoard.of(rows, layouts, machines, showAll) }
    val spacesBoard = remember(board, spacesFilter) { dev.dickey.herdroid.ui.spaces.SpacesFilter.apply(board.groups, board.view?.helpers.orEmpty(), spacesFilter) }
    val view = InboxView.of(filter.apply(rows), hasMachines = machines.isNotEmpty(), showFinished = showAll, mode = sortMode)
    // The last screen line of the quiet terminals (the few the list shows), refreshed while the Agents tab is up.
    val previews = remember { mutableStateMapOf<String, String>() }
    val quiet = (view as? InboxView.Items)?.other.orEmpty().filter { it.agent.live }.take(MAX_PREVIEWS).map { it.ref }
    LaunchedEffect(quiet, tab) {
        while (tab == Tab.Agents && quiet.isNotEmpty()) {
            for (ref in quiet) {
                val b = c.connections.backend(ref.machineId) ?: continue
                runCatching { b.readScreen(ref.agentId) }.onSuccess { previews[ref.encode()] = LastLine.of(it.text) }
            }
            delay(8_000)
        }
    }
    // Git branch and changes per project folder: one call per distinct folder of the rows on screen, every 30 s while the list is up.
    val git by c.git.infos.collectAsState()
    val gitDirs = if (tab == Tab.Spaces) board.groups.filter { it.id != null && it.dir.isNotBlank() }.map { it.machineId to it.dir }.distinct().take(MAX_GIT_FOLDERS)
    else ((view as? InboxView.Items)?.let { it.reporting + it.other }.orEmpty()).filter { it.agent.live && it.agent.cwd.isNotBlank() }
        .map { it.agent.machineId to it.agent.cwd }.distinct().take(MAX_GIT_FOLDERS)
    LaunchedEffect(gitDirs, tab) {
        while ((tab == Tab.Agents || tab == Tab.Spaces) && gitDirs.isNotEmpty()) {
            for ((m, d) in gitDirs) c.git.refresh(m, d, maxAgeMs = 25_000)
            delay(30_000)
        }
    }
    // Machine vitals (CPU, memory, disk): one short command per connected machine every 30 s, only while the Machines tab is up.
    val vitals by c.vitals.values.collectAsState()
    val connectedIds = machines.filter { status[it.id]?.state == LinkState.Connected }.map { it.id }
    LaunchedEffect(connectedIds, tab) {
        while (tab == Tab.Machines && connectedIds.isNotEmpty()) {
            for (id in connectedIds) launch { c.vitals.refresh(id) }
            delay(30_000)
        }
    }
    val helperFolds by c.settings.foldedHelpers.collectAsState(initial = emptySet())
    var foldedRaw by rememberSaveable { mutableStateOf("") }
    val folded = foldedRaw.split('\n').filter { it.isNotEmpty() }.toSet()
    var trust by remember { mutableStateOf<Machine?>(null) }
    var changed by remember { mutableStateOf<Machine?>(null) }
    // "Change server" sheet for a machine, and the "use the other one" hints for machines whose chosen server is silent.
    var serverFor by remember { mutableStateOf<Machine?>(null) }
    var serverScan by remember { mutableStateOf<dev.dickey.herdroid.ui.machines.ScanState>(dev.dickey.herdroid.ui.machines.ScanState.Scanning) }
    LaunchedEffect(serverFor?.id) {
        val m = serverFor ?: return@LaunchedEffect
        serverScan = dev.dickey.herdroid.ui.machines.ScanState.Scanning
        serverScan = try { c.connections.scanServers(m.id)?.let { dev.dickey.herdroid.ui.machines.ScanState.Done(it) } ?: dev.dickey.herdroid.ui.machines.ScanState.Failed("This machine cannot be scanned.", false) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { dev.dickey.herdroid.ui.machines.ScanState.Failed(e.message ?: "Could not reach the machine.", false) }
    }
    val suggest = remember { mutableStateMapOf<String, dev.dickey.herdroid.backend.BackendKind>() }
    val silentServers = machines.filter { m -> !m.demo && (m.server == dev.dickey.herdroid.backend.BackendKind.Core || m.server == dev.dickey.herdroid.backend.BackendKind.Tui) && status[m.id]?.state.let { it == LinkState.Reconnecting || it == LinkState.Failed } }.map { it.id to it.server }
    LaunchedEffect(silentServers, tab) {
        if (tab == Tab.Machines) for ((id, chosen) in silentServers) {
            val sc = runCatching { c.connections.scanServers(id) }.getOrNull() ?: continue
            val k = dev.dickey.herdroid.conn.ServerSwitch.suggestion(chosen, sc)
            if (k != null) suggest[id] = k else suggest.remove(id)
        }
    }
    suggest.keys.filter { id -> silentServers.none { it.first == id } }.forEach { suggest.remove(it) }
    serverFor?.let { m ->
        dev.dickey.herdroid.ui.machines.ServerSheet(m.name, m.server, serverScan, onPick = { k -> serverFor = null; scope.launch { c.machines.save(m.copy(server = k)) } }, onDismiss = { serverFor = null })
    }
    // Swipe a row left to end it: gone at once, an Undo bar for four seconds, then the end is sent.
    var finishedRefs by remember { mutableStateOf(emptySet<AgentRef>()) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val delayedEnd = remember {
        DelayedEnd(
            c.scope, hide = { c.connections.hideRow(it) }, restore = { c.connections.restoreRow(it) },
            perform = { r -> AgentActions({ c.connections.backend(r.machineId) }, r.agentId).end(finishedRefs.contains(r)) },
            onFailure = { _, why -> dev.dickey.herdroid.ui.agent.sayOnList(context, why) },
        )
    }

    // "Clear finished" on the Other terminals header: ask with the number, then remove those and no others, also when more finish while the question is open.
    var clearAsk by remember { mutableStateOf(emptyList<AgentRef>()) }
    // Long-press on a space card: ask before it goes. Only herdr-core machines have spaces to delete.
    var spaceAsk by remember { mutableStateOf<SpaceGroup?>(null) }
    fun clearFinishedRows(refs: List<AgentRef>) {
        c.scope.launch {
            val report = dev.dickey.herdroid.ui.agents.clearFinished(
                rows = { c.connections.rows.value },
                backendOf = { id -> if (status[id]?.state == LinkState.Connected) c.connections.backend(id) else null },
                refs = refs,
            )
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                scope.launch { snackbar.showSnackbar(report.message()) }
            }
        }
    }

    // Act from a list: answer without opening the agent, reply, and the peek sheet of a long-pressed row.
    val openFromTab: (AgentRef) -> Unit = { r -> underSpace = null; openAgent(r) }
    val acts = dev.dickey.herdroid.ui.agents.listActions(openFromTab)
    val approvals = c.approvals.all.collectAsState().value.withUnread(rows)

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                Tab.Spaces -> dev.dickey.herdroid.ui.spaces.SpacesContent(
                    groups = spacesBoard.groups, hasMachines = machines.isNotEmpty(), git = git,
                    onOpenSpace = { pushed = "space:" + it.encode() },
                    onOpenAgent = openFromTab,
                    onNewSpace = { launcherSpace = "new"; launcher = true },
                    onAddMachine = { tab = Tab.Machines; pushed = "machine:new" },
                    onDemo = { scope.launch { addDemo(c) } },
                    onRefresh = { scope.launch { c.connections.retryNow() } },
                    helpers = spacesBoard.helpers, approvals = approvals, actions = acts.answers, onMore = acts.onMore, helperFolds = helperFolds,
                    open = openSpaceRef,
                    filter = spacesFilter, canFilter = board.groups.isNotEmpty(), onFilter = { f -> sQuery = f.query },
                    onDeleteSpace = { g -> if (c.connections.layouts.value[g.machineId] != null) spaceAsk = g },
                )
                Tab.Agents -> AgentsContent(
                    view = view, needsYou = AgentSort.needsYou(rows), nowMs = now, previews = previews,
                    filter = filter, canFilter = rows.isNotEmpty(), machines = machines.map { MachineChip(it.id, it.name) },
                    sort = sortMode, onSort = { m -> scope.launch { c.settings.setSortMode(m) } },
                    git = git, folded = folded, helperFolds = helperFolds, onHelperFold = { k -> scope.launch { c.settings.toggleHelperFold(k) } }, onFold = { k -> foldedRaw = (if (k in folded) folded - k else folded + k).joinToString("\n") },
                    onFilter = { f -> fQuery = f.query; fNeeds = f.needsYouOnly; fMachine = f.machineId },
                    // The live terminal is the main view where the server can attach; the agent screen is the second view (and the fallback).
                    onOpen = openAgent,
                    onAddMachine = { tab = Tab.Machines; pushed = "machine:new" },
                    onDemo = { scope.launch { addDemo(c) } },
                    onNewSession = { launcherSpace = null; launcher = true },
                    onRefresh = { scope.launch { c.connections.retryNow() } },
                    marked = exited, markNonce = exitNonce,
                    onMore = acts.onMore,
                    onClearFinished = { clearAsk = it },
                    actions = acts.answers, approvals = approvals,
                    open = openAgentRef,
                    onSwipeEnd = { r ->
                        val finished = !r.agent.live
                        finishedRefs = if (finished) finishedRefs + r.ref else finishedRefs - r.ref
                        delayedEnd.start(r.ref)
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val res = snackbar.showSnackbar(
                                (if (finished) "Removed " else "Ended ") + Format.displayName(r.agent), actionLabel = "Undo",
                                duration = androidx.compose.material3.SnackbarDuration.Indefinite,
                                withDismissAction = false,
                            )
                            if (res == androidx.compose.material3.SnackbarResult.ActionPerformed) delayedEnd.undo(r.ref)
                        }
                        scope.launch { kotlinx.coroutines.delay(delayedEnd.delayMs); snackbar.currentSnackbarData?.dismiss() }
                    },
                )
                Tab.Machines -> MachinesContent(
                    machines, status,
                    onOpen = { m ->
                        when (status[m.id]?.state) {
                            LinkState.NeedsTrust -> trust = m
                            LinkState.KeyChanged -> changed = m
                            else -> if (!m.demo) pushed = "machine:" + m.id
                        }
                    },
                    onAdd = { pushed = "machine:new" },
                    onRefresh = { scope.launch { c.connections.retryNow(); connectedIds.forEach { id -> launch { c.vitals.refresh(id, maxAgeMs = 2_000) } } } },
                    vitals = vitals,
                    onChangeServer = { serverFor = it },
                    suggest = suggest, onUse = { m, k -> suggest.remove(m.id); scope.launch { c.machines.save(m.copy(server = k)) } },
                    onRetry = { m -> c.connections.reconnect(m.id) },
                    onCopyAuthorize = { scope.launch { val key = c.identity.publicKey(); (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Authorize command", dev.dickey.herdroid.ssh.Identity.authorizeCommand(key))) } },
                    onCopyText = { t -> (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Command", t)) },
                    onExitDemo = if (machines.any { it.demo }) ({ scope.launch { machines.filter { it.demo }.forEach { c.machines.remove(it.id) } } }) else null,
                )
                Tab.Settings -> SettingsRoute(onShowKey = { pushed = "key" }, onDiagnostics = { pushed = "diagnostics" }, onSubPage = { settingsSub = it })
            }
            if (tab == Tab.Agents || tab == Tab.Spaces) dev.dickey.herdroid.ui.agent.NextPill(c.next, onHop = openFromTab, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (tab == Tab.Agents) 76.dp else 12.dp))
            if (tab == Tab.Agents && view is InboxView.Items) NewSessionFab(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { launcherSpace = null; launcher = true }
            val fabUp by androidx.compose.animation.core.animateDpAsState(if (tab == Tab.Agents && view is InboxView.Items) 88.dp else 12.dp, label = "snackbarLift")
            androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = fabUp)) { d ->
                androidx.compose.material3.Snackbar(
                    modifier = Modifier.padding(horizontal = 16.dp), shape = RoundedCornerShape(16.dp),
                    containerColor = dev.dickey.herdroid.ui.theme.Raised, contentColor = dev.dickey.herdroid.ui.theme.TextPrimary,
                    actionContentColor = dev.dickey.herdroid.ui.theme.AccentText, dismissActionContentColor = dev.dickey.herdroid.ui.theme.TextSecondary,
                    action = d.visuals.actionLabel?.let { label -> { androidx.compose.material3.TextButton(onClick = { d.performAction() }) { Text(label, fontWeight = FontWeight.SemiBold) } } },
                ) { Text(d.visuals.message) }
            }
        }
        if (!(tab == Tab.Settings && settingsSub)) BottomBar(tab, needsYou = AgentSort.needsYou(rows)) { tab = it; exited = null }
    }

    if (clearAsk.isNotEmpty()) dev.dickey.herdroid.ui.agents.ClearFinishedDialog(clearAsk, onClear = ::clearFinishedRows, onDismiss = { clearAsk = emptyList() })
    spaceAsk?.let { g ->
        dev.dickey.herdroid.ui.spaces.DeleteSpaceAsk(g, { c.connections.awaitBackend(g.machineId, 10_000L) }, c.scope, { dev.dickey.herdroid.ui.agent.sayOnList(context, it) },
            { spaceAsk = null })
    }
    trust?.let { m ->
        TrustDialog(m.host, status[m.id]?.fingerprint.orEmpty(),
            onTrust = { val key = status[m.id]?.offeredHostKey.orEmpty(); trust = null; if (key.isNotBlank()) scope.launch { c.machines.trust(m.id, key) } },
            onCancel = { trust = null })
    }
    changed?.let { m ->
        KeyChangedDialog(m.host, status[m.id]?.fingerprint.orEmpty(),
            onForget = { changed = null; scope.launch { c.machines.save(m.copy(hostKey = null)) } },
            onCancel = { changed = null })
    }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (TwoPaneLayout.mode(maxWidth, tab == Tab.Agents || tab == Tab.Spaces, p)) {
            TwoPane(TwoPaneLayout.listWidth(maxWidth), left = listTab, right = { if (p != null) pushedScreen() else PickAgentPane() })
        } else if (TwoPaneLayout.covers(maxWidth, p)) {
            pushedScreen()
        } else {
            listTab()
        }
        launcherSheet()
    }
}

/** The round accent button that starts a session; sits over the list, 56 dp. */
@Composable
private fun NewSessionFab(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(56.dp).clip(CircleShape).background(Accent).clickable(onClick = onClick)
            .semantics { contentDescription = "New session"; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(HerdroidIcons.Plus, contentDescription = null, tint = OnAccent, modifier = Modifier.size(26.dp)) }
}

private suspend fun addDemo(c: AppContainer) {
    c.machines.save(Machine("demo-a", "Laptop", "demo", username = "demo", demo = true))
    c.machines.save(Machine("demo-b", "Server", "demo", username = "demo", demo = true))
}

@Composable
private fun BottomBar(current: Tab, needsYou: Int, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Background)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
        Row(Modifier.fillMaxWidth().height(60.dp)) {
            Tab.entries.forEach { t ->
                val on = t == current
                Column(
                    Modifier.weight(1f).fillMaxSize().clickable { onSelect(t) }.semantics { role = Role.Tab },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Icon(t.icon, contentDescription = null, tint = if (on) AccentText else TextMuted, modifier = Modifier.size(24.dp))
                    Text(t.label, color = if (on) AccentText else TextMuted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}
