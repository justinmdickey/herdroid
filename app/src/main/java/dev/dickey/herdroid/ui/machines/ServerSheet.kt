package dev.dickey.herdroid.ui.machines

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.conn.ServerSwitch
import dev.dickey.herdroid.ui.settings.SettingsSection
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary

/** "Change server" for a saved machine: re-scans, then one tap on a choice applies it. Nothing to re-walk. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSheet(machineName: String, current: BackendKind, state: ScanState, onPick: (BackendKind) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Raised) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Server on $machineName", color = TextPrimary, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp))
            when (state) {
                ScanState.Scanning -> Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = dev.dickey.herdroid.ui.theme.AccentText, strokeWidth = 2.dp)
                    Text("Looking on the machine\u2026", color = TextSecondary, fontSize = 14.sp)
                }
                is ScanState.Failed -> Text(state.message, color = Error, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
                is ScanState.Done -> {
                    val scan = state.scan
                    if (scan.none) Text("Neither answered right now.", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    SettingsSection("") {
                        scan.choices().forEach { k -> RadioRow(if (k == BackendKind.Auto) "Auto" else k.label, ServerSwitch.explain(k, scan), current == k) { onPick(k) } }
                    }
                    if (BackendKind.Both in scan.choices()) Text("Both is for a machine that runs herdr-core and the Herdr TUI side by side: every session of each shows in one list.", color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
            }
        }
    }
}
