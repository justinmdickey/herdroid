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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.composed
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
import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.SolidButton
import dev.dickey.herdroid.ui.components.asksPermission
import dev.dickey.herdroid.ui.components.StatePill
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.KeyChip
import dev.dickey.herdroid.ui.components.FolderDialog
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.paneSwipe
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.reply.Composer
import dev.dickey.herdroid.ui.reply.ComposerCallbacks
import dev.dickey.herdroid.ui.reply.ComposerUi
import dev.dickey.herdroid.ui.search.SearchBar
import dev.dickey.herdroid.ui.search.SearchCallbacks
import dev.dickey.herdroid.ui.search.SearchUi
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

/** The extra keys under the terminal. */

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
    /** What the open prompt asks for; null = not read yet, or there is none. */
    val approval: dev.dickey.herdroid.backend.approval.Approval? = null,
    /** The open search; null = none. It takes the place of the header and of everything one types with. */
    val search: SearchUi? = null,
    /** The extra keys row, in the person's saved order (Settings > Quick keys); the default unless the person changed it.
     * [QuickKey.StickyCtrl] is sticky: the next key (typed or tapped here) carries it, then it clears. */
    val keys: List<QuickKey> = QuickKeys.DEFAULT_TERMINAL,
    /** How the terminal is coloured: its ground, text, selection and 16 ANSI colours. */
    val look: dev.dickey.herdroid.ui.theme.TerminalLook = dev.dickey.herdroid.ui.theme.TerminalLook.APP,
)

class TerminalCallbacks(
    val onBack: () -> Unit = {},
    val onKey: (QuickKey) -> Unit = {},
    val onCopy: () -> Unit = {},
    val onSmaller: () -> Unit = {},
    val onLarger: () -> Unit = {},
    val onReconnect: () -> Unit = {},
    val onTakeControl: () -> Unit = {},
    val onViewOnly: () -> Unit = {},
    val onApprove: () -> Unit = {},
    val onDeny: () -> Unit = {},
    val onChoose: (dev.dickey.herdroid.backend.approval.Choice) -> Unit = {},
    val onDismissNotice: () -> Unit = {},
    /** The older agent screen (text view with reply box), kept as a second view. Null hides the button. */
    val onAgentScreen: (() -> Unit)? = null,
    /** Opens the rename dialog. Null hides the item. */
    val onRename: (() -> Unit)? = null,
    /** Changes "Keep after restart" ([dev.dickey.herdroid.backend.Agent.keep]); shows the current value with a check mark. Null hides the item. */
    val onSetKeep: ((Boolean) -> Unit)? = null,
    /** Opens the end-session confirmation. Null hides the item. */
    val onEnd: (() -> Unit)? = null,
    val onJumpToBottom: () -> Unit = {},
    /** There is a link at this point of the terminal view: a tap there opens it and does not offer to take control. */
    val linkAt: (x: Float, y: Float) -> Boolean = { _, _ -> false },
    /** True while the program is on the alternate screen: vertical drags become wheel events or Page keys instead of local scrolling. */
    val altScreen: () -> Boolean = { false },
    val scrollStepPx: () -> Float = { 40f },
    val onScrollSteps: (Int) -> Unit = {},
    /** Open the compose sheet: a full-height editor for a long reply, sent as one paste plus Enter. */
    val onCompose: () -> Unit = {},
    val composer: ComposerCallbacks = ComposerCallbacks(),
    /** Opens the search. Null hides the button. */
    val onSearch: (() -> Unit)? = null,
    val search: SearchCallbacks = SearchCallbacks(),
    /** A horizontal swipe on the header: -1 the pane before, +1 the next in the same tab. Null (no tab) disables it. */
    val onPaneSwipe: ((Int) -> Unit)? = null,
)

