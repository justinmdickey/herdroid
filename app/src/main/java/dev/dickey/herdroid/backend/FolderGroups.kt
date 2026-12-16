package dev.dickey.herdroid.backend

/** One project folder on one machine and the agents in it (the "Grouped by folder" list). */
data class FolderGroup(
    val key: String,
    /** The last part of the folder ("app"), or "No folder". */
    val name: String,
    /** "~/work/app" */
    val path: String,
    val machineId: String,
    val machineName: String,
    val rows: List<AgentRow>,
    /** How many of [rows] wait on you (blocked, error, finished and unread). */
    val needsYou: Int,
) {
    /** Sessions without a folder: listed last. */
    val noFolder: Boolean get() = dir.isEmpty()

    /** The folder to ask git about; empty when the agents have no folder. */
    val dir: String get() = rows.firstOrNull()?.agent?.cwd?.trimEnd('/').orEmpty()
}

object FolderGroups {
    /**
     * Groups the list's top-level rows by (machine, folder). The most urgent group comes first, the rows inside keep their order
     * (pinned first, then by urgency), groups with equal urgency keep the order the rows had.
     */
    fun of(rows: List<AgentRow>): List<FolderGroup> {
        val by = LinkedHashMap<String, MutableList<AgentRow>>()
        for (r in rows) by.getOrPut(GitStatusCache.key(r.agent.machineId, r.agent.cwd)) { ArrayList() } += r
        fun rank(l: List<AgentRow>) = l.minOf { if (!it.agent.live) 6 else AgentSort.rank(it.agent.state) }
        return by.entries.map { (k, l) ->
            val a = l.first().agent
            FolderGroup(
                key = k, name = Folders.name(a.cwd).ifEmpty { "No folder" }, path = Folders.short(a.cwd).ifEmpty { "" },
                machineId = a.machineId, machineName = l.first().machineName, rows = l,
                needsYou = AgentSort.needsYou(l),
            )
        }.sortedWith(compareBy<FolderGroup> { it.noFolder }.thenBy { g -> rank(g.rows) })
    }
}
