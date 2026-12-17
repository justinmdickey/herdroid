package dev.dickey.herdroid.ui.spaces

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState

/** One agent on a space card; [helper] = it stands under the agent that started it. */
data class SpaceLine(val row: AgentRow, val helper: Boolean = false) {
    val waits: Boolean get() = SpaceLines.waits(row)
}

/** Which agents a space card on the Spaces tab lists. */
object SpaceLines {
    /** How many agents one card lists before "N more". */
    const val MAX = 5

    fun waits(r: AgentRow) = r.agent.live && r.agent.state == AgentState.Blocked

    /** The first [MAX] of [rows], and every agent that waits on you wherever it is: further down, or a helper ([helpers]) of one that does not. */
    fun of(rows: List<AgentRow>, helpers: Map<AgentRef, List<AgentRow>>): List<SpaceLine> = rows.flatMapIndexed { i, r ->
        val under = waitingUnder(r, helpers, HashSet())
        if (i < MAX || waits(r) || under.isNotEmpty()) listOf(SpaceLine(r)) + under.map { SpaceLine(it, helper = true) } else emptyList()
    }

    private fun waitingUnder(r: AgentRow, helpers: Map<AgentRef, List<AgentRow>>, seen: MutableSet<AgentRef>): List<AgentRow> =
        if (!seen.add(r.ref)) emptyList() else helpers[r.ref].orEmpty().flatMap { h -> listOf(h).filter(::waits) + waitingUnder(h, helpers, seen) }
}
