package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpacesTest {
    private fun agent(id: String, machine: String = "m1", cwd: String = "/home/me/app", parent: String? = null, state: AgentState = AgentState.Working, live: Boolean = true, space: String = "", tab: String = "") =
        Agent(machine, id, id, cwd = cwd, state = state, parentId = parent, live = live, spaceId = space, tabId = tab)

    private fun layout(vararg s: SpaceInfo) = SpaceLayout(s.toList(), 3)
    private fun space(id: String, name: String, vararg terminals: String) = SpaceInfo(id, name, "/f/$id", terminals.mapIndexed { i, t -> TabInfo("$id-tab$i", "", listOf(t)) })

    @Test fun `the document places an agent and names its space`() {
        val p = Spaces.places(layout(space("s1", "billing", "t1")), listOf(agent("t1"), agent("t2")))
        assertEquals(SpacePlace("s1", "billing", "s1-tab0"), p["t1"])
        assertNull(p["t2"])
    }

    @Test fun `the place carries the tab's name from the document, empty where the document has none`() {
        val named = layout(SpaceInfo("s1", "billing", "/f/s1", listOf(TabInfo("s1-tab0", "Deploy train", listOf("t1")))))
        assertEquals("Deploy train", Spaces.places(named, listOf(agent("t1")))["t1"]!!.tabName)
        // a terminal the document does not list: its tab name is looked up by tab id in the document
        assertEquals("Deploy train", Spaces.places(named, listOf(agent("t2", space = "s1", tab = "s1-tab0")))["t2"]!!.tabName)
        // a tab the document does not know: no name
        assertEquals("", Spaces.places(named, listOf(agent("t3", space = "s1", tab = "tx")))["t3"]!!.tabName)
    }

    @Test fun `an unnamed space is called after its first agent's folder`() {
        val p = Spaces.places(layout(space("s1", "", "t1")), listOf(agent("t1", cwd = "/home/me/work/api")))
        assertEquals("api", p["t1"]!!.name)
        // no agent running: the space's own folder
        assertEquals("s1", Spaces.groups(emptyList(), emptyMap(), mapOf("m1" to layout(space("s1", "", "tGone"))), listOf("m1" to "Laptop")).single().name)
    }

    @Test fun `a live terminal the document does not list is placed by its label, a finished one is not`() {
        val p = Spaces.places(layout(space("s1", "billing", "t1")), listOf(agent("t1"), agent("t2", space = "sx", tab = "tx"), agent("t3", space = "sx", live = false)))
        assertEquals(SpacePlace("sx", "app", "tx"), p["t2"])
        assertNull(p["t3"])
        // the document wins over a label that disagrees
        assertEquals("s1", Spaces.places(layout(space("s1", "billing", "t1")), listOf(agent("t1", space = "sx")))["t1"]!!.spaceId)
    }

    @Test fun `a helper belongs where its parent does`() {
        val p = Spaces.places(layout(space("s1", "billing", "t1")), listOf(agent("t1"), agent("t2", parent = "t1"), agent("t3", parent = "t2")))
        assertEquals("s1", p["t2"]!!.spaceId); assertEquals("s1", p["t3"]!!.spaceId)
        // a loop in parents does not hang
        assertTrue(Spaces.places(null, listOf(agent("a", parent = "b"), agent("b", parent = "a"))).isEmpty())
    }

    @Test fun `without a readable document only labelled agents have a space`() {
        val p = Spaces.places(null, listOf(agent("t1"), agent("t2", space = "sx")))
        assertEquals(setOf("t2"), p.keys)
    }

    private fun rows(vararg a: Agent, layout: SpaceLayout?): List<AgentRow> {
        val places = Spaces.places(layout, a.toList())
        return a.map { AgentRow(it, if (it.machineId == "m1") "Laptop" else "Server", places[it.id]) }
    }

    @Test fun `groups follow the machines and the document order, with the loose rows last`() {
        val l1 = layout(space("s1", "billing", "t1"), space("s2", "web", "t2", "t3"))
        val l2 = layout(space("s9", "infra", "t1"))
        val all = rows(agent("t1"), agent("t2"), agent("t3"), layout = l1) + rows(agent("t1", "m2"), agent("t2", "m2"), layout = l2)
        val g = Spaces.groups(all, emptyMap(), mapOf("m1" to l1, "m2" to l2), listOf("m1" to "Laptop", "m2" to "Server"))
        assertEquals(listOf("billing", "web", "infra", "No space"), g.map { it.name })
        assertEquals(listOf("t2", "t3"), g[1].rows.map { it.agent.id })
        assertEquals(listOf("t2"), g.last().rows.map { it.agent.id }); assertNull(g.last().id)
        assertEquals("Server", g[2].machineName); assertEquals("m2", g[2].ref!!.machineId)
    }

    @Test fun `a space nobody runs in is still listed and the no-space card goes away when empty`() {
        val l = layout(space("s1", "billing", "tGone"))
        val g = Spaces.groups(emptyList(), emptyMap(), mapOf("m1" to l), listOf("m1" to "Laptop"))
        assertEquals(1, g.size); assertTrue(g[0].rows.isEmpty()); assertEquals(0, g[0].needsYou)
    }

    @Test fun `waiting counts the helpers under the rows too`() {
        val l = layout(space("s1", "billing", "t1"))
        val r = rows(agent("t1"), agent("t2", parent = "t1", state = AgentState.Blocked), layout = l)
        val top = listOf(r[0])
        val g = Spaces.groups(top, mapOf(r[0].ref to listOf(r[1])), mapOf("m1" to l), listOf("m1" to "Laptop")).single()
        assertEquals(1, g.needsYou)
    }

    @Test fun `an agent moves only to the other spaces of its own machine`() {
        val l = layout(space("s1", "billing", "t1"), space("s2", "web", "t2"), space("s3", "", "t3"))
        val agents = listOf(agent("t1"), agent("t2"), agent("t3", cwd = "/home/me/docs"))
        val row = rows(*agents.toTypedArray(), layout = l)[0]
        val t = Spaces.moveTargets(l, agents, row)
        assertEquals(listOf("web", "docs"), t.map { it.name })
        assertEquals(listOf("s2", "s3"), t.map { it.spaceId })
        assertTrue(Spaces.moveTargets(null, agents, row).isEmpty())
    }

    @Test fun `move is offered in a space and out of one, but not without spaces or for a finished loose session`() {
        val l = layout(space("s1", "billing", "t1"))
        val (placed, loose) = rows(agent("t1"), agent("t2"), layout = l)
        assertTrue(Spaces.canMove(placed, true)); assertTrue(Spaces.canMove(loose, true))
        assertEquals(false, Spaces.canMove(placed, false)); assertEquals(false, Spaces.canMove(null, true))
        assertEquals(false, Spaces.canMove(loose.copy(agent = loose.agent.copy(live = false)), true))
    }

    @Test fun `a new space is offered unless the agent and its helpers have theirs alone`() {
        val l = layout(space("s1", "billing", "t1", "t2"), space("s2", "web", "t3"))
        val agents = listOf(agent("t1"), agent("t2", parent = "t1"), agent("t3"), agent("t4"), agent("t5", parent = "t3"))
        val r = rows(*agents.toTypedArray(), layout = l)
        assertEquals(listOf(false, true, false, true, true), r.map { Spaces.canMoveToNew(l, agents, it) })
    }

    @Test fun `a space reference survives being a screen name`() {
        assertEquals(SpaceRef("m1", "sp|x"), SpaceRef.decode(SpaceRef("m1", "sp|x").encode()))
        assertNull(SpaceRef.decode("nope"))
    }
}
