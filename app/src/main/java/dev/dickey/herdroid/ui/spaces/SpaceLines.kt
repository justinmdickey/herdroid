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

    /**
     * The first [MAX] of [rows], and every agent that waits on you wherever it is: further down, or a helper ([helpers]) of one that does not.
     * Helpers stand under their parent, all of them unless the user folded the parent ([folded], keys from [AgentRef.encode]); under a
     * folded parent only the ones that wait on you.
     */
    fun of(rows: List<AgentRow>, helpers: Map<AgentRef, List<AgentRow>>, folded: Set<String> = emptySet()): List<SpaceLine> = rows.flatMapIndexed { i, r ->
        val under = helpersUnder(r, helpers, folded, HashSet())
        if (i < MAX || waits(r) || under.isNotEmpty()) listOf(SpaceLine(r)) + under.map { SpaceLine(it, helper = true) } else emptyList()
    }

    private fun helpersUnder(r: AgentRow, helpers: Map<AgentRef, List<AgentRow>>, folded: Set<String>, seen: MutableSet<AgentRef>): List<AgentRow> {
        if (!seen.add(r.ref)) return emptyList()
        val open = r.ref.encode() !in folded
        return helpers[r.ref].orEmpty().flatMap { h -> listOf(h).filter { open || waits(it) } + helpersUnder(h, helpers, folded, seen) }
    }
}
