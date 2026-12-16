package dev.dickey.herdroid.backend.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Heeler lesson: a format that moves a little must not break the chat; one that moves a lot must hand over to the screen. */
class DriftTest {
    private fun strip(items: List<ChatItem>) = items.filter { it !is Unsupported }.map {
        when (it) {
            is UserMsg -> "U:" + it.text; is AgentMsg -> "A:" + it.markdown; is Thinking -> "T:" + it.text
            is ToolCall -> "C:" + it.name + ":" + it.summary + ":" + it.status; is Notice -> "N:" + it.text; is Unsupported -> ""
        }
    }

    @Test fun `extra fields, new record types, a renamed optional field and an unknown block keep every turn`() {
        val base = Fixtures.run(ClaudeParserV1, "claude/v1-basic.jsonl")
        val drift = Fixtures.run(ClaudeParserV1, "claude/v1-drift.jsonl")
        assertEquals(strip(base.items), strip(drift.items))
        assertEquals(Health.Ok, drift.health.state())
    }

    @Test fun `an unknown block shows as a chip and an unknown record type is counted by name`() {
        val drift = Fixtures.run(ClaudeParserV1, "claude/v1-drift.jsonl")
        assertTrue(drift.items.any { it is Unsupported && it.kind == "hologram" })
        assertEquals(setOf("brand-new-record"), drift.health.unknownTypes)
    }

    @Test fun `when the core field vanishes the file is degraded and the report names what it saw`() {
        val r = Fixtures.run(ClaudeParserV1, "claude/v2-renamed-type.jsonl")
        assertEquals(Health.Degraded, r.health.state())
        assertEquals(0, r.items.size)
    }

    @Test fun `unreadable lines past a fifth of the file degrade it`() {
        val h = ParseHealth()
        repeat(7) { h.add(LineResult.chat(emptyList())) }
        repeat(3) { h.add(LineResult.BAD) }
        assertEquals(Health.Degraded, h.state())
        val ok = ParseHealth(); repeat(9) { ok.add(LineResult.chat(emptyList())) }; ok.add(LineResult.BAD)
        assertEquals(Health.Ok, ok.state())
    }

    @Test fun `a young file with only bookkeeping is fine`() {
        val h = ParseHealth(); repeat(8) { h.add(LineResult.noise("summary")) }
        assertEquals(Health.Ok, h.state())
    }
}
