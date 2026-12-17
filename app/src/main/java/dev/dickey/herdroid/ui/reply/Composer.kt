package dev.dickey.herdroid.ui.reply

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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

/** The way into the full-height editor shows once the field has this many lines: before that the box is enough, and from here there is room above Send. */
const val EXPAND_LINES = 4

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
    /** The slash commands matching what is typed ("/co"), best first; empty = no picker. */
    val slash: List<dev.dickey.herdroid.backend.SlashCommand> = emptyList(),
    /** The strip under the field (typing into the terminal, quick keys): only a terminal has it. */
    val strip: Boolean = true,
    /** The field takes text while the connection is down, so a message can be written and sent later. Send still waits. */
    val typeOffline: Boolean = false,
    /** Touch size of Send / Stop. */
    val target: androidx.compose.ui.unit.Dp = 44.dp,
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
    /** A command was tapped in the slash picker: put "/name " in the field, send nothing. */
    val onPickSlash: (dev.dickey.herdroid.backend.SlashCommand) -> Unit = {},
    /** An extra button inside the field row (the microphone), null = none. */
    val micSlot: (@Composable () -> Unit)? = null,
    /** The paperclip in the row under the field (attach a photo or file), null = none. */
    val attachSlot: (@Composable () -> Unit)? = null,
    /** Open the full-height editor, offered from [EXPAND_LINES] lines on; null = not offered. */
    val onExpand: (() -> Unit)? = null,
)

/**
 * The reply box docked under the chat and the live terminal: a rounded multi-line field that grows to six lines with attach, dictate
 * and Send or Stop in it. Under the terminal it also has small toggles for the keyboard and the quick keys, and a row of agent chips.
 * It is part of the column, so the view above shrinks to make room and the keyboard lifts both.
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun Composer(ui: ComposerUi, cb: ComposerCallbacks, keys: (@Composable () -> Unit)? = null) {
    val imeOpen = WindowInsets.isImeVisible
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
        if (ui.notice != null) dev.dickey.herdroid.ui.components.NoticeStrip(ui.notice, ui.needsForce, cb.onSendAnyway, cb.onDismissNotice, Modifier.padding(bottom = 2.dp))
        if (ui.slash.isNotEmpty() && !ui.typeInTerminal) SlashPicker(ui.slash, cb.onPickSlash, Modifier.padding(bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Raised).border(1.dp, Track, RoundedCornerShape(22.dp))) {
            if (ui.typeInTerminal) TypingBar(cb.onToggleTyping) else {
            var lines by remember { mutableStateOf(1) }
            // A change from outside (a picked command, dictated words, an attachment's path) puts the cursor after it; typing keeps its own.
            var field by remember { mutableStateOf(TextFieldValue(ui.draft, TextRange(ui.draft.length))) }
            if (field.text != ui.draft) field = TextFieldValue(ui.draft, TextRange(ui.draft.length))
            Box {
            Row(Modifier.fillMaxWidth().padding(start = if (cb.attachSlot != null) 4.dp else 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
                cb.attachSlot?.invoke()
                // One line of text sits level with the buttons.
                val fieldMin = if (ui.target > 44.dp) ui.target else 40.dp
                Box(Modifier.weight(1f).heightIn(min = fieldMin).padding(vertical = 9.dp).padding(start = if (cb.attachSlot != null) 4.dp else 0.dp), contentAlignment = Alignment.CenterStart) {
                    // One style for the hint and the text, drawn in the same place: the box must not move when typing starts.
                    val style = androidx.compose.material3.LocalTextStyle.current.merge(TextStyle(color = TextPrimary, fontSize = 15.sp, lineHeight = 21.sp))
                    BasicTextField(
                        value = field, onValueChange = { field = it; if (it.text != ui.draft) cb.onDraft(it.text) }, enabled = ui.connected || ui.typeOffline,
                        maxLines = 6, onTextLayout = { lines = it.lineCount },
                        textStyle = style, cursorBrush = SolidColor(AccentText),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { cb.onFocusChange(it.isFocused) }.semantics { contentDescription = "Message agent" },
                        decorationBox = { text ->
                            Box {
                                if (ui.draft.isEmpty()) Text("Message agent", style = style, color = TextMuted, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                text()
                            }
                        },
                    )
                }
                cb.micSlot?.invoke()
                ActionButton(composerAction(ui.draft, ui.working), ui.connected && !ui.sending, ui.target, cb)
            }
            if (cb.onExpand != null && lines >= EXPAND_LINES) Box(
                Modifier.align(Alignment.TopEnd).padding(end = 6.dp).size(48.dp).clip(CircleShape).clickable(onClick = cb.onExpand)
                    .semantics { contentDescription = "Open the full-height editor"; role = Role.Button },
                contentAlignment = Alignment.Center,
            ) { Icon(HerdroidIcons.Expand, null, tint = TextSecondary, modifier = Modifier.size(20.dp)) }
            }
            Spacer(Modifier.height(4.dp))
            }
        }
        // One 36 dp strip: the two switches as icons, then the quick keys when they are on.
        if (ui.strip) Row(Modifier.fillMaxWidth().height(36.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            StripIcon(HerdroidIcons.Keyboard, "Type in terminal", ui.typeInTerminal, cb.onToggleTyping)
            StripIcon(HerdroidIcons.Keys, "Quick keys", ui.keysShown, cb.onToggleKeys)
            if (ui.keysShown && keys != null) {
                Spacer(Modifier.width(4.dp))
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { keys() }
            }
        }
        if (ui.chips.size > 1 && !imeOpen) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) { ui.chips.forEach { AgentChip(it, it.ref == ui.current, cb.onHop) } }
    }
}

/** A 36 dp icon switch in the strip under the field; accent when on. */
@Composable
private fun StripIcon(icon: ImageVector, desc: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).then(if (on) Modifier.background(Raised) else Modifier).clickable(onClick = onClick)
            .semantics { contentDescription = desc; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (on) AccentText else TextSecondary, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun ActionButton(action: ComposerAction, enabled: Boolean, target: androidx.compose.ui.unit.Dp, cb: ComposerCallbacks) {
    val (icon, fill, desc, click) = when (action) {
        ComposerAction.Stop -> ActionLook(HerdroidIcons.Stop, Error, "Stop the agent", cb.onStop)
        else -> ActionLook(HerdroidIcons.ArrowUp, Accent, "Send", cb.onSend)
    }
    val live = enabled && action != ComposerAction.Idle
    Box(
        Modifier.defaultMinSize(minWidth = target, minHeight = target).clip(CircleShape)
            .then(if (live) Modifier.clickable(onClick = click) else Modifier)
            .semantics { contentDescription = desc; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (live) fill else Track), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (live) OnAccent else TextMuted, modifier = Modifier.size(20.dp))
        }
    }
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

