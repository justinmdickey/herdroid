package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderGroupsTest {
    private fun row(id: String, state: AgentState, cwd: String) = AgentRow(Agent("m", id, id, state = state, cwd = cwd), "Laptop")

    @Test fun `sessions without a folder come last, even when they are the most urgent`() {
        val gs = FolderGroups.of(listOf(row("a", AgentState.Blocked, ""), row("b", AgentState.Working, "/home/u/app"), row("c", AgentState.Idle, "/home/u/docs")))
        assertEquals(listOf("app", "docs", "No folder"), gs.map { it.name })
        assertTrue(gs.last().noFolder)
    }

    @Test fun `every row lands in exactly one group`() {
        val rows = listOf(row("a", AgentState.Blocked, "/x/p"), row("b", AgentState.None, "/x/p"), row("c", AgentState.None, ""))
        assertEquals(rows.map { it.ref }.toSet(), FolderGroups.of(rows).flatMap { it.rows }.map { it.ref }.toSet())
    }
}
