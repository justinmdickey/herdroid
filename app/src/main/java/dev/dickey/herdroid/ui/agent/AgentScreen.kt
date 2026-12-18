package dev.dickey.herdroid.ui.agent

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.search.Hits
import dev.dickey.herdroid.ui.search.OutputLog
import dev.dickey.herdroid.ui.search.SearchBar
import dev.dickey.herdroid.ui.search.SearchCallbacks
import dev.dickey.herdroid.ui.search.SearchUi
import dev.dickey.herdroid.ui.text.FittedScreen
import dev.dickey.herdroid.ui.text.SearchedScreen
import dev.dickey.herdroid.ui.components.FolderDialog
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.paneSwipe
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.reply.Composer
import dev.dickey.herdroid.ui.reply.ComposerAction
import dev.dickey.herdroid.ui.reply.ComposerCallbacks
import dev.dickey.herdroid.ui.reply.ComposerUi
import dev.dickey.herdroid.ui.reply.composerAction
import dev.dickey.herdroid.ui.components.SolidButton
import dev.dickey.herdroid.ui.components.asksPermission
import dev.dickey.herdroid.ui.components.StatePill
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

/** The Terminal button on the Agent screen; it also needs a server that can attach ([AgentUi.canTerminal]). */
const val SHOW_LIVE_TERMINAL = true

/** Touch size of the buttons in the reply box on this screen. */
val REPLY_TARGET = 48.dp

data class AgentUi(
    val row: AgentRow?,
    val screen: String,
    val connected: Boolean,
    val draft: String,
    /** A one-line message under the header: an error, or the guard's question. */
    val notice: String? = null,
    /** The guard refused: show "Send anyway" next to the notice. */
    val needsForce: Boolean = false,
    val nowMs: Long = 0,
    /** A send is in flight: Send is off until it answers, so a slow answer cannot become a second prompt. */
    val sending: Boolean = false,
    /** The connection's backend can open a live terminal. */
    val canTerminal: Boolean = false,
    /** The conversation read from the agent's transcript; null when there is none to show (the screen text shows instead). */
    val chat: List<dev.dickey.herdroid.backend.chat.ChatItem>? = null,
    /** Chat or screen text, when both are available. */
    val showChat: Boolean = true,
    /** A transcript was found but its format was not understood: say so once, show the screen. */
    val chatDegraded: Boolean = false,
    /** The chat is still being read (or the choice between chat and screen is): neither shows yet. */
    val chatLoading: Boolean = false,
    val zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    /** The slash commands matching what is typed; empty = no picker. */
    val slash: List<dev.dickey.herdroid.backend.SlashCommand> = emptyList(),
    /** Messages sent from here that the transcript does not have yet. */
    val pending: List<dev.dickey.herdroid.backend.chat.PendingSend> = emptyList(),
    /** "Move to space" is offered ([dev.dickey.herdroid.backend.Spaces.canMove]). */
    val canMove: Boolean = false,
    /** What the open prompt asks for; null = not read yet, or there is none. */
    val approval: dev.dickey.herdroid.backend.approval.Approval? = null,
    /** The agent has a folder, so its changes can be looked at; [git] is what is known of it so far. */
    val canChanges: Boolean = false,
    val git: dev.dickey.herdroid.backend.GitInfo? = null,
    /** The round trip to the machine in ms; the git strip shows it only while [connected]. */
    val latency: Long? = null,
    /** The open search of the screen text; null = none. */
    val search: SearchUi? = null,
    /** What is searched, and what was found in it. */
    val log: OutputLog? = null,
    val hits: Hits = Hits(),
    /** The quick keys behind "Keys" (Settings > Quick keys); the default unless the person changed them. */
    val quickKeys: List<QuickKey> = QuickKeys.DEFAULT_SCREEN,
)

