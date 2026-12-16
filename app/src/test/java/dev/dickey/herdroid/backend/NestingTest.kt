package dev.dickey.herdroid.backend

import dev.dickey.herdroid.notify.AlertEvent
import dev.dickey.herdroid.notify.AlertTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Helpers nested under the terminal that started them (herdr-core `Terminal.parent`), like the desktop app. */
class NestingTest {
    private fun row(id: String, state: AgentState, parent: String? = null, since: Long = 1_000, live: Boolean = true, pinned: Boolean = false, machine: String = "m") =
        AgentRow(Agent(machine, id, id, state = state, parentId = parent, sinceMs = since, live = live, pinned = pinned, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null), "Box")

    private fun view(vararg r: AgentRow, showFinished: Boolean = false) =
        InboxView.of(r.toList(), hasMachines = true, showFinished = showFinished) as InboxView.Items

    /** The acceptance case: one parent, three helpers, one helper blocked. */
    private val demoTree = arrayOf(
        row("release", AgentState.Working),
        row("changelog", AgentState.Working, "release"),
        row("publish", AgentState.Blocked, "release", since = 5_000),
        row("smoke", AgentState.Idle, "release"),
        row("other", AgentState.Idle),
    )

    @Test fun `helpers are not rows of their own, they sit under their parent`() {
        val v = view(*demoTree)
        assertEquals(listOf("release", "other"), (v.reporting + v.other).map { it.agent.id }.sortedBy { if (it == "release") 0 else 1 })
        assertEquals(setOf("changelog", "publish", "smoke"), v.helpers.getValue(AgentRef("m", "release")).map { it.agent.id }.toSet())
    }

    @Test fun `a blocked helper makes the parent sort as blocked and names the helper`() {
        val v = view(*demoTree)
        assertEquals("release first, above the idle one", listOf("release", "other"), v.reporting.map { it.agent.id })
        val p = v.promoted.getValue(AgentRef("m", "release"))
        assertEquals("publish", p.helper.agent.id); assertEquals(AgentState.Blocked, p.state)
        assertEquals("the parent's own state is shown as it is", AgentState.Working, v.reporting.first().agent.state)
        assertEquals("most urgent helper first", "publish", v.helpers.getValue(AgentRef("m", "release")).first().agent.id)
    }

    @Test fun `without a blocked helper nothing is promoted`() {
        val v = view(row("p", AgentState.Idle), row("h", AgentState.Working, "p"))
        // a working helper does make an idle parent more urgent: it sorts as working
        assertEquals(AgentState.Working, v.promoted.getValue(AgentRef("m", "p")).state)
        val calm = view(row("p", AgentState.Working), row("h", AgentState.Idle, "p"))
        assertTrue(calm.promoted.isEmpty())
    }

    @Test fun `a helper's error counts as blocked and its finished turn as idle`() {
        val err = view(row("p", AgentState.Idle), row("h", AgentState.Error, "p"))
        assertEquals(AgentState.Blocked, err.promoted.getValue(AgentRef("m", "p")).state)
        val done = view(row("p", AgentState.Working), row("h", AgentState.Done, "p"))
        assertTrue(done.promoted.isEmpty())
    }

    @Test fun `a quiet shell with a blocked helper moves up into the reporting group`() {
        val v = view(row("shell", AgentState.None), row("h", AgentState.Blocked, "shell"))
        assertEquals(listOf("shell"), v.reporting.map { it.agent.id }); assertTrue(v.other.isEmpty())
    }

    @Test fun `blocked deep down reaches the top, through a middle helper`() {
        val v = view(row("a", AgentState.Idle), row("b", AgentState.Idle, "a"), row("c", AgentState.Blocked, "b"))
        assertEquals(listOf("a"), v.reporting.map { it.agent.id })
        assertEquals("c", v.promoted.getValue(AgentRef("m", "a")).helper.agent.id)
        assertEquals("c", v.promoted.getValue(AgentRef("m", "b")).helper.agent.id)
        assertEquals(listOf("c"), v.helpers.getValue(AgentRef("m", "b")).map { it.agent.id })
    }

    @Test fun `a pinned helper keeps its own row`() {
        val v = view(row("p", AgentState.Working), row("h", AgentState.Working, "p", pinned = true))
        assertEquals(listOf("h", "p"), v.reporting.map { it.agent.id })
        assertTrue(v.helpers.isEmpty())
    }

    @Test fun `a helper whose parent is missing, finished or in a loop is an ordinary row`() {
        val orphan = view(row("h", AgentState.Working, "gone"))
        assertEquals(listOf("h"), orphan.reporting.map { it.agent.id })
        val deadParent = view(row("p", AgentState.Working, live = false), row("h", AgentState.Working, "p"))
        assertEquals(listOf("h"), deadParent.reporting.map { it.agent.id })
        val loop = view(row("a", AgentState.Working, "b"), row("b", AgentState.Working, "a"))
        assertEquals(setOf("a", "b"), loop.reporting.map { it.agent.id }.toSet())
        val self = view(row("a", AgentState.Working, "a"))
        assertEquals(listOf("a"), self.reporting.map { it.agent.id })
    }

    @Test fun `another machine's terminal with the same id is not the parent`() {
        val v = view(row("t1", AgentState.Working, machine = "x"), row("t2", AgentState.Working, "t1", machine = "y"))
        assertEquals(2, v.reporting.size); assertTrue(v.helpers.isEmpty())
    }

    @Test fun `finished helpers stay out of sight unless finished terminals are shown`() {
        val rows = arrayOf(row("p", AgentState.Working), row("h", AgentState.Idle, "p", live = false))
        val hidden = view(*rows)
        assertTrue(hidden.helpers.isEmpty()); assertEquals(listOf("p"), (hidden.reporting + hidden.other).map { it.agent.id })
        val shown = view(*rows, showFinished = true)
        assertEquals(listOf("h"), shown.helpers.getValue(AgentRef("m", "p")).map { it.agent.id })
        assertNull("a finished helper does not raise the parent", shown.promoted[AgentRef("m", "p")])
    }

    @Test fun `the alert still names the helper, not the parent`() {
        val rows = demoTree.toList()
        val t = AlertTracker()
        t.observe(rows.map { if (it.agent.id == "publish") it.copy(agent = it.agent.copy(state = AgentState.Working, kind = null)) else it })
        val e = t.observe(rows).filterIsInstance<AlertEvent.Blocked>().single()
        assertEquals("publish", e.row.agent.id)
    }
}