/** Stateless layout: header, the terminal view in [terminal], a status line, the extra-keys row. */
@Composable
fun TerminalContent(ui: TerminalUi, cb: TerminalCallbacks, pill: @Composable () -> Unit = {}, terminal: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(Background)) {
        var menu by remember { mutableStateOf(false) }
        var askControl by remember { mutableStateOf(false) }
        var sizeDialog by remember { mutableStateOf(false) }
        var folderOpen by remember { mutableStateOf(false) }
        val cwd = ui.agent?.cwd.orEmpty()
        if (ui.search != null) SearchBar(ui.search, cb.search)
        else ScreenHeader(ui.title, ui.subtitle, onBack = cb.onBack, leading = ui.agent?.let { a -> { AgentLogo(a, size = 36.dp) } }, onSubtitleClick = if (cwd.isNotBlank()) { { folderOpen = true } } else null, swipe = cb.onPaneSwipe?.let { d -> Modifier.paneSwipe(d) } ?: Modifier) {
            cb.onSearch?.let { IconAction(HerdroidIcons.Search, "Search", onClick = it) }
            Box {
                IconAction(HerdroidIcons.More, "More", onClick = { menu = true })
                androidx.compose.material3.DropdownMenu(menu, { menu = false }, containerColor = Raised) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Text size", color = TextPrimary) }, onClick = { menu = false; sizeDialog = true })
                    cb.onRename?.let { rename -> androidx.compose.material3.DropdownMenuItem(text = { Text("Rename", color = TextPrimary) }, onClick = { menu = false; rename() }) }
                    cb.onSetKeep?.let { setKeep ->
                        val keep = ui.agent?.keep == true
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Keep after restart", color = TextPrimary) },
                            trailingIcon = { if (keep) androidx.compose.material3.Icon(HerdroidIcons.Check, null, tint = AccentText) },
                            onClick = { menu = false; setKeep(!keep) },
                        )
                    }
                    if (ui.canCopy) androidx.compose.material3.DropdownMenuItem(text = { Text("Copy selection", color = TextPrimary) }, onClick = { menu = false; cb.onCopy() })
                    cb.onAgentScreen?.let { open -> androidx.compose.material3.DropdownMenuItem(text = { Text("Chat", color = TextPrimary) }, onClick = { menu = false; open() }) }
                    if (ui.canSwitch) androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (ui.viewOnly) "Take control" else "Watch only", color = TextPrimary) },
                        onClick = { menu = false; if (ui.viewOnly) cb.onTakeControl() else cb.onViewOnly() },
                    )
                    cb.onEnd?.let { end -> androidx.compose.material3.DropdownMenuItem(text = { Text("End session", color = dev.dickey.herdroid.ui.theme.Error) }, onClick = { menu = false; end() }) }
                }
            }
        }
        if (folderOpen && cwd.isNotBlank()) FolderDialog(cwd.trim(), { folderOpen = false })
        if (sizeDialog) androidx.compose.material3.AlertDialog(
            onDismissRequest = { sizeDialog = false }, containerColor = Raised,
            title = { Text("Text size", color = TextPrimary) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    KeyChip("A\u2212", Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)) { cb.onSmaller() }
                    Text("${ui.fontSp} sp", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    KeyChip("A+", Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)) { cb.onLarger() }
                }
            },
            confirmButton = { Text("Done", color = AccentText, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { sizeDialog = false }.padding(12.dp)) },
        )
        if (askControl) androidx.compose.material3.AlertDialog(
            onDismissRequest = { askControl = false }, containerColor = Raised,
            title = { Text("Take control?", color = TextPrimary) },
            text = { Text("You are only watching. Taking control lets you type, and sizes the session to this phone on any other screen showing it too.", color = TextSecondary) },
            confirmButton = { Text("Take control", color = AccentText, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { askControl = false; cb.onTakeControl() }.padding(12.dp)) },
            dismissButton = { Text("Keep watching", color = TextSecondary, modifier = Modifier.clickable { askControl = false }.padding(12.dp)) },
        )
        val watching: (@Composable () -> Unit)? = if (ui.viewOnly) ({ WatchingChip(cb.onTakeControl) }) else null
        val strip = ui.agent?.takeIf { !Format.isPlainShell(it) }
        if (ui.search != null) Unit
        else if (strip != null) AgentStrip(strip, ui.state == TermState.Live, ui.hasDraft, ui.composer != null, cb, watching)
        else if (watching != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { watching() }
        val linkAt by androidx.compose.runtime.rememberUpdatedState(cb.linkAt)
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color(ui.look.background)).padding(horizontal = 8.dp).pinchToZoom(cb.onSmaller, cb.onLarger).altScreenScroll({ cb.altScreen() && !ui.viewOnly }, cb.scrollStepPx, cb.onScrollSteps).pointerInput(ui.viewOnly) {
                // Watching: a tap offers to take control. Looks at the tap without consuming it, so scrolling and selecting still work.
                if (ui.viewOnly) awaitPointerEventScope { while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed } ?: continue
                    val up = withTimeoutOrNull(250) { waitForUpOrCancellation(PointerEventPass.Initial) }
                    if (up != null && (up.position - down.position).getDistance() < 20f && !linkAt(down.position.x, down.position.y)) askControl = true
                } }
            },
        ) {
            terminal()
            SizePill(ui.fontSp, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
            if (ui.scrolledUp && ui.search == null) Text(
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
                is TermState.Reconnecting -> Unit
                is TermState.Ended -> Status(if (s.reason.isNullOrBlank()) "Session ended" else "Session ended (${s.reason})", cb.onReconnect, Modifier.align(Alignment.BottomCenter))
                is TermState.Failed -> Status(s.message, cb.onReconnect, Modifier.align(Alignment.BottomCenter), error = true)
            }
        }
        if (ui.state is TermState.Reconnecting) dev.dickey.herdroid.ui.components.OfflineStrip()
        // The prompt itself is on the terminal above: the card says the same in fewer lines.
        ui.agent?.let { dev.dickey.herdroid.ui.approval.openApproval(it, ui.approval) }?.let { dev.dickey.herdroid.ui.approval.ApprovalCard(it, ui.state == TermState.Live, cb.onApprove, cb.onDeny, cb.onChoose, maxLines = 3) }
        if (ui.search != null) return@Column
        pill()
        val keyRow: @Composable () -> Unit = {
            ui.keys.forEach { k ->
                if (k == QuickKey.StickyCtrl) CtrlChip(ui.ctrlOn) { cb.onKey(k) }
                else KeyChip(QuickKeys.chipLabel(k), enabled = ui.state == TermState.Live && !ui.viewOnly, description = QuickKeys.chipSpeech(k), minHeight = 36.dp) { cb.onKey(k) }
            }
        }
        if (ui.composer == null) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) { keyRow() }
        ui.composer?.let { c ->
            Box {
                Composer(c, cb.composer, keys = keyRow)
                if (ui.viewOnly) Box(Modifier.matchParentSize().clickable { askControl = true })
            }
        }
    }
}

