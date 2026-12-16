package dev.dickey.herdroid.ui.agents

import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.ui.Format

/**
 * The Agents tab's search and chips, applied before grouping so the order stays what it was (blocked first).
 * [query] matches every word, case-insensitively, against name, task or title, folder, program, the blocked message, machine and state.
 * [needsYouOnly] keeps what waits on you (blocked, error, unread done); [machineId] keeps one machine.
 */
data class AgentFilter(val query: String = "", val needsYouOnly: Boolean = false, val machineId: String? = null) {
    val active: Boolean get() = query.isNotBlank() || needsYouOnly || machineId != null

    fun apply(rows: List<AgentRow>): List<AgentRow> {
        if (!active) return rows
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return rows.filter { r ->
            (machineId == null || r.agent.machineId == machineId) &&
                (!needsYouOnly || r.agent.live && (r.agent.state == dev.dickey.herdroid.backend.AgentState.Blocked || r.agent.state == dev.dickey.herdroid.backend.AgentState.Error || r.agent.unread)) &&
                words.all { w -> haystack(r).contains(w) }
        }
    }

    private fun haystack(r: AgentRow): String {
        val a = r.agent
        return listOf(a.name, a.task, a.cwd, a.app, a.message, r.machineName, Format.stateLabel(a), a.state.name).joinToString("\n").lowercase()
    }
}
