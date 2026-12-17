package dev.dickey.herdroid.ui.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.ui.reply.ComposeSheetContent
import dev.dickey.herdroid.ui.reply.clipboardText
import dev.dickey.herdroid.ui.reply.rememberReplyState

/**
 * The compose sheet over the list: Reply on a question card. The agent is blocked on the very question being answered, so the
 * send goes with force (the guard exists to stop typing into a permission prompt by accident). Shares its draft with the agent screen.
 */
@Composable
fun ListReplySheet(ref: AgentRef, onSent: () -> Unit, onClose: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val rows by c.connections.rows.collectAsState()
    val status by c.connections.status.collectAsState()
    val row = rows.firstOrNull { it.ref == ref }
    val actions = remember(ref) { AgentActions({ c.connections.backend(ref.machineId) }, ref.agentId) }
    val reply = rememberReplyState(ref, actions, { false }, afterSend = { onSent() })
    ComposeSheetContent(
        row?.agent?.let { dev.dickey.herdroid.ui.Format.displayName(it) } ?: "Reply", reply.draft, status[ref.machineId]?.state == LinkState.Connected, reply.sending, reply.notice, reply.needsForce,
        onDraft = reply::onDraft, onPaste = { clipboardText(context) }, onSend = { reply.send(true) }, onSendAnyway = { reply.send(true) },
        onDismissNotice = reply::dismissNotice, onClose = onClose,
    )
    val sent = reply.sentCount
    val first = remember { sent }
    LaunchedEffect(sent) { if (sent != first) onClose() }
}
