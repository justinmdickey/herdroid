package dev.dickey.herdroid.ui.spaces

import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.backend.SortMode
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.data.Machine

/** The rows grouped into spaces, plus the nested-helper plan they came from (the space screen draws helpers from it). */
class SpaceBoard(val groups: List<SpaceGroup>, val view: InboxView.Items?) {
    companion object {
        fun of(rows: List<AgentRow>, layouts: Map<String, SpaceLayout?>, machines: List<Machine>, showFinished: Boolean): SpaceBoard {
            val view = InboxView.of(rows, hasMachines = machines.isNotEmpty(), showFinished = showFinished, mode = SortMode.Priority) as? InboxView.Items
            val top = view?.let { it.reporting + it.other }.orEmpty()
            val groups = Spaces.groups(top, view?.helpers.orEmpty(), layouts, machines.map { it.id to it.name })
            return SpaceBoard(groups, view)
        }
    }
}
