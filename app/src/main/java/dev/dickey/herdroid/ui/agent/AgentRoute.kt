package dev.dickey.herdroid.ui.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
fun AgentRoute(ref: AgentRef, onBack: () -> Unit, onTerminal: () -> Unit = {}) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val rows by c.connections.rows.collectAsState()
    val status by c.connections.status.collectAsState()
    val row = rows.firstOrNull { it.ref == ref }
    val connected = status[ref.machineId]?.state == LinkState.Connected
    val actions = remember(ref) { AgentActions({ c.connections.backend(ref.machineId) }, ref.agentId) }
    MarkSeenWhileShown(ref)

    var screen by remember(ref) { mutableStateOf("") }
    var draft by remember(ref) { mutableStateOf("") }
    var loaded by remember(ref) { mutableStateOf(false) }
    var notice by remember(ref) { mutableStateOf<String?>(null) }
    var needsForce by remember(ref) { mutableStateOf(false) }
    var sending by remember(ref) { mutableStateOf(false) }
    val canTerminal = c.connections.backend(ref.machineId)?.canAttach == true
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val latestDraft by rememberUpdatedState(draft)

    LaunchedEffect(ref) { draft = c.drafts.load(ref); loaded = true }
    // Debounced: a few hundred ms of typing is lost at worst if the process dies mid-word.
    LaunchedEffect(draft, loaded) { if (loaded) { delay(300); c.drafts.save(ref, draft) } }
    DisposableEffect(ref) { onDispose { c.scope.launch { c.drafts.save(ref, latestDraft) } } }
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

    fun send(force: Boolean) {
        if (sending) return
        val sent = draft.trim()
        sendGuard(row?.agent?.state == AgentState.Blocked, force)?.let { notice = it.notice; needsForce = true; return }
        sending = true
        scope.launch {
            try {
                val r = actions.send(sent, force)
                notice = if (r.ok) null else r.notice
                needsForce = r.needsForce
                if (r.ok) {
                    // Keep what was typed while the send was in flight.
                    val keep = draftAfterSend(draft, sent)
                    draft = keep
                    if (keep.isEmpty()) c.drafts.clear(ref)
                    refresh()
                }
            } finally { sending = false }
        }
    }

    var stage by remember(ref) { mutableStateOf<SessionStage?>(null) }
    row?.let { SessionActionDialogs(it, stage, { s -> stage = s }, onEnded = onBack) }

    AgentContent(
        AgentUi(row, screen, connected, draft, if (sending) "Sending…" else notice, needsForce && !sending, now, sending, canTerminal = canTerminal),
        AgentCallbacks(
            onBack = onBack,
            onLiveTerminal = onTerminal,
            onDraft = { draft = it; if (notice != null) { notice = null; needsForce = false } },
            onSend = { send(false) },
            onSendAnyway = { send(true) },
            onDismissNotice = { notice = null; needsForce = false },
            onKey = { k -> act({ actions.keys(k) }) },
            onApprove = { act({ actions.approve() }) },
            onDeny = { act({ actions.deny() }) },
            onInterrupt = { act({ actions.interrupt() }) },
            onRename = { stage = SessionStage.Rename },
            onMarkUnread = { row?.agent?.let(Seen::unreadTarget)?.let { t -> act({ actions.setSeen(t) }) } },
            onEnd = { stage = SessionStage.End },
        ),
    )
}
