package dev.dickey.herdroid.ui.shell

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import org.junit.Assert.assertEquals
import org.junit.Test

class PagerOrderTest {
    private fun row(id: String, state: AgentState = AgentState.Idle, live: Boolean = true) = AgentRow(Agent("m", id, id, state = state, live = live), "Box")
    private fun ref(id: String) = AgentRef("m", id)

    @Test fun `waiting sessions come first and the rest keep list order`() {
        val rows = listOf(row("a", AgentState.Working), row("b", AgentState.Blocked), row("c", AgentState.Idle), row("d", AgentState.Error))
        assertEquals(listOf(ref("b"), ref("d"), ref("a"), ref("c")), PagerOrder.of(rows, ref("a")))
    }

    @Test fun `finished sessions are not paged to`() {
        val rows = listOf(row("a"), row("b", live = false), row("c"))
        assertEquals(listOf(ref("a"), ref("c")), PagerOrder.of(rows, ref("a")))
    }

    @Test fun `a finished terminal opened from the list is still in front`() {
        val rows = listOf(row("a"), row("b", live = false))
        assertEquals(listOf(ref("b"), ref("a")), PagerOrder.of(rows, ref("b")))
    }

    @Test fun `after the current page ends the neighbour that took its place is shown, else the last`() {
        val before = listOf(ref("a"), ref("b"), ref("c"))
        assertEquals(1, PagerOrder.landing(before, listOf(ref("a"), ref("c")), ref("b")))
        assertEquals(1, PagerOrder.landing(before, listOf(ref("a"), ref("b")), ref("c")))
        assertEquals(-1, PagerOrder.landing(before, emptyList(), ref("a")))
    }
}
