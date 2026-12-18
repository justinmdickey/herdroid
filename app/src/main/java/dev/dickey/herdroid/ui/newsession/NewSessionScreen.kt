package dev.dickey.herdroid.ui.newsession

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.unit.Dp
import dev.dickey.herdroid.data.AgentUse
import dev.dickey.herdroid.ui.theme.AccentDim
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.data.Recents
import dev.dickey.herdroid.ui.logo.ProgramTile
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Scrim
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.HostProbe
import dev.dickey.herdroid.backend.NewSessionForm
import dev.dickey.herdroid.backend.ResumeCommands
import dev.dickey.herdroid.backend.ResumeMode
import dev.dickey.herdroid.backend.StartTemplate
import dev.dickey.herdroid.backend.TemplateEdit
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.settings.SettingsField
import dev.dickey.herdroid.ui.settings.SettingsHeader
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Track
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A machine the session can start on: only connected ones are offered. */
data class MachineChoice(val id: String, val name: String)

/** A space of the chosen machine that a session can start in. */
data class SpaceChoice(val id: String, val name: String, val folder: String = "")

data class NewSessionUi(
    val machines: List<MachineChoice>,
    val machineId: String?,
    /** Null while the machine is being asked. */
    val probe: HostProbe?,
    val templates: List<StartTemplate> = emptyList(),
    val form: NewSessionForm = NewSessionForm(),
    val busy: Boolean = false,
    val error: String? = null,
    /** Folders to offer for this machine, newest first (full paths). */
    val recents: List<String> = emptyList(),
    /** The earlier conversations in the chosen folder, for the "Past sessions" list. Null while being read. */
    val past: List<dev.dickey.herdroid.backend.PastSession>? = null,
    /** "Now", for the "2 h ago" under each past conversation. */
    val nowMs: Long = 0,
    /** Folders pinned on this machine (they lead [recents]). */
    val pinned: Set<String> = emptySet(),
    /** How often each agent was started on this machine: the more, the nearer the front. */
    val uses: Map<String, Int> = emptyMap(),
    /** The chosen machine's spaces, and the one a session starts in (null = none). */
    val spaces: List<SpaceChoice> = emptyList(),
    val spaceId: String? = null,
    /** The sheet makes a new space: a name field instead of the space chips, "Create" instead of "Start". */
    val creating: Boolean = false,
    val spaceName: String = "",
    /** The machine's Herdr keeps spaces (a document we can write). False = creating a space is not possible here. */
    val canSpace: Boolean = true,
)

class NewSessionCallbacks(
    val onBack: () -> Unit = {},
    val onMachine: (String) -> Unit = {},
    val onForm: (NewSessionForm) -> Unit = {},
    val onStart: () -> Unit = {},
    val onContinue: () -> Unit = {},
    val onContinueSession: (dev.dickey.herdroid.backend.PastSession) -> Unit = {},
    val onPin: (String) -> Unit = {},
    val onSpace: (String?) -> Unit = {},
    val onSpaceName: (String) -> Unit = {},
    /** Opens the chosen template's file. Only where the machine has templates, so only with a template chosen. */
    val onEditTemplate: () -> Unit = {},
    /** Asks for a new template's name and copies the chosen one into it. */
    val onDuplicateTemplate: () -> Unit = {},
)

/** The words on the Start button: "Start claude in ~/work/billing". Pure, so a JVM test can pin it. */
fun startLabel(form: NewSessionForm, custom: Boolean, home: String): String {
    if (form.template == null && !custom && form.resume == ResumeMode.Browse) return "Choose a conversation"
    val verb = if (form.template == null && !custom) ResumeCommands.verb(form.resume) else "Start"
    val what = when {
        form.template != null -> form.template
        custom -> form.text.trim().substringBefore(' ').ifEmpty { "command" }
        form.text.isBlank() -> "shell"
        else -> form.text.trim().substringBefore(' ')
    }
    return "$verb $what in " + Recents.short(form.cwd, home)
}

