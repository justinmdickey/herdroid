package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Qwen Code, Gemini CLI, Kimi, Aider, Crush and goose. Every fixture is invented and hand-built from the upstream source (no real
 * file was captured), so these pin the parsers to the shape read there, and the drift fixtures pin the tolerance.
 */
class MoreAgentsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val kinds = { l: List<ChatItem> -> l.map { it::class.simpleName } }
    private val standard = listOf("UserMsg", "Thinking", "AgentMsg", "ToolCall", "AgentMsg", "ToolCall", "AgentMsg", "UserMsg")

    private fun sh(home: File, command: String): String {
        val pb = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).directory(home)
        pb.environment()["HOME"] = home.path
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor(); return out
    }

    private fun strip(l: List<ChatItem>) = l.filter { it !is Unsupported }.map {
        when (it) { is ToolCall -> "C:" + it.summary + it.status + it.output; is UserMsg -> "U:" + it.text; is AgentMsg -> "A:" + it.markdown; is Thinking -> "T:" + it.text; is Notice -> "N:" + it.text; else -> "" }
    }

    private fun assertStandardTools(items: List<ChatItem>, ok: String, errSummary: String) {
        val calls = items.filterIsInstance<ToolCall>()
        assertEquals("ls -la", calls[0].summary); assertEquals(ToolStatus.Ok, calls[0].status); assertEquals(ok, calls[0].output?.trimEnd('\n'))
        assertEquals(errSummary, calls[1].summary); assertEquals(ToolStatus.Error, calls[1].status)
        assertEquals("There are two files: `main.txt` and `README.txt`.", items.filterIsInstance<AgentMsg>().last().markdown)
        assertEquals("Thanks.", (items.last() as UserMsg).text)
    }

    // ---- shared: every parser

    @Test fun `all six say how they were learned, none claims a captured file`() {
        for (p in listOf(QwenParserV1, GeminiParserV1, KimiParserV1, AiderParserV1, CrushParserV1, GooseParserV1)) {
            assertEquals(Basis.Source, p.basis); assertFalse(p.verified)
            assertTrue(TranscriptParsers.supports(p.program)); assertTrue(p in TranscriptParsers.all)
        }
        assertTrue(Basis.Source.label.contains("verified from source")); assertTrue(Basis.Docs.label.startsWith("unverified"))
    }

    // ---- Qwen Code

    @Test fun `qwen becomes messages, thinking and tool calls, and skips bookkeeping and subagent records`() {
        val r = Fixtures.run(QwenParserV1, "qwen/v1-basic.jsonl")
        assertEquals(standard.dropLast(1) + listOf("Notice", "UserMsg"), kinds(r.items))
        assertStandardTools(r.items, "main.txt\nREADME.txt", "missing.txt")
        assertEquals("Conversation compacted", (r.items[7] as Notice).text)
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `qwen drift keeps every turn, shows the new part as a chip and names the new record type`() {
        val base = Fixtures.run(QwenParserV1, "qwen/v1-basic.jsonl"); val d = Fixtures.run(QwenParserV1, "qwen/v1-drift.jsonl")
        assertEquals(strip(base.items), strip(d.items))
        assertEquals(setOf("brand_new_entry"), d.health.unknownTypes); assertTrue(d.items.any { it is Unsupported && it.kind == "hologram" })
        assertEquals(Health.Ok, d.health.state())
    }

    @Test fun `qwen with the type field renamed is degraded and yields nothing`() {
        val r = Fixtures.run(QwenParserV1, "qwen/v2-renamed-type.jsonl")
        assertEquals(0, r.items.size); assertEquals(Health.Degraded, r.health.state()); assertFalse(QwenParserV1.sniff(Fixtures.text("qwen/v2-renamed-type.jsonl").lines()))
    }

    // ---- Gemini CLI

    @Test fun `gemini patches fill in tool results, a rewritten message replaces itself and a rewind drops the tail`() {
        val r = Fixtures.run(GeminiParserV1, "gemini/v1-basic.jsonl")
        assertEquals(standard.dropLast(1) + listOf("Notice", "UserMsg"), kinds(r.items))   // m5 info -> Notice; m7 was rewound away
        assertStandardTools(r.items, "main.txt\nREADME.txt", "missing.txt")
        assertEquals("**Planning**\n\nList the folder first.", (r.items[1] as Thinking).text)
        assertEquals(1, r.items.filterIsInstance<ToolCall>().count { it.summary == "missing.txt" })   // the second copy of m3 replaced the first
        assertTrue(r.items.none { it is UserMsg && it.text.startsWith("never mind") })
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `gemini drift keeps the turns and counts the unknown message type`() {
        val base = Fixtures.run(GeminiParserV1, "gemini/v1-basic.jsonl"); val d = Fixtures.run(GeminiParserV1, "gemini/v1-drift.jsonl")
        assertEquals(strip(base.items), strip(d.items))
        assertEquals(setOf("hologram_message"), d.health.unknownTypes); assertEquals(Health.Ok, d.health.state())
    }

    @Test fun `gemini with the type field renamed yields nothing and degrades`() {
        val r = Fixtures.run(GeminiParserV1, "gemini/v2-renamed-type.jsonl")
        assertEquals(0, r.items.size); assertEquals(Health.Degraded, r.health.state())
    }

    @Test fun `a gemini rewind to an id that is gone clears the chat, like gemini does`() {
        val r = ChatReducer()
        GeminiParserV1.parse("""{"id":"a","type":"user","content":"hi"}""", 0).events.forEach(r::apply)
        GeminiParserV1.parse("""{"${'$'}rewindTo":"zzz"}""", 1).events.forEach(r::apply)
        assertTrue(r.snapshot().isEmpty())
    }

    // ---- Kimi

    @Test fun `kimi reads openai-style messages, strips the system wrappers and skips checkpoints`() {
        val r = Fixtures.run(KimiParserV1, "kimi/v1-basic.jsonl")
        assertEquals(standard, kinds(r.items))
        assertStandardTools(r.items, "main.txt\nREADME.txt", "/home/user/project/missing.txt")
        assertEquals("ERROR: File not found.", r.items.filterIsInstance<ToolCall>()[1].output)
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `kimi drift keeps the turns and counts the new role`() {
        val d = Fixtures.run(KimiParserV1, "kimi/v1-drift.jsonl")
        assertEquals(strip(Fixtures.run(KimiParserV1, "kimi/v1-basic.jsonl").items), strip(d.items))
        assertEquals(setOf("role/hologram"), d.health.unknownTypes); assertTrue(d.items.any { it is Unsupported && it.kind == "hologram" })
    }

    @Test fun `kimi with the role field renamed yields nothing and degrades`() {
        val r = Fixtures.run(KimiParserV1, "kimi/v2-renamed-role.jsonl")
        assertEquals(0, r.items.size); assertEquals(Health.Degraded, r.health.state()); assertFalse(KimiParserV1.sniff(Fixtures.text("kimi/v2-renamed-role.jsonl").lines()))
    }

    // ---- Aider

    @Test fun `aider markdown is joined into the user's words, the model's reply and the notes`() {
        val r = Fixtures.run(AiderParserV1, "aider/v1-basic.md")
        assertEquals(listOf("Notice", "UserMsg", "AgentMsg", "Notice", "Notice", "UserMsg", "UserMsg", "AgentMsg"), kinds(r.items))
        assertEquals("New aider session", (r.items[0] as Notice).text)
        assertEquals("Add a greeting function to main.py", (r.items[1] as UserMsg).text)
        assertTrue((r.items[2] as AgentMsg).markdown.contains("```python") && (r.items[2] as AgentMsg).markdown.contains("def greet():"))
        assertEquals(listOf("Applied edit to main.py", "Commit a1b2c3d feat: add greeting function"), r.items.filterIsInstance<Notice>().drop(1).map { it.text })   // the token line and banner are not shown
        assertEquals("/run python main.py", (r.items[5] as UserMsg).text)
        assertEquals("Now explain it.\nIn two lines.", (r.items[6] as UserMsg).text)   // one input of two lines
        assertTrue((r.items[7] as AgentMsg).markdown.contains("#### A heading in the reply"))   // a model heading is not a user line
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `aider drift (windows line ends, an unseen note) keeps the turns`() {
        val d = Fixtures.run(AiderParserV1, "aider/v1-drift.md")
        val base = Fixtures.run(AiderParserV1, "aider/v1-basic.md")
        assertEquals(kinds(base.items).size + 1, kinds(d.items).size)   // only the new note line is extra
        assertEquals(strip(base.items).filter { it.startsWith("U:") || it.startsWith("A:") }, strip(d.items).filter { it.startsWith("U:") || it.startsWith("A:") })
        assertEquals(Health.Ok, d.health.state())
    }

    @Test fun `aider with the user marker changed shows no user messages (the honest limit of a markdown format)`() {
        val r = Fixtures.run(AiderParserV1, "aider/v2-renamed-marker.md")
        assertTrue(r.items.none { it is UserMsg })
        assertFalse(AiderParserV1.sniff(Fixtures.text("aider/v2-renamed-marker.md").lines().filter { !it.startsWith("# aider") && !it.startsWith(">") }))
    }

    @Test fun `aider joins the lines of one read through the source and a later read adds to it`() = runBlocking {
        val home = tmp.newFolder(); val proj = File(home, "work/proj").also { it.mkdirs() }; val sub = File(proj, "src").also { it.mkdirs() }
        val f = File(proj, ".aider.chat.history.md"); f.writeText(Fixtures.text("aider/v1-basic.md"))
        val src = TranscriptSource(AgentProgram.Aider, sub.path, null, { cmd -> sh(home, cmd).toByteArray() }, relocateAfter = 50)
        val s1 = src.poll()   // the file sits one folder above where aider is shown to run
        assertEquals(ChatStatus.Ready, s1.status); assertEquals(8, s1.items.size); assertTrue(s1.report.contains("verified from source"))
        f.appendText("\n#### One more thing  \n\nDone.\n\n")
        val s2 = src.poll()
        assertEquals(10, s2.items.size); assertEquals("One more thing", (s2.items[8] as UserMsg).text)
    }

    // ---- Crush

    @Test fun `crush rows become a conversation, and a row sent twice replaces the first copy`() {
        val r = Fixtures.run(CrushParserV1, "crush/v1-basic.jsonl")
        assertEquals(standard, kinds(r.items))
        assertStandardTools(r.items, "main.txt\nREADME.txt", "missing.txt")
        assertEquals(1, r.items.filterIsInstance<Thinking>().size)   // the partial c-a1 was replaced, not doubled
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `crush drift keeps the turns and counts the new role`() {
        val d = Fixtures.run(CrushParserV1, "crush/v1-drift.jsonl")
        assertEquals(strip(Fixtures.run(CrushParserV1, "crush/v1-basic.jsonl").items), strip(d.items))
        assertEquals(setOf("role/hologram"), d.health.unknownTypes); assertTrue(d.items.any { it is Unsupported && it.kind == "hologram" })
    }

    @Test fun `crush with the parts column renamed degrades`() {
        val r = Fixtures.run(CrushParserV1, "crush/v2-renamed-parts.jsonl")
        assertEquals(0, r.items.size); assertEquals(Health.Degraded, r.health.state()); assertFalse(CrushParserV1.sniff(Fixtures.text("crush/v2-renamed-parts.jsonl").lines()))
    }

    // ---- goose

    @Test fun `goose blocks become messages, tool calls with their responses and a hidden message stays hidden`() {
        val r = Fixtures.run(GooseParserV1, "goose/v1-basic.jsonl")
        assertEquals(standard, kinds(r.items))
        val calls = r.items.filterIsInstance<ToolCall>()
        assertEquals("shell", calls[0].name); assertEquals("ls -la", calls[0].summary); assertEquals(ToolStatus.Ok, calls[0].status); assertEquals("main.txt\nREADME.txt\n", calls[0].output)
        assertEquals("missing.txt", calls[1].summary); assertEquals(ToolStatus.Error, calls[1].status); assertEquals("File not found", calls[1].output)
        assertTrue(r.items.none { it is UserMsg && it.text.contains("internal reminder") })
        assertEquals(Health.Ok, r.health.state())
    }

    @Test fun `goose drift keeps the turns and counts the new role`() {
        val d = Fixtures.run(GooseParserV1, "goose/v1-drift.jsonl")
        assertEquals(strip(Fixtures.run(GooseParserV1, "goose/v1-basic.jsonl").items), strip(d.items))
        assertEquals(setOf("role/hologram"), d.health.unknownTypes); assertTrue(d.items.any { it is Unsupported && it.kind == "hologram" })
    }

    @Test fun `goose with the content column renamed degrades`() {
        val r = Fixtures.run(GooseParserV1, "goose/v2-renamed-content.jsonl")
        assertEquals(0, r.items.size); assertEquals(Health.Degraded, r.health.state())
    }

    // ---- locators (real sh)

    private fun found(home: File, program: AgentProgram, cwd: String, id: String? = null) = TranscriptLocator.parse(sh(home, TranscriptLocator.command(program, cwd, id)!!).lines())

    private fun touch(f: File, t: Long, body: String = "{}\n") = f.also { it.parentFile.mkdirs(); it.writeText(body); it.setLastModified(t) }

    @Test fun `qwen finds the newest chat of a folder, by id, and ignores the ledger files`() {
        val home = tmp.newFolder(); val dir = "-home-user-it-s-here"
        val old = touch(File(home, ".qwen/projects/$dir/chats/11111111-aaaa-4bbb-8ccc-000000000001.jsonl"), 1_000_000)
        val new = touch(File(home, ".qwen/projects/$dir/chats/11111111-aaaa-4bbb-8ccc-000000000002.jsonl"), 2_000_000)
        touch(File(home, ".qwen/projects/$dir/chats/11111111-aaaa-4bbb-8ccc-000000000003.ledger.jsonl"), 3_000_000)
        touch(File(home, ".qwen/projects/other/chats/11111111-aaaa-4bbb-8ccc-000000000004.jsonl"), 4_000_000)
        assertEquals(new.path, found(home, AgentProgram.Qwen, "/home/user/it's here/")?.path)
        assertEquals(old.path, found(home, AgentProgram.Qwen, "", "11111111-aaaa-4bbb-8ccc-000000000001")?.path)
        assertNull(found(home, AgentProgram.Qwen, "/nope"))
    }

    @Test fun `gemini finds a chat under the sha256 folder or the short name from projects json`() {
        val home = tmp.newFolder()
        val cwd = "/home/user/project"
        val hash = ProcessBuilder("sh", "-c", "printf %s '$cwd' | sha256sum | cut -d' ' -f1").start().inputStream.readBytes().toString(Charsets.UTF_8).trim()
        assumeTrue(hash.length == 64)
        val byHash = touch(File(home, ".gemini/tmp/$hash/chats/session-2026-01-02T10-00-aaaaaaaa.jsonl"), 1_000_000)
        assertEquals(byHash.path, found(home, AgentProgram.Gemini, cwd)?.path)
        val home2 = tmp.newFolder()
        File(home2, ".gemini").mkdirs(); File(home2, ".gemini/projects.json").writeText("{\n  \"projects\": {\n    \"/home/user/other\": \"other\",\n    \"$cwd\": \"project-2\"\n  }\n}\n")
        val bySlug = touch(File(home2, ".gemini/tmp/project-2/chats/session-2026-01-02T10-00-bbbbbbbb.jsonl"), 1_000_000)
        touch(File(home2, ".gemini/tmp/project-2/chats/11111111-1111/session-2026-01-02T10-00-cccccccc.jsonl"), 9_000_000)   // a subagent's, one folder down
        assertEquals(bySlug.path, found(home2, AgentProgram.Gemini, cwd)?.path)
        assertEquals(bySlug.path, found(home2, AgentProgram.Gemini, "", "bbbbbbbb-1111-2222-3333-444444444444")?.path)
        assertNull(found(home, AgentProgram.Gemini, "/nope"))
    }

    @Test fun `kimi finds the newest session of a folder by the md5 of its path`() {
        val home = tmp.newFolder(); val cwd = "/home/user/project"
        val md5 = ProcessBuilder("sh", "-c", "printf %s '$cwd' | md5sum | cut -d' ' -f1").start().inputStream.readBytes().toString(Charsets.UTF_8).trim()
        assumeTrue(md5.length == 32)
        touch(File(home, ".kimi/sessions/$md5/aaaaaaaa-1111-4222-8333-000000000001/context.jsonl"), 1_000_000)
        val new = touch(File(home, ".kimi/sessions/$md5/aaaaaaaa-1111-4222-8333-000000000002/context.jsonl"), 2_000_000)
        touch(File(home, ".kimi/sessions/ffffffffffffffffffffffffffffffff/aaaaaaaa-1111-4222-8333-000000000003/context.jsonl"), 3_000_000)
        assertEquals(new.path, found(home, AgentProgram.Kimi, cwd)?.path)
        assertEquals(new.path, found(home, AgentProgram.Kimi, "", "aaaaaaaa-1111-4222-8333-000000000002")?.path)
        assertNull(found(home, AgentProgram.Kimi, "/nope"))
    }

    @Test fun `aider walks up to the folder holding its history and stops after a few levels`() {
        val home = tmp.newFolder(); val root = File(home, "r").also { it.mkdirs() }
        val f = touch(File(root, ".aider.chat.history.md"), 1_000_000, "# aider chat started at x\n")
        assertEquals(f.path, found(home, AgentProgram.Aider, File(root, "a/b").path.also { File(it).mkdirs() })?.path)
        assertEquals(f.path, found(home, AgentProgram.Aider, root.path + "/")?.path)
        assertNull(found(home, AgentProgram.Aider, File(root, "1/2/3/4/5/6/7/8").path.also { File(it).mkdirs() }))
    }

    @Test fun `a hostile folder is only data for every new locator`() {
        val home = tmp.newFolder(); val pwn = File(home, "PWNED")
        for (cwd in listOf("/p/x'; touch ${pwn.path} #", "/p/\$(touch ${pwn.path})", "/p/`touch ${pwn.path}`")) {
            for (p in listOf(AgentProgram.Qwen, AgentProgram.Gemini, AgentProgram.Kimi, AgentProgram.Aider, AgentProgram.Crush, AgentProgram.Goose)) {
                sh(home, TranscriptLocator.command(p, cwd, null)!!)
                assertFalse("$p $cwd", pwn.exists())
            }
        }
    }

    // ---- the databases (python3 + sqlite3 needed)

    private fun py(script: String, vararg args: String): Boolean {
        val p = ProcessBuilder("python3", "-c", script, *args).redirectErrorStream(true).start(); val out = p.inputStream.readBytes(); p.waitFor()
        if (p.exitValue() != 0) println(String(out)); return p.exitValue() == 0
    }

    private fun crushDb(proj: File): File {
        val db = File(proj, ".crush/crush.db").also { it.parentFile.mkdirs() }
        val ok = py(
            """
import sqlite3, sys, json
c = sqlite3.connect(sys.argv[1])
c.execute("create table sessions (id text primary key, parent_session_id text, title text, updated_at integer, created_at integer)")
c.execute("create table messages (id text primary key, session_id text, role text, parts text default '[]', model text, created_at integer, updated_at integer, finished_at integer, is_summary_message integer default 0)")
c.execute("insert into sessions values ('sess-old', null, 'old', 5, 1)")
c.execute("insert into sessions values ('sess-new', null, 'new', 9, 2)")
c.execute("insert into sessions values ('sess-sub', 'sess-new', 'child', 99, 3)")
P = lambda t, d: {"type": t, "data": d}
c.execute("insert into messages (id, session_id, role, parts, created_at, updated_at) values ('m1', 'sess-new', 'user', ?, 10, 10)", (json.dumps([P('text', {'text': 'hello'})]),))
c.execute("insert into messages (id, session_id, role, parts, created_at, updated_at) values ('m2', 'sess-new', 'assistant', ?, 11, 11)", (json.dumps([P('text', {'text': 'hi'})]),))
c.execute("insert into messages (id, session_id, role, parts, created_at, updated_at) values ('m0', 'sess-old', 'user', ?, 3, 3)", (json.dumps([P('text', {'text': 'old one'})]),))
c.commit()
""".trimIndent(), db.path,
        )
        assumeTrue("python3 with sqlite3 needed", ok)
        return db
    }

    @Test fun `the crush locator takes the newest top-level session and the row reader returns only what changed`() {
        val home = tmp.newFolder(); val proj = File(home, "proj").also { it.mkdirs() }; val db = crushDb(proj)
        val ref = found(home, AgentProgram.Crush, proj.path + "/")!!
        assertEquals("sess-new", ref.key); assertEquals(db.path, ref.path)
        assertEquals("sess-old", found(home, AgentProgram.Crush, proj.path, "sess-old")?.key)
        assertNull(found(home, AgentProgram.Crush, File(home, "nope").path))
        val first = TranscriptLocator.parseRead(sh(home, TranscriptLocator.rowsCommand(ref, -1, AgentProgram.Crush)).toByteArray())!!
        assertEquals(2, String(first.bytes).lines().count { it.isNotBlank() }); assertEquals(11, first.lastRow)
        // an in-place update of m2 and a new m3: both come back, m1 does not
        assertTrue(py("import sqlite3,sys,json; c=sqlite3.connect(sys.argv[1]); c.execute(\"update messages set parts=?, updated_at=12 where id='m2'\", (json.dumps([{'type':'text','data':{'text':'hi there'}}]),)); c.execute(\"insert into messages (id, session_id, role, parts, created_at, updated_at) values ('m3','sess-new','user','[]',12,12)\"); c.commit()", db.path))
        val next = TranscriptLocator.parseRead(sh(home, TranscriptLocator.rowsCommand(ref, first.lastRow, AgentProgram.Crush)).toByteArray())!!
        val ids = String(next.bytes).lines().filter { it.isNotBlank() }.map { Regex("\"id\":\\s*\"(m\\d)\"").find(it)!!.groupValues[1] }
        assertEquals(listOf("m2", "m3"), ids); assertEquals(12, next.lastRow)
        assertNull(TranscriptLocator.parseRead(sh(home, TranscriptLocator.rowsCommand(ref.copy(path = File(home, "gone").path), -1, AgentProgram.Crush)).toByteArray()))
    }

    @Test fun `crush follows a reply that is rewritten while it streams`() = runBlocking {
        val home = tmp.newFolder(); val proj = File(home, "proj").also { it.mkdirs() }; val db = crushDb(proj)
        val src = TranscriptSource(AgentProgram.Crush, proj.path, null, { cmd -> sh(home, cmd).toByteArray() }, relocateAfter = 50)
        val s1 = src.poll()
        assertEquals(ChatStatus.Ready, s1.status); assertEquals(listOf("hello", "hi"), s1.items.map { (it as? UserMsg)?.text ?: (it as AgentMsg).markdown })
        assertTrue(py("import sqlite3,sys,json; c=sqlite3.connect(sys.argv[1]); c.execute(\"update messages set parts=?, updated_at=12 where id='m2'\", (json.dumps([{'type':'text','data':{'text':'hi there, friend'}}]),)); c.commit()", db.path))
        val s2 = src.poll()
        assertEquals(listOf("hello", "hi there, friend"), s2.items.map { (it as? UserMsg)?.text ?: (it as AgentMsg).markdown })   // replaced in place, not added
        assertEquals(2, src.poll().items.size)   // nothing changed: nothing re-applied
        assertTrue(s2.report.contains("Crush parser v1 (verified from source"))
    }

    private fun gooseDb(home: File, cwd: String): File {
        val db = File(home, ".local/share/goose/sessions/sessions.db").also { it.parentFile.mkdirs() }
        val ok = py(
            """
import sqlite3, sys, json
c = sqlite3.connect(sys.argv[1])
c.execute("create table sessions (id text primary key, name text, working_dir text not null, updated_at text, archived_at text)")
c.execute("create table messages (id integer primary key autoincrement, message_id text, session_id text not null, role text not null, content_json text not null, created_timestamp integer not null, timestamp text, tokens integer, metadata_json text)")
c.execute("insert into sessions values ('20260101_1', 'a', ?, '2026-01-01 10:00:00', null)", (sys.argv[2],))
c.execute("insert into sessions values ('20260102_1', 'b', ?, '2026-01-02 10:00:00', null)", (sys.argv[2],))
c.execute("insert into sessions values ('20260103_1', 'c', '/elsewhere', '2026-01-03 10:00:00', null)")
for sid, role, text in [('20260102_1', 'user', 'hello'), ('20260102_1', 'assistant', 'hi'), ('20260101_1', 'user', 'old one')]:
    c.execute("insert into messages (session_id, role, content_json, created_timestamp, metadata_json) values (?, ?, ?, 1767348000, '{}')", (sid, role, json.dumps([{'type': 'text', 'text': text}])))
c.commit()
""".trimIndent(), db.path, cwd,
        )
        assumeTrue("python3 with sqlite3 needed", ok)
        return db
    }

    @Test fun `the goose locator and row reader work on a real sqlite file, and follow it as it grows`() = runBlocking {
        val home = tmp.newFolder(); val cwd = "/home/user/it's here"
        val db = gooseDb(home, cwd)
        val ref = found(home, AgentProgram.Goose, cwd)!!
        assertEquals("20260102_1", ref.key); assertTrue(ref.path.endsWith("sessions/sessions.db"))
        assertEquals("20260101_1", found(home, AgentProgram.Goose, "", "20260101_1")?.key)
        assertNull(found(home, AgentProgram.Goose, "/nope"))
        val src = TranscriptSource(AgentProgram.Goose, cwd, null, { cmd -> sh(home, cmd).toByteArray() }, relocateAfter = 50)
        assertEquals(listOf("hello", "hi"), src.poll().items.map { (it as? UserMsg)?.text ?: (it as AgentMsg).markdown })
        assertTrue(py("import sqlite3,sys,json; c=sqlite3.connect(sys.argv[1]); c.execute(\"insert into messages (session_id, role, content_json, created_timestamp) values ('20260102_1','user',?,1767348100)\", (json.dumps([{'type':'text','text':'next'}]),)); c.commit()", db.path))
        val s = src.poll()
        assertEquals(3, s.items.size); assertEquals("next", (s.items.last() as UserMsg).text)
    }
}
