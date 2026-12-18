package dev.dickey.herdroid.backend

/** One tab of a space, as the machine's `herdr-app` document lists it: the terminals in its panes, in tree order. */
data class TabInfo(val id: String, val name: String, val terminals: List<String>)

/** One space of a machine. [name] is empty when the user never named it. */
data class SpaceInfo(val id: String, val name: String, val folder: String, val tabs: List<TabInfo>) {
    val terminals: List<String> get() = tabs.flatMap { it.terminals }
}

/** A machine's spaces as read from its document. [version] is the document version they were read at (0 = never written). */
data class SpaceLayout(val spaces: List<SpaceInfo> = emptyList(), val version: Long = 0)

/** Where one agent lives: its space and tab. [name] is what to show (the space's own name, else its folder's); [tabName] the tab's name from the machine's document, empty where it has none. */
data class SpacePlace(val spaceId: String, val name: String, val tabId: String = "", val tabName: String = "")

/** A space on screen: a machine's id of it, for pushed screens ("space:<machine>|<id>"). */
data class SpaceRef(val machineId: String, val spaceId: String) {
    fun encode() = "$machineId|$spaceId"

    companion object {
        fun decode(s: String): SpaceRef? {
            val i = s.indexOf('|')
            return if (i <= 0 || i == s.lastIndex) null else SpaceRef(s.substring(0, i), s.substring(i + 1))
        }
    }
}

/** One card on the Spaces tab. [id] null = the "No space" card (every machine's loose sessions). */
data class SpaceGroup(
    val machineId: String,
    val machineName: String,
    val id: String?,
    val name: String,
    val folder: String,
    /** The space's top-level rows in the order given; their helpers hang under them. */
    val rows: List<AgentRow>,
    /** How many agents of the space wait on you, helpers included. */
    val needsYou: Int,
) {
    val ref: SpaceRef? get() = id?.let { SpaceRef(machineId, it) }

    /** The folder to ask git about: the space's own folder, else where its first agent runs (a space only a label knows has no folder). */
    val dir: String get() = folder.ifBlank { rows.firstOrNull { it.agent.cwd.isNotBlank() }?.agent?.cwd.orEmpty() }
}

/** Spaces as the app shows them: placing agents (document first, then the `herdr.space` label) and grouping rows for the tab. */
object Spaces {
    const val SPACE_LABEL = "herdr.space"
    const val TAB_LABEL = "herdr.tab"

    /**
     * Which space each agent of one machine is in, by agent id. The document comes first (the pane that holds the terminal); a live
     * terminal no document lists yet but that carries `herdr.space` is placed by its label (Herdr desktop adopts it the same way); a
     * helper without a place of its own belongs where its parent does. A space nobody named is called after its first agent's folder.
     */
    fun places(layout: SpaceLayout?, agents: List<Agent>): Map<String, SpacePlace> {
        val byId = agents.associateBy { it.id }
        class Slot(val id: String, var named: String, var folder: String, val ids: MutableList<String> = mutableListOf())
        val slots = LinkedHashMap<String, Slot>()
        val own = HashMap<String, Triple<String, String, String>>()   // agent id -> (space id, tab id, tab name)
        val tabNames = layout?.spaces.orEmpty().flatMap { s -> s.tabs }.associate { it.id to it.name }
        for (s in layout?.spaces.orEmpty()) {
            val slot = slots.getOrPut(s.id) { Slot(s.id, s.name, s.folder) }
            for (t in s.tabs) for (a in t.terminals) if (a in byId && a !in own) { own[a] = Triple(s.id, t.id, t.name); slot.ids += a }
        }
        for (a in agents) {
            if (a.id in own || !a.live || a.spaceId.isBlank()) continue
            val slot = slots.getOrPut(a.spaceId) { Slot(a.spaceId, "", a.cwd) }
            val tabId = a.tabId.ifBlank { a.spaceId + "-tab" }
            own[a.id] = Triple(a.spaceId, tabId, tabNames[tabId].orEmpty())
            slot.ids += a.id
        }
        fun nameOf(slot: Slot): String {
            if (slot.named.isNotBlank()) return slot.named
            val cwd = slot.ids.firstNotNullOfOrNull { byId[it]?.cwd?.takeIf { c -> c.isNotBlank() } } ?: slot.folder
            return Folders.name(cwd).ifEmpty { "Space" }
        }
        val names = slots.mapValues { nameOf(it.value) }
        fun placeOf(id: String): Triple<String, String, String>? {
            var cur: String? = id
            val seen = HashSet<String>()
            while (cur != null && seen.add(cur)) {
                own[cur]?.let { return it }
                cur = byId[cur]?.parentId
            }
            return null
        }
        val out = HashMap<String, SpacePlace>()
        for (a in agents) placeOf(a.id)?.let { (sid, tid, tname) -> out[a.id] = SpacePlace(sid, names[sid].orEmpty(), tid, tname) }
        return out
    }