/** Fixed sizes: the sheet is as tall for 3 agents and no folders as for 15 agents and 20 folders (the lists scroll inside). */
private val TileHeight = 76.dp
private val TileGap = 8.dp
/** Three whole rows of tiles: no tile is ever cut in half at rest. */
private val AgentAreaHeight = TileHeight * 3 + TileGap * 2
private val FolderRowHeight = 44.dp
/** Four whole rows (with their 4 dp gaps). */
private val FolderAreaHeight = FolderRowHeight * 4 + 4.dp * 3
private val Motion = tween<Color>(durationMillis = 200, easing = FastOutSlowInEasing)

/**
 * The New session launcher as a function of [ui] (the body of the bottom sheet): machine chips, agent tiles, folder list and a
 * pinned Continue + Start. Last used machine, agent and folder come preselected, so a known agent in a known folder is two taps: the
 * button that opens the sheet, then Start. The agent area and the folder list have a fixed height and scroll inside, so the sheet
 * never changes size. Nothing here talks to a server.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewSessionContent(ui: NewSessionUi, cb: NewSessionCallbacks) {
    val form = ui.form
    val home = ui.probe?.home.orEmpty()
    var custom by rememberSaveable { mutableStateOf(false) }
    // A folder that is typed, or none of the offered ones, shows the field.
    var other by rememberSaveable { mutableStateOf(false) }
    val template = form.template
    val cwdKnown = form.cwd.isBlank() || ui.recents.any { it == form.cwd.trim() }
    val showOther = other || !cwdKnown
    var showPast by rememberSaveable { mutableStateOf(false) }
    if (showPast) PastSheet(ui.past, ui.nowMs, onDismiss = { showPast = false }) { showPast = false; cb.onContinueSession(it) }
    Column(Modifier.fillMaxWidth().imePadding().testTag("newSession")) {
        Text(if (ui.creating) "New space" else "New session", color = TextPrimary, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        if (ui.machines.isEmpty()) {
            Text("No machine is connected right now. Connect one first, then start a session on it.", color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp).padding(bottom = 16.dp))
            return@Column
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            if (ui.machines.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.machines.forEach { m -> Chip(m.name, ui.machineId == m.id) { cb.onMachine(m.id) } }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (ui.creating) {
                Label("Name")
                SettingsField(ui.spaceName, cb.onSpaceName, "Space name", placeholder = "Named after the folder")
                Spacer(Modifier.height(16.dp))
            } else if (ui.spaces.isNotEmpty() && ui.canSpace) {
                Label("Space")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("None", ui.spaceId == null) { cb.onSpace(null) }
                    ui.spaces.forEach { sp -> Chip(sp.name, ui.spaceId == sp.id) { cb.onSpace(sp.id) } }
                }
                Spacer(Modifier.height(16.dp))
            }
            Label("Agent")
            val agentScroll = rememberScrollState()
            Column(Modifier.fillMaxWidth().height(AgentAreaHeight).fadeBottom(agentScroll).verticalScroll(agentScroll)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(TileGap), verticalArrangement = Arrangement.spacedBy(TileGap)) {
                    Tile("shell", AgentProgram.Shell, template == null && !custom && form.text.isBlank()) { custom = false; cb.onForm(form.copy(text = "", template = null, resume = ResumeMode.New)) }
                    Tile("custom", null, custom, icon = HerdroidIcons.Keyboard) { custom = true; cb.onForm(form.copy(text = "", template = null, resume = ResumeMode.New)) }
                    AgentUse.sorted(ui.probe?.quickPicks().orEmpty(), ui.uses).forEach { c ->
                        Tile(c, AgentProgram.fromName(c), template == null && !custom && form.text.trim() == c) { custom = false; cb.onForm(form.copy(text = c, template = null, resume = ResumeMode.New)) }
                    }
                    ui.templates.forEach { t -> Tile(t.name, null, template == t.name, initial = t.name.take(1).uppercase()) { custom = false; cb.onForm(form.copy(text = "", template = t.name, resume = ResumeMode.New)) } }
                }
                if (ui.probe == null) Hint("Looking on the machine…")
                else if (ui.probe.quickPicks().isEmpty() && ui.templates.isEmpty()) Hint("No agents found here. Start a shell or type a command.")
                if (custom || template != null) {
                    Spacer(Modifier.height(12.dp))
                    SettingsField(
                        form.text, { cb.onForm(form.copy(text = it)) }, if (template != null) "Task" else "Command",
                        placeholder = if (template != null) "What should it do?" else "Any command",
                    )
                    // A template chosen: its file on the machine can be read, edited and copied. Nowhere else is there one.
                    if (template != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TemplateAction("Edit template", cb.onEditTemplate)
                            TemplateAction("Duplicate…", cb.onDuplicateTemplate)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    LaunchedEffect(Unit) { agentScroll.animateScrollTo(agentScroll.maxValue) }
                }
            }
            Spacer(Modifier.height(16.dp))
            Label("Folder")
            val folderScroll = rememberScrollState()
            Column(Modifier.fillMaxWidth().height(FolderAreaHeight).fadeBottom(folderScroll).verticalScroll(folderScroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val homeOffered = ui.recents.any { Recents.short(it, home) == "~" }
                if (!homeOffered) FolderRow("~", form.cwd.isBlank() && !showOther, null) { other = false; cb.onForm(form.copy(cwd = "")) }
                ui.recents.forEach { d ->
                    FolderRow(Recents.short(d, home), form.cwd.trim() == d && !other, d in ui.pinned, onPin = { cb.onPin(d) }) { other = false; cb.onForm(form.copy(cwd = d)) }
                }
                FolderRow("Other…", showOther && (other || !cwdKnown), null) { other = true }
                if (showOther) {
                    Spacer(Modifier.height(4.dp))
                    SettingsField(form.cwd, { cb.onForm(form.copy(cwd = it)) }, "Folder", placeholder = "Home folder")
                    Spacer(Modifier.height(8.dp))
                    LaunchedEffect(Unit) { folderScroll.animateScrollTo(folderScroll.maxValue) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        // One line reserved for an error, so one appearing does not move anything.
        val err = ui.error ?: if (ui.creating && !ui.canSpace) "This machine cannot keep spaces." else null
        Text(err.orEmpty(), color = Error, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp).height(20.dp))
        val program = if (template == null && !custom) AgentProgram.fromName(form.text.trim()) else null
        val enabled = !ui.busy && ui.machineId != null && !(ui.creating && !ui.canSpace)
        val canContinue = enabled && ResumeNow.canContinue(program, ui.past)
        Row(Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val canPick = enabled && ResumeCommands.canList(program) && ui.past?.isEmpty() != true
            // A space that does not exist yet has no earlier conversation to continue.
            if (!ui.creating) ContinueButton(canContinue, canPick, Modifier.width(152.dp), cb.onContinue) { showPast = true }
            ActionButton(if (ui.creating) (if (ui.busy) "Creating…" else "Create") else if (ui.busy) "Starting…" else startLabel(form, custom, home), enabled, true, Modifier.weight(1f), cb.onStart)
        }
    }
}

/**
 * Continue: tap continues the last conversation; long-press, or the chevron, opens the list of earlier ones. Greyed (never hidden) when
 * there is nothing to continue; the chevron is greyed unless the app can list this agent's conversations.
 */
