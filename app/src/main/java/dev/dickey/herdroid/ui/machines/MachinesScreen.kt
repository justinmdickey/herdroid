package dev.dickey.herdroid.ui.machines

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.EmptyState
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.TextAction
import dev.dickey.herdroid.ui.theme.Raised
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

@Composable
fun linkColor(s: LinkState?) = when (s) {
    LinkState.Connected -> Success
    LinkState.KeyChanged, LinkState.AuthFailed, LinkState.Failed -> Error
    LinkState.NeedsTrust -> Warning   // a question for the user: the only amber on this screen's dots
    else -> TextMuted
}

/** A key-auth machine that refused the sign-in: the key is most likely not installed on it yet. */
fun needsKeyInstall(m: Machine, st: MachineStatus?): Boolean = !m.demo && m.auth == AuthMode.Key && st?.state == LinkState.AuthFailed

/** The inset tonal strip at the bottom of a card: a small amber icon, one sentence in secondary text, and the button that fixes it (two buttons go on their own line). */
@Composable
private fun IssueStrip(text: String, stacked: Boolean = false, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Raised).padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(HerdroidIcons.Alert, null, tint = Warning, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            if (!stacked) content()
        }
        if (stacked) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, content = content)
    }
}

/** "CPU 12% · RAM 41% · Disk 63% · Load 0.4" under the address; a percentage above 85 turns amber. Tabular figures so it does not jitter on refresh. */
@Composable
private fun VitalsLine(v: dev.dickey.herdroid.backend.Vitals) {
    val parts = listOfNotNull(
        v.cpu?.let { Triple("CPU", "$it%", v.hot(it)) }, v.mem?.let { Triple("RAM", "$it%", v.hot(it)) }, v.disk?.let { Triple("Disk", "$it%", v.hot(it)) },
        v.load?.let { Triple("Load", String.format(java.util.Locale.US, "%.2f", it), false) },
    )
    if (parts.isEmpty()) return
    val text = androidx.compose.ui.text.buildAnnotatedString {
        parts.forEachIndexed { i, (name, value, hot) ->
            if (i > 0) withStyle(androidx.compose.ui.text.SpanStyle(color = TextMuted)) { append(" \u00b7 ") }
            withStyle(androidx.compose.ui.text.SpanStyle(color = TextSecondary)) { append("$name ") }
            withStyle(androidx.compose.ui.text.SpanStyle(color = if (hot) Warning else TextPrimary, fontWeight = if (hot) FontWeight.SemiBold else FontWeight.Normal)) { append(value) }
        }
    }
    val say = parts.joinToString(", ") { (n, v, h) -> "$n $v" + if (h) ", high" else "" }
    Text(text, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        modifier = Modifier.padding(top = 2.dp).semantics { contentDescription = "Machine load: $say" })
}

/** "herdr-core + TUI" with a chevron: tap to open the server sheet. */
@Composable
private fun ServerRow(label: String, onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onChange)
            .semantics { contentDescription = "Server: $label. Change"; role = androidx.compose.ui.semantics.Role.Button },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        androidx.compose.material3.Icon(HerdroidIcons.ChevronRight, null, tint = TextMuted, modifier = Modifier.padding(start = 2.dp).size(16.dp))
    }
}

/** The saved machines with their connection state. Tap one to edit it, or to answer a trust question. */
@Composable
fun MachinesContent(
    machines: List<Machine>,
    status: Map<String, MachineStatus>,
    onOpen: (Machine) -> Unit,
    onAdd: () -> Unit,
    onExitDemo: (() -> Unit)?,
    /** Try the sign-in again (after the key was installed). */
    onRetry: (Machine) -> Unit = {},
    /** Copies the one line that installs this phone's key on a machine. */
    onCopyAuthorize: () -> Unit = {},
    /** Copies a command shown on a machine card (the "stops at logout" fix). */
    onCopyText: (String) -> Unit = {},
    /** Opens the server picker for a machine. */
    onChangeServer: (Machine) -> Unit = {},
    /** The other server that still answers, for a machine whose chosen one does not: a one-tap switch. */
    suggest: Map<String, BackendKind> = emptyMap(),
    onUse: (Machine, BackendKind) -> Unit = { _, _ -> },
    /** Pull down = retry every machine now. Null = no pull-to-refresh. */
    onRefresh: (() -> Unit)? = null,
    /** CPU, memory and disk per machine id; shown under the address while the machine is connected. */
    vitals: Map<String, dev.dickey.herdroid.backend.Vitals> = emptyMap(),
) {
    val clashes = androidx.compose.runtime.remember(machines) { dev.dickey.herdroid.data.duplicateTargets(machines) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Machines") { IconAction(HerdroidIcons.Plus, "Add a machine", onClick = onAdd) }
        if (machines.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No machines", "A machine is any computer you can SSH into that runs Herdr.") {
                    Column(Modifier.width(240.dp)) { PillButton("Add a machine", onClick = onAdd) }
                }
            }
        } else {
            dev.dickey.herdroid.ui.agents.PullRefresh(onRefresh) { LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(machines, key = { it.id }) { m ->
                    val st = status[m.id]
                    val suggestion = suggest[m.id]
                    val shown = st?.kind ?: m.server
                    // One card per machine: name and link state, who it is, which server it speaks to, and any problem as a strip inside.
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp)) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onOpen(m) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(m.name, color = TextPrimary, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.size(8.dp).clip(CircleShape).background(linkColor(st?.state)))
                                val note = Format.linkNote(st)
                                if (note.isNotEmpty()) Text(note, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false))
                            }
                            Text(if (m.demo) "Demo data" else m.target, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        clashes[m.id]?.let { others ->
                            Text("Same Herdr as ${others.joinToString(", ")}: sessions can show up under both.", color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 4.dp).semantics { contentDescription = "Warning: same Herdr as ${others.joinToString(", ")}" })
                        }
                        vitals[m.id]?.takeIf { st?.state == LinkState.Connected }?.let { VitalsLine(it) }
                        if (!m.demo) ServerRow(shown.label) { onChangeServer(m) } else Spacer(Modifier.height(8.dp))
                        if (suggestion != null) IssueStrip(m.server.label + " isn't answering.") { TextAction("Use " + suggestion.label) { onUse(m, suggestion) } }
                        if (needsKeyInstall(m, st)) IssueStrip("This phone's key isn't on the machine yet.", stacked = true) {
                            TextAction("Copy command") { onCopyAuthorize() }
                            TextAction("Retry") { onRetry(m) }
                        } else if (st?.state == LinkState.Connected && st.logoutFix != null) IssueStrip("Sessions stop when you log out.") { TextAction("Copy fix") { onCopyText(st.logoutFix) } }
                    }
                }
                if (onExitDemo != null) item {
                    TextAction("Exit demo", Modifier.fillMaxWidth(), onClick = onExitDemo)
                }
            } }
        }
    }
}
