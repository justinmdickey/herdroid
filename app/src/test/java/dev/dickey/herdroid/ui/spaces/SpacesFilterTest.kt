package dev.dickey.herdroid.ui.spaces

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.SpaceGroup
import dev.dickey.herdroid.ui.agents.AgentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SpacesFilterTest {
    private fun row(id: String, machine: String = "m1", mname: String = "Laptop", state: AgentState = AgentState.Working) =
        AgentRow(Agent(machine, id, id, cwd = "/home/me/$id", state = state, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null), mname)

    private val parent = row("p1")
    private val helper = row("h1")
    private val other = row("o1", state = AgentState.Blocked)
    private val group = SpaceGroup("m1", "Laptop", "s1", "billing-api", "~/work/billing", listOf(parent, other), 1)
    private val helpers = mapOf(parent.ref to listOf(helper))
    private val groups = listOf(group, SpaceGroup("m2", "Server", "s2", "infra", "~/infra", listOf(row("i1", "m2", "Server")), 0))

    private fun ids(f: AgentFilter) = SpacesFilter.apply(groups, helpers, f)

    @Test fun `an inactive filter changes nothing`() {
        val r = ids(AgentFilter())
        assertSame(groups, r.groups)
        assertSame(helpers, r.helpers)
    }
    @Test fun `a space matches by its name, folder or machine, and keeps every agent`() {
        for (q in listOf("BILLING", "~/WORK/BILLING", "laptop")) {
            val r = ids(AgentFilter(query = q))
            assertEquals(listOf("s1"), r.groups.map { it.id })
            assertEquals(listOf("p1", "o1"), r.groups.single().rows.map { it.agent.id })
            assertEquals(setOf(parent.ref), r.helpers.keys)   // helpers pass through untouched
        }
    }
    @Test fun `a machine name matches, even the loose card that has none of its own`() {
        val loose = groups + SpaceGroup("", "", null, "No space", "", listOf(row("x1", "m1", "Laptop")), 0)
        val r = SpacesFilter.apply(loose, helpers, AgentFilter(query = "server"))
        assertEquals(listOf("s2"), r.groups.map { it.id })
    }
    @Test fun `an agent matches and only the matching agents stay`() {
        val r = ids(AgentFilter(query = "o1"))
        assertEquals(listOf("s1"), r.groups.map { it.id })
        assertEquals(listOf("o1"), r.groups.single().rows.map { it.agent.id })
    }
    @Test fun `a matching helper keeps its parent card, but only that helper`() {
        val r = ids(AgentFilter(query = "h1"))
        assertEquals(listOf("s1"), r.groups.map { it.id })
        assertEquals(listOf("p1"), r.groups.single().rows.map { it.agent.id })   // the parent stays as the place of its helper
        assertEquals(setOf(parent.ref), r.helpers.keys)
        assertEquals(listOf("h1"), r.helpers.values.single().map { it.agent.id })
    }
    @Test fun `needs you counts are the ones left`() {
        val r = ids(AgentFilter(query = "o1"))   // o1 is blocked and waiting
        assertEquals(1, r.groups.single().needsYou)
        val r2 = ids(AgentFilter(query = "p1"))
        assertEquals(0, r2.groups.single().needsYou)
    }
    @Test fun `a card nothing in it matches is gone, and the order stays`() {
        assertEquals(emptyList<String>(), ids(AgentFilter(query = "nothing here")).groups.map { it.id })
        val both = groups + SpaceGroup("m1", "Laptop", "s3", "docs-site", "~/docs", listOf(row("d1")), 0)
        val r = SpacesFilter.apply(both + group, helpers, AgentFilter(query = ""))   // inactive: everything, in order
        assertEquals(listOf("s1", "s2", "s3", "s1"), r.groups.map { it.id })
    }
    @Test fun `every card of the machines and the loose ones can match`() {
        assertTrue(ids(AgentFilter(query = "infra")).groups.single().name == "infra")
    }
}