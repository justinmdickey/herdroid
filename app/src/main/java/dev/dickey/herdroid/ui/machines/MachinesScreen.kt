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
    LinkState.NeedsTrust, LinkState.KeyChanged, LinkState.AuthFailed, LinkState.Failed -> Error
    LinkState.Reconnecting -> Warning
    else -> TextMuted
}

/** A key-auth machine that refused the sign-in: the key is most likely not installed on it yet. */
fun needsKeyInstall(m: Machine, st: MachineStatus?): Boolean = !m.demo && m.auth == AuthMode.Key && st?.state == LinkState.AuthFailed

/** "Server: Herdr TUI · Change", and when the chosen server is silent but the other answers, a one-tap switch. */
@Composable
private fun ServerLine(m: Machine, st: MachineStatus?, suggestion: BackendKind?, onChange: () -> Unit, onUse: (BackendKind) -> Unit) {
    val shown = st?.kind ?: m.server
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp)) {
        Row(Modifier.clickable(onClick = onChange).defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Server: " + shown.label, color = TextSecondary, fontSize = 13.sp)
            Text(" · Change", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (suggestion != null) {
            Text(m.server.label + " is not answering, but " + suggestion.label + " is.", color = Warning, fontSize = 13.sp, lineHeight = 18.sp)
            Text("Use " + suggestion.label + " instead", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onUse(suggestion) }.defaultMinSize(minHeight = 44.dp).padding(vertical = 12.dp))
        }
    }
}

/** Under a refused machine: what to do (install the key), a button that copies the command, and Retry. */
@Composable
private fun KeyInstallStep(onCopy: () -> Unit, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
        Text("This phone's key is not on the machine yet. Run the copied command there once, then tap Retry.", color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Copy command", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onCopy).defaultMinSize(minHeight = 44.dp).padding(vertical = 12.dp, horizontal = 4.dp))
            Text("Retry", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onRetry).defaultMinSize(minHeight = 44.dp).padding(vertical = 12.dp, horizontal = 12.dp))
        }
    }
}

/** Under a machine whose programs stop at the last logout: the one command that fixes it, copyable. */
@Composable
private fun LogoutWarning(command: String, onCopy: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
        Text("Sessions stop when the last login ends. Run this on the machine once to keep them running.", color = Warning, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
        Text(command, color = TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 4.dp))
        Text("Copy command", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onCopy(command) }.defaultMinSize(minHeight = 44.dp).padding(vertical = 12.dp, horizontal = 4.dp))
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
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Machines") { IconAction(HerdroidIcons.Plus, "Add a machine", onClick = onAdd) }
        if (machines.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("No machines", "A machine is any computer you can SSH into that runs Herdr.") {
                    Column(Modifier.width(240.dp)) { PillButton("Add a machine", onClick = onAdd) }
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(machines, key = { it.id }) { m ->
                    val st = status[m.id]
                    Column {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface).clickable { onOpen(m) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, color = TextPrimary, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (m.demo) "Demo data" else m.target + (st?.kind?.let { " · ${it.label}" } ?: ""), color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(linkColor(st?.state)))
                                Spacer(Modifier.width(8.dp))
                                Text(Format.linkLabel(st), color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        androidx.compose.material3.Icon(HerdroidIcons.ChevronRight, null, tint = TextMuted, modifier = Modifier.size(20.dp))
                    }
                    if (!m.demo) ServerLine(m, st, suggest[m.id], { onChangeServer(m) }, { k -> onUse(m, k) })
                    if (needsKeyInstall(m, st)) KeyInstallStep({ onCopyAuthorize() }, { onRetry(m) })
                    else if (st?.state == LinkState.Connected && st.logoutFix != null) LogoutWarning(st.logoutFix, onCopyText)
                    }
                }
                if (onExitDemo != null) item {
                    Text("Exit demo", color = AccentText, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().clickable(onClick = onExitDemo).padding(vertical = 16.dp, horizontal = 8.dp))
                }
            }
        }
    }
}
