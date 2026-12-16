package dev.dickey.herdroid.ui.agents

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFilterTest {
    private fun row(id: String, name: String, machine: String = "m1", mname: String = "box", state: AgentState = AgentState.Working, cwd: String = "", task: String = "", app: String = "", message: String = "", seen: Boolean = false) =
        AgentRow(Agent(machineId = machine, id = id, name = name, state = state, cwd = cwd, task = task, app = app, message = message, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null), mname)

    private val rows = listOf(
        row("1", "api", cwd = "/home/me/src/payments", task = "fix the tax bug"),
        row("2", "web", mname = "laptop", machine = "m2", cwd = "/home/me/src/site", app = "claude"),
        row("3", "ops", state = AgentState.Blocked, message = "Run kubectl delete?"),
        row("4", "docs", state = AgentState.Idle, cwd = "/tmp/Notes"),
    )

    private fun ids(f: AgentFilter) = f.apply(rows).map { it.agent.id }

    @Test fun `no filter keeps every row in order`() = assertEquals(listOf("1", "2", "3", "4"), ids(AgentFilter()))
    @Test fun `a folder fragment narrows to the matches, case-insensitively`() { assertEquals(listOf("1"), ids(AgentFilter(query = "PAYMENTS"))); assertEquals(listOf("4"), ids(AgentFilter(query = "notes"))) }
    @Test fun `name task machine app and message all match`() {
        assertEquals(listOf("1"), ids(AgentFilter(query = "tax")))
        assertEquals(listOf("2"), ids(AgentFilter(query = "laptop")))
        assertEquals(listOf("2"), ids(AgentFilter(query = "claude")))
        assertEquals(listOf("3"), ids(AgentFilter(query = "kubectl")))
        assertEquals(listOf("1"), ids(AgentFilter(query = "api")))
    }
    @Test fun `the state words match too`() { assertEquals(listOf("3"), ids(AgentFilter(query = "needs approval"))); assertEquals(listOf("4"), ids(AgentFilter(query = "idle"))) }
    @Test fun `every word must match`() { assertEquals(listOf("2"), ids(AgentFilter(query = "src laptop"))); assertEquals(emptyList<String>(), ids(AgentFilter(query = "src nothing"))) }
    @Test fun `needs you keeps blocked, error and unread done only`() {
        assertEquals(listOf("3"), ids(AgentFilter(needsYouOnly = true)))
        val withDone = rows + row("5", "built", state = AgentState.Done).let { it.copy(agent = it.agent.copy(seenSync = true, turn = 2, seen = 1)) }
        assertEquals(listOf("3", "5"), AgentFilter(needsYouOnly = true).apply(withDone).map { it.agent.id })
    }
    @Test fun `one machine only`() = assertEquals(listOf("2"), ids(AgentFilter(machineId = "m2")))
    @Test fun `filters combine`() = assertEquals(emptyList<String>(), ids(AgentFilter(query = "api", machineId = "m2")))
    @Test fun `a blank query is no filter and the list keeps its blocked-first order`() {
        assertFalse(AgentFilter(query = "  ").active)
        assertTrue(AgentFilter(query = "x").active)
        val sorted = AgentSort.groups(AgentFilter(query = "o").apply(rows), false).reporting
        assertEquals("3", sorted.first().agent.id)
    }
}
