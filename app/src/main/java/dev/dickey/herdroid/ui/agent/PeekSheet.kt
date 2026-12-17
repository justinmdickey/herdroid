package dev.dickey.herdroid.ui.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.approval.ApprovalCard
import dev.dickey.herdroid.ui.approval.approveShown
import dev.dickey.herdroid.ui.approval.choose
import dev.dickey.herdroid.ui.approval.denyShown
import dev.dickey.herdroid.ui.approval.openApproval
import dev.dickey.herdroid.ui.components.StatePill
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Scrim
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TerminalPalette
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How many of the terminal's last lines the peek shows. */
const val PEEK_LINES = 12

/** The last [n] lines of a screen the way a peek wants them: no trailing blank lines, no trailing spaces, never more than [n]. */
object PeekLines {
    fun last(screen: String, n: Int = PEEK_LINES): List<String> =
        screen.lines().map { it.trimEnd() }.dropLastWhile { it.isBlank() }.takeLast(n)
}

/** The actions on the peek's icon row. [Unread] only where the server keeps the seen state; [Pin] only where it keeps the pin. */
class PeekCallbacks(
    val onApprove: () -> Unit = {},
    val onDeny: () -> Unit = {},
    val onChoose: (dev.dickey.herdroid.backend.approval.Choice) -> Unit = {},
    val onReply: () -> Unit = {},
    val onPin: () -> Unit = {},
    val onUnread: () -> Unit = {},
    /** Null = unmute. */
    val onMute: (dev.dickey.herdroid.notify.MuteFor?) -> Unit = {},
    val onRename: () -> Unit = {},
    val onEnd: () -> Unit = {},
    /** Null = this agent cannot move to another space. */
    val onMove: (() -> Unit)? = null,
)

/**
 * What the long-press on a card lifts: the agent, the last lines of its terminal, the question with its answer buttons, and
 * Pin / Mute / Rename / Move / End as an icon row. Stateless; [PeekSheet] feeds it. Laid out for the top half of the sheet; the lower half is
 * the room the drag up into the full terminal travels through.
 */
@Composable
fun PeekContent(row: AgentRow, lines: List<String>, connected: Boolean, cb: PeekCallbacks, now: Long = System.currentTimeMillis(), approval: dev.dickey.herdroid.backend.approval.Approval? = null) {
    val a = row.agent
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.44f).padding(top = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                AgentLogo(a, size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Format.displayName(a), color = TextPrimary, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        dev.dickey.herdroid.ui.components.MutedMark(row.ref)
                    }
                    Text(row.machineName, color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (a.live) StatePill(Format.stateLabel(a), stateColor(a.state))
            }
            val blocked = a.state == AgentState.Blocked && a.live
            val asks = if (blocked) openApproval(a, approval) else null
            // The peek is half a screen: a prompt that was read off the terminal takes its place.
            if (asks == null || !asks.detailed || !asks.certain)
            // A fixed-size window onto the screen: it takes whatever room is left, shows the newest lines at its bottom and never moves the buttons.
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(TerminalPalette.BACKGROUND)).padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(
                    if (lines.isEmpty()) "Nothing on the screen yet." else lines.joinToString("\n"),
                    color = if (lines.isEmpty()) TextMuted else Color(TerminalPalette.FOREGROUND),
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp, maxLines = PEEK_LINES, softWrap = false, overflow = TextOverflow.Clip,
                    modifier = Modifier.wrapContentHeight(Alignment.Bottom, unbounded = true).semantics { contentDescription = "Last lines of the terminal" },
                )
            }
            if (asks != null) ApprovalCard(asks, connected, cb.onApprove, cb.onDeny, cb.onChoose, Modifier.weight(if (asks.detailed) 4f else 2f, fill = false), maxLines = 2)
            else if (blocked) ReplyRow(a.message.ifBlank { a.task }, connected, cb.onReply)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                val fit = Modifier.weight(1f, fill = false)   // six of them share a narrow phone
                if (Seen.unreadTarget(a) != null) PeekIcon(HerdroidIcons.Unread, "Mark unread", connected, fit, text = "Unread", onClick = cb.onUnread)
                if (a.pinSync) PeekIcon(HerdroidIcons.Pin, if (a.pinned) "Unpin" else "Pin", connected, fit, active = a.pinned, onClick = cb.onPin)
                val muted = row.ref in dev.dickey.herdroid.ui.components.LocalMuted.current
                // A terminal that reports no status makes no alerts. Muting is the phone's own, so it works without a connection.
                if (muted || (a.live && a.state != AgentState.None)) Box(fit) {
                    var asking by remember { mutableStateOf(false) }
                    PeekIcon(if (muted) HerdroidIcons.BellOff else HerdroidIcons.Bell, if (muted) "Unmute" else "Mute", true, active = muted) { if (muted) cb.onMute(null) else asking = true }
                    dev.dickey.herdroid.ui.components.MuteMenu(asking, cb.onMute) { asking = false }
                }
                PeekIcon(HerdroidIcons.Pencil, "Rename", connected, fit, onClick = cb.onRename)
                cb.onMove?.let { PeekIcon(HerdroidIcons.Folder, "Move to space", connected, fit, text = "Move", onClick = it) }
                PeekIcon(HerdroidIcons.Close, if (a.live) "End" else "Remove", connected, fit, tint = Error, onClick = cb.onEnd)
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Text("Keep pulling for the full terminal", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 24.dp))
        }
    }
}

