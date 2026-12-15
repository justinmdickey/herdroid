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

    @Test fun `inbox hides terminals without status unless show all, and never finished ones`() {
        val rows = listOf(row("a", AgentState.Working), row("shell", AgentState.None), row("gone", AgentState.Working, live = false))
        assertEquals(listOf("a"), AgentSort.inbox(rows, showAll = false).map { it.agent.id })
        assertEquals(listOf("a", "shell"), AgentSort.inbox(rows, showAll = true).map { it.agent.id })
    }

    @Test fun `needs you counts blocked and error only`() {
        val rows = listOf(row("a", AgentState.Blocked), row("b", AgentState.Error), row("c", AgentState.Done), row("d", AgentState.Blocked, live = false))
        assertEquals(2, AgentSort.needsYou(rows))
    }

    @Test fun `agent refs round trip`() {
        val r = AgentRef("m1", "box/t7")
        assertEquals(r, AgentRef.decode(r.encode()))
        assertEquals(null, AgentRef.decode("nobar"))
    }
}
