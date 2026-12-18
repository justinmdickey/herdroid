package dev.dickey.herdroid.ui.tabmap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import dev.dickey.herdroid.LocalContainer
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.backend.TabMap
import dev.dickey.herdroid.ui.Format
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/** Where the tab map was pushed from, kept as one string: "tabmap:<machine>|<space>|<tab>". */
object TabMapRef {
    fun encode(machineId: String, spaceId: String, tabId: String) = "tabmap:$machineId|$spaceId|$tabId"

    /** machine, space and tab; null when the string is not three parts. Ids may not hold a "|". */
    fun decode(route: String): Triple<String, String, String>? {
        val body = route.removePrefix("tabmap:")
        val i = body.indexOf('|')
        val rest = if (i > 0) body.substring(i + 1) else return null
        val j = rest.indexOf('|')
        if (j < 0 || j == rest.lastIndex) return null
        return Triple(body.substring(0, i), rest.substring(0, j), rest.substring(j + 1))
    }
}

/** The tab map wired to the app: the tab's terminals from the machine's document, each tile refreshed every 2 s while shown. */
@Composable
fun TabMapRoute(machineId: String, spaceId: String, tabId: String, onBack: () -> Unit, onOpen: (dev.dickey.herdroid.backend.AgentRef) -> Unit) {
    val c = LocalContainer.current
    val rows by c.connections.rows.collectAsState()
    val layouts by c.connections.layouts.collectAsState()
    val machineName = rows.firstOrNull { it.agent.machineId == machineId }?.machineName.orEmpty()
    val layout = layouts[machineId]
    val info = layout?.spaces?.firstOrNull { it.id == spaceId }
    val tab = info?.tabs?.firstOrNull { it.id == tabId }
    if (tab == null) { LaunchedEffect(Unit) { onBack() }; return }
    val agents: List<AgentRow> = rows.filter { it.agent.machineId == machineId }
    val tiles = remember(tab.terminals, agents) { TabMap.tiles(tab.terminals, agents) }
    val reads = remember { mutableStateMapOf<String, TileRead>() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Reads only, never an attach and never a resize. Stops when the screen leaves composition and when the app is in the background.
    LaunchedEffect(tab.terminals, machineId) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            TabMapPoll.poll(
                tab.terminals,
                { id -> (c.connections.backend(machineId) ?: throw LinkLost("Not connected")).readScreen(id) },
                { id, r -> reads[id] = TabMapPoll.merge(reads[id], r) },
            )
        }
    }
    val title = tab.name.ifBlank { Spaces.nameOf(layout, agents.map { it.agent }, spaceId) }
    val subtitle = listOfNotNull(machineName.takeIf { it.isNotBlank() }, "${tiles.size} panes".takeIf { tiles.isNotEmpty() }).joinToString(" · ")
    TabMapContent(
        title = title, subtitle = subtitle,
        tiles = tiles.map { t ->
            val r = reads[t.terminalId]
            TabTileUi(
                ref = t.row?.ref,
                name = t.row?.let { Format.displayName(it.agent) }.orEmpty(),
                state = t.row?.agent?.state ?: dev.dickey.herdroid.backend.AgentState.None,
                stateLabel = t.row?.let { Format.stateLabel(it.agent) }.orEmpty(),
                lines = r?.lines.orEmpty(),
                stale = r?.stale == true,
            )
        },
        onBack = onBack, onOpen = onOpen,
    )
}
