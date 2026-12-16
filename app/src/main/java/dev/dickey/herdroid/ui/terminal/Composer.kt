package dev.dickey.herdroid.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track
import dev.dickey.herdroid.ui.theme.Warning

/** What the composer's round button does right now. */
enum class ComposerAction { Send, Stop, Idle }

/** Send when there is text; otherwise Stop while the agent works (the interrupt); otherwise nothing to do. */
fun composerAction(draft: String, working: Boolean): ComposerAction = when {
    draft.isNotBlank() -> ComposerAction.Send
    working -> ComposerAction.Stop
    else -> ComposerAction.Idle
}

/** The agents offered as chips to hop between sessions: the live ones, in list order, never a finished terminal. */
fun hopChips(rows: List<AgentRow>): List<AgentRow> = rows.filter { it.agent.live }

/** What the composer shows. [chips] with [current] marks the open session. */
data class ComposerUi(
    val draft: String = "",
    val connected: Boolean = true,
    val working: Boolean = false,
    val sending: Boolean = false,
    val notice: String? = null,
    val needsForce: Boolean = false,
    /** The extra-keys row is shown. */
    val keysShown: Boolean = true,
    /** The terminal itself takes the keyboard (typing goes straight to the program) instead of the composer. */
    val typeInTerminal: Boolean = false,
    val chips: List<AgentRow> = emptyList(),
    val current: AgentRef? = null,
    /** Take focus when the composer first shows (and so bring the keyboard up): set when the user hopped here with the keyboard open. */
    val focusOnOpen: Boolean = false,
)

class ComposerCallbacks(
    val onDraft: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onSendAnyway: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onDismissNotice: () -> Unit = {},
    val onToggleKeys: () -> Unit = {},
    val onToggleTyping: () -> Unit = {},
    val onHop: (AgentRef) -> Unit = {},
    /** The text field gained or lost focus (the keyboard is up while it has it). */
    val onFocusChange: (Boolean) -> Unit = {},
    /** An extra button inside the field row (the microphone), null = none. */
    val micSlot: (@Composable () -> Unit)? = null,
    /** The paperclip in the row under the field (attach a photo or file), null = none. */
    val attachSlot: (@Composable () -> Unit)? = null,
)

/**
 * The composer docked under the terminal: a rounded multi-line field that grows to six lines, Send or Stop, small toggles for the
 * keyboard and the quick keys, and a row of agent chips under it. It is part of the column, so the terminal above shrinks to
 * make room and the keyboard lifts both.
 */
@Composable
fun Composer(ui: ComposerUi, cb: ComposerCallbacks) {
    val focus = remember { FocusRequester() }
    // The field is disabled until the new terminal has connected, and a disabled field cannot take focus: wait for it (a hop with the
    // keyboard up used to lose the keyboard because the request came while the next agent was still connecting).
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var focusDone by remember { mutableStateOf(false) }
    LaunchedEffect(ui.focusOnOpen, ui.connected, ui.typeInTerminal) {
        if (ui.focusOnOpen && ui.connected && !ui.typeInTerminal && !focusDone) {
            repeat(15) {
                if (runCatching { focus.requestFocus() }.isSuccess) { focusDone = true; keyboard?.show(); return@LaunchedEffect }
                delay(60)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 4.dp, bottom = 4.dp)) {
        if (ui.notice != null) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(ui.notice, color = if (ui.needsForce) Warning else Error, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
            if (ui.needsForce) Text("Send anyway", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = cb.onSendAnyway).padding(8.dp))
            Text("Dismiss", color = TextMuted, fontSize = 13.sp, modifier = Modifier.clickable(onClick = cb.onDismissNotice).padding(8.dp))
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Raised).border(1.dp, Track, RoundedCornerShape(22.dp))) {
            if (ui.typeInTerminal) TypingBar(cb.onToggleTyping) else {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f).heightIn(min = 40.dp).padding(vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
                    if (ui.draft.isEmpty()) Text("Message agent", color = TextMuted, fontSize = 15.sp)
                    BasicTextField(
                        value = ui.draft, onValueChange = cb.onDraft, enabled = ui.connected,
                        maxLines = 6,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp), cursorBrush = SolidColor(AccentText),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { cb.onFocusChange(it.isFocused) }.semantics { contentDescription = "Message agent" },
                    )
                }
                cb.micSlot?.invoke()
                ActionButton(composerAction(ui.draft, ui.working), ui.connected && !ui.sending, cb)
            }
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                cb.attachSlot?.invoke()
                TypeToggle(cb.onToggleTyping)
                ToggleText("Keys", "Quick keys", ui.keysShown, cb.onToggleKeys)
            }
        
            }
        }
        if (ui.chips.size > 1) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) { ui.chips.forEach { AgentChip(it, it.ref == ui.current, cb.onHop) } }
    }
}

@Composable
private fun ActionButton(action: ComposerAction, enabled: Boolean, cb: ComposerCallbacks) {
    val (icon, fill, desc, click) = when (action) {
        ComposerAction.Stop -> ActionLook(HerdroidIcons.Stop, Error, "Stop the agent", cb.onStop)
        else -> ActionLook(HerdroidIcons.ArrowUp, Accent, "Send", cb.onSend)
    }
    val live = enabled && action != ComposerAction.Idle
    Box(
        Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp).padding(2.dp).clip(CircleShape).background(if (live) fill else Track)
            .then(if (live) Modifier.clickable(onClick = click) else Modifier)
            .semantics { contentDescription = desc; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (live) OnAccent else TextMuted, modifier = Modifier.size(20.dp)) }
}

private data class ActionLook(val icon: ImageVector, val fill: androidx.compose.ui.graphics.Color, val desc: String, val click: () -> Unit)

@Composable
private fun ToggleIcon(icon: ImageVector, desc: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clickable(onClick = onClick).semantics { contentDescription = desc; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (on) AccentText else TextSecondary, modifier = Modifier.size(22.dp)) }
}

/** The switch for typing straight into the terminal, labelled so it is not a mystery icon. */
@Composable
private fun TypeToggle(onClick: () -> Unit) {
    Row(
        Modifier.defaultMinSize(minHeight = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .semantics { contentDescription = "Type in terminal"; role = Role.Button }.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(HerdroidIcons.Keyboard, null, tint = TextSecondary, modifier = Modifier.size(20.dp))
        Text("Type in terminal", color = TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Shown instead of the field while the keyboard types into the terminal itself: makes the mode obvious, one tap goes back. */
@Composable
private fun TypingBar(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(onClick = onClick)
            .semantics { contentDescription = "Typing in terminal, tap to write a message"; role = Role.Button }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(HerdroidIcons.Keyboard, null, tint = AccentText, modifier = Modifier.size(20.dp))
        Text("Typing in terminal · tap to write a message", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ToggleText(label: String, desc: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp).clickable(onClick = onClick).semantics { contentDescription = desc; role = Role.Button }.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (on) AccentText else TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** A coloured status dot and the agent's name; the open session is outlined. */
@Composable
private fun AgentChip(row: AgentRow, current: Boolean, onHop: (AgentRef) -> Unit) {
    val a = row.agent
    Row(
        Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(18.dp))
            .then(if (current) Modifier.background(Raised).border(1.dp, Accent, RoundedCornerShape(18.dp)) else Modifier.border(1.dp, Track, RoundedCornerShape(18.dp)))
            .clickable { onHop(row.ref) }.semantics { role = Role.Button }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(stateColor(a.state)))
        Spacer(Modifier.width(8.dp))
        Text(a.name, color = if (current) TextPrimary else TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
    }
}
