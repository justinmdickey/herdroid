package dev.dickey.herdroid.ui.reply

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.data.DraftStore
import dev.dickey.herdroid.ui.agent.AgentActions
import dev.dickey.herdroid.ui.agent.draftAfterSend
import dev.dickey.herdroid.ui.agent.sendGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The reply to one agent: the draft text, whether a send is in flight and what the last send said. One of these serves both the
 * agent screen's reply box and the compose sheet, from the live terminal as well, so a draft started in one is there in the other.
 * [blocked] says whether the agent is waiting on a permission, which the send guard asks about. [afterSend] runs once a send worked.
 * [echo] shows the message in the chat while it is on its way.
 */
@Stable
class ReplyState(
    private val scope: CoroutineScope,
    private val ref: AgentRef,
    private val drafts: DraftStore,
    private val actions: AgentActions,
    private val blocked: () -> Boolean,
    private val afterSend: suspend () -> Unit = {},
    private val echo: SendEcho? = null,
) {
    var draft by mutableStateOf("")
        private set
    var sending by mutableStateOf(false)
        private set
    /** One line under the reply: an error, or the guard's question. */
    var notice by mutableStateOf<String?>(null)
        private set
    /** The guard refused: show "Send anyway" next to the notice. */
    var needsForce by mutableStateOf(false)
        private set
    /** False until the saved draft has been read, so a quick save cannot overwrite it with nothing. */
    var loaded by mutableStateOf(false)
        private set
    /** Set when a send went out and emptied the draft, so the sheet can close. */
    var sentCount by mutableStateOf(0)
        private set

    internal fun restore(saved: String) { if (!loaded) { draft = saved; loaded = true } }

    fun onDraft(text: String) {
        draft = text
        if (notice != null) { notice = null; needsForce = false }
    }

    fun dismissNotice() { notice = null; needsForce = false }

    /** The agent got its answer: the guard's question is over, and what you typed can simply be sent. */
    fun unblocked() { if (needsForce) dismissNotice() }

    /** The Stop button: the server's stop key (herdr-core `terminal.interrupt`: Esc when the program reports status, else Ctrl+C). Does not touch the draft. */
    fun stop() {
        scope.launch {
            val r = actions.interrupt()
            if (!r.ok) { notice = r.notice; needsForce = false }
        }
    }

    /** Sends the draft and Enter, through the guard. A second tap while one is in flight does nothing. */
    fun send(force: Boolean) {
        if (sending) return
        val sent = draft.trim()
        if (sent.isEmpty()) return
        sendGuard(blocked(), force)?.let { notice = it.notice; needsForce = true; return }
        sending = true
        val shown = echo?.start(sent, answer = force)
        scope.launch {
            var ok = false
            try {
                val r = actions.send(sent, force)
                ok = r.ok
                if (r.ok && shown != null) echo.sent(shown)
                notice = if (r.ok) null else r.notice
                needsForce = r.needsForce
                if (r.ok) {
                    // Keep what was typed while the send was in flight.
                    val keep = draftAfterSend(draft, sent)
                    draft = keep
                    if (keep.isEmpty()) drafts.clear(ref)
                    sentCount++
                    afterSend()
                }
            } finally { if (!ok && shown != null) echo.failed(shown); sending = false }
        }
    }
}

/** A [ReplyState] for [ref] whose draft is loaded from the store, saved a moment after each change and flushed on leaving. */
@Composable
fun rememberReplyState(ref: AgentRef, actions: AgentActions, blocked: () -> Boolean, afterSend: suspend () -> Unit = {}, echo: SendEcho? = null): ReplyState {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val latestBlocked = androidx.compose.runtime.rememberUpdatedState(blocked)
    val state = remember(ref) { ReplyState(scope, ref, c.drafts, actions, { latestBlocked.value() }, afterSend, echo) }
    LaunchedEffect(ref) { state.restore(c.drafts.load(ref)) }
    val waiting = blocked()
    LaunchedEffect(state, waiting) { if (!waiting) state.unblocked() }
    // Debounced: a few hundred ms of typing is lost at worst if the process dies mid-word.
    LaunchedEffect(state.draft, state.loaded) { if (state.loaded) { delay(300); c.drafts.save(ref, state.draft) } }
    DisposableEffect(ref) { onDispose { val d = state.draft; c.scope.launch { c.drafts.save(ref, d) } } }
    return state
}
