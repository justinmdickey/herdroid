package dev.dickey.herdroid.backend

/**
 * The inbox order. What needs you comes first: blocked, then errors, then done, then working, then idle, then agents that
 * never reported (those are listed apart, see [groups]). Inside a group the one that changed state most recently is on top; ties by machine, then name, then id.
 */
/** How the Agents list is ordered: by priority (today's order), grouped under each machine, or grouped by project folder. */
enum class SortMode(val label: String) { Priority("Priority"), Grouped("Grouped by machine"), Folder("Grouped by folder") }

object AgentSort {
    fun rank(s: AgentState) = when (s) {
        AgentState.Blocked -> 0
        AgentState.Error -> 1
        AgentState.Done -> 2
        AgentState.Working -> 3
        AgentState.Idle -> 4
        AgentState.None -> 5
    }

    val comparator: Comparator<AgentRow> = Comparator { a, b ->
        val r = rank(a.agent.state).compareTo(rank(b.agent.state))
        if (r != 0) return@Comparator r
        val t = (b.agent.sinceMs ?: 0L).compareTo(a.agent.sinceMs ?: 0L)
        if (t != 0) return@Comparator t
        val m = a.machineName.compareTo(b.machineName, ignoreCase = true)
        if (m != 0) return@Comparator m
        val n = a.agent.name.compareTo(b.agent.name, ignoreCase = true)
        if (n != 0) n else a.agent.id.compareTo(b.agent.id)
    }

    fun sort(rows: List<AgentRow>): List<AgentRow> = rows.sortedWith(comparator)

    /** The two groups of the Agents list. */
    data class Groups(val reporting: List<AgentRow>, val other: List<AgentRow>)

    /**
     * What the list shows. [Groups.reporting]: live terminals that report a status, ordered by [comparator]. [Groups.other]:
     * live terminals that never reported one (a shell, a program with no Herdr integration) by machine, name and id, then,
     * only when [showFinished], the ended ones. A terminal is in exactly one group.
     */
    fun groups(rows: List<AgentRow>, showFinished: Boolean, mode: SortMode = SortMode.Priority): Groups {
        val live = rows.filter { it.agent.live }
        val quiet = Comparator<AgentRow> { a, b ->
            val m = a.machineName.compareTo(b.machineName, ignoreCase = true)
            if (m != 0) return@Comparator m
            val n = a.agent.name.compareTo(b.agent.name, ignoreCase = true)
            if (n != 0) n else a.agent.id.compareTo(b.agent.id)
        }
        val finished = if (showFinished) rows.filter { !it.agent.live }.sortedWith(quiet) else emptyList()
        // Pinned first (`herdr.pinned`), then the usual order; Grouped puts each machine's agents together before that order applies.
        val byMachine = Comparator<AgentRow> { a, b -> a.machineName.compareTo(b.machineName, ignoreCase = true) }
        fun pinnedFirst(l: List<AgentRow>) = l.filter { it.agent.pinned } + l.filter { !it.agent.pinned }
        val reporting = live.filter { it.agent.state != AgentState.None }
        return Groups(
            reporting = pinnedFirst(if (mode == SortMode.Grouped) reporting.sortedWith(byMachine.then(comparator)) else sort(reporting)),
            other = pinnedFirst(live.filter { it.agent.state == AgentState.None }.sortedWith(quiet)) + finished,
        )
    }

    /** How many agents wait on the user: the badge number. Blocked, error, and finished turns nobody has looked at (where the seen state is shared). */
    fun needsYou(rows: List<AgentRow>): Int = rows.count { it.agent.live && (it.agent.state == AgentState.Blocked || it.agent.state == AgentState.Error || it.agent.unread) }
}