/** "Watching" with an eye: one short line; tapping it offers to take control. */
@Composable
internal fun WatchingChip(onClick: () -> Unit) {
    Row(
        Modifier.height(28.dp).clip(RoundedCornerShape(14.dp)).background(Raised)
            .clickable(onClick = onClick).semantics { contentDescription = "Watching, tap to take control"; role = Role.Button }.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.material3.Icon(HerdroidIcons.Eye, null, tint = AccentText, modifier = Modifier.size(14.dp))
        Text("Watching", color = AccentText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun CtrlChip(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 36.dp).clip(RoundedCornerShape(10.dp))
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
private fun AgentStrip(a: dev.dickey.herdroid.backend.Agent, connected: Boolean, hasDraft: Boolean, hasComposer: Boolean, cb: TerminalCallbacks, watching: (@Composable () -> Unit)? = null) {
    val body = Format.taskLine(if (asksPermission(a)) a.task else if (a.state == AgentState.Blocked || a.state == AgentState.Error) a.message.ifBlank { a.task } else a.task)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatePill(Format.stateLabel(a), stateColor(a.state))
            watching?.invoke()
            if (body.isNotBlank()) Text(body, color = if (a.state == AgentState.Error && a.message.isNotBlank()) Error else TextPrimary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, modifier = Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            if (!hasComposer) Text(
                if (hasDraft) "Reply (draft)" else "Reply", color = if (connected) AccentText else TextMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.then(if (connected) Modifier.clickable(onClick = cb.onCompose) else Modifier).defaultMinSize(minHeight = 40.dp).padding(start = 4.dp).padding(vertical = 10.dp),
            )
        }
    }
}

/** "12 sp" for a second after the text size changes (pinch, the Text size dialog), then gone. Not shown on first composition. */
@Composable
private fun SizePill(sp: Int, modifier: Modifier) {
    var shown by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(sp) {
        if (first) { first = false; return@LaunchedEffect }
        shown = true; kotlinx.coroutines.delay(1100); shown = false
    }
    androidx.compose.animation.AnimatedVisibility(shown, modifier, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
        Text(
            "$sp sp", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Raised).padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

/** How much a two-finger pinch must grow or shrink before the text size moves one step. */
internal const val PINCH_STEP = 1.12f

/**
 * Pinch the terminal to change its text size one point at a time, with a tick per step. Looks at the events before the terminal does and
 * takes them only while two fingers are down, so one-finger scrolling and selecting are untouched.
 */
internal fun Modifier.pinchToZoom(smaller: () -> Unit, larger: () -> Unit): Modifier = composed {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val onSmaller by androidx.compose.runtime.rememberUpdatedState(smaller)
    val onLarger by androidx.compose.runtime.rememberUpdatedState(larger)
    pointerInput(Unit) {
        awaitPointerEventScope {
            var zoom = 1f
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val down = ev.changes.filter { it.pressed }
                if (down.size < 2) { zoom = 1f; continue }
                val moved = ev.calculateZoom()
                if (moved != 1f) {
                    zoom *= moved
                    while (zoom >= PINCH_STEP) { zoom /= PINCH_STEP; onLarger(); haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick) }
                    while (zoom <= 1f / PINCH_STEP) { zoom *= PINCH_STEP; onSmaller(); haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick) }
                }
                ev.changes.forEach { it.consume() }
            }
        }
    }
}
