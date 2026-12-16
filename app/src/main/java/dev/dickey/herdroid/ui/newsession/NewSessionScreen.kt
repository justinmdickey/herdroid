package dev.dickey.herdroid.ui.newsession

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
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.settings.SettingsField
import dev.dickey.herdroid.ui.settings.SettingsHeader
import dev.dickey.herdroid.ui.theme.AccentText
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
)

class NewSessionCallbacks(
    val onBack: () -> Unit = {},
    val onMachine: (String) -> Unit = {},
    val onForm: (NewSessionForm) -> Unit = {},
    val onStart: () -> Unit = {},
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

/**
 * The New session launcher as a function of [ui] (the body of the bottom sheet): machine chips, agent tiles, folder chips and a
 * pinned Start. Last used machine, agent and folder come preselected, so a known agent in a known folder is two taps: the button
 * that opens the sheet, then Start. Nothing here talks to a server.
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
    Column(Modifier.fillMaxWidth().imePadding()) {
        Text("New session", color = TextPrimary, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (ui.machines.isEmpty()) {
            Text("No machine is connected right now. Connect one first, then start a session on it.", color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp).padding(bottom = 16.dp))
            return@Column
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (ui.machines.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.machines.forEach { m -> Chip(m.name, ui.machineId == m.id) { cb.onMachine(m.id) } }
                }
                Spacer(Modifier.height(16.dp))
            }
            Label("What")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("shell", AgentProgram.Shell, template == null && !custom && form.text.isBlank()) { custom = false; cb.onForm(form.copy(text = "", template = null, resume = ResumeMode.New)) }
                ui.probe?.quickPicks()?.forEach { c ->
                    Tile(c, AgentProgram.fromName(c), template == null && !custom && form.text.trim() == c) { custom = false; cb.onForm(form.copy(text = c, template = null, resume = ResumeMode.New)) }
                }
                ui.templates.forEach { t -> Tile(t.name, null, template == t.name, initial = t.name.take(1).uppercase()) { custom = false; cb.onForm(form.copy(text = "", template = t.name, resume = ResumeMode.New)) } }
                Tile("custom", null, custom, icon = HerdroidIcons.Keyboard) { custom = true; cb.onForm(form.copy(text = "", template = null, resume = ResumeMode.New)) }
            }
            if (ui.probe == null) Text("Looking on the machine…", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            else if (ui.probe.quickPicks().isEmpty() && ui.templates.isEmpty()) Text("No agent CLIs found on this machine. Start a shell or type a command.", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            if (custom || template != null) {
                Spacer(Modifier.height(12.dp))
                SettingsField(
                    form.text, { cb.onForm(form.copy(text = it)) }, if (template != null) "Task" else "Command",
                    placeholder = if (template != null) "What should it do?" else "Any command",
                )
            }
            Spacer(Modifier.height(16.dp))
            Label("Where")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val homeOffered = ui.recents.any { Recents.short(it, home) == "~" }
                if (!homeOffered) Chip("~", form.cwd.isBlank() && !showOther) { other = false; cb.onForm(form.copy(cwd = "")) }
                ui.recents.forEach { d -> Chip(Recents.short(d, home), form.cwd.trim() == d && !other) { other = false; cb.onForm(form.copy(cwd = d)) } }
                Chip("Other…", showOther && (other || !cwdKnown)) { other = true }
            }
            if (showOther) {
                Spacer(Modifier.height(12.dp))
                SettingsField(form.cwd, { cb.onForm(form.copy(cwd = it)) }, "Folder", placeholder = "Home folder")
            }
            val program = if (template == null && !custom) AgentProgram.fromName(form.text.trim()) else null
            if (ResumeCommands.any(program)) {
                Spacer(Modifier.height(16.dp))
                Label("Conversation")
                val r = form.resume
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("New", r == ResumeMode.New) { cb.onForm(form.copy(resume = ResumeMode.New)) }
                    if (ResumeCommands.supportsLast(program)) Chip("Continue last", r == ResumeMode.Last) { cb.onForm(form.copy(resume = ResumeMode.Last)) }
                    if (ResumeCommands.canList(program)) Chip("Past sessions", r == ResumeMode.Browse || r is ResumeMode.Session) { cb.onForm(form.copy(resume = ResumeMode.Browse)) }
                    if (ResumeCommands.supportsPicker(program)) Chip("Pick in terminal", r == ResumeMode.Picker) { cb.onForm(form.copy(resume = ResumeMode.Picker)) }
                }
                if (ResumeCommands.canList(program) && (r == ResumeMode.Browse || r is ResumeMode.Session)) PastList(ui.past, ui.nowMs, (r as? ResumeMode.Session)?.id) { cb.onForm(form.copy(resume = ResumeMode.Session(it.id, it.title))) }
            }
            Spacer(Modifier.height(16.dp))
        }
        ui.error?.let { Text(it, color = Error, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 20.dp, end = 16.dp, bottom = 8.dp)) }
        val enabled = !ui.busy && ui.machineId != null && !(form.resume == ResumeMode.Browse && template == null && !custom)
        Box(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
                .background(if (enabled) Accent else Track).then(if (enabled) Modifier.clickable(onClick = cb.onStart) else Modifier)
                .semantics { role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            Text(if (ui.busy) "Starting…" else startLabel(form, custom, home), color = if (enabled) OnAccent else TextMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
}

/** The earlier conversations in the folder: the first words of each and how long ago, one tap to pick; "None here" when the folder has none. */
@Composable
private fun PastList(past: List<dev.dickey.herdroid.backend.PastSession>?, nowMs: Long, selectedId: String?, onPick: (dev.dickey.herdroid.backend.PastSession) -> Unit) {
    Spacer(Modifier.height(10.dp))
    when {
        past == null -> Text("Looking for conversations…", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        past.isEmpty() -> Text("No earlier conversations in this folder.", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        else -> Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            past.forEach { p ->
                val sel = p.id == selectedId
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).clip(shape).border(if (sel) 2.dp else 1.dp, if (sel) AccentText else Track, shape)
                        .clickable { onPick(p) }.semantics { role = Role.RadioButton; this.selected = sel }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(p.title.ifBlank { "Untitled" }, color = if (sel) AccentText else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(dev.dickey.herdroid.ui.Format.ago(nowMs, p.atMs).let { if (it == "now" || it.isEmpty()) it else "$it ago" }, color = TextMuted, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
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
    Text(text, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
}

/** A 64 dp tile with the agent's logo and its command under it. Selected = accent outline; the state is also in the semantics for TalkBack. */
@Composable
private fun Tile(label: String, program: AgentProgram?, selected: Boolean, initial: String? = null, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.width(64.dp).height(76.dp).clip(shape).border(if (selected) 2.dp else 1.dp, if (selected) AccentText else Track, shape)
            .clickable(onClick = onClick).semantics { role = Role.RadioButton; this.selected = selected; contentDescription = label }.padding(top = 8.dp),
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
        Text(label, color = if (selected) AccentText else TextSecondary, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** A pill the user picks one of. Selected = accent outline and text; the state is also in the semantics for TalkBack. */
@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label, color = if (selected) AccentText else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 280.dp).defaultMinSize(minHeight = 40.dp).clip(shape).border(if (selected) 2.dp else 1.dp, if (selected) AccentText else Track, shape)
            .clickable(onClick = onClick).semantics { role = Role.RadioButton; this.selected = selected }.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/**
 * Stateful wrapper: picks the machine, asks it what is installed, and starts the session. [onStarted] gets the new terminal so the
 * shell can open its live view.
 */
@Composable
fun NewSessionRoute(initialMachineId: String?, onBack: () -> Unit, onStarted: (AgentRef) -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val machines by c.connections.machines.collectAsState()
    val status by c.connections.status.collectAsState()
    val usable = machines.filter { status[it.id]?.state == LinkState.Connected }.map { MachineChoice(it.id, it.name) }
    var picked by rememberSaveable { mutableStateOf(initialMachineId) }
    // The machine a session was last started on is preselected (unless it is not connected).
    LaunchedEffect(Unit) { if (picked == null) picked = c.settings.lastLaunchMachine() }
    val machineId = usable.firstOrNull { it.id == picked }?.id ?: usable.firstOrNull()?.id
    var text by rememberSaveable { mutableStateOf("") }
    var cwd by rememberSaveable { mutableStateOf("") }
    var touched by remember { mutableStateOf(false) }   // once the user picks anything, remembered choices stop being applied
    var memory by remember { mutableStateOf(dev.dickey.herdroid.data.LaunchMemory()) }
    val rows by c.connections.rows.collectAsState()
    val recents = Recents.offer(memory.dirs, rows.filter { it.agent.machineId == machineId && it.agent.live }.map { it.agent.cwd })
    var template by rememberSaveable { mutableStateOf<String?>(null) }
    var resume by remember { mutableStateOf<dev.dickey.herdroid.backend.ResumeMode>(dev.dickey.herdroid.backend.ResumeMode.New) }
    var past by remember { mutableStateOf<List<dev.dickey.herdroid.backend.PastSession>?>(null) }
    var probe by remember { mutableStateOf<HostProbe?>(null) }
    var templates by remember { mutableStateOf<List<StartTemplate>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(machineId) {
        probe = null; templates = emptyList(); template = null
        memory = machineId?.let { c.settings.launchMemory(it) } ?: dev.dickey.herdroid.data.LaunchMemory()
        val b = machineId?.let { c.connections.awaitBackend(it) }
        if (b == null) { probe = HostProbe(); return@LaunchedEffect }   // never leave "Looking on the machine" on screen for good
        coroutineScope {
            val t = async { runCatching { b.templates() }.getOrDefault(emptyList()) }
            probe = withTimeoutOrNull(25_000) { runCatching { b.probeHost() }.getOrDefault(HostProbe()) } ?: HostProbe()
            templates = t.await()
        }
        // Last time's agent and folder come back preselected, when that agent is still installed there.
        if (!touched) {
            text = memory.what.takeIf { it.isNotBlank() && it in (probe?.quickPicks().orEmpty()) }.orEmpty()
            cwd = memory.dirs.firstOrNull().orEmpty()
        }
    }

    val form = NewSessionForm(text, cwd, template, resume)
    // The past conversations are read when the list is opened, and again when the agent or folder changes under it.
    val browsing = resume == dev.dickey.herdroid.backend.ResumeMode.Browse || resume is dev.dickey.herdroid.backend.ResumeMode.Session
    val listDir = form.folderFor((probe ?: HostProbe()).home).orEmpty()
    LaunchedEffect(machineId, text, listDir, browsing) {
        if (!browsing) return@LaunchedEffect
        past = null
        val prog = AgentProgram.fromName(text.trim())
        val b = machineId?.let { c.connections.backend(it) }
        past = if (prog == null || b == null) emptyList() else withTimeoutOrNull(10_000) { runCatching { b.pastSessions(prog, listDir) }.getOrDefault(emptyList()) } ?: emptyList()
    }
    NewSessionContent(
        NewSessionUi(usable, machineId, probe, templates, form, busy, error, recents, past, System.currentTimeMillis()),
        NewSessionCallbacks(
            onBack = onBack,
            onMachine = { picked = it; touched = false; error = null },
            onForm = { touched = true; text = it.text; cwd = it.cwd; template = it.template; resume = it.resume; error = null },
            onStart = start@{
                val id = machineId ?: return@start
                busy = true; error = null
                scope.launch {
                    try {
                        // In the gap while the link reconnects, wait for it (a few seconds) instead of failing with "Not connected."
                        val b = c.connections.awaitBackend(id, 15_000) ?: run { busy = false; error = "Not connected. The machine is still reconnecting: try again in a moment."; return@launch }
                        val ref = b.startAgent(form.spec(probe ?: HostProbe()))
                        busy = false
                        // Remember it for next time: a template or a typed line is not an agent tile, so it is not preselected.
                        val dir = form.spec(probe ?: HostProbe()).cwd.orEmpty()
                        runCatching { c.settings.rememberLaunch(id, if (template == null && text.trim() in (probe?.quickPicks().orEmpty())) text.trim() else "", dir) }
                        onStarted(AgentRef(id, ref))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        busy = false; error = NewSessionForm.describe(e)
                    }
                }
            },
        ),
    )
}
