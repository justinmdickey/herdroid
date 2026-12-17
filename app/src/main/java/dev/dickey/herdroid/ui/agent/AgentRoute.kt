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
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.ui.approval.approveShown
import dev.dickey.herdroid.ui.approval.choose
import dev.dickey.herdroid.ui.approval.denyShown
import dev.dickey.herdroid.backend.chat.ChatReport
import dev.dickey.herdroid.backend.chat.ChatSnapshot
import dev.dickey.herdroid.backend.chat.ChatStatus
import dev.dickey.herdroid.backend.chat.TranscriptSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lines of earlier output read above the screen, so scrolling up on the agent screen has something to show. */
const val SCREEN_HISTORY_LINES = 400

/** The live Agent screen: reads the agent and its screen from the connection, keeps the draft, runs the actions. */
@Composable
fun AgentRoute(ref: AgentRef, onBack: () -> Unit, onTerminal: () -> Unit = {}, onEnded: (String) -> Unit = {}, onHop: (AgentRef) -> Unit = {}, onSpace: (dev.dickey.herdroid.backend.SpaceRef) -> Unit = {}) {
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
    val chatEnabled by c.settings.chatView.collectAsState(initial = true)
    // The choice is remembered per program (Claude, Pi, ...) in local settings, so it survives leaving the screen and restarting the app.
    val programKey = row?.agent?.programKind?.name ?: "other"
    val savedChoice by remember(programKey) { c.settings.chatChoice(programKey) }.collectAsState(initial = null)
    var showChat by rememberSaveable(ref) { mutableStateOf<Boolean?>(null) }
    val chatShown = showChat ?: savedChoice ?: true
    var chat by remember(ref) { mutableStateOf(ChatSnapshot.LOADING) }
    val agentNow = row?.agent
    val source = remember(ref, agentNow?.programKind, agentNow?.cwd, agentNow?.sessionId, agentNow?.createdMs) {
        TranscriptSource(agentNow?.programKind, agentNow?.cwd.orEmpty(), agentNow?.sessionId?.ifBlank { null }, { cmd -> c.connections.backend(ref.machineId)?.readOutput(cmd) }, agentNow?.createdMs)
    }
    LaunchedEffect(source, connected, chatEnabled, agentNow?.state, agentNow?.turn) {
        if (!chatEnabled || !connected) return@LaunchedEffect
        while (true) {
            chat = withContext(Dispatchers.Default) { source.poll() }
            ChatReport.last = chat.report
            delay(2_500)
        }
    }

    suspend fun refresh() {
        val b = c.connections.backend(ref.machineId) ?: return
        runCatching { b.readScreenStyled(ref.agentId, SCREEN_HISTORY_LINES) }.onSuccess { screen = it.text }
    }
    // Re-read when the agent changes state or turn, and every few seconds while it is open and connected.
    LaunchedEffect(ref, connected, row?.agent?.state, row?.agent?.turn) {
        while (connected) { refresh(); delay(2_500) }
    }

    val approvals by c.approvals.all.collectAsState()
    val asks = approvals[ref]
    LaunchedEffect(ref, connected, row?.agent?.state == AgentState.Blocked) { if (connected && row?.agent?.state == AgentState.Blocked) c.approvals.watch(ref) }

    fun act(block: suspend () -> ActionResult, after: (ActionResult) -> Unit = {}) {
        scope.launch {
            val r = block()
            notice = if (r.ok) null else r.notice
            needsForce = r.needsForce
            after(r)
            if (r.ok) refresh()
        }
    }

    // The reply (draft, send, guard) is shared with the compose sheet and the live terminal.
    val reply = rememberReplyState(ref, actions, { row?.agent?.state == AgentState.Blocked }, afterSend = { refresh() })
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
    CompositionLocalProvider(LocalChatImages provides imageHost) { AgentContent(
        AgentUi(
            row, screen, connected, reply.draft, if (reply.sending) "Sending…" else reply.notice ?: notice, (reply.needsForce || needsForce) && !reply.sending, now, reply.sending, canTerminal = canTerminal,
            chat = if (chatEnabled && chat.status == ChatStatus.Ready && (chat.items.isNotEmpty() || chat.newConversation)) chat.items else null, showChat = chatShown, chatDegraded = chatEnabled && chat.degraded,
            canMove = dev.dickey.herdroid.backend.Spaces.canMove(row, c.connections.backend(ref.machineId)?.keepsSpaces(ref.agentId) == true),
            approval = asks,
        ),
        AgentCallbacks(
            onBack = onBack,
            onLiveTerminal = onTerminal,
            onMove = { moving = true },
            onSpace = { row?.space?.let { onSpace(dev.dickey.herdroid.backend.SpaceRef(ref.machineId, it.spaceId)) } },
            onToggleChat = { val next = !chatShown; showChat = next; scope.launch { c.settings.setChatChoice(programKey, next) } },
            onDraft = { reply.onDraft(it); if (notice != null) { notice = null; needsForce = false } },
            onSend = { reply.send(false) },
            onSendAnyway = { reply.send(true) },
            onDismissNotice = { reply.dismissNotice(); notice = null; needsForce = false },
            onCompose = { composing = true },
            onKey = { k -> act({ actions.keys(k) }) },
            onApprove = { act({ actions.approveShown(asks, row?.agent) }, after = { if (it.ok) c.next.after(ref) else scope.launch { c.approvals.refresh(ref) } }) },
            onDeny = { act({ actions.denyShown(asks, row?.agent) }, after = { if (it.ok) c.next.after(ref) else scope.launch { c.approvals.refresh(ref) } }) },
            onChoose = { o -> if (asks != null) act({ actions.choose(asks, o) }, after = { if (it.ok) c.next.after(ref) else scope.launch { c.approvals.refresh(ref) } }) },
            onInterrupt = { act({ actions.interrupt() }) },
            onRename = { stage = SessionStage.Rename },
            onMarkUnread = { row?.agent?.let(Seen::unreadTarget)?.let { t -> act({ actions.setSeen(t) }) } },
            onEnd = { stage = SessionStage.End },
        ),
        pill = { NextPill(c.next, onHop) },
    ) }
}
