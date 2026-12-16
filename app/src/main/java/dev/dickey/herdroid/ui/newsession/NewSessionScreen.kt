package dev.dickey.herdroid.ui.newsession

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
)

class NewSessionCallbacks(
    val onBack: () -> Unit = {},
    val onMachine: (String) -> Unit = {},
    val onForm: (NewSessionForm) -> Unit = {},
    val onStart: () -> Unit = {},
)

/** The whole screen as a function of [ui]: nothing here talks to a server. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewSessionContent(ui: NewSessionUi, cb: NewSessionCallbacks) {
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("New session", cb.onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            if (ui.machines.isEmpty()) {
                Text("No machine is connected right now. Connect one first, then start a session on it.", color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 16.dp, horizontal = 4.dp))
                return@Column
            }
            if (ui.machines.size > 1) {
                Label("Machine")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ui.machines.forEach { m -> Chip(m.name, ui.machineId == m.id) { cb.onMachine(m.id) } }
                }
                Spacer(Modifier.height(16.dp))
            }
            SettingsField(ui.form.cwd, { cb.onForm(ui.form.copy(cwd = it)) }, "Folder", placeholder = "Home folder")
            Spacer(Modifier.height(10.dp))
            val template = ui.form.template
            SettingsField(
                ui.form.text, { cb.onForm(ui.form.copy(text = it)) }, if (template != null) "Task" else "Command",
                placeholder = if (template != null) "What should it do?" else "Empty opens a shell",
            )
            Spacer(Modifier.height(12.dp))
            Label("Quick start")
            if (ui.probe == null) {
                Text("Looking on the machine…", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Shell", template == null && ui.form.text.isBlank()) { cb.onForm(ui.form.copy(text = "", template = null)) }
                    ui.probe.quickPicks().forEach { c -> Chip(c, template == null && ui.form.text.trim() == c) { cb.onForm(ui.form.copy(text = c, template = null)) } }
                    ui.templates.forEach { t -> Chip(t.name, template == t.name) { cb.onForm(ui.form.copy(template = if (template == t.name) null else t.name)) } }
                }
                if (ui.probe.quickPicks().isEmpty() && ui.templates.isEmpty()) {
                    Text("No agent CLIs found on this machine. Type any command above, or start a shell.", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
            ui.error?.let { Text(it, color = Error, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) }
            PillButton(if (ui.busy) "Starting…" else "Start", enabled = !ui.busy && ui.machineId != null, onClick = cb.onStart)
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
}

/** A pill the user picks one of. Selected = accent outline and text; the state is also in the semantics for TalkBack. */
@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label, color = if (selected) AccentText else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = Modifier.defaultMinSize(minHeight = 40.dp).clip(shape).border(if (selected) 2.dp else 1.dp, if (selected) AccentText else Track, shape)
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
    val machineId = usable.firstOrNull { it.id == picked }?.id ?: usable.firstOrNull()?.id
    var text by rememberSaveable { mutableStateOf("") }
    var cwd by rememberSaveable { mutableStateOf("") }
    var template by rememberSaveable { mutableStateOf<String?>(null) }
    var probe by remember { mutableStateOf<HostProbe?>(null) }
    var templates by remember { mutableStateOf<List<StartTemplate>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(machineId) {
        probe = null; templates = emptyList(); template = null
        val b = machineId?.let { c.connections.awaitBackend(it) }
        if (b == null) { probe = HostProbe(); return@LaunchedEffect }   // never leave "Looking on the machine" on screen for good
        coroutineScope {
            val t = async { runCatching { b.templates() }.getOrDefault(emptyList()) }
            probe = withTimeoutOrNull(25_000) { runCatching { b.probeHost() }.getOrDefault(HostProbe()) } ?: HostProbe()
            templates = t.await()
        }
    }

    val form = NewSessionForm(text, cwd, template)
    NewSessionContent(
        NewSessionUi(usable, machineId, probe, templates, form, busy, error),
        NewSessionCallbacks(
            onBack = onBack,
            onMachine = { picked = it; error = null },
            onForm = { text = it.text; cwd = it.cwd; template = it.template; error = null },
            onStart = start@{
                val id = machineId ?: return@start
                busy = true; error = null
                scope.launch {
                    try {
                        // In the gap while the link reconnects, wait for it (a few seconds) instead of failing with "Not connected."
                        val b = c.connections.awaitBackend(id, 15_000) ?: run { busy = false; error = "Not connected. The machine is still reconnecting: try again in a moment."; return@launch }
                        val ref = b.startAgent(form.spec(probe ?: HostProbe()))
                        busy = false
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