/** A coloured status dot and the agent's name, 40 dp tall inside a 48 dp touch target; the open session is outlined. */
@Composable
private fun AgentChip(row: AgentRow, current: Boolean, onHop: (AgentRef) -> Unit) {
    val a = row.agent
    Box(Modifier.heightIn(min = 48.dp).clickable { onHop(row.ref) }.semantics { role = Role.Button }, contentAlignment = Alignment.Center) {
        Row(
            Modifier.height(40.dp).clip(RoundedCornerShape(20.dp))
                .then(if (current) Modifier.background(Raised).border(1.dp, Accent, RoundedCornerShape(20.dp)) else Modifier.border(1.dp, Track, RoundedCornerShape(20.dp)))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(stateColor(a.state)))
            Spacer(Modifier.width(8.dp))
            Text(dev.dickey.herdroid.ui.Format.displayName(a), color = if (current) TextPrimary else TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
        }
    }
}

/** The list that opens above the field while a "/command" is being typed: name and one description line, 52 dp rows, about four and a half visible. */
@Composable
internal fun SlashPicker(items: List<dev.dickey.herdroid.backend.SlashCommand>, onPick: (dev.dickey.herdroid.backend.SlashCommand) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().heightIn(max = 236.dp).clip(RoundedCornerShape(16.dp)).background(Raised).border(1.dp, Track, RoundedCornerShape(16.dp))
            .verticalScroll(rememberScrollState()).semantics { contentDescription = "Slash commands" },
    ) {
        items.take(60).forEach { c ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onPick(c) }.padding(horizontal = 16.dp, vertical = 6.dp).semantics { role = Role.Button },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("/" + c.name, color = AccentText, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (c.description.isNotEmpty()) Text(c.description, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val tag = when (c.source) { dev.dickey.herdroid.backend.SlashSource.Project -> "project"; dev.dickey.herdroid.backend.SlashSource.User -> "yours"; else -> null }
                if (tag != null) Text(tag, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}
