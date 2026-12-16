package dev.dickey.herdroid.backend

/** What the Agents tab shows: decided here so a test pins it, drawn by the screen. */
sealed interface InboxView {
    /** Nothing saved yet: the screen offers Add a machine. */
    data object NoMachines : InboxView

    /** Machines exist but no terminal does: the screen says how to start one. */
    data object Empty : InboxView

    /** [reporting] first (what needs you), then the quieter [other] group. At least one of them is not empty. */
    data class Items(
        val reporting: List<AgentRow>,
        val other: List<AgentRow>,
        /** Helpers under each parent that is in the lists above (or under another helper): see [Nesting]. */
        val helpers: Map<AgentRef, List<AgentRow>> = emptyMap(),
        /** For a parent: the helper that makes it more urgent than it is, so the card can name it. */
        val promoted: Map<AgentRef, Nesting.Promotion> = emptyMap(),
    ) : InboxView

    companion object {
        fun of(rows: List<AgentRow>, hasMachines: Boolean, showFinished: Boolean, mode: SortMode = SortMode.Priority): InboxView {
            if (!hasMachines) return NoMachines
            val plan = Nesting.plan(rows, showFinished)
            val g = AgentSort.groups(plan.top, showFinished, mode)
            fun real(l: List<AgentRow>) = l.map { plan.original[it.ref] ?: it }
            return if (g.reporting.isEmpty() && g.other.isEmpty()) Empty else Items(real(g.reporting), real(g.other), plan.helpers, plan.promoted)
        }
    }
}
