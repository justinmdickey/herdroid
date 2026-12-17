package dev.dickey.herdroid.ui.agents

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.dickey.herdroid.AppContainer
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.ui.agent.AgentActions
import dev.dickey.herdroid.ui.agent.ListReplySheet
import dev.dickey.herdroid.ui.agent.PeekSheet
import dev.dickey.herdroid.ui.agent.SessionActionDialogs
import dev.dickey.herdroid.ui.agent.SessionStage
import dev.dickey.herdroid.ui.agent.sayOnList
import dev.dickey.herdroid.ui.approval.approveShown
import dev.dickey.herdroid.ui.approval.denyShown
import dev.dickey.herdroid.ui.spaces.MoveToSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What every list of agents (Agents, Spaces, one space) can do to a row: answer it, and a long-press for its peek sheet. */
class ListActions(val answers: RowActions, val onMore: (AgentRow) -> Unit)

/**
 * [ListActions] wired to the app, with the sheets they open: the reply sheet, the peek sheet (pulled all the way up it opens the agent,
 * [onOpen]), and from the peek its rename and end dialogs and Move to space. One per screen that shows a list.
 */
@Composable
fun listActions(onOpen: (AgentRef) -> Unit): ListActions {
    val c = LocalContainer.current
    val context = LocalContext.current
    val rows by c.connections.rows.collectAsState()
    var replyFor by remember { mutableStateOf<AgentRef?>(null) }
    var moveFor by remember { mutableStateOf<AgentRef?>(null) }
    // The session whose peek sheet is up, and which of its dialogs (rename, end) is over it.
    var peekFor by remember { mutableStateOf<AgentRef?>(null) }
    var stage by remember { mutableStateOf<SessionStage?>(null) }
    fun closePeek() { peekFor = null; stage = null }

    rows.firstOrNull { it.ref == peekFor }?.let { r -> SessionActionDialogs(r, stage, { stage = it; if (it == null) peekFor = null }, onEnded = ::closePeek) }
    replyFor?.let { r -> ListReplySheet(r, onSent = {}, onClose = { replyFor = null }) }
    moveFor?.let { r -> MoveToSpace(r) { moveFor = null } }
    peekFor?.let { r ->
        PeekSheet(
            r, onOpen = { closePeek(); onOpen(r) }, onReply = { closePeek(); replyFor = r }, onStage = { stage = it },
            onMove = { closePeek(); moveFor = r }, onClose = ::closePeek,
        )
    }
    return remember(c) {
        ListActions(
            RowActions(onApprove = { answer(c, context, it, true) }, onDeny = { answer(c, context, it, false) }, onReply = { replyFor = it.ref }),
            onMore = { peekFor = it.ref; stage = null },
        )
    }
}

/** Runs in the app's scope: leaving the list right after the tap must not stop the answer half way. */
private fun answer(c: AppContainer, context: android.content.Context, row: AgentRow, yes: Boolean) {
    val asks = c.approvals.all.value[row.ref]   // what the card showed when it was tapped
    c.scope.launch {
        val actions = AgentActions({ c.connections.backend(row.ref.machineId) }, row.ref.agentId)
        val res = if (yes) actions.approveShown(asks, row.agent) else actions.denyShown(asks, row.agent)
        if (res.ok) withContext(Dispatchers.Main) { c.next.after(row.ref) }
        else { sayOnList(context, res.notice ?: "Failed"); c.approvals.refresh(row.ref) }
    }
}
