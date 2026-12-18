package dev.dickey.herdroid.ui.spaces

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.SpacePlace
import dev.dickey.herdroid.backend.SpaceTarget
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.backend.core.DocRefused
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.agent.sayOnList
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Scrim
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Where an agent can move to, one tap each. Stateless: [targets] are the other spaces of the agent's own machine; [onNew] null = no "New space". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveSheet(agentName: String, targets: List<SpacePlace>, onPick: (SpacePlace) -> Unit, onNew: (() -> Unit)?, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised, scrimColor = Scrim, contentWindowInsets = { WindowInsets(0) },
    ) { MoveSheetContent(agentName, targets, onPick, onNew) }
}

/** The inside of [MoveSheet]. "New space" comes first, so a long list never hides it. */
@Composable
internal fun MoveSheetContent(agentName: String, targets: List<SpacePlace>, onPick: (SpacePlace) -> Unit, onNew: (() -> Unit)?) {
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        Text("Move $agentName to", color = TextPrimary, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        if (targets.isEmpty() && onNew == null) Text("This machine has no other space.", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        if (onNew != null) TargetRow(HerdroidIcons.Plus, "New space", onNew)
        targets.forEach { t -> TargetRow(HerdroidIcons.Folder, t.name) { onPick(t) } }
    }
}

@Composable
private fun TargetRow(icon: ImageVector, name: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).defaultMinSize(minHeight = 56.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = AccentText, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(name, color = TextPrimary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Move to space…" for one agent, wired to the app. [onDone] is called when the sheet closes, moved or not. */
@Composable
fun MoveToSpace(ref: AgentRef, onDone: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val rows = c.connections.rows.value
    val row = rows.firstOrNull { it.ref == ref }
    if (row == null) { LaunchedEffect(Unit) { onDone() }; return }
    val agents = rows.filter { it.agent.machineId == ref.machineId }.map { it.agent }
    MoveDialog(row, agents, c.connections.layouts.value[ref.machineId], { c.connections.awaitBackend(ref.machineId, RELINK_MS) }, c.scope, { sayOnList(context, it) }, onDone)
}

/** How long a move waits for a link that is just coming back, before it says so. */
internal const val RELINK_MS = 10_000L

/**
 * The sheet and the call behind it: a tap closes the sheet and moves the agent and the helpers under it. The call runs in [appScope], never the
 * composition's: closing the sheet takes this composable away, which cancelled a move between its round trips without a word.
 */
@Composable
internal fun MoveDialog(row: AgentRow, agents: List<Agent>, layout: SpaceLayout?, backend: suspend () -> HerdrBackend?, appScope: CoroutineScope, say: (String) -> Unit, onDone: () -> Unit) {
    fun move(to: SpaceTarget) {
        onDone()
        val also = Spaces.descendants(agents, row.agent.id)
        appScope.launch { say(moveNow(backend(), row.agent.id, also, to)) }
    }
    MoveSheet(
        Format.displayName(row.agent), Spaces.moveTargets(layout, agents, row), onPick = { move(SpaceTarget(it.spaceId, it.name)) },
        onNew = if (Spaces.canMoveToNew(layout, agents, row)) ({ move(SpaceTarget()) }) else null, onDismiss = onDone,
    )
}

/** Makes the move and returns the line that says how it went. */
internal suspend fun moveNow(backend: HerdrBackend?, id: String, also: List<String>, to: SpaceTarget): String = try {
    if (backend == null) "Couldn't move it. Not connected."
    else { backend.moveToSpace(id, also, to); "Moved to " + if (to.spaceId == null) "a new space" else to.name }
} catch (e: CancellationException) {
    throw e
} catch (e: DocRefused) {
    e.message.orEmpty()
} catch (e: Exception) {
    "Couldn't move it. Try again."
}
