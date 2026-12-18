package dev.dickey.herdroid.ui.agents

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.SpacePlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFilterTest {
    private fun row(id: String, name: String, machine: String = "m1", mname: String = "box", state: AgentState = AgentState.Working, cwd: String = "", task: String = "", app: String = "", message: String = "", seen: Boolean = false, title: String = "", space: SpacePlace? = null) =
        AgentRow(Agent(machineId = machine, id = id, name = name, state = state, cwd = cwd, task = task, app = app, message = message, title = title, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null), mname, space)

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
    @Test fun `the space and tab names match`() {
        val inSpace = rows + row("5", "dep", space = SpacePlace("s1", "billing-api", "tb1", "Deploy train"))
        assertEquals(listOf("5"), AgentFilter(query = "billing").apply(inSpace).map { it.agent.id })
        assertEquals(listOf("5"), AgentFilter(query = "deploy").apply(inSpace).map { it.agent.id })
        assertEquals(emptyList<String>(), AgentFilter(query = "nothing here").apply(inSpace).map { it.agent.id })
    }
    @Test fun `the raw title matches, not only the task`() {
        val titled = rows + row("5", "fixer", task = "working", title = "Rebuild the search index")
        assertEquals(listOf("5"), AgentFilter(query = "search index").apply(titled).map { it.agent.id })
    }
    @Test fun `the program's friendly name matches`() = assertEquals(listOf("2"), ids(AgentFilter(query = "CLAUDE CODE")))
    @Test fun `accents do not matter`() {
        val cafe = rows + row("5", "menus", cwd = "/home/me/Café-deluxe")
        assertEquals(listOf("5"), AgentFilter(query = "cafe").apply(cafe).map { it.agent.id })
        assertEquals(listOf("5"), AgentFilter(query = "CAFÉ").apply(cafe).map { it.agent.id })
    }
    @Test fun `a folder fragment with a slash works`() {
        val api = rows + row("5", "svc", cwd = "/home/me/api/src/server")
        assertEquals(listOf("5"), AgentFilter(query = "api/src").apply(api).map { it.agent.id })
        assertEquals(emptyList<String>(), AgentFilter(query = "api/test").apply(api).map { it.agent.id })
    }
    @Test fun `thirty agents, a folder fragment narrows and keeps the order`() {
        val many = (1..30).map { i ->
            val dir = if (i % 3 == 0) "/home/me/work/svc-api" else "/home/me/work/svc-$i"
            val state = if (i == 30) AgentState.Blocked else AgentState.Working
            row("a$i", "svc-$i", cwd = dir, state = state, message = if (state == AgentState.Blocked) "approve?" else "")
        }
        val found = AgentFilter(query = "svc-api").apply(many)
        assertEquals(listOf("a3", "a6", "a9", "a12", "a15", "a18", "a21", "a24", "a27", "a30"), found.map { it.agent.id })
        // The blocked one (a30) stays where the order put it: filtered rows keep today's order, blocked first after sorting.
        val sorted = AgentSort.groups(found, false).reporting
        assertEquals("a30", sorted.first().agent.id)
        assertEquals(many.filter { it.agent.cwd.contains("svc-api") }, found)   // the same rows, in the same order
    }
    @Test fun `a blank query is no filter and the list keeps its blocked-first order`() {
        assertFalse(AgentFilter(query = "  ").active)
        assertTrue(AgentFilter(query = "x").active)
        val sorted = AgentSort.groups(AgentFilter(query = "o").apply(rows), false).reporting
        assertEquals("3", sorted.first().agent.id)
    }
}
