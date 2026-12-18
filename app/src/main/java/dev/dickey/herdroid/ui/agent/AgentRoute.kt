package dev.dickey.herdroid.ui.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.dickey.herdroid.backend.chat.ImageRef
import dev.dickey.herdroid.backend.chat.ImageRefs
import dev.dickey.herdroid.ui.agent.chat.ChatImageHost
import dev.dickey.herdroid.ui.agent.chat.ChatImageLoader
import dev.dickey.herdroid.ui.agent.chat.ImageViewer
import dev.dickey.herdroid.ui.agent.chat.LocalChatImages
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.ui.approval.approveShown
import dev.dickey.herdroid.ui.approval.choose
import dev.dickey.herdroid.ui.approval.denyShown
import dev.dickey.herdroid.ui.reply.ComposeSheet
import dev.dickey.herdroid.ui.reply.SendEcho
import dev.dickey.herdroid.ui.reply.rememberReplyBox
import dev.dickey.herdroid.ui.search.Hits
import dev.dickey.herdroid.ui.search.OutputFinder
import dev.dickey.herdroid.ui.search.SearchCallbacks
import dev.dickey.herdroid.backend.chat.ChatReport
import dev.dickey.herdroid.backend.chat.ChatSnapshot
import dev.dickey.herdroid.backend.chat.ChatStatus
import dev.dickey.herdroid.backend.chat.TranscriptSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lines of earlier output read above the screen, so scrolling up on the agent screen has something to show. */
const val SCREEN_HISTORY_LINES = 400