class AgentCallbacks(
    val onBack: () -> Unit = {},
    val onKey: (String) -> Unit = {},
    val onApprove: () -> Unit = {},
    val onDeny: () -> Unit = {},
    /** One of the prompt's own answers. */
    val onChoose: (dev.dickey.herdroid.backend.approval.Choice) -> Unit = {},
    val onInterrupt: () -> Unit = {},
    val onRename: () -> Unit = {},
    val onMarkUnread: () -> Unit = {},
    /** Changes "Keep after restart" ([Agent.keep]). The entry shows only for a core terminal that is still live. */
    val onSetKeep: ((Boolean) -> Unit)? = null,
    val onEnd: () -> Unit = {},
    val onLiveTerminal: () -> Unit = {},
    /** Open the agent's space. */
    val onSpace: () -> Unit = {},
    val onMove: () -> Unit = {},
    val onChanges: () -> Unit = {},
    /** Opens the files of the agent's folder. Null hides it. */
    val onFiles: (() -> Unit)? = null,
    /** Opens the worktrees of the agent's folder. Null hides it. */
    val onWorktrees: (() -> Unit)? = null,
    /** Switch between the chat and the screen text. */
    val onToggleChat: () -> Unit = {},
    /** The reply box: typing, sending, Stop, attach, dictate, slash commands, the full-height editor. */
    val reply: ComposerCallbacks = ComposerCallbacks(),
    /** Opens the search of the screen text. Null hides it. */
    val onSearch: (() -> Unit)? = null,
    val search: SearchCallbacks = SearchCallbacks(),
    /** A snippet quick key tapped: it goes into the reply box, it is never sent by itself. */
    val onInsertText: (String) -> Unit = {},
    /** A horizontal swipe on the header: -1 the pane before, +1 the next in the same tab. Null (no tab) disables it. */
    val onPaneSwipe: ((Int) -> Unit)? = null,
)

/** A small grey spinner, and only once it takes a moment: most chats are there before that. */
@Composable
private fun ChatLoading(modifier: Modifier) {
    var slow by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(400); slow = true }
    Box(modifier.semantics { contentDescription = "Loading chat" }, contentAlignment = Alignment.Center) {
        if (slow) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = TextMuted, strokeWidth = 2.dp)
    }
}

