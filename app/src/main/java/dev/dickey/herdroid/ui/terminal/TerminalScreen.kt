package dev.dickey.herdroid.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.SolidButton
import dev.dickey.herdroid.ui.components.StatePill
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.KeyChip
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.TerminalPalette
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track

/** The extra keys under the terminal. [Ctrl] is sticky: the next key (typed or tapped here) carries it, then it clears. */
enum class ExtraKey(val label: String) { Esc("Esc"), Tab("Tab"), Ctrl("Ctrl"), Left("←"), Down("↓"), Up("↑"), Right("→"), Paste("Paste"), One("1"), Two("2"), Three("3"), Enter("Enter") }

data class TerminalUi(
    val title: String,
    val subtitle: String?,
    val state: TermState,
    val ctrlOn: Boolean = false,
    val fontSp: Int = 12,
    val canCopy: Boolean = false,
    /** Watching without owning the size: typing is off and the pane keeps the desktop's size. */
    val viewOnly: Boolean = false,
    /** The server can do both: show the switch between "View only" and "Take control". */
    val canSwitch: Boolean = false,
    /** The agent behind this terminal: its status and question show above the screen, with Approve and Deny when it asks permission. */
    val agent: dev.dickey.herdroid.backend.Agent? = null,
    /** Say once that taking control resized the session for every screen showing it. */
    val showResizeNotice: Boolean = false,
    /** The view is showing earlier output: offer "Jump to bottom". */
    val scrolledUp: Boolean = false,
    /** A reply is saved for this agent (typed in the compose sheet, here or on the agent screen). */
    val hasDraft: Boolean = false,
    /** The composer under the terminal. Null = none (the older callers). */
    val composer: ComposerUi? = null,
)

class TerminalCallbacks(
    val onBack: () -> Unit = {},
    val onKey: (ExtraKey) -> Unit = {},
    val onCopy: () -> Unit = {},
    val onSmaller: () -> Unit = {},
    val onLarger: () -> Unit = {},
    val onReconnect: () -> Unit = {},
    val onTakeControl: () -> Unit = {},
    val onViewOnly: () -> Unit = {},
    val onApprove: () -> Unit = {},
    val onDeny: () -> Unit = {},
    val onDismissNotice: () -> Unit = {},
    /** The older agent screen (text view with reply box), kept as a second view. Null hides the button. */
    val onAgentScreen: (() -> Unit)? = null,
    val onJumpToBottom: () -> Unit = {},
    /** Open the compose sheet: a full-height editor for a long reply, sent as one paste plus Enter. */
    val onCompose: () -> Unit = {},
    val composer: ComposerCallbacks = ComposerCallbacks(),
)

/** Stateless layout: header, the terminal view in [terminal], a status line, the extra-keys row. */
@Composable
fun TerminalContent(ui: TerminalUi, cb: TerminalCallbacks, terminal: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(Background)) {
        var menu by remember { mutableStateOf(false) }
        var askControl by remember { mutableStateOf(false) }
        ScreenHeader(ui.title, ui.subtitle, onBack = cb.onBack, leading = ui.agent?.let { a -> { AgentLogo(a, size = 36.dp) } }) {
            if (ui.viewOnly) WatchingChip(cb.onTakeControl)
            Text("A−", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = cb.onSmaller).defaultMinSize(minWidth = 40.dp, minHeight = 48.dp).padding(top = 12.dp))
            Text("A+", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = cb.onLarger).defaultMinSize(minWidth = 40.dp, minHeight = 48.dp).padding(top = 12.dp))
            if (ui.canCopy) IconAction(HerdroidIcons.Copy, "Copy selection", onClick = cb.onCopy)
            cb.onAgentScreen?.let { IconAction(HerdroidIcons.Text, "Agent screen", onClick = it) }
            if (ui.canSwitch) Box {
                IconAction(HerdroidIcons.More, "More", onClick = { menu = true })
                androidx.compose.material3.DropdownMenu(menu, { menu = false }, containerColor = Raised) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (ui.viewOnly) "Take control" else "Watch only", color = TextPrimary) },
                        onClick = { menu = false; if (ui.viewOnly) cb.onTakeControl() else cb.onViewOnly() },
                    )
                }
            }
        }
        if (askControl) androidx.compose.material3.AlertDialog(
            onDismissRequest = { askControl = false }, containerColor = Raised,
            title = { Text("Take control?", color = TextPrimary) },
            text = { Text("You are only watching. Taking control lets you type, and sizes the session to this phone on any other screen showing it too.", color = TextSecondary) },
            confirmButton = { Text("Take control", color = AccentText, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { askControl = false; cb.onTakeControl() }.padding(12.dp)) },
            dismissButton = { Text("Keep watching", color = TextSecondary, modifier = Modifier.clickable { askControl = false }.padding(12.dp)) },
        )
        ui.agent?.takeIf { !Format.isPlainShell(it) }?.let { AgentStrip(it, ui.state == TermState.Live, ui.hasDraft, ui.composer != null, cb) }
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color(TerminalPalette.BACKGROUND)).padding(horizontal = 8.dp).pointerInput(ui.viewOnly) {
                // Watching: a tap offers to take control. Looks at the tap without consuming it, so scrolling and selecting still work.
                if (ui.viewOnly) awaitPointerEventScope { while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed } ?: continue
                    val up = withTimeoutOrNull(250) { waitForUpOrCancellation(PointerEventPass.Initial) }
                    if (up != null && (up.position - down.position).getDistance() < 20f) askControl = true
                } }
            },
        ) {
            terminal()
            if (ui.scrolledUp) Text(
                "Jump to bottom", color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(20.dp)).background(Accent)
                    .clickable(onClick = cb.onJumpToBottom).padding(horizontal = 16.dp, vertical = 10.dp),
            )
            if (ui.showResizeNotice && !ui.viewOnly) {
                androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(6000); cb.onDismissNotice() }
                Text(
                    "Sized to your phone, on any other screen showing this session too.", color = TextPrimary, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(12.dp)).background(Raised).clickable(onClick = cb.onDismissNotice).padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
            when (val s = ui.state) {
                TermState.Connecting -> Status("Connecting…", null, Modifier.align(Alignment.Center))
                TermState.Live -> Unit
                is TermState.Reconnecting -> Status("Connection lost. Reconnecting (${s.attempt})…", null, Modifier.align(Alignment.BottomCenter))
                is TermState.Ended -> Status(if (s.reason.isNullOrBlank()) "Session ended" else "Session ended (${s.reason})", cb.onReconnect, Modifier.align(Alignment.BottomCenter))
                is TermState.Failed -> Status(s.message, cb.onReconnect, Modifier.align(Alignment.BottomCenter), error = true)
            }
        }
        if (ui.composer?.keysShown != false) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExtraKey.entries.forEach { k ->
                if (k == ExtraKey.Ctrl) CtrlChip(ui.ctrlOn) { cb.onKey(k) } else KeyChip(k.label, enabled = ui.state == TermState.Live && !ui.viewOnly) { cb.onKey(k) }
            }
        }
        ui.composer?.let { c ->
            Box {
                Composer(c, cb.composer)
                if (ui.viewOnly) Box(Modifier.matchParentSize().clickable { askControl = true })
            }
        }
    }
}

