package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.ui.agent.chat.ChatRow
import dev.dickey.herdroid.ui.agent.chat.ChatRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ChatRowsTest {
    private val t = 1_800_000_000_000L
    private fun call(i: Int, at: Long = t) = ToolCall("c$i", "k$i", "Bash", "x", atMs = at)
    private val utc = ZoneOffset.UTC

    @Test fun `consecutive tool calls make one card, anything else breaks it`() {
        val rows = ChatRows.build(listOf(UserMsg("u", "hi", t), call(1), call(2), call(3), AgentMsg("a", "ok", t), call(4)), utc)
        assertEquals(listOf("User", "Tools", "Agent", "Tools"), rows.map { it::class.simpleName })
        assertEquals(3, (rows[1] as ChatRow.Tools).calls.size)
    }

    @Test fun `only the first agent bubble after the user carries the logo`() {
        val rows = ChatRows.build(listOf(UserMsg("u", "hi", t), AgentMsg("a1", "x", t), call(1), AgentMsg("a2", "y", t), UserMsg("u2", "z", t), AgentMsg("a3", "w", t)), utc)
        assertEquals(listOf(true, false, true), rows.filterIsInstance<ChatRow.Agent>().map { it.first })
    }

    @Test fun `a gap of over half an hour gets a time label`() {
        val rows = ChatRows.build(listOf(UserMsg("u", "a", t), AgentMsg("a", "b", t + 60_000), UserMsg("u2", "c", t + 32 * 60_000)), utc)
        val label = rows.filterIsInstance<ChatRow.Time>().single()
        assertTrue(label.label, label.label.matches(Regex("\\d{1,2}:\\d\\d (AM|PM)")))
        assertEquals(listOf("User", "Agent", "Time", "User"), rows.map { it::class.simpleName })
    }

    @Test fun `no label inside half an hour, nor for items without a time`() {
        val rows = ChatRows.build(listOf(UserMsg("u", "a", t), UserMsg("u2", "c", t + 29 * 60_000), UserMsg("u3", "d", null)), utc)
        assertFalse(rows.any { it is ChatRow.Time })
    }

    @Test fun `a new day names the day`() {
        val rows = ChatRows.build(listOf(UserMsg("u", "a", t), UserMsg("u2", "c", t + 20 * 3_600_000)), utc)
        assertTrue((rows[1] as ChatRow.Time).label.matches(Regex("[A-Z][a-z]{2} \\d{1,2}:\\d\\d (AM|PM)")))
    }
}