@Composable
fun AgentContent(ui: AgentUi, cb: AgentCallbacks, pill: @Composable () -> Unit = {}) {
    val row = ui.row
    val chatOn = ui.chatLoading || ui.chat != null && ui.showChat
    val working = row?.agent?.state == AgentState.Working
    Column(Modifier.fillMaxSize()) {
        var menu by remember { mutableStateOf(false) }
        var folderOpen by remember { mutableStateOf(false) }
        val cwd = row?.agent?.cwd.orEmpty()
        if (ui.search != null) {
            SearchBar(ui.search, cb.search)
            SearchedScreen(ui.log, ui.hits, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
            if (!ui.connected) dev.dickey.herdroid.ui.components.OfflineStrip()
            row?.agent?.let { dev.dickey.herdroid.ui.approval.openApproval(it, ui.approval) }?.let { dev.dickey.herdroid.ui.approval.ApprovalCard(it, ui.connected, cb.onApprove, cb.onDeny, cb.onChoose, maxLines = 3) }
            return@Column
        }
        if (folderOpen && cwd.isNotBlank()) FolderDialog(cwd.trim(), { folderOpen = false })
        ScreenHeader(row?.agent?.let { Format.displayName(it) } ?: "Agent", Format.headerSub(row?.machineName, cwd), onBack = cb.onBack, leading = row?.let { r -> { AgentLogo(r.agent, size = 36.dp) } }, onSubtitleClick = cwd.takeIf { it.isNotBlank() }?.let { { folderOpen = true } }, swipe = cb.onPaneSwipe?.let { d -> Modifier.paneSwipe(d) } ?: Modifier) {
            if (ui.chat != null || ui.chatLoading) IconAction(if (chatOn) HerdroidIcons.Text else HerdroidIcons.Chat, if (chatOn) "Screen text" else "Chat", onClick = cb.onToggleChat)
            if (SHOW_LIVE_TERMINAL && ui.canTerminal) IconAction(HerdroidIcons.Terminal, "Live terminal", enabled = ui.connected, onClick = cb.onLiveTerminal)
            Box {
                IconAction(HerdroidIcons.More, "More") { menu = true }
                DropdownMenu(menu, { menu = false }, containerColor = Raised) {
                    if (!chatOn) cb.onSearch?.let { search -> DropdownMenuItem(text = { Text("Search") }, onClick = { menu = false; search() }) }
                    cb.onFiles?.let { files -> DropdownMenuItem(text = { Text("Files") }, enabled = ui.connected, onClick = { menu = false; files() }) }
                    cb.onWorktrees?.let { wts -> DropdownMenuItem(text = { Text("Worktrees") }, enabled = ui.connected, onClick = { menu = false; wts() }) }
                    // Only while the reply box has no Stop of its own: a typed draft hides it, and an agent can be busy without reporting it.
                    if (composerAction(ui.draft, working) != ComposerAction.Stop) DropdownMenuItem(text = { Text("Interrupt") }, enabled = ui.connected, onClick = { menu = false; cb.onInterrupt() })
                    if (row != null && Seen.unreadTarget(row.agent) != null) DropdownMenuItem(text = { Text("Mark unread") }, enabled = ui.connected, onClick = { menu = false; cb.onMarkUnread() })
                    if (ui.canMove) DropdownMenuItem(text = { Text("Move to space…") }, enabled = ui.connected, onClick = { menu = false; cb.onMove() })
                    DropdownMenuItem(text = { Text("Rename") }, enabled = ui.connected && row != null, onClick = { menu = false; cb.onRename() })
                    // herdr-core only, and only while the terminal runs: a finished one is final anyway.
                    if (cb.onSetKeep != null && row != null && row.agent.keepSync && row.agent.live) DropdownMenuItem(
                        text = { Text("Keep after restart") },
                        enabled = ui.connected,
                        trailingIcon = { if (row.agent.keep) Icon(HerdroidIcons.Check, null, tint = AccentText) },
                        onClick = { menu = false; cb.onSetKeep(!row.agent.keep) },
                    )
                    DropdownMenuItem(text = { Text(endLabel(row?.agent?.live == false), color = Error) }, enabled = ui.connected && row != null, onClick = { menu = false; cb.onEnd() })
                }
            }
        }
        if (row != null) {
            val a = row.agent
            // Where it lives: the space's name in the accent colour, a step up the hierarchy.
            row.space?.let { sp ->
                Row(Modifier.padding(start = 8.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = cb.onSpace).defaultMinSize(minHeight = 40.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sp.name, color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(HerdroidIcons.ChevronRight, null, tint = AccentText, modifier = Modifier.size(16.dp))
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                StatePill(Format.stateLabel(a), stateColor(a.state))
                Spacer(Modifier.width(8.dp))
                // The age gives way (it may be cut) before "Changes" ever wraps.
                Text(Format.ago(ui.nowMs, a.sinceMs), color = TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (ui.canChanges) dev.dickey.herdroid.ui.changes.ChangesLink(cb.onChanges)
            }
            val body = if (chatOn && a.state != AgentState.Error) "" else Format.taskLine(if (asksPermission(a)) a.task else if (a.state == AgentState.Blocked || a.state == AgentState.Error) a.message.ifBlank { a.task } else a.task)
            if (body.isNotBlank()) {
                Text(body, color = if (a.state == AgentState.Error && a.message.isNotBlank()) Error else TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 3)
            }
        } else {
            Text("This agent is gone.", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
        }
        if (ui.chatDegraded && !chatOn) Text("Chat unavailable, showing the screen", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        if (ui.chatLoading) ChatLoading(Modifier.weight(1f).fillMaxWidth())
        else if (chatOn && ui.chat != null) dev.dickey.herdroid.ui.agent.chat.ChatPane(ui.chat, row?.agent, ui.nowMs, Modifier.weight(1f).fillMaxWidth(), ui.zone, ui.pending)
        else FittedScreen(ui.screen, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
        if (!ui.connected) dev.dickey.herdroid.ui.components.OfflineStrip()
        val asks = row?.agent?.let { dev.dickey.herdroid.ui.approval.openApproval(it, ui.approval) }
        if (asks != null) dev.dickey.herdroid.ui.approval.ApprovalCard(asks, ui.connected, cb.onApprove, cb.onDeny, cb.onChoose)
        val answers = asks != null && dev.dickey.herdroid.ui.approval.answersShown(ui.approval)
        // With every answer on the card the keys add little: on a small screen that room goes to the conversation.
        // The git strip goes with them there — same rule as the key row.
        val cramped = answers && dev.dickey.herdroid.ui.approval.tightScreen()
        // Where the agent works and how far the machine is: one thin line above the keys and the reply box.
        if (ui.git != null && !cramped) dev.dickey.herdroid.ui.components.GitStrip(ui.git, ui.latency.takeIf { ui.connected }, cb.onChanges)
        if (!cramped) QuickKeyPanel(if (answers) emptyList() else NumberedPrompt.digits(ui.screen), ui.connected, cb.onKey, ui.quickKeys, cb.onInsertText)
        pill()
        Composer(
            ComposerUi(
                ui.draft, ui.connected, working, ui.sending, ui.notice, ui.needsForce, slash = ui.slash,
                strip = false, typeOffline = true, target = REPLY_TARGET,
            ),
            cb.reply,
        )
    }
}
