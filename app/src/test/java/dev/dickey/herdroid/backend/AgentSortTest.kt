package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Test

class AgentSortTest {
    private fun row(id: String, state: AgentState, ms: Long? = 0, machine: String = "m", name: String = id, live: Boolean = true) =
        AgentRow(Agent(machine, id, name, state = state, sinceMs = ms, live = live), machine)

    @Test fun `blocked first, then error, done, working, idle, none`() {
        val rows = listOf(
            row("none", AgentState.None), row("idle", AgentState.Idle), row("work", AgentState.Working),
            row("done", AgentState.Done), row("err", AgentState.Error), row("block", AgentState.Blocked),
        )
        assertEquals(listOf("block", "err", "done", "work", "idle", "none"), AgentSort.sort(rows).map { it.agent.id })
    }

    @Test fun `within a group the newest change is first`() {
        val rows = listOf(row("old", AgentState.Blocked, 100), row("new", AgentState.Blocked, 900), row("mid", AgentState.Blocked, 500))
        assertEquals(listOf("new", "mid", "old"), AgentSort.sort(rows).map { it.agent.id })
    }

    @Test fun `ties break by machine, then name, then id`() {
        val rows = listOf(row("b", AgentState.Idle, 1, "zeta", "x"), row("a", AgentState.Idle, 1, "alpha", "y"), row("c", AgentState.Idle, 1, "alpha", "x"))
        assertEquals(listOf("c", "a", "b"), AgentSort.sort(rows).map { it.agent.id })
    }

    @Test fun `unknown timestamps sort last in their group`() {
        val rows = listOf(row("none", AgentState.Done, null), row("some", AgentState.Done, 5))
        assertEquals(listOf("some", "none"), AgentSort.sort(rows).map { it.agent.id })
    }

    @Test fun `groups put reporting agents on top and quiet terminals in their own group, finished ones only when asked`() {
        val rows = listOf(
            row("a", AgentState.Working), row("shell", AgentState.None), row("gone", AgentState.Working, live = false),
            row("blocked", AgentState.Blocked), row("shell2", AgentState.None, machine = "a"), row("dead-shell", AgentState.None, live = false),
        )
        val g = AgentSort.groups(rows, showFinished = false)
        assertEquals(listOf("blocked", "a"), g.reporting.map { it.agent.id })
        assertEquals(listOf("shell2", "shell"), g.other.map { it.agent.id }) // by machine, then name
        val all = AgentSort.groups(rows, showFinished = true)
        assertEquals(listOf("blocked", "a"), all.reporting.map { it.agent.id })
        assertEquals(listOf("shell2", "shell", "dead-shell", "gone"), all.other.map { it.agent.id }) // finished last
    }

    @Test fun `a terminal is never in both groups`() {
        val rows = listOf(row("x", AgentState.None), row("y", AgentState.Idle))
        val g = AgentSort.groups(rows, showFinished = true)
        assertEquals(emptySet<String>(), g.reporting.map { it.agent.id }.intersect(g.other.map { it.agent.id }.toSet()))
    }

    @Test fun `needs you counts blocked and error only`() {
        val rows = listOf(row("a", AgentState.Blocked), row("b", AgentState.Error), row("c", AgentState.Done), row("d", AgentState.Blocked, live = false))
        assertEquals(2, AgentSort.needsYou(rows))
    }

    @Test fun `needs you also counts unread done where the seen state is shared, not done that was read or the TUI's own done`() {
        fun d(id: String, state: AgentState, sync: Boolean) = AgentRow(Agent("m", id, id, state = state, seenSync = sync), "m")
        val rows = listOf(d("a", AgentState.Done, true), d("b", AgentState.Idle, true), d("c", AgentState.Done, false), d("d", AgentState.Blocked, true))
        assertEquals(2, AgentSort.needsYou(rows))
    }

    @Test fun `agent refs round trip`() {
        val r = AgentRef("m1", "box/t7")
        assertEquals(r, AgentRef.decode(r.encode()))
        assertEquals(null, AgentRef.decode("nobar"))
    }
}

class AgentSortPinTest {
    private fun row(id: String, state: AgentState, machine: String = "m", pinned: Boolean = false) =
        AgentRow(Agent(machine, id, id, state = state, sinceMs = 0, pinned = pinned), machine)

    @Test fun `pinned agents go first and keep the usual order among themselves`() {
        val rows = listOf(row("block", AgentState.Blocked), row("work", AgentState.Working, pinned = true), row("idle", AgentState.Idle, pinned = true), row("err", AgentState.Error))
        assertEquals(listOf("work", "idle", "block", "err"), AgentSort.groups(rows, false).reporting.map { it.agent.id })
    }

    @Test fun `pinned quiet terminals lead their group too`() {
        val rows = listOf(row("a", AgentState.None), row("z", AgentState.None, pinned = true))
        assertEquals(listOf("z", "a"), AgentSort.groups(rows, false).other.map { it.agent.id })
    }

    @Test fun `grouped mode orders by machine, then the usual order, pinned still first`() {
        val rows = listOf(
            row("b1", AgentState.Idle, "beta"), row("a1", AgentState.Working, "alpha"), row("a2", AgentState.Blocked, "alpha"),
            row("b2", AgentState.Blocked, "beta"), row("pin", AgentState.Idle, "beta", pinned = true),
        )
        assertEquals(listOf("pin", "a2", "a1", "b2", "b1"), AgentSort.groups(rows, false, SortMode.Grouped).reporting.map { it.agent.id })
    }

    @Test fun `priority mode is today's order`() {
        val rows = listOf(row("w", AgentState.Working, "a"), row("b", AgentState.Blocked, "z"))
        assertEquals(listOf("b", "w"), AgentSort.groups(rows, false, SortMode.Priority).reporting.map { it.agent.id })
    }
}