/** A question the agent asked: the text, and one big Reply button that opens the editor. */
@Composable
private fun ReplyRow(question: String, enabled: Boolean, onReply: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Raised).padding(12.dp)) {
        Text(question.ifBlank { "Has a question." }, color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Box(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(if (enabled) dev.dickey.herdroid.ui.theme.Accent else Track)
                .then(if (enabled) Modifier.clickable(onClick = onReply) else Modifier).semantics { role = Role.Button; contentDescription = "Reply" },
            contentAlignment = Alignment.Center,
        ) { Text("Reply", color = if (enabled) dev.dickey.herdroid.ui.theme.OnAccent else TextMuted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** A 56 dp tap target: a 24 dp icon over a 12 sp [text]. [label] is what a screen reader says. */
@Composable
private fun PeekIcon(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier = Modifier, tint: Color = TextPrimary, active: Boolean = false, text: String = label, onClick: () -> Unit) {
    val ink = if (!enabled) TextMuted else if (active) AccentText else tint
    Column(
        modifier.width(72.dp).height(56.dp).clip(RoundedCornerShape(12.dp)).then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = label; role = Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(24.dp))
        Text(text, color = ink, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
    }
}

/**
 * The long-press on a list card: a half-height sheet with the agent's last lines (read every 1.5 s while it is up), the ask bar
 * and the icon row. Pulling it all the way up opens the full terminal ([onOpen]). [onClose] is called whenever the sheet goes away
 * without opening anything.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeekSheet(ref: AgentRef, onOpen: () -> Unit, onReply: () -> Unit, onStage: (SessionStage) -> Unit, onMove: () -> Unit, onClose: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows by c.connections.rows.collectAsState()
    val status by c.connections.status.collectAsState()
    val row = rows.firstOrNull { it.ref == ref }
    val connected = status[ref.machineId]?.state == LinkState.Connected
    val actions = remember(ref) { AgentActions({ c.connections.backend(ref.machineId) }, ref.agentId) }
    val approvals by c.approvals.all.collectAsState()
    val asks = approvals[ref]
    LaunchedEffect(ref, connected, row?.agent?.state == AgentState.Blocked) { if (connected && row?.agent?.state == AgentState.Blocked) c.approvals.watch(ref) }
    var lines by remember(ref) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(ref, connected, row?.agent?.live) {
        while (connected && row?.agent?.live != false) {
            val b = c.connections.backend(ref.machineId)
            if (b != null) runCatching { b.readScreen(ref.agentId) }.onSuccess { lines = PeekLines.last(it.text) }
            delay(1_500)
        }
    }
    // The session ended or vanished while the peek was up: nothing left to peek at.
    LaunchedEffect(row == null) { if (row == null) onClose() }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    // Pulled all the way up: that is the full terminal.
    LaunchedEffect(state) {
        snapshotFlow { state.targetValue }.collect { if (it == SheetValue.Expanded) onOpen() }
    }
    fun say(t: String) = toastOnMain(context, t)
    val r = row ?: return
    ModalBottomSheet(
        onDismissRequest = onClose, sheetState = state, containerColor = Surface, scrimColor = Scrim,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0) },
    ) {
        Box(Modifier.navigationBarsPadding().fillMaxHeight(0.96f)) {
            PeekContent(
                r, lines, connected,
                PeekCallbacks(
                    onApprove = { scope.launch { val res = actions.approveShown(asks, r.agent); if (res.ok) { c.next.after(ref); onClose() } else { say(res.notice ?: "Could not approve"); c.approvals.refresh(ref) } } },
                    onDeny = { scope.launch { val res = actions.denyShown(asks, r.agent); if (res.ok) { c.next.after(ref); onClose() } else { say(res.notice ?: "Could not deny"); c.approvals.refresh(ref) } } },
                    onChoose = { o -> scope.launch { val res = asks?.let { actions.choose(it, o) } ?: return@launch; if (res.ok) { c.next.after(ref); onClose() } else { say(res.notice ?: "Could not answer"); c.approvals.refresh(ref) } } },
                    onReply = onReply,
                    onPin = { scope.launch { val res = actions.setPinned(!r.agent.pinned); if (!res.ok) say(res.notice ?: "Could not change the pin") else onClose() } },
                    onUnread = { scope.launch { val t = Seen.unreadTarget(r.agent); if (t != null) { val res = actions.setSeen(t); if (!res.ok) say(res.notice ?: "Could not mark it unread") else onClose() } } },
                    onMute = { how -> c.scope.launch { if (how == null) c.mutes.unmute(ref) else c.mutes.mute(ref, how) }; onClose() },
                    onRename = { onStage(SessionStage.Rename) },
                    onEnd = { onStage(SessionStage.End) },
                    onMove = onMove.takeIf { Spaces.canMove(r, c.connections.backend(ref.machineId)?.keepsSpaces(ref.agentId) == true) },
                ),
                approval = asks,
            )
        }
    }
}