    /** The name of one space of [layout] as [places] would show it; "Space" when it is not known. */
    fun nameOf(layout: SpaceLayout?, agents: List<Agent>, spaceId: String): String =
        places(layout, agents).values.firstOrNull { it.spaceId == spaceId }?.name
            ?: layout?.spaces?.firstOrNull { it.id == spaceId }?.let { s -> s.name.ifBlank { Folders.name(s.folder) } }?.ifBlank { null }
            ?: "Space"

    /**
     * The cards of the Spaces tab. [top] are the list's top-level rows (helpers are nested under them, see [Nesting]) in the order they
     * should have inside a space; [helpers] counts for "waits on you". Machines come in the order given, spaces in the order of the
     * machine's document (the desktop's order), then spaces only a label knows. A space with no agent left is still listed. The last
     * card, [SpaceGroup.id] null, holds every row without a space.
     */
    fun groups(
        top: List<AgentRow>,
        helpers: Map<AgentRef, List<AgentRow>>,
        layouts: Map<String, SpaceLayout?>,
        machines: List<Pair<String, String>>,
    ): List<SpaceGroup> {
        fun count(rs: List<AgentRow>): Int = rs.sumOf { r -> AgentSort.needsYou(listOf(r)) + count(helpers[r.ref].orEmpty()) }
        val out = ArrayList<SpaceGroup>()
        for ((mid, mname) in machines) {
            val mine = top.filter { it.agent.machineId == mid && it.space != null }
            val listed = layouts[mid]?.spaces.orEmpty()
            val order = LinkedHashMap<String, SpaceInfo?>()
            listed.forEach { order[it.id] = it }
            mine.forEach { order.getOrPut(it.space!!.spaceId) { null } }
            for ((sid, info) in order) {
                val rows = mine.filter { it.space!!.spaceId == sid }
                // A space the document lists and no agent shows in is an empty one; a label-only space without agents cannot exist.
                val name = rows.firstOrNull()?.space?.name ?: info?.let { s -> s.name.ifBlank { Folders.name(s.folder) } }.orEmpty().ifBlank { "Space" }
                out += SpaceGroup(mid, mname, sid, name, info?.folder.orEmpty(), rows, count(rows))
            }
        }
        val loose = top.filter { it.space == null }
        if (loose.isNotEmpty()) out += SpaceGroup("", "", null, "No space", "", loose, count(loose))
        return out
    }

    /** The ids of every helper under [id] (children, their children...), so a move takes them along. Loop-safe. */
    fun descendants(agents: List<Agent>, id: String): List<String> {
        val out = LinkedHashSet<String>()
        var frontier = listOf(id)
        while (frontier.isNotEmpty()) {
            val next = agents.filter { it.parentId in frontier && it.id != id && out.add(it.id) }.map { it.id }
            frontier = next
        }
        return out.toList()
    }

    /** The spaces a row can move to: those of its own machine's document, except the one it is in. */
    fun moveTargets(layout: SpaceLayout?, agents: List<Agent>, row: AgentRow): List<SpacePlace> {
        val here = row.space?.spaceId
        val names = places(layout, agents).values.associate { it.spaceId to it.name }
        return layout?.spaces.orEmpty().filter { it.id != here }
            .map { SpacePlace(it.id, names[it.id] ?: it.name.ifBlank { Folders.name(it.folder) }.ifBlank { "Space" }) }
    }

    /** Whether "Move to space" is offered for a row. [keepsSpaces] is the server's word ([HerdrBackend.keepsSpaces]); a finished session in no space has nowhere to come from. */
    fun canMove(row: AgentRow?, keepsSpaces: Boolean): Boolean = row != null && keepsSpaces && (row.space != null || row.agent.live)

    /** Whether a new space would change anything: not for an agent that, with its helpers, already has a space to itself (it would only lose its name). */
    fun canMoveToNew(layout: SpaceLayout?, agents: List<Agent>, row: AgentRow): Boolean {
        val here = row.space?.spaceId ?: return true
        val mine = descendants(agents, row.agent.id).toSet() + row.agent.id
        val listed = layout?.spaces?.firstOrNull { it.id == here }?.terminals.orEmpty()
        return listed.any { it !in mine } || places(layout, agents).any { (id, p) -> p.spaceId == here && id !in mine }
    }
}