@Composable
private fun ContinueButton(enabled: Boolean, canPick: Boolean, modifier: Modifier, onContinue: () -> Unit, onPick: () -> Unit) {
    val bg by animateColorAsState(Track, Motion, label = "continue")
    val haptic = LocalHapticFeedback.current
    Row(modifier.height(52.dp).clip(RoundedCornerShape(26.dp)).background(bg), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).fillMaxSize().then(
                if (enabled || canPick) Modifier.combinedClickable(
                    enabled = true, onClick = { if (enabled) onContinue() else onPick() },
                    onLongClick = if (canPick) ({ haptic.performHapticFeedback(HapticFeedbackType.LongPress); onPick() }) else null,
                ) else Modifier,
            ).semantics(mergeDescendants = true) { role = Role.Button; if (!enabled) disabled() },
            contentAlignment = Alignment.Center,
        ) { Text("Continue", color = if (enabled) TextPrimary else TextMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        Box(Modifier.width(1.dp).height(24.dp).background(Raised))
        Box(
            Modifier.width(40.dp).fillMaxHeight().then(if (canPick) Modifier.clickable(onClick = onPick) else Modifier)
                .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = "Earlier conversations"; if (!canPick) disabled() },
            contentAlignment = Alignment.Center,
        ) { Icon(HerdroidIcons.ChevronDown, null, tint = if (canPick) TextPrimary else TextMuted, modifier = Modifier.size(18.dp)) }
    }
}

