package dev.dickey.herdroid.ui.spaces

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.SpacePlace
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Scrim
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/** The spaces an agent can move to, one tap each. Stateless: [targets] are the other spaces of the agent's own machine. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveSheet(agentName: String, targets: List<SpacePlace>, onPick: (SpacePlace) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised, scrimColor = Scrim, contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Move $agentName to", color = TextPrimary, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (targets.isEmpty()) Text("This machine has no other space.", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            targets.forEach { t ->
                Row(Modifier.fillMaxWidth().clickable { onPick(t) }.defaultMinSize(minHeight = 56.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(HerdroidIcons.Folder, null, tint = AccentText, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(t.name, color = TextPrimary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * "Move to space…" for one agent, wired to the app: lists the other spaces of the agent's machine and moves it (and the helpers under it)
 * on a tap. [onDone] is called when the sheet closes, moved or not.
 */
@Composable
fun MoveToSpace(ref: AgentRef, onDone: () -> Unit) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val rows = c.connections.rows.value
    val layout = c.connections.layouts.value[ref.machineId]
    val row = rows.firstOrNull { it.ref == ref }
    if (row == null) { onDone(); return }
    val agents = rows.filter { it.agent.machineId == ref.machineId }.map { it.agent }
    val targets = Spaces.moveTargets(layout, agents, row)
    MoveSheet(Format.displayName(row.agent), targets, onDismiss = onDone, onPick = { t ->
        onDone()
        val also = Spaces.descendants(agents, ref.agentId)
        scope.launch {
            try { c.connections.backend(ref.machineId)?.moveToSpace(ref.agentId, also, t.spaceId) ?: error("Not connected.") }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { dev.dickey.herdroid.ui.agent.sayOnList(context, e.message ?: "Could not move it.") }
        }
    })
}
