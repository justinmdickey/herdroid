package dev.dickey.herdroid.backend

/** What the Agents tab shows: decided here so a test pins it, drawn by the screen. */
sealed interface InboxView {
    /** Nothing saved yet: the screen offers Add a machine. */
    data object NoMachines : InboxView

    /** Machines exist but no terminal does: the screen says how to start one. */
    data object Empty : InboxView

    /** [reporting] first (what needs you), then the quieter [other] group. At least one of them is not empty. */
    data class Items(val reporting: List<AgentRow>, val other: List<AgentRow>) : InboxView

    companion object {
        fun of(rows: List<AgentRow>, hasMachines: Boolean, showFinished: Boolean, mode: SortMode = SortMode.Priority): InboxView {
            if (!hasMachines) return NoMachines
            val g = AgentSort.groups(rows, showFinished, mode)
            return if (g.reporting.isEmpty() && g.other.isEmpty()) Empty else Items(g.reporting, g.other)
        }
    }
}