/** The live Agent screen: reads the agent and its screen from the connection, keeps the draft, runs the actions. */
@Composable
fun AgentRoute(ref: AgentRef, onBack: () -> Unit, onTerminal: () -> Unit = {}, onEnded: (String) -> Unit = {}, onHop: (AgentRef) -> Unit = {}, onSpace: (dev.dickey.herdroid.backend.SpaceRef) -> Unit = {}, onChanges: (String) -> Unit = {}, onFiles: (String) -> Unit = {}, onWorktrees: (String) -> Unit = {}, onPaneSwipe: ((Int) -> Unit)? = null) {
    val c = LocalContainer.current
    LeaveWhenSessionEnds(ref, onEnded)
    dev.dickey.herdroid.ui.components.HideKeyboardOnLeave()
    val scope = rememberCoroutineScope()
    val rows by c.connections.rows.collectAsState()
    val status by c.connections.status.collectAsState()
    val row = rows.firstOrNull { it.ref == ref }
    val connected = status[ref.machineId]?.state == LinkState.Connected
    val actions = remember(ref) { AgentActions({ c.connections.backend(ref.machineId) }, ref.agentId) }
    MarkSeenWhileShown(ref)

    var moving by remember(ref) { mutableStateOf(false) }
    var screen by remember(ref) { mutableStateOf("") }
    var notice by remember(ref) { mutableStateOf<String?>(null) }
    var needsForce by remember(ref) { mutableStateOf(false) }
    val canTerminal = c.connections.backend(ref.machineId)?.canAttach == true
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }

    // The conversation, read from the agent's transcript file over the same login. The screen above stays the floor: any trouble shows it.
    // Null until a setting has been read: not knowing the choice yet must not show the wrong view for a moment.
    val chatSetting by c.settings.chatView.collectAsState(initial = null)
    val chatEnabled = chatSetting != false
    // The choice is remembered per program (Claude, Pi, ...) in local settings, so it survives leaving the screen and restarting the app.
    val programKey = row?.agent?.programKind?.name ?: "other"
    val savedChoice by remember(programKey) { c.settings.chatChoice(programKey).map { programKey to it } }.collectAsState(initial = null)
    var showChat by rememberSaveable(ref) { mutableStateOf<Boolean?>(null) }
    val wantsChat = showChat ?: savedChoice?.takeIf { it.first == programKey }?.let { it.second ?: true }
    val chatShown = wantsChat != false
    val echo = remember(ref) { SendEcho() }
    val agentNow = row?.agent
    val chatKey = ChatKey(ref, agentNow?.programKind, agentNow?.cwd.orEmpty(), agentNow?.sessionId?.ifBlank { null }, agentNow?.createdMs)
    var chat by remember(ref) { mutableStateOf(c.lastChats[chatKey] ?: ChatSnapshot.LOADING) }
    // A read that is slow or keeps failing ends at the screen text.
    var waited by remember(ref) { mutableStateOf(false) }
    LaunchedEffect(ref) { delay(CHAT_WAIT_MS); waited = true }
    val source = remember(ref, agentNow?.programKind, agentNow?.cwd, agentNow?.sessionId, agentNow?.createdMs) {
        TranscriptSource(agentNow?.programKind, agentNow?.cwd.orEmpty(), agentNow?.sessionId?.ifBlank { null }, { cmd -> c.connections.backend(ref.machineId)?.readOutput(cmd) }, agentNow?.createdMs)
    }
    LaunchedEffect(source, connected, chatEnabled, agentNow?.state, agentNow?.turn) {
        if (agentNow == null) return@LaunchedEffect   // not listed (yet): nothing says where its conversation is
        if (chat.status == ChatStatus.Loading) c.lastChats[chatKey]?.let { chat = it }
        if (!chatEnabled || !connected) return@LaunchedEffect
        while (true) {
            val read = withContext(Dispatchers.Default) { source.poll() }
            c.lastChats.read(chatKey, read)
            if (read.status != ChatStatus.Loading) chat = read   // a read that failed once keeps what is shown
            echo.onChat(read.items.takeIf { read.status == ChatStatus.Ready }, agentNow?.state == AgentState.Working || agentNow?.state == AgentState.Blocked)
            ChatReport.last = chat.report
            delay(2_500)
        }
    }

    // The search of the screen text. It reads the whole history once; the reads below keep it up to date.
    var searching by remember(ref) { mutableStateOf(false) }
    var latest by remember(ref) { mutableStateOf<ScreenText?>(null) }
    val finder = remember(ref, searching) {
        if (searching) OutputFinder(c.searchWords[ref]) { n -> (c.connections.backend(ref.machineId) ?: throw LinkLost("Not connected")).readScreenStyled(ref.agentId, n) } else null
    }
    LaunchedEffect(finder) { finder?.run(SCREEN_HISTORY_LINES) { latest } }

    suspend fun refresh() {
        val b = c.connections.backend(ref.machineId) ?: return
        runCatching { b.readScreenStyled(ref.agentId, SCREEN_HISTORY_LINES) }.onSuccess { screen = it.text; latest = it }
    }
    // Re-read when the agent changes state or turn, and every few seconds while it is open and connected.
    LaunchedEffect(ref, connected, row?.agent?.state, row?.agent?.turn) {
        while (connected) { refresh(); delay(2_500) }
    }

    val approvals by c.approvals.all.collectAsState()
    val asks = approvals[ref]
    LaunchedEffect(ref, connected, row?.agent?.state == AgentState.Blocked) { if (connected && row?.agent?.state == AgentState.Blocked) c.approvals.watch(ref) }
    // The git strip: asked about the open agent's folder while the screen is in front — on opening and when the agent
    // changes state (this effect restarts on it), then about every 15 s. Never in the background, never offline.
    val git by c.git.infos.collectAsState()
    val folder = row?.agent?.cwd.orEmpty()
    val inFront by c.foreground.collectAsState()
    LaunchedEffect(ref, folder, connected, inFront, row?.agent?.state) {
        if (folder.isNotBlank() && connected && inFront) dev.dickey.herdroid.backend.pollGit(c.git, ref.machineId, folder) { connected && inFront }
    }
    fun clearNotice() { notice = null; needsForce = false }

    val quickKeys by c.settings.quickScreen.collectAsState(initial = QuickKeys.DEFAULT_SCREEN)

    fun act(block: suspend () -> ActionResult, after: (ActionResult) -> Unit = {}) {
        scope.launch {
            val r = block()
            notice = if (r.ok) null else r.notice
            needsForce = r.needsForce
            after(r)
            if (r.ok) refresh()
        }
    }

    // The reply box (draft, send, guard, dictation, attachments, slash commands) is shared with the compose sheet and the live terminal.
    val box = rememberReplyBox(ref, row?.agent, actions, echo, afterSend = { refresh() })
    val reply = box.reply
    var composing by rememberSaveable(ref) { mutableStateOf(false) }
    if (composing) ComposeSheet(row?.agent?.name ?: "Reply", reply, connected, onClose = { composing = false })

    var viewing by remember(ref) { mutableStateOf<ImageRef?>(null) }
    var stage by remember(ref) { mutableStateOf<SessionStage?>(null) }
    row?.let { SessionActionDialogs(it, stage, { s -> stage = s }, onEnded = onBack) }

    val imageHost = remember(ref) {
        ChatImageHost(
            ChatImageLoader { cmd -> c.connections.backend(ref.machineId)?.readOutput(cmd, ImageRefs.MAX_FILE_BYTES + 1, 30_000) },
            onOpen = { viewing = it },
        )
    }
    if (moving) dev.dickey.herdroid.ui.spaces.MoveToSpace(ref) { moving = false }
    viewing?.let { v -> CompositionLocalProvider(LocalChatImages provides imageHost) { ImageViewer(v, onDismiss = { viewing = null }) } }
    val chatItems = if (chatEnabled && chat.readable) chat.items else null
    val body = agentBody(chatSetting, wantsChat, chat, waited)
    // The chat shows a message on its way as a bubble; over the screen text the line says it.
    val sendingLine = if (reply.sending && body != AgentBody.Chat) "Sending…" else null
    CompositionLocalProvider(LocalChatImages provides imageHost) { AgentContent(
        AgentUi(
            row, screen, connected, reply.draft, sendingLine ?: box.notice ?: notice, (reply.needsForce || needsForce) && !reply.sending, now, reply.sending, canTerminal = canTerminal,
            chat = chatItems, showChat = chatShown, chatLoading = body == AgentBody.Loading, chatDegraded = chatEnabled && chat.degraded, slash = box.slash, pending = echo.pending.list,
            canMove = dev.dickey.herdroid.backend.Spaces.canMove(row, c.connections.backend(ref.machineId)?.keepsSpaces(ref.agentId) == true),
            search = finder?.ui, log = finder?.log, hits = finder?.hits ?: Hits(),
            approval = asks, canChanges = folder.isNotBlank(), git = git[dev.dickey.herdroid.backend.GitStatusCache.key(ref.machineId, folder)],
            latency = status[ref.machineId]?.latencyMs,
            quickKeys = quickKeys,
        ),
        AgentCallbacks(
            onBack = onBack,
            onPaneSwipe = onPaneSwipe,
            onLiveTerminal = onTerminal,
            onMove = { moving = true },
            onChanges = { onChanges(folder) },
            onFiles = if (folder.isNotBlank()) ({ onFiles(folder) }) else null,
            onWorktrees = if (folder.isNotBlank()) ({ onWorktrees(folder) }) else null,
            onSpace = { row?.space?.let { onSpace(dev.dickey.herdroid.backend.SpaceRef(ref.machineId, it.spaceId)) } },
            onToggleChat = { val next = !chatShown; showChat = next; scope.launch { c.settings.setChatChoice(programKey, next) } },
            reply = box.callbacks(connected, REPLY_TARGET, onExpand = { composing = true }, onDraft = ::clearNotice, onDismissNotice = ::clearNotice),
            onKey = { k -> act({ actions.keys(k) }) },
            onInsertText = { text -> reply.onDraft(QuickKeys.insertSnippet(reply.draft, text)) },
            onApprove = { act({ actions.approveShown(asks, row?.agent) }, after = { if (it.ok) c.next.after(ref) else scope.launch { c.approvals.refresh(ref) } }) },
            onDeny = { act({ actions.denyShown(asks, row?.agent) }, after = { if (it.ok) c.next.after(ref) else scope.launch { c.approvals.refresh(ref) } }) },
            onChoose = { o -> if (asks != null) act({ actions.choose(asks, o) }, after = { if (it.ok) c.next.after(ref) else scope.launch { c.approvals.refresh(ref) } }) },
            onInterrupt = { act({ actions.interrupt() }) },
            onRename = { stage = SessionStage.Rename },
            onMarkUnread = { row?.agent?.let(Seen::unreadTarget)?.let { t -> act({ actions.setSeen(t) }) } },
            onSetKeep = { v -> act({ actions.setKeep(v) }) },
            onEnd = { stage = SessionStage.End },
            onSearch = { searching = true },
            search = SearchCallbacks(onWords = { finder?.words = it; c.searchWords[ref] = it }, onPrevious = { finder?.previous() }, onNext = { finder?.next() }, onClose = { searching = false }),
        ),
        pill = { NextPill(c.next, onHop) },
    ) }
}
