package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Pi and Hermes fixtures are hand-built from the upstream source (no real file was captured), so these pin the parsers to that shape. */
class PiHermesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sh(home: File, command: String): String {
        val pb = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).directory(home)
        pb.environment()["HOME"] = home.path
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor(); return out
    }

    private val kinds = { l: List<ChatItem> -> l.map { it::class.simpleName } }

    // ---- Pi

    @Test fun `a pi session becomes messages, thinking, tool calls and notices without the bookkeeping entries`() {
        val r = Fixtures.run(PiParserV1, "pi/v1-basic.jsonl")
        assertEquals(listOf("UserMsg", "Thinking", "AgentMsg", "ToolCall", "AgentMsg", "ToolCall", "ToolCall", "Notice", "UserMsg"), kinds(r.items))
        assertEquals("List the files and explain the layout.", (r.items[0] as UserMsg).text)
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `pi tool results pair by call id and errors are marked, a bash run shows its command`() {
        val calls = Fixtures.run(PiParserV1, "pi/v1-basic.jsonl").items.filterIsInstance<ToolCall>()
        assertEquals("ls -la", calls[0].summary); assertEquals(ToolStatus.Ok, calls[0].status); assertEquals("main.txt\nREADME.txt\n", calls[0].output)
        assertEquals("missing.txt", calls[1].summary); assertEquals(ToolStatus.Error, calls[1].status)
        assertEquals("echo hi", calls[2].summary); assertEquals("hi\n", calls[2].output)
    }

    @Test fun `pi text, tool and text blocks of one message stay in order`() {
        val items = Fixtures.run(PiParserV1, "pi/v1-basic.jsonl").items
        assertEquals("Let me look.", (items[2] as AgentMsg).markdown)
        assertEquals("There are two files: `main.txt` and `README.txt`.", (items[4] as AgentMsg).markdown)
    }

    @Test fun `pi drift keeps every turn and names the new entry type`() {
        val base = Fixtures.run(PiParserV1, "pi/v1-basic.jsonl"); val d = Fixtures.run(PiParserV1, "pi/v1-drift.jsonl")
        fun strip(l: List<ChatItem>) = l.filter { it !is Unsupported }.map { when (it) { is ToolCall -> it.summary + it.status; is UserMsg -> it.text; is AgentMsg -> it.markdown; is Thinking -> it.text; is Notice -> it.text; else -> "" } }
        assertEquals(strip(base.items), strip(d.items))
        assertEquals(setOf("brand_new_entry"), d.health.unknownTypes)
        assertTrue(d.items.any { it is Unsupported && it.kind == "hologram" })
        assertEquals(Health.Ok, d.health.state())
    }

    @Test fun `pi with the core type renamed yields nothing and reports the type`() {
        val r = Fixtures.run(PiParserV1, "pi/v2-renamed-type.jsonl")
        assertTrue(r.items.none { it is UserMsg || it is AgentMsg || it is ToolCall }); assertTrue("msg" in r.health.unknownTypes)
    }

    @Test fun `pi sniff and the other parsers`() {
        val lines = Fixtures.text("pi/v1-basic.jsonl").lines()
        assertTrue(PiParserV1.sniff(lines)); assertFalse(PiParserV1.sniff(Fixtures.text("codex/v1-basic.jsonl").lines().take(1)))
        assertFalse(PiParserV1.verified)
        assertEquals(PiParserV1, TranscriptParsers.pick(AgentProgram.Pi, lines))
    }

    private fun piFile(home: File, cwd: String, name: String): File {
        val dir = File(home, ".pi/agent/sessions/--" + cwd.trim('/').replace(Regex("[/\\\\:]"), "-") + "--").also { it.mkdirs() }
        return File(dir, name).also { it.writeText("{}\n") }
    }

    @Test fun `pi's newest session for a folder is found, and an id picks its file`() {
        val home = tmp.newFolder()
        val old = piFile(home, "/home/user/project", "2026-01-01T10-00-00-000Z_0192f3a1-aaaa.jsonl"); old.setLastModified(1_000_000)
        val new = piFile(home, "/home/user/project", "2026-01-02T10-00-00-000Z_0192f3a2-bbbb.jsonl"); new.setLastModified(2_000_000)
        piFile(home, "/home/user/other", "2026-01-03T10-00-00-000Z_0192f3a3-cccc.jsonl")
        assertEquals(new.path, TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Pi, "/home/user/project/", null)!!).lines())?.path)
        assertEquals(old.path, TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Pi, "", "0192f3a1-aaaa")!!).lines())?.path)
        assertNull(TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Pi, "/nope", null)!!).lines()))
    }

    @Test fun `a hostile folder is only data for pi and hermes`() {
        val home = tmp.newFolder(); val pwn = File(home, "PWNED")
        for (cwd in listOf("/p/x'; touch ${pwn.path} #", "/p/\$(touch ${pwn.path})", "/p/`touch ${pwn.path}`")) {
            sh(home, TranscriptLocator.command(AgentProgram.Pi, cwd, null)!!)
            sh(home, TranscriptLocator.command(AgentProgram.Hermes, cwd, null)!!)
            assertFalse(pwn.exists())
        }
    }

    // ---- Hermes

    @Test fun `hermes rows become a conversation with the tool call, its result and the reasoning`() {
        val r = Fixtures.run(HermesParserV1, "hermes/v1-basic.jsonl")
        assertEquals(listOf("UserMsg", "Thinking", "AgentMsg", "ToolCall", "AgentMsg", "UserMsg"), kinds(r.items))
        val call = r.items.filterIsInstance<ToolCall>().single()
        assertEquals("ls -la", call.summary); assertEquals(ToolStatus.Ok, call.status); assertEquals("main.txt\nREADME.txt\n", call.output)
        assertEquals("Thanks.", (r.items.last() as UserMsg).text)   // a multimodal content string yields its text
        assertEquals(Health.Ok, r.health.state()); assertFalse(HermesParserV1.verified)
    }

    @Test fun `hermes drift keeps the turns and counts the new role`() {
        val d = Fixtures.run(HermesParserV1, "hermes/v1-drift.jsonl")
        assertEquals(kinds(Fixtures.run(HermesParserV1, "hermes/v1-basic.jsonl").items), kinds(d.items))
        assertEquals(setOf("role/hologram"), d.health.unknownTypes)
    }

    @Test fun `hermes with the role column renamed yields nothing`() {
        val r = Fixtures.run(HermesParserV1, "hermes/v2-renamed-role.jsonl")
        assertEquals(0, r.items.size)
        assertFalse(HermesParserV1.sniff(Fixtures.text("hermes/v2-renamed-role.jsonl").lines()))
    }

    private fun hermesDb(home: File, cwd: String): File {
        val db = File(home, ".hermes/state.db").also { it.parentFile.mkdirs() }
        val py = """
import sqlite3, sys
c = sqlite3.connect(sys.argv[1])
c.execute("create table sessions (id text primary key, cwd text, started_at real, last_activity_at real)")
c.execute("create table messages (id integer primary key autoincrement, session_id text, role text, content text, tool_call_id text, tool_calls text, tool_name text, timestamp real, reasoning text, active integer default 1, blob_col blob)")
c.execute("insert into sessions values ('sess-old', ?, 1, 2)", (sys.argv[2],))
c.execute("insert into sessions values ('sess-new', ?, 5, 9)", (sys.argv[2],))
c.execute("insert into sessions values ('sess-else', '/elsewhere', 5, 99)")
c.execute("insert into messages (session_id, role, content, timestamp, blob_col) values ('sess-new', 'user', 'hello', 1.0, x'0102')")
c.execute("insert into messages (session_id, role, content, timestamp) values ('sess-new', 'assistant', 'hi there', 2.0)")
c.execute("insert into messages (session_id, role, content, timestamp, active) values ('sess-new', 'user', 'rewound', 3.0, 0)")
c.execute("insert into messages (session_id, role, content, timestamp) values ('sess-old', 'user', 'old one', 3.0)")
c.commit()
""".trimIndent()
        val p = ProcessBuilder("python3", "-c", py, db.path, cwd).redirectErrorStream(true).start(); val out = p.inputStream.readBytes(); p.waitFor()
        assumeTrue("python3 with sqlite3 needed: " + String(out), p.exitValue() == 0)
        return db
    }

    @Test fun `the hermes locator and row reader work on a real sqlite file`() {
        val home = tmp.newFolder(); val cwd = "/home/user/it's here"
        hermesDb(home, cwd)
        val ref = TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Hermes, cwd, null)!!).lines())!!
        assertEquals("sess-new", ref.key); assertTrue(ref.path.endsWith("state.db"))
        assertEquals("sess-old", TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Hermes, "", "sess-old")!!).lines())?.key)
        assertNull(TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Hermes, "/nope", null)!!).lines()))
        val first = TranscriptLocator.parseRead(sh(home, TranscriptLocator.rowsCommand(ref, -1)).toByteArray())!!
        val rows = String(first.bytes).lines().filter { it.isNotBlank() }
        assertEquals(2, rows.size); assertFalse(rows.any { "blob_col" in it || "rewound" in it })   // inactive rows and blob columns stay out
        assertEquals(3, first.size)   // the newest id, rewound row included
        val none = TranscriptLocator.parseRead(sh(home, TranscriptLocator.rowsCommand(ref, first.lastRow)).toByteArray())!!
        assertEquals(0, none.bytes.size)
        assertNull(TranscriptLocator.parseRead(sh(home, TranscriptLocator.rowsCommand(ref.copy(path = File(home, "gone").path), -1)).toByteArray()))
    }

    @Test fun `hermes follows a growing database through the source`() = runBlocking {
        val home = tmp.newFolder(); val cwd = "/home/user/project"
        val db = hermesDb(home, cwd)
        val exec: suspend (String) -> ByteArray? = { cmd -> sh(home, cmd).toByteArray() }
        val src = TranscriptSource(AgentProgram.Hermes, cwd, null, exec, relocateAfter = 50)
        val s1 = src.poll()
        assertEquals(ChatStatus.Ready, s1.status); assertEquals(listOf("UserMsg", "AgentMsg"), s1.items.map { it::class.simpleName })
        val py = "import sqlite3,sys; c=sqlite3.connect(sys.argv[1]); c.execute(\"insert into messages (session_id, role, content, timestamp) values ('sess-new','user','next question',4.0)\"); c.commit()"
        ProcessBuilder("python3", "-c", py, db.path).start().waitFor()
        val s2 = src.poll()
        assertEquals(3, s2.items.size); assertEquals("next question", (s2.items.last() as UserMsg).text)
        assertEquals(3, src.poll().items.size)
        assertNotNull(src.report())
    }
}
