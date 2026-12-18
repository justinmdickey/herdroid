package dev.dickey.herdroid.ui.spaces

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.ui.agents.AgentFilter

/**
 * The Spaces tab's search, on top of [AgentFilter] (never a copy of it): a card is kept when the space itself matches - its name,
 * folder or machine - and then every agent inside is shown, or when any agent inside matches, and then only the matching agents
 * (helpers only under a kept parent, and only the matching ones). Order is the order the cards and rows came in; a card whose
 * last agent is gone is gone.
 */
object SpacesFilter {
    /** The kept cards and the helpers of the kept rows (only the ones that match). */
    class Result(val groups: List<SpaceGroup>, val helpers: Map<AgentRef, List<AgentRow>>)

    fun apply(groups: List<SpaceGroup>, helpers: Map<AgentRef, List<AgentRow>>, filter: AgentFilter): Result {
        if (!filter.active) return Result(groups, helpers)
        val out = ArrayList<SpaceGroup>()
        val kids = HashMap<AgentRef, List<AgentRow>>()
        for (g in groups) {
            if (filter.matches(listOf(g.name, g.folder, g.machineName).joinToString("\n"))) {
                out += g
                kids.putAll(helpers.filterKeys { k -> g.rows.any { it.ref == k } })   // the space itself matched: everything inside passes through
                continue
            }
            // A row stays when it or one of its helpers matches, so a matching helper keeps its parent card.
            val rows = g.rows.filter { r -> filter.matches(r) || helpers[r.ref].orEmpty().any { filter.matches(it) } }
            if (rows.isEmpty()) continue
            val kept = helpers.filterKeys { k -> rows.any { it.ref == k } }.mapValues { (_, v) -> v.filter { filter.matches(it) } }
            kids.putAll(kept)
            out += g.copy(rows = rows, needsYou = AgentSort.needsYou(rows) + kept.values.sumOf { AgentSort.needsYou(it) })
        }
        return Result(out, kids)
    }
}