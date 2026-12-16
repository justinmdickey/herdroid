package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Runs the locator's and reader's real shell commands against a throwaway HOME, so quoting is judged by a shell. */
class TranscriptLocatorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sh(home: File, command: String): String {
        val pb = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).directory(home)
        pb.environment()["HOME"] = home.path
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor(); return out
    }

    private fun claudeFile(home: File, cwd: String, id: String, body: String = "{}\n"): File {
        val dir = File(home, ".claude/projects/" + cwd.trimEnd('/').replace(Regex("[^A-Za-z0-9]"), "-")).also { it.mkdirs() }
        return File(dir, "$id.jsonl").also { it.writeText(body) }
    }

    @Test fun `finds the newest claude transcript for a folder`() {
        val home = tmp.newFolder()
        val old = claudeFile(home, "/home/user/project", "aaaaaaaa-0000"); old.setLastModified(1_000_000)
        val new = claudeFile(home, "/home/user/project", "bbbbbbbb-0000", "hello\n"); new.setLastModified(2_000_000)
        val ref = TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Claude, "/home/user/project/", null)!!).lines())!!
        assertEquals(new.path, ref.path); assertEquals(6, ref.size); assertEquals(2000, ref.mtimeSec)
    }

    @Test fun `a session id picks that exact file`() {
        val home = tmp.newFolder()
        claudeFile(home, "/home/user/project", "aaaaaaaa-0000").setLastModified(1_000_000)
        claudeFile(home, "/home/user/project", "bbbbbbbb-0000").setLastModified(2_000_000)
        val ref = TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Claude, "/elsewhere", "aaaaaaaa-0000")!!).lines())!!
        assertTrue(ref.path.endsWith("aaaaaaaa-0000.jsonl"))
    }

    @Test fun `nothing found is null, and a program with no parser has no command`() {
        val home = tmp.newFolder()
        assertNull(TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Claude, "/nope", null)!!).lines()))
        assertNull(TranscriptLocator.command(AgentProgram.Gemini, "/x", null))
        assertNull(TranscriptLocator.command(AgentProgram.Claude, "", null))
    }

    @Test fun `a hostile folder name or id is only ever data`() {
        val home = tmp.newFolder(); val pwn = File(home, "PWNED")
        val hostile = listOf(
            "/p/x'; touch ${pwn.path} #", "/p/\$(touch ${pwn.path})", "/p/`touch ${pwn.path}`", "/p/a b\"c", "/p/back\\slash'", "/p/new\nline", "/p/ü ☃ *?",
        )
        for (cwd in hostile) {
            val f = claudeFile(home, cwd.replace("\n", ""), "cccccccc-0000")
            sh(home, TranscriptLocator.command(AgentProgram.Claude, cwd, null)!!)
            sh(home, TranscriptLocator.command(AgentProgram.Codex, cwd, null)!!)
            assertFalse("ran code for $cwd", pwn.exists())
            f.delete()
        }
        // a malformed id is not used at all
        for (id in listOf("x'; touch ${pwn.path} #", "../../etc/passwd", "a b c d e f g h", "short")) {
            assertFalse(TranscriptLocator.validId(id))
            sh(home, TranscriptLocator.command(AgentProgram.Claude, "/p", id)!!)
            assertFalse(pwn.exists())
        }
    }

    @Test fun `a folder with quotes still finds its file`() {
        val home = tmp.newFolder()
        val f = claudeFile(home, "/p/it's here", "dddddddd-0000")
        val ref = TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Claude, "/p/it's here", null)!!).lines())
        assertEquals(f.path, ref?.path)
    }

    @Test fun `codex is found by the folder in its first line, or by id`() {
        val home = tmp.newFolder()
        val dir = File(home, ".codex/sessions/2026/01/01").also { it.mkdirs() }
        val mine = File(dir, "rollout-2026-01-01T10-00-00-11111111-2222-4333-8444-555555555555.jsonl")
        mine.writeText("""{"type":"session_meta","payload":{"cwd":"/home/user/it's \"mine\""}}""" + "\n")
        File(dir, "rollout-2026-01-01T09-00-00-99999999-2222-4333-8444-555555555555.jsonl").writeText("""{"type":"session_meta","payload":{"cwd":"/other"}}""" + "\n")
        val byCwd = TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Codex, "/home/user/it's \"mine\"", null)!!).lines())
        assertEquals(mine.path, byCwd?.path)
        val byId = TranscriptLocator.parse(sh(home, TranscriptLocator.command(AgentProgram.Codex, "", "11111111-2222-4333-8444-555555555555")!!).lines())
        assertEquals(mine.path, byId?.path)
    }

    @Test fun `the read command returns a header and the bytes from the offset`() {
        val home = tmp.newFolder(); val f = File(home, "t.jsonl"); f.writeText("abcdef\nghij\n")
        val c = TranscriptLocator.parseRead(sh(home, TranscriptLocator.readCommand(f.path, 7)).toByteArray())!!
        assertEquals(12, c.size); assertEquals(7, c.start); assertEquals("ghij\n", String(c.bytes))
        val last = TranscriptLocator.parseRead(sh(home, TranscriptLocator.readCommand(f.path, -1)).toByteArray())!!
        assertEquals(0, last.start); assertEquals("abcdef\nghij\n", String(last.bytes))
        assertNull(TranscriptLocator.parseRead(sh(home, TranscriptLocator.readCommand(File(home, "gone").path, 0)).toByteArray()))
    }

    @Test fun `a path with quotes or spaces reads back`() {
        val home = tmp.newFolder(); val f = File(home, "it's a \$file; x.jsonl"); f.writeText("one\n")
        val c = TranscriptLocator.parseRead(sh(home, TranscriptLocator.readCommand(f.path, 0)).toByteArray())!!
        assertEquals("one\n", String(c.bytes))
    }
}
