package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.chat.HerdrNote.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notices are the ones herdr-core 0.1.22 typed into a parent whose helpers ended in every way; names are made up. */
class HerdrNoteTest {
    @Test fun `Herdr's notices in plain words`() {
        assertEquals(Line("build needs approval"), HerdrNote.of("<hc>t13 build is blocked (permission). See: hc read t13</hc>"))
        assertEquals(Line("build has a question"), HerdrNote.of("<hc>t14 build is blocked (question). See: hc read t14</hc>"))
        assertEquals(Line("build is waiting for you"), HerdrNote.of("<hc>t15 build is blocked (waiting). See: hc read t15</hc>"))
        assertEquals("build hit an error: rate limit", HerdrNote.of("<hc>t17 build hit an error: rate limit. See: hc read t17</hc>")?.line)
        assertEquals(Line("build finished"), HerdrNote.of("<hc>t8 build exited (exit 0). Read: hc read t8</hc>"))
        assertEquals(Line("build failed (exit 3)"), HerdrNote.of("<hc>t9 build exited (exit 3). Read: hc read t9</hc>"))
        assertEquals(Line("build was stopped"), HerdrNote.of("<hc>t10 build exited (signal 9). Read: hc read t10</hc>"))
        assertEquals("no name: its address", Line("box/t3d needs approval"), HerdrNote.of("<hc>box/t3d is blocked (permission). See: hc read box/t3d</hc>"))
    }

    @Test fun `the last lines of a failed helper are behind the line`() {
        val n = HerdrNote.of("<hc>t3 build exited (exit 2). Last lines:\nmake: *** [all] Error 2\nRead: hc read t3</hc>")!!
        assertEquals("build failed (exit 2)", n.line)
        assertEquals("t3 build exited (exit 2). Last lines:\nmake: *** [all] Error 2", n.detail)
    }

    @Test fun `a notice of a new kind shows its own words`() {
        assertEquals("t4 build went for a walk.", HerdrNote.of("<hc>t4 build went for a walk. See: hc read t4</hc>")?.line)
    }

    @Test fun `a message from an agent is its name and one line, the whole text behind it`() {
        assertEquals(Line("speed: cache fix is in", "cache fix is in"), HerdrNote.of("<hc from=\"t3g speed\">cache fix is in</hc>"))
        assertEquals(Line("review: Two bugs. See /work/app/notes.md", "Two bugs.\n\nSee /work/app/notes.md"), HerdrNote.of("\n<hc from=\"t7 review\" reach=\"hc send t7 when done or stuck\">Two bugs.\n\nSee /work/app/notes.md</hc>\n"))
        assertEquals("t7: ok", HerdrNote.of("<hc from=\"t7\">ok</hc>")?.line)
        val long = HerdrNote.of("<hc from=\"t7 review\">" + "word ".repeat(200) + "</hc>")!!
        assertTrue(long.line.length < 220 && long.line.endsWith("…"))
    }

    @Test fun `a tag quoted inside an agent's message is part of it`() {
        assertEquals("lead: hide '<hc>t3 build is blocked</hc>' lines, also a lone <hc>", HerdrNote.of("<hc from=\"t1 lead\">hide '<hc>t3 build is blocked</hc>' lines, also a lone <hc></hc>")?.line)
    }

    @Test fun `a message that only mentions hc is the user's`() {
        for (t in listOf(
            "why do I see <hc>t3 build is blocked (permission). See: hc read t3</hc> here",
            "<hc>t3 build is blocked (permission). See: hc read t3</hc> what is this",
            "look: <hc>a</hc>", "<hc>a</hc> and <hc>b</hc>", "<hc> is a tag", "<hcx>a</hcx>", "<hc></hc>", "hello",
        )) assertNull(t, HerdrNote.of(t))
    }

    private fun items(p: TranscriptParser, vararg lines: String) = ChatReducer().also { r -> lines.forEach { p.parse(it, 0).events.forEach(r::apply) } }.snapshot()

    @Test fun `Claude's two shapes and Codex's are a grey line, a mention is a bubble`() {
        val typed = """{"type":"user","uuid":"u1","origin":{"kind":"human"},"message":{"role":"user","content":"<hc>t3d build is blocked (permission). See: hc read t3d</hc>"},"sessionId":"s1"}"""
        val queued = """{"type":"attachment","uuid":"u2","attachment":{"type":"queued_command","prompt":"<hc from=\"t3g speed\">cache fix is in</hc>","commandMode":"prompt","origin":{"kind":"human"}},"sessionId":"s1"}"""
        val mention = """{"type":"user","uuid":"u3","origin":{"kind":"human"},"message":{"role":"user","content":"what does <hc>x</hc> mean?"},"sessionId":"s1"}"""
        assertEquals(
            listOf(Notice("u1", "build needs approval"), Notice("u2", "speed: cache fix is in", detail = "cache fix is in"), UserMsg("u3", "what does <hc>x</hc> mean?")),
            items(ClaudeParserV1, typed, queued, mention),
        )
        val codex = """{"timestamp":"2026-01-01T10:00:00.000Z","type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"<hc>t3 build is blocked (question). See: hc read t3</hc>"}]}}"""
        assertEquals(listOf("build has a question"), items(CodexParserV1, codex).map { (it as Notice).text })
    }

    @Test fun `such a line never takes the place of a message on its way`() {
        val r = ChatReducer()
        val p = PendingSends().start("cache fix is in", r.snapshot()).start("build needs approval", r.snapshot())
        r.apply(ChatEvent.Say("u1", Speaker.User, "<hc from=\"t3g speed\">cache fix is in</hc>"))
        r.apply(ChatEvent.Say("u2", Speaker.User, "<hc>t3 build is blocked (permission). See: hc read t3</hc>"))
        assertEquals(2, p.settle(r.snapshot(), 1_000, busy = true).list.size)
        r.apply(ChatEvent.Say("u3", Speaker.User, "cache fix is in"))
        assertEquals(listOf("build needs approval"), p.settle(r.snapshot(), 2_000, busy = true).list.map { it.text })
    }
}
