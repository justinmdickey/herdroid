package dev.dickey.herdroid.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.conn.MachineStats
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.theme.TextSecondary

@Composable
fun DiagnosticsRoute(onBack: () -> Unit) {
    val c = LocalContainer.current
    BackHandler(onBack = onBack)
    val machines by c.connections.machines.collectAsState()
    val status by c.connections.status.collectAsState()
    val stats by c.stats.all.collectAsState()
    DiagnosticsContent(machines.filter { !it.demo }, status, stats, System.currentTimeMillis(), onBack)
}

/** Per machine: link state and round trip, how many SSH logins the app opened, reconnects, the last error. For a flaky connection. */
@Composable
fun DiagnosticsContent(machines: List<Machine>, status: Map<String, MachineStatus>, stats: Map<String, MachineStats>, nowMs: Long, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("Diagnostics", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (machines.isEmpty()) Text("No machines yet.", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
            dev.dickey.herdroid.backend.chat.ChatReport.last.takeIf { it.isNotBlank() }?.let { SettingsSection("Chat") { InfoRow("Last transcript", it) } }
            machines.forEach { m ->
                val st = stats[m.id] ?: MachineStats()
                SettingsSection(m.name) {
                    InfoRow("Connection", Format.linkLabel(status[m.id]))
                    InfoRow("SSH logins opened", st.sessionsOpened.toString())
                    if (st.openedBy.isNotEmpty()) InfoRow("By cause", st.openedBy.entries.sortedByDescending { it.value }.joinToString(" · ") { it.key + " " + it.value })
                    InfoRow("Connected", st.connects.toString() + " time" + if (st.connects == 1) "" else "s")
                    InfoRow("Dropped", st.drops.toString() + (st.lastDropMs?.let { " · last " + Format.ago(nowMs, it) + " ago" } ?: ""))
                    if (st.lastError.isNotBlank()) InfoRow("Last error", st.lastError)
                }
            }
        }
    }
}
