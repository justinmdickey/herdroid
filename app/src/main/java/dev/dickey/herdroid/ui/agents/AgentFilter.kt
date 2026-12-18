package dev.dickey.herdroid.ui.agents

import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.ui.Format

/**
 * The Agents tab's search and chips, applied before grouping so the order stays what it was (blocked first).
 * [query] matches every word, case- and accent-insensitively, against name, task or title, folder, program, the blocked message,
 * machine, state, and the agent's space and tab names. [needsYouOnly] keeps what waits on you (blocked, error, unread done);
 * [machineId] keeps one machine. Also used by the Spaces tab to match the agents inside its cards.
 */
data class AgentFilter(val query: String = "", val needsYouOnly: Boolean = false, val machineId: String? = null) {
    val active: Boolean get() = query.isNotBlank() || needsYouOnly || machineId != null

    fun apply(rows: List<AgentRow>): List<AgentRow> {
        if (!active) return rows
        val words = fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        return rows.filter { r ->
            (machineId == null || r.agent.machineId == machineId) &&
                (!needsYouOnly || r.agent.live && (r.agent.state == dev.dickey.herdroid.backend.AgentState.Blocked || r.agent.state == dev.dickey.herdroid.backend.AgentState.Error || r.agent.unread)) &&
                words.all { w -> fold(haystack(r)).contains(w) }
        }
    }

    private fun haystack(r: AgentRow): String {
        val a = r.agent
        val sp = r.space
        return listOf(a.name, a.task, a.title, a.cwd, a.app, a.programKind?.label.orEmpty(), a.message, r.machineName, sp?.name.orEmpty(), sp?.tabName.orEmpty(), Format.stateLabel(a), a.state.name).joinToString("\n")
    }

    /** Lower case without accents, so "cafe" finds "café". */
    private fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { java.lang.Character.getType(it).toInt() != java.lang.Character.NON_SPACING_MARK.toInt() }
}