/** "Watching" with an eye: one short line; tapping it offers to take control. */
@Composable
internal fun WatchingChip(onClick: () -> Unit) {
    Row(
        Modifier.padding(end = 4.dp).defaultMinSize(minHeight = 40.dp).clip(RoundedCornerShape(20.dp)).background(Raised)
            .clickable(onClick = onClick).semantics { contentDescription = "Watching, tap to take control"; role = Role.Button }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.material3.Icon(HerdroidIcons.Eye, null, tint = AccentText, modifier = Modifier.size(16.dp))
        Text("Watching", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun CtrlChip(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 40.dp).clip(RoundedCornerShape(10.dp))
            .then(if (on) Modifier.background(Accent) else Modifier.border(1.dp, Track, RoundedCornerShape(10.dp)))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text("Ctrl", color = if (on) OnAccent else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun Status(text: String, action: (() -> Unit)?, modifier: Modifier, error: Boolean = false) {
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 320
    val message: @Composable (Modifier) -> Unit = { m -> Text(text, color = if (error) Error else TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = m) }
    val button: @Composable () -> Unit = {
        if (action != null) Box(Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = action).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("Reconnect", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
    val frame = modifier.padding(12.dp).clip(RoundedCornerShape(12.dp)).background(Raised).padding(start = 14.dp, end = if (action != null) 6.dp else 14.dp, top = 6.dp, bottom = 6.dp)
    if (narrow) Column(frame) { message(Modifier.padding(vertical = 6.dp)); button() }
    else Row(frame, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        message(Modifier.weight(1f, fill = false).padding(vertical = 6.dp)); button()
    }
}

/** What the agent is doing and, when it asks for permission, Approve and Deny: the strip that makes the terminal the main view. */
@Composable
private fun AgentStrip(a: dev.dickey.herdroid.backend.Agent, connected: Boolean, hasDraft: Boolean, hasComposer: Boolean, cb: TerminalCallbacks) {
    val body = Format.taskLine(if (a.state == AgentState.Blocked || a.state == AgentState.Error) a.message.ifBlank { a.task } else a.task)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatePill(Format.stateLabel(a), stateColor(a.state))
            if (body.isNotBlank()) Text(body, color = TextPrimary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, modifier = Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            if (!hasComposer) Text(
                if (hasDraft) "Reply (draft)" else "Reply", color = if (connected) AccentText else TextMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.then(if (connected) Modifier.clickable(onClick = cb.onCompose) else Modifier).defaultMinSize(minHeight = 40.dp).padding(start = 4.dp).padding(vertical = 10.dp),
            )
        }
        if (a.state == AgentState.Blocked && a.kind == BlockedKind.Permission) {
            val onSolid = if (dev.dickey.herdroid.ui.theme.ThemeState.isDark) Color.Black else Color.White
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SolidButton("Approve", Modifier.weight(1f), fill = Success, onFill = onSolid, enabled = connected, onClick = cb.onApprove)
                SolidButton("Deny", Modifier.weight(1f), fill = Error, onFill = onSolid, enabled = connected, onClick = cb.onDeny)
            }
        }
    }
}
