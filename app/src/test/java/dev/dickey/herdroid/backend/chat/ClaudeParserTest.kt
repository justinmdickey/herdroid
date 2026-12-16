package dev.dickey.herdroid.backend.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeParserTest {
    private val p = ClaudeParserV1

    @Test fun `a conversation becomes the right items in order`() {
        val r = Fixtures.run(p, "claude/v1-basic.jsonl")
        val kinds = r.items.map { it::class.simpleName }
        assertEquals(listOf("UserMsg", "Thinking", "AgentMsg", "ToolCall", "AgentMsg", "ToolCall", "Notice", "UserMsg", "Notice", "AgentMsg"), kinds)
        assertEquals(Health.Ok, r.health.state())
        assertTrue(r.health.unknownTypes.isEmpty())
    }

    @Test fun `tool results are paired with their calls by id`() {
        val calls = Fixtures.run(p, "claude/v1-basic.jsonl").items.filterIsInstance<ToolCall>()
        assertEquals("Bash", calls[0].name); assertEquals("ls -la", calls[0].summary); assertEquals(ToolStatus.Ok, calls[0].status)
        assertEquals("main.txt\nREADME.txt", calls[0].output)
        assertEquals("Edit", calls[1].name); assertEquals("main.txt", calls[1].summary); assertEquals(ToolStatus.Error, calls[1].status)
        assertEquals("Error: file changed on disk", calls[1].output)
    }

    @Test fun `text blocks of one message join and a tool_use between breaks the run`() {
        val items = Fixtures.run(p, "claude/v1-basic.jsonl").items
        // msg_1: thinking, text then (a second line, same message) tool_use. msg_2: text then tool_use.
        assertEquals("I'll look at the main file first.", (items[2] as AgentMsg).markdown)
        assertTrue((items[4] as AgentMsg).markdown.contains("```text"))
    }

    @Test fun `string content and block content both read as user text, an image is a chip`() {
        val users = Fixtures.run(p, "claude/v1-basic.jsonl").items.filterIsInstance<UserMsg>()
        assertEquals("Please add a greeting to the sample app.", users[0].text)
        assertEquals("Thanks, retry please.", users[1].text)
        assertEquals(listOf("Image"), users[1].attachments)
    }

    @Test fun `subagent lines, meta lines and bookkeeping types never show`() {
        val items = Fixtures.run(p, "claude/v1-basic.jsonl").items
        assertFalse(items.any { it is AgentMsg && it.markdown.contains("subagent chatter") })
        assertFalse(items.any { it is UserMsg && it.text.contains("Caveat") })
    }

    @Test fun `compaction and interruption become notices`() {
        val notes = Fixtures.run(p, "claude/v1-basic.jsonl").items.filterIsInstance<Notice>().map { it.text }
        assertEquals(listOf("Conversation compacted", "Interrupted"), notes)
    }

    @Test fun `timestamps are read`() {
        val first = Fixtures.run(p, "claude/v1-basic.jsonl").items.first()
        assertEquals(java.time.Instant.parse("2026-01-01T10:00:00Z").toEpochMilli(), first.atMs)
    }

    @Test fun `a line that is not json is bad and a line without a type is unknown`() {
        assertEquals(LineKind.Bad, p.parse("{not json", 0).kind)
        assertEquals(LineKind.Bad, p.parse("", 0).kind)
        assertEquals(LineKind.Unknown, p.parse("""{"hello":1}""", 0).kind)
        assertEquals(LineKind.Unknown, p.parse("""{"type":"from-the-future"}""", 0).kind)
    }

    @Test fun `ids fall back to the byte offset`() {
        val e = p.parse("""{"type":"user","message":{"role":"user","content":"hi"}}""", 4096).events.single() as ChatEvent.Say
        assertEquals("o4096", e.id)
    }

    @Test fun `the slash command a user ran shows as what they typed`() {
        val l = """{"type":"user","uuid":"c1","message":{"role":"user","content":"<command-name>/review</command-name>\n<command-args>main</command-args>"}}"""
        assertEquals("/review main", (p.parse(l, 0).events.single() as ChatEvent.Say).text)
    }

    @Test fun `sniff needs the structural markers`() {
        assertTrue(p.sniff(Fixtures.text("claude/v1-basic.jsonl").lines()))
        assertFalse(p.sniff(Fixtures.text("codex/v1-basic.jsonl").lines().take(0)))
        assertFalse(p.sniff(listOf("""{"foo":1}""", "garbage")))
    }
}
