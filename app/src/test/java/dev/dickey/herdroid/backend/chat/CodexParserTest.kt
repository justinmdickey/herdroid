package dev.dickey.herdroid.backend.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Codex fixture is hand-built from the documented rollout shape (no real session was captured), so these pin the parser to that shape. */
class CodexParserTest {
    private val p = CodexParserV1

    @Test fun `a rollout becomes messages, thinking and tool calls, without the injected context or the duplicate events`() {
        val r = Fixtures.run(p, "codex/v1-basic.jsonl")
        assertEquals(listOf("UserMsg", "Thinking", "ToolCall", "AgentMsg", "ToolCall"), r.items.map { it::class.simpleName })
        assertEquals("List the files and explain the layout.", (r.items[0] as UserMsg).text)
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `a shell call shows its script and takes success from the exit code`() {
        val calls = Fixtures.run(p, "codex/v1-basic.jsonl").items.filterIsInstance<ToolCall>()
        assertEquals("ls -la", calls[0].summary); assertEquals(ToolStatus.Ok, calls[0].status); assertEquals("main.txt\nREADME.txt\n", calls[0].output)
        assertEquals("false", calls[1].summary); assertEquals(ToolStatus.Error, calls[1].status)
    }

    @Test fun `this parser says it is unverified`() { assertFalse(p.verified); assertTrue(ClaudeParserV1.verified) }

    @Test fun `the claude format read by the codex parser is degraded, not an error`() {
        val r = Fixtures.run(p, "claude/v1-basic.jsonl")
        assertEquals(0, r.items.size)
    }

    @Test fun `sniff looks for type and payload`() {
        assertTrue(p.sniff(Fixtures.text("codex/v1-basic.jsonl").lines()))
        assertFalse(p.sniff(listOf("""{"type":"user","message":{}}""")))
    }
}
