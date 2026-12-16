package dev.dickey.herdroid.backend

/** Which agent that needs you comes next, once the one in front of you has been answered. */
object NextWaiting {
    /**
     * The most urgent live agent that waits on you (blocked first, then an error; the longest-waiting first), other than [from].
     * Null when nothing else needs you. [from] is skipped even if its state has not caught up with the answer yet.
     */
    fun pick(rows: List<AgentRow>, from: AgentRef): AgentRow? =
        rows.filter { it.agent.live && it.ref != from && (it.agent.state == AgentState.Blocked || it.agent.state == AgentState.Error) }
            .sortedWith(compareBy<AgentRow> { AgentSort.rank(it.agent.state) }.thenBy { it.agent.sinceMs ?: Long.MAX_VALUE }.thenBy { it.ref.encode() })
            .firstOrNull()
}
