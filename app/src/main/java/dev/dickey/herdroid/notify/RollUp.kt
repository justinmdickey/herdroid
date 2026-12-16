package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState

/**
 * The one grouped summary over the per-agent alerts: how many agents need you right now, who they are, and what the rest are doing.
 * Pure, so tests pin the words. Null from [of] when nobody needs you (the summary goes away).
 */
data class RollUp(val blocked: List<AgentRow>, val working: Int, val done: Int) {
    /** "2 need you" / "1 needs you". */
    val title: String get() = if (blocked.size == 1) "1 needs you" else "${blocked.size} need you"

    /** The first agents, one line each: "infra · Laptop · Approve rm -rf build/?". At most [MAX_LINES]; the rest are counted by [more]. */
    val lines: List<String> get() = blocked.take(MAX_LINES).map { line(it) }

    val more: Int get() = (blocked.size - MAX_LINES).coerceAtLeast(0)

    /** "2 need you · 1 working · 3 done", leaving out what is zero. This is the line the system keeps in the collapsed group header, where the title is not shown. */
    val subText: String get() = listOfNotNull(title, working.takeIf { it > 0 }?.let { "$it working" }, done.takeIf { it > 0 }?.let { "$it done" }).joinToString(" · ")

    /** One line for the collapsed summary: the names, "infra, build, +2". */
    val names: String get() = blocked.take(3).joinToString(", ") { AlertText.title(it) } + if (blocked.size > 3) ", +${blocked.size - 3}" else ""

    /** Changes only when the words would: used so a progress tick on an agent does not re-post the summary. */
    val key: String get() = blocked.joinToString("|") { "${it.ref.encode()}:${it.agent.promptKey}:${AlertText.title(it)}:${it.agent.message}" } + "#$working#$done"

    companion object {
        const val MAX_LINES = 5

        fun of(rows: List<AgentRow>): RollUp? {
            val live = rows.filter { it.agent.live }
            val blocked = live.filter { it.agent.state == AgentState.Blocked }
            if (blocked.isEmpty()) return null
            return RollUp(blocked, live.count { it.agent.state == AgentState.Working }, live.count { it.agent.state == AgentState.Done })
        }

        private fun line(r: AgentRow): String {
            val why = r.agent.message.takeIf { it.isNotBlank() } ?: dev.dickey.herdroid.ui.Format.stateLabel(r.agent)
            return "${AlertText.title(r)} · ${r.machineName} · $why"
        }
    }
}
