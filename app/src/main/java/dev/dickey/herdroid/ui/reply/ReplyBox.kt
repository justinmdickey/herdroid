package dev.dickey.herdroid.ui.reply

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.attach.Attachment
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.SlashCommand
import dev.dickey.herdroid.backend.SlashCommands
import dev.dickey.herdroid.ui.agent.AgentActions
import dev.dickey.herdroid.voice.MicButton
import dev.dickey.herdroid.voice.VoiceInput
import dev.dickey.herdroid.voice.insertDictation
import dev.dickey.herdroid.voice.rememberVoiceInput

/** Everything behind the reply box of one agent: the draft and its guarded send, dictation, attachments and the slash commands that match. */
class ReplyBox(val reply: ReplyState, private val voice: VoiceInput, private val attach: Attach, val slash: List<SlashCommand>) {
    /** One line above the field: what the send said, else what dictation or an upload said. */
    val notice: String? get() = reply.notice ?: voice.error ?: attach.ui.error

    private fun dismissNotice() { reply.dismissNotice(); voice.dismissError(); attach.dismissError() }

    /** The [Composer]'s callbacks. [connected] turns the paperclip and the microphone on; [target] is their touch size. The rest is what only one screen has. */
    fun callbacks(
        connected: Boolean,
        target: Dp = 44.dp,
        onToggleKeys: () -> Unit = {},
        onToggleTyping: () -> Unit = {},
        onHop: (AgentRef) -> Unit = {},
        onFocusChange: (Boolean) -> Unit = {},
        onExpand: (() -> Unit)? = null,
        onDismissNotice: () -> Unit = {},
        onDraft: () -> Unit = {},
    ) = ComposerCallbacks(
        onDraft = { reply.onDraft(it); onDraft() },
        onSend = { reply.send(false) },
        onSendAnyway = { reply.send(true) },
        onStop = reply::stop,
        onDismissNotice = { dismissNotice(); onDismissNotice() },
        onToggleKeys = onToggleKeys, onToggleTyping = onToggleTyping, onHop = onHop, onFocusChange = onFocusChange,
        onPickSlash = { reply.onDraft(SlashCommands.insert(it)) },
        micSlot = { MicButton(voice.ui, connected, voice.onHoldStart, voice.onHoldEnd, target, voice.onTap) },
        attachSlot = { AttachButton(attach.ui, connected, target, attach.onTap) },
        onExpand = onExpand,
    )
}

/** The [ReplyBox] of [ref], the same for the chat and the live terminal: one draft per agent, one send path and its guard. */
@Composable
fun rememberReplyBox(ref: AgentRef, agent: Agent?, actions: AgentActions, echo: SendEcho? = null, afterSend: suspend () -> Unit = {}): ReplyBox {
    val c = LocalContainer.current
    val reply = rememberReplyState(ref, actions, { agent?.state == AgentState.Blocked }, afterSend, echo)
    // The slash picker: only for programs that take slash commands, and only while "/word" is being typed.
    val program = agent?.programKind
    val cwd = agent?.cwd.orEmpty()
    val query = if (SlashCommands.supports(program)) SlashCommands.query(reply.draft) else null
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(query != null, ref, program, cwd) { if (query != null && c.slash.load(ref.machineId, program, cwd)) tick++ }
    val slash = remember(query, tick, program, cwd) { query?.let { SlashCommands.filter(c.slash.now(ref.machineId, program, cwd), it) }.orEmpty() }
    val voice = rememberVoiceInput(onSend = { reply.send(false) }) { t -> reply.onDraft(insertDictation(reply.draft, t)) }
    val attach = rememberAttach(ref.machineId) { path -> reply.onDraft(Attachment.insertPath(reply.draft, path)) }
    return ReplyBox(reply, voice, attach, slash)
}
