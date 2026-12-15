package dev.dickey.herdroid.backend

/**
 * The inbox order. What needs you comes first: blocked, then errors, then done, then working, then idle, then agents that
 * never reported. Inside a group the one that changed state most recently is on top; ties by machine, then name, then id.
 */
object AgentSort {
    private fun rank(s: AgentState) = when (s) {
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

    /** The inbox: agents that report a status, or everything when [showAll]. Finished terminals never show. */
    fun inbox(rows: List<AgentRow>, showAll: Boolean): List<AgentRow> =
        sort(rows.filter { it.agent.live && (showAll || it.agent.state != AgentState.None) })

    /** How many agents wait on the user: the badge number. */
    fun needsYou(rows: List<AgentRow>): Int = rows.count { it.agent.live && (it.agent.state == AgentState.Blocked || it.agent.state == AgentState.Error) }
}