/** The earlier conversations in this agent and folder, newest first; a search box above eight. Tapping one continues it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PastSheet(past: List<dev.dickey.herdroid.backend.PastSession>?, nowMs: Long, onDismiss: () -> Unit, onPick: (dev.dickey.herdroid.backend.PastSession) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised, scrimColor = Scrim, contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Text("Earlier conversations", color = TextPrimary, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
            when {
                past == null -> Hint("Looking for conversations…")
                past.isEmpty() -> Hint("None in this folder.")
                else -> {
                    if (ResumeNow.needsSearch(past)) { SettingsField(query, { query = it }, "Search", placeholder = "Title"); Spacer(Modifier.height(8.dp)) }
                    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val shown = ResumeNow.filter(past, query)
                        if (shown.isEmpty()) Hint("No match.")
                        shown.forEach { p ->
                            Column(
                                Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).clip(RoundedCornerShape(12.dp)).background(Track.copy(alpha = 0.5f))
                                    .clickable { onPick(p) }.semantics { role = Role.Button }.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(p.title.ifBlank { "Untitled" }, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(dev.dickey.herdroid.ui.Format.ago(nowMs, p.atMs).let { if (it == "now" || it.isEmpty()) it else "$it ago" }, color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Fades the bottom of a scroll area while there is more below, and shows a small chevron: no half tile ever looks like a cut-off. */
@Composable
private fun Modifier.fadeBottom(state: androidx.compose.foundation.ScrollState): Modifier {
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (state.maxValue - state.value > 12) 1f else 0f, label = "fade")
    return this.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (alpha > 0f) {
            val h = 36.dp.toPx()
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - 0.85f * alpha)), startY = size.height - h, endY = size.height),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }
    }
}

@Composable
private fun ActionButton(text: String, enabled: Boolean, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (!enabled) Track else if (primary) Accent else Track, Motion, label = "bg")
    val fg = if (!enabled) TextMuted else if (primary) OnAccent else TextPrimary
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(26.dp)).background(bg).then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { role = Role.Button; if (!enabled) disabled() },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
}

