package dev.dickey.herdroid.widget

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetModelTest {
    private fun row(id: String, state: AgentState, name: String = "agent-$id", since: Long? = null, message: String = "", task: String = "", kind: BlockedKind? = null, live: Boolean = true) =
        AgentRow(Agent("m1", id, name, task = task, state = state, message = message, sinceMs = since, kind = kind, live = live), "Laptop")

    @Test fun `counts every state and lists blocked agents oldest wait first`() {
        val s = widgetState(listOf(
            row("1", AgentState.Working), row("2", AgentState.Done), row("3", AgentState.Done),
            row("4", AgentState.Blocked, "billing", since = 200, message = "Delete the table?", kind = BlockedKind.Question),
            row("5", AgentState.Blocked, "infra", since = 100, task = "Run terraform apply", kind = BlockedKind.Permission),
        ))
        assertEquals(2, s.needs); assertEquals(1, s.working); assertEquals(2, s.done)
        assertEquals(listOf("infra", "billing"), s.items.map { it.name })
        assertEquals("Run terraform apply", s.items[0].line); assertEquals("Delete the table?", s.items[1].line)
        assertEquals("m1|5", s.items[0].ref)
        assertEquals("2 need you", needsText(s)); assertEquals("1 working · 2 done", countsText(s))
    }

    @Test fun `failures follow the blocked ones and show their error line`() {
        val s = widgetState(listOf(row("1", AgentState.Error, message = "npm ERR! missing script"), row("2", AgentState.Blocked, since = 1, message = "ok?")))
        assertEquals(listOf(false, true), s.items.map { it.error })
        assertEquals("npm ERR! missing script", s.items[1].line)
    }

    @Test fun `nothing waiting is all clear, finished sessions are not counted, and the list is capped`() {
        assertEquals("All clear", needsText(widgetState(listOf(row("1", AgentState.Working), row("2", AgentState.Blocked, live = false)))))
        val many = widgetState((1..9).map { row("$it", AgentState.Blocked, since = it.toLong()) })
        assertEquals(9, many.needs); assertEquals(WidgetState.MAX_ITEMS, many.items.size)
        assertTrue(widgetState(emptyList()).known)
    }

    @Test fun `a shell prompt is never the question line`() {
        assertEquals("", widgetState(listOf(row("1", AgentState.Blocked, task = "tester@box: /"))).items.single().line)
    }
}
