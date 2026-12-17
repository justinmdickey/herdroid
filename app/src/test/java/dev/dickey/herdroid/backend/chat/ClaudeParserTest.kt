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
        assertEquals("Bash", calls[0].name); assertEquals("List files", calls[0].summary); assertEquals("ls -la\ncat main.txt", calls[0].input); assertEquals(ToolStatus.Ok, calls[0].status)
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

    /** A finished background command, with the fields and the text layout Claude Code writes (ids and paths made up). */
    private fun taskText(status: String = "completed", summary: String = "Background command \\\"Run the tests\\\" completed (exit code 0)") =
        "<task-notification>\\n<task-id>b1a2c3d4e</task-id>\\n<tool-use-id>toolu_01AAAAAAAAAAAAAAAAAAAAAA</tool-use-id>\\n<output-file>/tmp/tasks/b1a2c3d4e.output</output-file>\\n<status>$status</status>\\n<summary>$summary</summary>\\n</task-notification>"

    private fun taskLine(text: String = taskText(), origin: String = ""","origin":{"kind":"task-notification","producer":"session-task","runId":"0abc12345-d27f96ec"},"promptSource":"system","turnOrigin":"task_notification"""") =
        """{"parentUuid":"p1","isSidechain":false,"promptId":"q1","type":"user","message":{"role":"user","content":"$text"},"uuid":"n1","timestamp":"2026-01-01T10:00:00.000Z"$origin,"permissionMode":"auto","userType":"external","entrypoint":"cli","cwd":"/home/user/app","sessionId":"s1","version":"2.1.0","gitBranch":"main"}"""

    private fun note(line: String) = (p.parse(line, 0).events.single() as ChatEvent.Note).text

    @Test fun `a background task notice is an event, never the user's message`() {
        val e = p.parse(taskLine(), 0).events.single()
        assertEquals(ChatEvent.Note("n1", "Background task finished", java.time.Instant.parse("2026-01-01T10:00:00Z").toEpochMilli()), e)
        assertEquals("Background task finished", note(taskLine(origin = "")))   // older files have no origin
        assertEquals("Background task failed", note(taskLine(taskText("failed"))))
        assertEquals("Background task stopped", note(taskLine(taskText("stopped"))))
        assertEquals("Background agent finished", note(taskLine(taskText(summary = "Agent \\\"Review\\\" finished"))))
        assertEquals("Background agent waiting", note(taskLine(taskText(summary = "Agent \\\"Review\\\" is waiting on its own background work"))))
        assertEquals("Background task update", note(taskLine("<task-notification>\\n<summary>Monitor event: x</summary>\\n</task-notification>")))
    }

    @Test fun `a task that ends while the agent works is an event too, other attachments stay hidden`() {
        val l = """{"type":"attachment","uuid":"a1","timestamp":"2026-01-01T10:00:00.000Z","attachment":{"type":"queued_command","prompt":"${taskText()}","commandMode":"task-notification","origin":{"kind":"task-notification","producer":"session-task"}},"sessionId":"s1"}"""
        assertEquals("Background task finished", note(l))
        assertEquals(LineKind.Noise, p.parse("""{"type":"attachment","uuid":"a2","attachment":{"type":"date"}}""", 0).kind)
    }

    @Test fun `a message typed while the agent works is the user's message`() {
        fun q(prompt: String, origin: String = ""","origin":{"kind":"human"}""") = """{"type":"attachment","uuid":"a3","attachment":{"type":"queued_command","prompt":$prompt,"commandMode":"prompt"$origin},"sessionId":"s1"}"""
        assertEquals(ChatEvent.Say("a3", Speaker.User, "also check refunds"), p.parse(q("\"also check refunds\""), 0).events.single())
        assertEquals("also check refunds", (p.parse(q("\"also check refunds\"", origin = ""), 0).events.single() as ChatEvent.Say).text)
        val blocks = p.parse(q("""[{"type":"text","text":"like this"},{"type":"image","source":{"type":"base64","media_type":"image/png","data":"AAAA"}}]"""), 0).events.single() as ChatEvent.Say
        assertEquals("like this", blocks.text); assertEquals(listOf("Image"), blocks.attachments)
        assertEquals("Message from another agent", note(q("\"hi\"", origin = ""","origin":{"kind":"peer"}""")))
    }

    @Test fun `other automatic text is never the user's message`() {
        fun user(text: String, extra: String) = """{"type":"user","uuid":"x1","message":{"role":"user","content":"$text"}$extra}"""
        assertEquals("Message from another agent", note(user("<agent-message from=\\\"a\\\">hi</agent-message>", "")))
        assertEquals("Something new", note(user("<new-tag>\\nSomething new\\n</new-tag>", ""","origin":{"kind":"from-the-future"}""")))
        assertEquals(LineKind.Noise, p.parse(user("This session is being continued", ""","isCompactSummary":true"""), 0).kind)
    }

    @Test fun `reminders around typed text are cut and the typed text stays`() {
        fun said(text: String) = (p.parse("""{"type":"user","uuid":"x1","origin":{"kind":"human"},"message":{"role":"user","content":"$text"}}""", 0).events.singleOrNull() as ChatEvent.Say?)?.text
        assertEquals("fix it", said("<system-reminder>\\nnote\\n</system-reminder>\\nfix it"))
        assertEquals("fix it", said("fix it\\n<system-reminder>a</system-reminder>\\n<system-reminder>b</system-reminder>"))
        assertNull(said("<system-reminder>only this</system-reminder>"))
        assertEquals("<task-notification> shows as my message", said("<task-notification> shows as my message"))   // the user typed it
    }

    @Test fun `sniff needs the structural markers`() {
        assertTrue(p.sniff(Fixtures.text("claude/v1-basic.jsonl").lines()))
        assertFalse(p.sniff(Fixtures.text("codex/v1-basic.jsonl").lines().take(0)))
        assertFalse(p.sniff(listOf("""{"foo":1}""", "garbage")))
    }
}