/** The launcher over the list: a bottom sheet, expanded at once (the folder field needs the room when the keyboard is up). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewSessionSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised, scrimColor = Scrim, contentWindowInsets = { WindowInsets(0) },
    ) { Box(Modifier.navigationBarsPadding()) { content() } }
}

@Composable
private fun Label(text: String) {
    Text(text, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
}

/** A light tick under the finger when a choice is made. */
@Composable
private fun rememberSelectHaptic(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    return { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
}

/** A 64 dp tile with the agent's logo and its command under it. Selected = filled; the state is also in the semantics for TalkBack. */
@Composable
private fun Tile(label: String, program: AgentProgram?, selected: Boolean, initial: String? = null, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val tick = rememberSelectHaptic()
    val bg by animateColorAsState(if (selected) AccentDim else Track.copy(alpha = 0.5f), Motion, label = "tile")
    val fg by animateColorAsState(if (selected) TextPrimary else TextSecondary, Motion, label = "tileText")
    Column(
        Modifier.width(64.dp).height(TileHeight).clip(shape).background(bg)
            .clickable { if (!selected) tick(); onClick() }.semantics { role = Role.RadioButton; this.selected = selected; contentDescription = label }.padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            program != null -> ProgramTile(program, 36.dp)
            else -> Box(Modifier.size(36.dp).clip(RoundedCornerShape(36.dp * 0.26f)).background(Track), contentAlignment = Alignment.Center) {
                if (icon != null) Icon(icon, null, tint = TextPrimary, modifier = Modifier.size(20.dp))
                else Text(initial.orEmpty(), color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = fg, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** A text action under the field: one or two words, 48 dp tall, accent because it does something. */
@Composable
private fun TemplateAction(label: String, onClick: () -> Unit) {
    Text(
        label, color = AccentText, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .semantics { role = Role.Button }.padding(horizontal = 8.dp),
    )
}

/** A pill the user picks one of. Selected = accent fill; the state is also in the semantics for TalkBack. */
@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val tick = rememberSelectHaptic()
    val bg by animateColorAsState(if (selected) Accent else Track.copy(alpha = 0.5f), Motion, label = "chip")
    Text(
        label, color = if (selected) OnAccent else TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 280.dp).defaultMinSize(minHeight = 40.dp).clip(shape).background(bg)
            .clickable { if (!selected) tick(); onClick() }.semantics { role = Role.RadioButton; this.selected = selected }.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** One folder in the list: a full-width row, filled when picked, with a pin on the right for real folders ([pinned] null = no pin). */
@Composable
private fun FolderRow(label: String, selected: Boolean, pinned: Boolean?, onPin: () -> Unit = {}, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val tick = rememberSelectHaptic()
    val bg by animateColorAsState(if (selected) Accent else Track.copy(alpha = 0.5f), Motion, label = "folder")
    val fg = if (selected) OnAccent else TextPrimary
    Row(
        Modifier.fillMaxWidth().height(FolderRowHeight).clip(shape).background(bg)
            .clickable { if (!selected) tick(); onClick() }.semantics { role = Role.RadioButton; this.selected = selected },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = fg, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 16.dp))
        if (pinned != null) {
            Box(
                Modifier.size(FolderRowHeight).clickable { tick(); onPin() }.semantics { role = Role.Button; contentDescription = if (pinned) "Unpin" else "Pin" },
                contentAlignment = Alignment.Center,
            ) { Icon(HerdroidIcons.Pin, null, tint = if (pinned) fg else fg.copy(alpha = 0.4f), modifier = Modifier.size(18.dp)) }
        }
    }
}

/**
 * Stateful wrapper: picks the machine, asks it what is installed, and starts the session. [onStarted] gets the new terminal so the
 * shell can open its live view.
 */
@Composable
fun NewSessionRoute(
    initialMachineId: String?, onBack: () -> Unit, onStarted: (AgentRef, String?) -> Unit,
    /** Starts in this space (its machine is preselected). */
    initialSpace: dev.dickey.herdroid.backend.SpaceRef? = null,
    /** Makes a new space instead. */
    creating: Boolean = false,
    /** Fills the folder field with this folder (the worktrees screen's "Start session here"). */
    initialFolder: String? = null,
) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val machines by c.connections.machines.collectAsState()
    val status by c.connections.status.collectAsState()
    val usable = machines.filter { status[it.id]?.state == LinkState.Connected }.map { MachineChoice(it.id, it.name) }
    var picked by rememberSaveable { mutableStateOf(initialSpace?.machineId ?: initialMachineId) }
    var spaceId by rememberSaveable { mutableStateOf(initialSpace?.spaceId) }
    var spaceName by rememberSaveable { mutableStateOf("") }
    // The machine a session was last started on is preselected (unless it is not connected).
    LaunchedEffect(Unit) { if (picked == null) picked = c.settings.lastLaunchMachine() }
    val machineId = usable.firstOrNull { it.id == picked }?.id ?: usable.firstOrNull()?.id
    var text by rememberSaveable { mutableStateOf("") }
    var cwd by rememberSaveable { mutableStateOf("") }
    var touched by remember { mutableStateOf(false) }   // once the user picks anything, remembered choices stop being applied
    var memory by remember { mutableStateOf(dev.dickey.herdroid.data.LaunchMemory()) }
    val rows by c.connections.rows.collectAsState()
    val layouts by c.connections.layouts.collectAsState()
    val layout = machineId?.let { layouts[it] }
    // Spaces are offered only where the machine keeps a space document this app writes: the Herdr TUI shows its workspaces, read-only.
    val canSpace = layout != null && c.connections.backend(machineId)?.writesSpaces == true
    val machineAgents = rows.filter { it.agent.machineId == machineId }.map { it.agent }
    val spaces = layout?.spaces.orEmpty().map { SpaceChoice(it.id, dev.dickey.herdroid.backend.Spaces.nameOf(layout, machineAgents, it.id), it.folder) }
    val space = if (canSpace) spaces.firstOrNull { it.id == spaceId } else null
    val recents = Recents.offer(listOfNotNull(space?.folder?.takeIf { it.isNotBlank() }) + memory.dirs, rows.filter { it.agent.machineId == machineId && it.agent.live }.map { it.agent.cwd }, pinned = memory.pins)
    var template by rememberSaveable { mutableStateOf<String?>(null) }
    var resume by remember { mutableStateOf<dev.dickey.herdroid.backend.ResumeMode>(dev.dickey.herdroid.backend.ResumeMode.New) }
    var past by remember { mutableStateOf<List<dev.dickey.herdroid.backend.PastSession>?>(null) }
    var probe by remember { mutableStateOf<HostProbe?>(null) }
    var templates by remember { mutableStateOf<List<StartTemplate>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Every file in the template folder, the ones Herdr cannot run included: a new name is refused against these.
    var fileNames by remember { mutableStateOf<List<String>>(emptyList()) }
    // The template being edited, and the one being duplicated (its dialog is up while this holds its name).
    var editing by remember { mutableStateOf<String?>(null) }
    var duplicating by remember { mutableStateOf<String?>(null) }
    var copyName by remember { mutableStateOf("") }
    var copyError by remember { mutableStateOf<String?>(null) }

    /** Asks the machine for both lists again, so a save or a copy shows up under Agent at once. */
    fun refreshTemplates() {
        val id = machineId ?: return
        scope.launch {
            val b = c.connections.backend(id)
            templates = runCatching { b?.templates().orEmpty() }.getOrDefault(emptyList())
            fileNames = runCatching { b?.templateNames().orEmpty() }.getOrDefault(emptyList())
        }
    }

    /** Copies [name]'s file to [to] and opens the copy in the editor. Runs in the app scope: the dialog closes on the tap. */
    fun makeCopy(name: String, to: String) {
        val id = machineId ?: return
        c.scope.launch {
            val b = c.connections.backend(id)
            val text = (b?.templateText(name) as? dev.dickey.herdroid.backend.TemplateRead.Text)?.text
                ?: run { copyError = "Could not read $name."; return@launch }
            when (b?.writeTemplate(to, text)) {
                dev.dickey.herdroid.backend.TemplateSave.Saved -> { duplicating = null; copyError = null; editing = to; refreshTemplates() }
                dev.dickey.herdroid.backend.TemplateSave.NoFolder -> copyError = "The machine has no template folder."
                dev.dickey.herdroid.backend.TemplateSave.Failed -> copyError = "Could not write the copy."
                null -> copyError = "Could not write the copy."
            }
        }
    }

    LaunchedEffect(machineId) {
        probe = null; templates = emptyList(); fileNames = emptyList(); template = null
        memory = machineId?.let { c.settings.launchMemory(it) } ?: dev.dickey.herdroid.data.LaunchMemory()
        val b = machineId?.let { c.connections.awaitBackend(it) }
        if (b == null) { probe = HostProbe(); return@LaunchedEffect }   // never leave "Looking on the machine" on screen for good
        coroutineScope {
            val t = async { runCatching { b.templates() }.getOrDefault(emptyList()) }
            val f = async { runCatching { b.templateNames() }.getOrDefault(emptyList()) }
            probe = withTimeoutOrNull(25_000) { runCatching { b.probeHost() }.getOrDefault(HostProbe()) } ?: HostProbe()
            templates = t.await(); fileNames = f.await()
        }
        // Last time's agent and folder come back preselected, when that agent is still installed there.
        if (!touched) {
            text = memory.what.takeIf { it.isNotBlank() && it in (probe?.quickPicks().orEmpty()) }.orEmpty()
            cwd = initialFolder?.takeIf { it.isNotBlank() } ?: space?.folder?.takeIf { it.isNotBlank() } ?: memory.dirs.firstOrNull().orEmpty()
        }
    }

    val form = NewSessionForm(text, cwd, template, resume)
    // Claude's earlier conversations in the folder are read so Continue can grey out when there are none (null = not known yet).
    val listDir = form.folderFor((probe ?: HostProbe()).home).orEmpty()
    val listProg = if (template == null) AgentProgram.fromName(text.trim()).takeIf { ResumeCommands.canList(it) } else null
    LaunchedEffect(machineId, text, listDir, template) {
        past = null
        val prog = listProg ?: return@LaunchedEffect
        val b = machineId?.let { c.connections.backend(it) } ?: return@LaunchedEffect
        past = withTimeoutOrNull(10_000) { runCatching { b.pastSessions(prog, listDir) }.getOrNull() }
    }
    val startWith: (NewSessionForm) -> Unit = start@{ f ->
        val id = machineId ?: return@start
        busy = true; error = null
        scope.launch {
            try {
                // In the gap while the link reconnects, wait for it (a few seconds) instead of failing with "Not connected."
                val b = c.connections.awaitBackend(id, 15_000) ?: run { busy = false; error = "Not connected. The machine is still reconnecting: try again in a moment."; return@launch }
                val target = if (creating) dev.dickey.herdroid.backend.SpaceTarget(null, spaceName.trim()) else space?.let { dev.dickey.herdroid.backend.SpaceTarget(it.id, it.name) }
                val ref = b.startAgent(f.spec(probe ?: HostProbe()).copy(space = target))
                busy = false
                // Remember it for next time: a template or a typed line is not an agent tile, so it is not preselected.
                val dir = f.spec(probe ?: HostProbe()).cwd.orEmpty()
                runCatching { c.settings.rememberLaunch(id, if (f.template == null && f.text.trim() in (probe?.quickPicks().orEmpty())) f.text.trim() else "", dir) }
                onStarted(AgentRef(id, ref), f.text.trim().takeIf { f.template == null && it in HostProbe.KNOWN })
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                busy = false; error = NewSessionForm.describe(e, usable.firstOrNull { it.id == id }?.name)
                // What was offered did not start: look at the machine again so the tile list matches what a new terminal can run.
                if (e is dev.dickey.herdroid.backend.NotRunnable) {
                    val b = c.connections.backend(id)
                    if (b != null) probe = withTimeoutOrNull(25_000) { runCatching { b.probeHost() }.getOrDefault(HostProbe()) } ?: probe
                    if (text.trim() in HostProbe.KNOWN && text.trim() !in (probe?.quickPicks().orEmpty())) text = ""
                }
            }
        }
    }
    NewSessionContent(
        NewSessionUi(usable, machineId, probe, templates, form, busy, error, recents, past, System.currentTimeMillis(), memory.pins.toSet(), memory.uses, spaces, space?.id, creating, spaceName, canSpace = canSpace),
        NewSessionCallbacks(
            onBack = onBack,
            onMachine = { picked = it; spaceId = null; touched = false; error = null },
            onSpace = { id -> spaceId = id; if (!touched) cwd = spaces.firstOrNull { it.id == id }?.folder?.takeIf { it.isNotBlank() } ?: memory.dirs.firstOrNull().orEmpty() },
            onSpaceName = { spaceName = it },
            onForm = { touched = true; text = it.text; cwd = it.cwd; template = it.template; resume = it.resume; error = null },
            onStart = { startWith(form) },
            onContinueSession = { p -> startWith(form.copy(resume = ResumeMode.Session(p.id, p.title))) },
            onContinue = { ResumeNow.mode(AgentProgram.fromName(form.text.trim()))?.let { m -> startWith(form.copy(resume = m)) } },
            onPin = { dir ->
                val id = machineId
                if (id != null) scope.launch { runCatching { c.settings.setPinned(id, dir, dir !in memory.pins) }; memory = c.settings.launchMemory(id) }
            },
            onEditTemplate = { form.template?.let { editing = it } },
            onDuplicateTemplate = { form.template?.let { copyName = TemplateEdit.copyName(fileNames.ifEmpty { templates.map { t -> t.name } }, it); copyError = null; duplicating = it } },
        ),
    )

    if (duplicating != null) {
        val from = duplicating!!
        DuplicateTemplateContent(
            DuplicateTemplateUi(from, copyName, copyError),
            onName = { copyName = it; copyError = null },
            onSubmit = {
                val problem = TemplateEdit.nameProblem(fileNames.ifEmpty { templates.map { it.name } }, copyName)
                when (problem) {
                    null -> makeCopy(from, copyName.trim())
                    else -> copyError = problem.words()
                }
            },
            onDismiss = { duplicating = null; copyError = null },
        )
    }
    val open = editing
    if (open != null && machineId != null) {
        TemplateEditor(machineId, open, { c.connections.backend(machineId) }, c.scope, onClose = { editing = null }, onSaved = { refreshTemplates() })
    }
}
