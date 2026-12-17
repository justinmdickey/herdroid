package dev.dickey.herdroid.ui.machines

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.ui.settings.ActionRow
import dev.dickey.herdroid.ui.settings.SettingsSection
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextSecondary

/**
 * When the machine's page offers "Restart core": a herdr-core machine (alone or beside the TUI) that has connected in this run
 * of the app, connected or reconnecting (the frozen core is exactly when the link is down), and never the demo.
 */
fun restartAvailable(m: Machine?, st: MachineStatus?): Boolean =
    m != null && !m.demo && st != null &&
        (st.state == LinkState.Connected || st.state == LinkState.Reconnecting) &&
        (st.kind == BackendKind.Core || st.kind == BackendKind.Both)

/** "Restart core" among the machine's actions. The row stays while a restart runs, muted, so the button cannot be tapped twice. */
@Composable
fun RestartAction(restarting: Boolean, onRestart: () -> Unit) {
    ActionRow("Restart core", second = if (restarting) "Restarting" else null, enabled = !restarting, onClick = onRestart)
}

/** What can be done with a saved machine: restart its core where that is possible, and always delete it. */
@Composable
fun MachineActions(m: Machine, st: MachineStatus?, onRestart: () -> Unit, onDelete: () -> Unit) {
    val restarting = st?.restarting == true
    SettingsSection("") {
        if (restarting || restartAvailable(m, st)) RestartAction(restarting, onRestart)
        ActionRow("Delete machine", destructive = true, onClick = onDelete)
    }
}

/** The question first: what a restart costs and what it does not. */
@Composable
fun RestartConfirm(machineName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Raised, shape = RoundedCornerShape(12.dp),
        title = { Text("Restart core on $machineName?", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = { Text("Programs keep running. Terminals reconnect by themselves.", color = TextSecondary, fontSize = 14.sp) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text("Restart", color = AccentText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) } },
    )
}
