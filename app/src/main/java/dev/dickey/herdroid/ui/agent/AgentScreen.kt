package dev.dickey.herdroid.ui.agent

import androidx.compose.foundation.background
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
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.KeyChip
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.SolidButton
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

/** The quick keys, in the order of the row. Labels are what the user reads, [keys] what the server is sent. */
val QuickKeys: List<Pair<String, String>> = listOf(
    "1" to "1", "2" to "2", "3" to "3", "Enter" to "enter", "Esc" to "esc", "Ctrl+C" to "ctrl+c",
    "↑" to "up", "↓" to "down", "←" to "left", "→" to "right",
)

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
    val onInterrupt: () -> Unit = {},
    val onRename: () -> Unit = {},
    val onEnd: () -> Unit = {},
    val onLiveTerminal: () -> Unit = {},
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AgentContent(ui: AgentUi, cb: AgentCallbacks) {
    val row = ui.row
    Column(Modifier.fillMaxSize()) {
        var menu by remember { mutableStateOf(false) }
        ScreenHeader(row?.agent?.name ?: "Agent", row?.machineName, onBack = cb.onBack) {
            if (SHOW_LIVE_TERMINAL && ui.canTerminal) IconAction(HerdroidIcons.Terminal, "Live terminal", enabled = ui.connected, onClick = cb.onLiveTerminal)
            Box {
                IconAction(HerdroidIcons.More, "More") { menu = true }
                DropdownMenu(menu, { menu = false }, containerColor = Raised) {
                    DropdownMenuItem(text = { Text("Interrupt") }, enabled = ui.connected, onClick = { menu = false; cb.onInterrupt() })
                    DropdownMenuItem(text = { Text("Rename") }, enabled = ui.connected && row != null, onClick = { menu = false; cb.onRename() })
                    DropdownMenuItem(text = { Text(endLabel(row?.agent?.live == false), color = Error) }, enabled = ui.connected && row != null, onClick = { menu = false; cb.onEnd() })
                }
            }
        }
        if (row != null) {
            val a = row.agent
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                StatePill(Format.stateLabel(a), stateColor(a.state))
                Spacer(Modifier.width(8.dp))
                Text(Format.ago(ui.nowMs, a.sinceMs), color = TextMuted, fontSize = 12.sp)
            }
            val body = if (a.state == AgentState.Blocked || a.state == AgentState.Error) a.message.ifBlank { a.task } else a.task
            if (body.isNotBlank()) {
                Text(body, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 3)
            }
        } else {
            Text("This agent is gone.", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
        }
        if (!ui.connected) {
            Text("Not connected. Waiting to reconnect.", color = Warning, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        ScreenBox(ui.screen, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
        ui.notice?.let { n ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(n, color = if (ui.needsForce) Warning else Error, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                if (ui.needsForce) Text("Send anyway", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = cb.onSendAnyway).padding(8.dp))
                Text("Dismiss", color = TextMuted, fontSize = 13.sp, modifier = Modifier.clickable(onClick = cb.onDismissNotice).padding(8.dp))
            }
        }
        val permission = row?.agent?.let { it.state == AgentState.Blocked && it.kind == BlockedKind.Permission } == true
        if (permission) {
            // Light-theme success/error fills are dark: white text there, black on the bright dark-theme fills.
            val onSolid = if (dev.dickey.herdroid.ui.theme.ThemeState.isDark) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SolidButton("Approve", Modifier.weight(1f), fill = Success, onFill = onSolid, enabled = ui.connected, onClick = cb.onApprove)
                SolidButton("Deny", Modifier.weight(1f), fill = Error, onFill = onSolid, enabled = ui.connected, onClick = cb.onDeny)
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            QuickKeys.forEach { (label, key) -> KeyChip(label, enabled = ui.connected) { cb.onKey(key) } }
        }
        ReplyBar(ui, cb)
    }
}

@Composable
private fun ScreenBox(text: String, modifier: Modifier) {
    val v = rememberScrollState()
    val h = rememberScrollState()
    LaunchedEffect(text) { v.scrollTo(v.maxValue) }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Surface).padding(10.dp)) {
        Text(
            text.ifEmpty { "No output yet." },
            color = if (text.isEmpty()) TextMuted else TextPrimary,
            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp),
            softWrap = false,
            modifier = Modifier.fillMaxSize().verticalScroll(v).horizontalScroll(h),
        )
    }
}

@Composable
private fun ReplyBar(ui: AgentUi, cb: AgentCallbacks) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
            if (ui.draft.isEmpty()) Text("Reply", color = TextMuted, fontSize = 15.sp)
            BasicTextField(
                value = ui.draft, onValueChange = cb.onDraft, textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(AccentText), maxLines = 5, modifier = Modifier.fillMaxWidth(),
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
