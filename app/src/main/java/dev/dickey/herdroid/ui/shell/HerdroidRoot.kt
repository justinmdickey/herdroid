package dev.dickey.herdroid.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.ui.agents.LastLine
import androidx.compose.runtime.mutableStateMapOf
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.ui.agent.AgentRoute
import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.InferredStatus
import dev.dickey.herdroid.backend.ScreenInference
import dev.dickey.herdroid.ui.agent.AgentActions
import dev.dickey.herdroid.ui.agent.DelayedEnd
import dev.dickey.herdroid.ui.agents.AgentFilter
import dev.dickey.herdroid.ui.agents.MachineChip
import dev.dickey.herdroid.ui.agent.SessionActionDialogs
import dev.dickey.herdroid.ui.agent.SessionStage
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
private const val MAX_READINGS = 16

private enum class Tab(val label: String, val icon: ImageVector) {
    Agents("Agents", HerdroidIcons.Agents), Machines("Machines", HerdroidIcons.Machines), Settings("Settings", HerdroidIcons.Settings)
}

/** Flat navigation: three tabs, and pushed screens (an agent, a machine form, the SSH key) over them. */
@Composable
fun HerdroidRoot(container: AppContainer, deepLink: AgentRef?, onDeepLinkHandled: () -> Unit) {
    CompositionLocalProvider(LocalContainer provides container) {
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
    // Back in the app (after installing a key on a machine, say): try the machines that refused the sign-in once more.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { c.connections.retryAuthFailed() } }
    var tab by rememberSaveable { mutableStateOf(Tab.Agents) }
    // Pushed screen, saved as text: "agent:<ref>", "machine:<id>", "machine:new", "key". Null = a tab.
    var pushed by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(deepLink) { if (deepLink != null) { tab = Tab.Agents; pushed = "agent:" + deepLink.encode(); onDeepLinkHandled() } }
    // The terminal opened by "New session": Back from it returns to the list.
    var liveFromNew by rememberSaveable { mutableStateOf<String?>(null) }
    // The terminal we hopped to with the keyboard up: its composer takes focus so the keyboard stays.
    var hopFocus by rememberSaveable { mutableStateOf<String?>(null) }
    // The machine form that opened the key screen, so Back returns to it with its typed fields instead of a blank form.
    var formRoute by rememberSaveable { mutableStateOf<String?>(null) }
    val formState = rememberSaveableStateHolder()
    BackHandler(enabled = pushed != null) {
        val cur = pushed
        if (cur == "key") { pushed = formRoute; formRoute = null }
        else { if (cur != null) formState.removeState(cur); pushed = null }
    }

    // The session on screen ended: back to the list, saying so.
    val endedToList = { m: String -> pushed = null; liveFromNew = null; dev.dickey.herdroid.ui.agent.sayOnList(context, m) }
    val p = pushed
    if (p != null) {
        when {
            p.startsWith("agent:") -> AgentRef.decode(p.removePrefix("agent:"))?.let { r -> AgentRoute(r, onBack = { pushed = null }, onTerminal = { pushed = "terminal:" + r.encode() }, onEnded = { m -> endedToList(m) }) } ?: run { pushed = null }
            p == "new" -> NewSessionRoute(
                initialMachineId = null, onBack = { pushed = null },
                onStarted = { r -> liveFromNew = r.encode(); pushed = "terminal:" + r.encode() },
            )
            p.startsWith("terminal:") -> AgentRef.decode(p.removePrefix("terminal:"))?.let { r ->
                // A session just started from the New session screen goes back to the list, not to an agent screen it never visited.
                val back = { if (liveFromNew == r.encode()) { liveFromNew = null; pushed = null } else pushed = "agent:" + r.encode() }
                BackHandler { back() }
                androidx.compose.runtime.key(r.encode()) {
                    dev.dickey.herdroid.ui.terminal.TerminalRoute(r, onBack = { back() }, onAgentScreen = { liveFromNew = null; pushed = "agent:" + r.encode() }, onHop = { h, kb -> liveFromNew = null; hopFocus = if (kb) h.encode() else null; pushed = "terminal:" + h.encode() }, focusComposer = hopFocus == r.encode(), onEnded = { m -> endedToList(m) })
                }
            } ?: run { pushed = null }
            p.startsWith("machine:") -> KeptForm(formState, p) {
                MachineEditScreen(p.removePrefix("machine:").takeIf { it != "new" }, onBack = { formState.removeState(p); pushed = null }, onShowKey = { formRoute = p; pushed = "key" })
            }
            p == "key" -> KeyScreen { pushed = formRoute; formRoute = null }
        }
        return
    }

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
    val sortMode by c.settings.sortMode.collectAsState(initial = dev.dickey.herdroid.backend.SortMode.Priority)
    // Terminals that report no status: what their screen shows (an agent CLI's footer or prompt), read while the list is up.
    val readings = remember { mutableStateMapOf<AgentRef, Pair<AgentProgram, ScreenInference.Inferred>>() }
    val silent = rows.filter { InferredStatus.wantsScreen(it) }.map { it.agent }.take(MAX_READINGS)
    LaunchedEffect(silent.map { it.ref }, tab) {
        while (tab == Tab.Agents && silent.isNotEmpty()) {
            for (a in silent) {
                val b = c.connections.backend(a.machineId) ?: continue
                runCatching { b.readScreen(a.id) }.onSuccess { sc ->
                    val x = InferredStatus.read(a, sc.text)
                    if (x != null) readings[a.ref] = x else readings.remove(a.ref)
                }
            }
            delay(6_000)
        }
    }
    val shownRows = InferredStatus.overlay(rows, readings)
    val view = InboxView.of(filter.apply(shownRows), hasMachines = machines.isNotEmpty(), showFinished = showAll, mode = sortMode)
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
    var trust by remember { mutableStateOf<Machine?>(null) }
    // Long-press on a list row: the session it was on, and which of its dialogs is up.
    var menuFor by remember { mutableStateOf<String?>(null) }
    var stage by remember { mutableStateOf<SessionStage?>(null) }
    rows.firstOrNull { it.ref.encode() == menuFor }?.let { r -> SessionActionDialogs(r, stage, { stage = it; if (it == null) menuFor = null }, onEnded = { stage = null; menuFor = null }) }
    var changed by remember { mutableStateOf<Machine?>(null) }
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

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                Tab.Agents -> AgentsContent(
                    view = view, needsYou = AgentSort.needsYou(shownRows), nowMs = now, previews = previews,
                    filter = filter, canFilter = rows.isNotEmpty(), machines = machines.map { MachineChip(it.id, it.name) },
                    sort = sortMode, onSort = { m -> scope.launch { c.settings.setSortMode(m) } },
                    onFilter = { f -> fQuery = f.query; fNeeds = f.needsYouOnly; fMachine = f.machineId },
                    // The live terminal is the main view where the server can attach; the agent screen is the second view (and the fallback).
                    onOpen = { r ->
                        if (c.connections.backend(r.machineId)?.canAttach == true) { liveFromNew = r.encode(); pushed = "terminal:" + r.encode() }
                        else pushed = "agent:" + r.encode()
                    },
                    onAddMachine = { tab = Tab.Machines; pushed = "machine:new" },
                    onDemo = { scope.launch { addDemo(c) } },
                    onNewSession = { pushed = "new" },
                    onMore = { menuFor = it.ref.encode(); stage = SessionStage.Menu },
                    onSwipeEnd = { r ->
                        val finished = !r.agent.live
                        finishedRefs = if (finished) finishedRefs + r.ref else finishedRefs - r.ref
                        delayedEnd.start(r.ref)
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val res = snackbar.showSnackbar(
                                (if (finished) "Removed " else "Ended ") + r.agent.name, actionLabel = "Undo",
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
                    onRetry = { m -> c.connections.reconnect(m.id) },
                    onCopyAuthorize = { scope.launch { val key = c.identity.publicKey(); (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Authorize command", dev.dickey.herdroid.ssh.Identity.authorizeCommand(key))) } },
                    onCopyText = { t -> (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Command", t)) },
                    onExitDemo = if (machines.any { it.demo }) ({ scope.launch { machines.filter { it.demo }.forEach { c.machines.remove(it.id) } } }) else null,
                )
                Tab.Settings -> SettingsRoute(onShowKey = { pushed = "key" })
            }
            if (tab == Tab.Agents && view is InboxView.Items) NewSessionFab(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { pushed = "new" }
            androidx.compose.material3.SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (tab == Tab.Agents && view is InboxView.Items) 88.dp else 8.dp))
        }
        BottomBar(tab, needsYou = AgentSort.needsYou(shownRows)) { tab = it }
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
