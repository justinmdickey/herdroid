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
        return rows.filter { r ->
            (machineId == null || r.agent.machineId == machineId) &&
                (!needsYouOnly || r.agent.live && (r.agent.state == dev.dickey.herdroid.backend.AgentState.Blocked || r.agent.state == dev.dickey.herdroid.backend.AgentState.Error || r.agent.unread)) &&
                matches(haystack(r))
        }
    }

    /** True when every word of the query appears in [text] (case and accent folded). A blank query matches everything. The Spaces tab matches its cards' own text with this. */
    fun matches(text: String): Boolean = words().all { w -> fold(text).contains(w) }

    /** True when the row's own text (what [apply] searches) matches the query. The Spaces tab matches its rows and helpers with this. */
    fun matches(row: AgentRow): Boolean = matches(haystack(row))

    private fun words(): List<String> = fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun haystack(r: AgentRow): String {
        val a = r.agent
        val sp = r.space
        return listOf(a.name, a.task, a.title, a.cwd, a.app, a.programKind?.label.orEmpty(), a.message, r.machineName, sp?.name.orEmpty(), sp?.tabName.orEmpty(), Format.stateLabel(a), a.state.name).joinToString("\n")
    }

    /** Lower case without accents, so "cafe" finds "café". */
    private fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).filter { java.lang.Character.getType(it).toInt() != java.lang.Character.NON_SPACING_MARK.toInt() }
}
