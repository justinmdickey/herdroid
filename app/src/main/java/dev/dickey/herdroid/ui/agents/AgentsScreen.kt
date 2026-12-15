package dev.dickey.herdroid.ui.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.components.EmptyState
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.StatePill
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.settings.PillButton
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

/** What the inbox shows when there is nothing to list. */
enum class InboxEmpty { NoMachines, Nothing }

/**
 * The inbox across all machines: what needs you first. [rows] is already filtered and sorted ([AgentSort.inbox]).
 * Stateless: the stateful wrapper in the shell feeds it, tests and previews pass demo data.
 */
@Composable
fun AgentsContent(
    rows: List<AgentRow>,
    needsYou: Int,
    nowMs: Long,
    hasMachines: Boolean,
    onOpen: (AgentRef) -> Unit,
    onAddMachine: () -> Unit,
    onDemo: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (needsYou > 0) "Agents · $needsYou waiting" else "Agents")
        if (rows.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (!hasMachines) {
                    EmptyState("No machines yet", "Add a computer running herdr-core to see its agents here.") {
                        Column(Modifier.width(240.dp)) {
                            PillButton("Add a machine", onClick = onAddMachine)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Try the demo", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.fillMaxWidth().clickable(onClick = onDemo).padding(vertical = 14.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                } else {
                    EmptyState("Nothing reporting", "Agents show up here once they report a status.")
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows, key = { it.ref.encode() }) { AgentCard(it, nowMs) { onOpen(it.ref) } }
            }
        }
    }
}

@Composable
fun AgentCard(row: AgentRow, nowMs: Long, onClick: () -> Unit) {
    val a = row.agent
    val color = stateColor(a.state)
    val loud = a.state == AgentState.Blocked || a.state == AgentState.Error
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface).clickable(onClick = onClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(a.name, color = TextPrimary, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(Format.ago(nowMs, a.sinceMs), color = TextMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatePill(Format.stateLabel(a), color)
            Spacer(Modifier.width(8.dp))
            Text(row.machineName, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val body = if (loud) a.message.ifBlank { a.task } else a.task
        if (body.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(body, color = if (loud) TextPrimary else TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
