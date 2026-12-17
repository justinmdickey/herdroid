package dev.dickey.herdroid.ui.agent

import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.text.FittedScreen
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.components.SolidButton
import dev.dickey.herdroid.ui.components.asksPermission
import dev.dickey.herdroid.ui.components.StatePill
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track
import dev.dickey.herdroid.ui.theme.Warning

/** The Terminal button on the Agent screen; it also needs a server that can attach ([AgentUi.canTerminal]). */
const val SHOW_LIVE_TERMINAL = true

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
    val zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    /** "Move to space" is offered ([dev.dickey.herdroid.backend.Spaces.canMove]). */
    val canMove: Boolean = false,
    /** What the open prompt asks for; null = not read yet, or there is none. */
    val approval: dev.dickey.herdroid.backend.approval.Approval? = null,
)

class AgentCallbacks(
    val onBack: () -> Unit = {},
    val onDraft: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onSendAnyway: () -> Unit = {},
    val onDismissNotice: () -> Unit = {},
    val onKey: (String) -> Unit = {},
    val onApprove: () -> Unit = {},
    val onDeny: () -> Unit = {},
    /** One of the prompt's own answers. */
    val onChoose: (dev.dickey.herdroid.backend.approval.Choice) -> Unit = {},
    val onInterrupt: () -> Unit = {},
    val onRename: () -> Unit = {},
    val onMarkUnread: () -> Unit = {},
    val onEnd: () -> Unit = {},
    val onLiveTerminal: () -> Unit = {},
    /** Open the agent's space. */
    val onSpace: () -> Unit = {},
    val onMove: () -> Unit = {},
    /** Switch between the chat and the screen text. */
    val onToggleChat: () -> Unit = {},
    /** Open the reply in the full-height editor. */
    val onCompose: () -> Unit = {},
)

@Composable
fun AgentContent(ui: AgentUi, cb: AgentCallbacks, pill: @Composable () -> Unit = {}) {
    val row = ui.row
    val chatOn = ui.chat != null && ui.showChat
    Column(Modifier.fillMaxSize()) {
        var menu by remember { mutableStateOf(false) }
        ScreenHeader(row?.agent?.let { Format.displayName(it) } ?: "Agent", row?.machineName, onBack = cb.onBack, leading = row?.let { r -> { AgentLogo(r.agent, size = 36.dp) } }) {
            if (ui.chat != null) IconAction(if (chatOn) HerdroidIcons.Text else HerdroidIcons.Chat, if (chatOn) "Screen text" else "Chat", onClick = cb.onToggleChat)
            if (SHOW_LIVE_TERMINAL && ui.canTerminal) IconAction(HerdroidIcons.Terminal, "Live terminal", enabled = ui.connected, onClick = cb.onLiveTerminal)
            Box {
                IconAction(HerdroidIcons.More, "More") { menu = true }
                DropdownMenu(menu, { menu = false }, containerColor = Raised) {
                    DropdownMenuItem(text = { Text("Interrupt") }, enabled = ui.connected, onClick = { menu = false; cb.onInterrupt() })
                    if (row != null && Seen.unreadTarget(row.agent) != null) DropdownMenuItem(text = { Text("Mark unread") }, enabled = ui.connected, onClick = { menu = false; cb.onMarkUnread() })
                    if (ui.canMove) DropdownMenuItem(text = { Text("Move to space…") }, enabled = ui.connected, onClick = { menu = false; cb.onMove() })
                    DropdownMenuItem(text = { Text("Rename") }, enabled = ui.connected && row != null, onClick = { menu = false; cb.onRename() })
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
                Text(Format.ago(ui.nowMs, a.sinceMs), color = TextMuted, fontSize = 12.sp)
            }
            val body = if (chatOn && a.state != AgentState.Error) "" else Format.taskLine(if (asksPermission(a)) a.task else if (a.state == AgentState.Blocked || a.state == AgentState.Error) a.message.ifBlank { a.task } else a.task)
            if (body.isNotBlank()) {
                Text(body, color = if (a.state == AgentState.Error && a.message.isNotBlank()) Error else TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 3)
            }
        } else {
            Text("This agent is gone.", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
        }
        if (ui.chatDegraded && !chatOn) Text("Chat unavailable, showing the screen", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        if (chatOn && ui.chat != null) dev.dickey.herdroid.ui.agent.chat.ChatPane(ui.chat, row?.agent, ui.nowMs, Modifier.weight(1f).fillMaxWidth(), ui.zone)
        else FittedScreen(ui.screen, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
        if (!ui.connected) dev.dickey.herdroid.ui.components.OfflineStrip()
        ui.notice?.let { n -> dev.dickey.herdroid.ui.components.NoticeStrip(n, ui.needsForce, cb.onSendAnyway, cb.onDismissNotice) }
        val asks = row?.agent?.let { dev.dickey.herdroid.ui.approval.openApproval(it, ui.approval) }
        if (asks != null) dev.dickey.herdroid.ui.approval.ApprovalCard(asks, ui.connected, cb.onApprove, cb.onDeny, cb.onChoose)
        val answers = asks != null && dev.dickey.herdroid.ui.approval.answersShown(ui.approval)
        // With every answer on the card the keys add little: on a small screen that room goes to the conversation.
        if (!(answers && dev.dickey.herdroid.ui.approval.tightScreen())) QuickKeyPanel(if (answers) emptyList() else NumberedPrompt.digits(ui.screen), ui.connected, cb.onKey)
        pill()
        ReplyBar(ui, cb)
    }
}

@Composable
private fun ReplyBar(ui: AgentUi, cb: AgentCallbacks) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
            if (ui.draft.isEmpty()) Text("Reply", color = TextMuted, fontSize = 15.sp)
            BasicTextField(
                value = ui.draft, onValueChange = cb.onDraft, textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(AccentText), maxLines = 6, modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.width(8.dp))
        val can = ui.connected && ui.draft.isNotBlank() && !ui.sending
        Box(
            Modifier.height(48.dp).width(48.dp).clip(RoundedCornerShape(24.dp)).background(if (can) Accent else Track)
                .then(if (can) Modifier.clickable(onClick = cb.onSend) else Modifier),
            contentAlignment = Alignment.Center,
        ) { androidx.compose.material3.Icon(HerdroidIcons.ArrowUp, "Send", tint = if (can) OnAccent else TextMuted, modifier = Modifier.padding(12.dp)) }
    }
}
