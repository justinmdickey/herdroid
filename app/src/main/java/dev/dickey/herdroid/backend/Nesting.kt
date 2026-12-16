package dev.dickey.herdroid.backend

/**
 * Helpers nested under the terminal that started them (herdr-core `Terminal.parent`), the way the Herdr desktop app does it.
 *
 * A helper whose parent is on the list and alive is not a row of its own: it sits under the parent. A helper that is pinned keeps its own
 * row, and so does one whose parent is gone, finished, hidden by the search or part of a loop. The parent takes on its most urgent live
 * descendant for ordering: a helper that needs you moves the parent up with it, so a blocked helper cannot hide inside a quiet parent.
 * As on the desktop, a helper's error counts as blocked and a finished helper counts as idle.
 */
object Nesting {
    /** The live descendant that makes a parent more urgent than it is itself, and the state the parent is sorted as. */
    data class Promotion(val helper: AgentRow, val state: AgentState)

    class Plan(
        /** The rows that have their own place in the list, with promoted states applied, for [AgentSort] to order. */
        val top: List<AgentRow>,
        /** The same rows as they really are, by ref: what the screen draws. */
        val original: Map<AgentRef, AgentRow>,
        /** Each parent's helpers, most urgent first. Only live ones unless finished terminals are shown. */
        val helpers: Map<AgentRef, List<AgentRow>>,
        val promoted: Map<AgentRef, Promotion>,
    )

    /** How a helper's state weighs on its parent. */
    private fun asHelper(s: AgentState) = when (s) { AgentState.Error -> AgentState.Blocked; AgentState.Done -> AgentState.Idle; else -> s }

    fun plan(rows: List<AgentRow>, showFinished: Boolean): Plan {
        val byRef = rows.associateBy { it.ref }
        fun parentOf(r: AgentRow): AgentRow? =
            r.agent.parentId?.let { byRef[AgentRef(r.agent.machineId, it)] }?.takeIf { it.ref != r.ref && it.agent.live }
        fun inLoop(r: AgentRow): Boolean {
            val seen = hashSetOf(r.ref)
            var cur = r
            while (true) { cur = parentOf(cur) ?: return false; if (!seen.add(cur.ref)) return true }
        }
        val nestedUnder = HashMap<AgentRef, AgentRef>()
        for (r in rows) {
            val p = parentOf(r) ?: continue
            if (r.agent.pinned || inLoop(r)) continue
            nestedUnder[r.ref] = p.ref
        }
        val children = HashMap<AgentRef, MutableList<AgentRow>>()
        for (r in rows) {
            val p = nestedUnder[r.ref] ?: continue
            // A finished helper of a live parent stays out of sight unless finished terminals are shown.
            if (r.agent.live || showFinished) children.getOrPut(p) { mutableListOf() } += r
        }

        // The most urgent live descendant of each row, and what the row counts as. Memoised, and safe on any parent data.
        val memo = HashMap<AgentRef, Promotion?>()
        fun urgent(r: AgentRow): Promotion? = memo.getOrPut(r.ref) {
            var best: Promotion? = null
            for (c in children[r.ref].orEmpty()) {
                if (!c.agent.live) continue
                val own = asHelper(c.agent.state)
                val viaChild = urgent(c)
                // A descendant counts as what the child itself shows: its own state, or the more urgent one it carries.
                val cand = if (viaChild != null && AgentSort.rank(viaChild.state) < AgentSort.rank(own)) Promotion(viaChild.helper, viaChild.state) else Promotion(c, own)
                if (best == null || better(cand, best)) best = cand
            }
            best?.takeIf { AgentSort.rank(it.state) < AgentSort.rank(r.agent.state) }
        }
        fun effective(r: AgentRow): AgentState = urgent(r)?.state ?: r.agent.state
        fun since(r: AgentRow) = urgent(r)?.helper?.agent?.sinceMs ?: r.agent.sinceMs

        val ordered = children.mapValues { (_, l) ->
            l.sortedWith(Comparator { a, b ->
                val c = AgentSort.rank(effective(a)).compareTo(AgentSort.rank(effective(b)))
                if (c != 0) c else (since(b) ?: 0L).compareTo(since(a) ?: 0L).let { if (it != 0) it else a.agent.name.compareTo(b.agent.name, ignoreCase = true) }
            })
        }
        val hidden = rows.filter { r -> r.ref in nestedUnder }.map { it.ref }.toSet()
        val top = rows.filter { it.ref !in hidden }
        val promoted = top.mapNotNull { r -> urgent(r)?.let { r.ref to it } }.toMap()
        val sortRows = top.map { r ->
            promoted[r.ref]?.let { p -> r.copy(agent = r.agent.copy(state = p.state, sinceMs = p.helper.agent.sinceMs)) } ?: r
        }
        // Rows that are helpers further down need their promotion too, for the screen.
        val allPromoted = HashMap(promoted)
        for (r in rows) if (r.ref in hidden) urgent(r)?.let { allPromoted[r.ref] = it }
        return Plan(sortRows, top.associateBy { it.ref }, ordered, allPromoted)
    }

    private fun better(a: Promotion, b: Promotion): Boolean {
        val c = AgentSort.rank(a.state).compareTo(AgentSort.rank(b.state))
        return if (c != 0) c < 0 else (a.helper.agent.sinceMs ?: 0L) > (b.helper.agent.sinceMs ?: 0L)
    }
}
