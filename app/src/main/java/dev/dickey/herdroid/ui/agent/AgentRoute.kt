package dev.dickey.herdroid.ui.agent

import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lines of earlier output read above the screen, so scrolling up on the agent screen has something to show. */
const val SCREEN_HISTORY_LINES = 400

/** The live Agent screen: reads the agent and its screen from the connection, keeps the draft, runs the actions. */
@Composable
fun AgentRoute(ref: AgentRef, onBack: () -> Unit, onTerminal: () -> Unit = {}, onEnded: (String) -> Unit = {}, onHop: (AgentRef) -> Unit = {}) {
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

    var screen by remember(ref) { mutableStateOf("") }
    var notice by remember(ref) { mutableStateOf<String?>(null) }
    var needsForce by remember(ref) { mutableStateOf(false) }
    val canTerminal = c.connections.backend(ref.machineId)?.canAttach == true
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }

    suspend fun refresh() {
        val b = c.connections.backend(ref.machineId) ?: return
        runCatching { b.readScreenStyled(ref.agentId, SCREEN_HISTORY_LINES) }.onSuccess { screen = it.text }
    }
    // Re-read when the agent changes state or turn, and every few seconds while it is open and connected.
    LaunchedEffect(ref, connected, row?.agent?.state, row?.agent?.turn) {
        while (connected) { refresh(); delay(2_500) }
    }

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
    val reply = rememberReplyState(ref, actions, { row?.agent?.state == AgentState.Blocked }, afterSend = { refresh(); c.next.after(ref) })
    var composing by rememberSaveable(ref) { mutableStateOf(false) }
    if (composing) ComposeSheet(row?.agent?.name ?: "Reply", reply, connected, onClose = { composing = false })

    var stage by remember(ref) { mutableStateOf<SessionStage?>(null) }
    row?.let { SessionActionDialogs(it, stage, { s -> stage = s }, onEnded = onBack) }

    AgentContent(
        AgentUi(
            row, screen, connected, reply.draft, if (reply.sending) "Sending…" else reply.notice ?: notice, (reply.needsForce || needsForce) && !reply.sending, now, reply.sending, canTerminal = canTerminal,
        ),
        AgentCallbacks(
            onBack = onBack,
            onLiveTerminal = onTerminal,
            onDraft = { reply.onDraft(it); if (notice != null) { notice = null; needsForce = false } },
            onSend = { reply.send(false) },
            onSendAnyway = { reply.send(true) },
            onDismissNotice = { reply.dismissNotice(); notice = null; needsForce = false },
            onCompose = { composing = true },
            onKey = { k -> act({ actions.keys(k) }) },
            onApprove = { act({ actions.approve() }, after = { if (it.ok) c.next.after(ref) }) },
            onDeny = { act({ actions.deny() }, after = { if (it.ok) c.next.after(ref) }) },
            onInterrupt = { act({ actions.interrupt() }) },
            onRename = { stage = SessionStage.Rename },
            onMarkUnread = { row?.agent?.let(Seen::unreadTarget)?.let { t -> act({ actions.setSeen(t) }) } },
            onEnd = { stage = SessionStage.End },
        ),
        pill = { NextPill(c.next, onHop, onAllClear = onBack) },
    )
}
