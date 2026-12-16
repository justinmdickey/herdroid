package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxViewTest {
    private fun row(id: String, state: AgentState) = AgentRow(Agent("m", id, id, state = state), "Box")

    @Test fun `no machines is its own state, whatever the rows`() {
        assertEquals(InboxView.NoMachines, InboxView.of(emptyList(), hasMachines = false, showFinished = false))
    }

    @Test fun `a machine with no terminals at all is the empty state that explains how to start one`() {
        assertEquals(InboxView.Empty, InboxView.of(emptyList(), hasMachines = true, showFinished = false))
    }

    @Test fun `a machine with only a quiet shell shows it, not the empty state`() {
        val v = InboxView.of(listOf(row("sh", AgentState.None)), hasMachines = true, showFinished = false)
        v as InboxView.Items
        assertTrue(v.reporting.isEmpty())
        assertEquals(listOf("sh"), v.other.map { it.agent.id })
    }

    @Test fun `reporting agents stay above the quiet group`() {
        val v = InboxView.of(listOf(row("sh", AgentState.None), row("a", AgentState.Blocked)), hasMachines = true, showFinished = false) as InboxView.Items
        assertEquals(listOf("a"), v.reporting.map { it.agent.id })
        assertEquals(listOf("sh"), v.other.map { it.agent.id })
    }
}
