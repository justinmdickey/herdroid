package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The whole path with a real shell on a throwaway HOME standing in for the remote machine: locate, read, tail, parse. */
class TranscriptSourceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val cwd = "/home/user/project"

    private class Machine(val home: File) {
        var calls = 0
        var bytesOut = 0L
        var down = false
        val log = ArrayList<String>()
        suspend fun exec(cmd: String): ByteArray? {
            calls++; log += cmd
            if (down) return null
            val pb = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).directory(home)
            pb.environment()["HOME"] = home.path
            val p = pb.start(); val out = p.inputStream.readBytes(); p.waitFor(); bytesOut += out.size; return out
        }
    }

    private fun setup(initial: String = ""): Triple<Machine, File, TranscriptSource> {
        val home = tmp.newFolder()
        val dir = File(home, ".claude/projects/-home-user-project").also { it.mkdirs() }
        val file = File(dir, "eeeeeeee-1111.jsonl").also { it.writeText(initial) }
        val m = Machine(home)
        return Triple(m, file, TranscriptSource(AgentProgram.Claude, cwd, null, m::exec, relocateAfter = 3))
    }

    private fun user(n: Int) = """{"type":"user","uuid":"u$n","message":{"role":"user","content":"message $n"}}""" + "\n"
    private fun asst(n: Int) = """{"type":"assistant","uuid":"a$n","message":{"id":"m$n","role":"assistant","content":[{"type":"text","text":"reply $n"}]}}""" + "\n"
    private fun texts(s: ChatSnapshot) = s.items.map { (it as? UserMsg)?.text ?: (it as AgentMsg).markdown }

    @Test fun `first poll shows the conversation`() = runBlocking {
        val (_, _, src) = setup(Fixtures.text("claude/v1-basic.jsonl"))
        val s = src.poll()
        assertEquals(ChatStatus.Ready, s.status)
        assertEquals(10, s.items.size)
        assertTrue(s.report.contains("Claude Code parser v1"))
    }

    @Test fun `a later poll reads only what was added`() = runBlocking {
        val (m, f, src) = setup(user(1) + asst(1))
        assertEquals(listOf("message 1", "reply 1"), texts(src.poll()))
        val before = m.bytesOut
        assertEquals(listOf("message 1", "reply 1"), texts(src.poll()))
        val idleCost = m.bytesOut - before
        f.appendText(user(2))
        val s = src.poll()
        assertEquals(listOf("message 1", "reply 1", "message 2"), texts(s))
        assertTrue("an append costs about its own size, not the file", m.bytesOut - before - idleCost < user(2).length + 60)
    }

    @Test fun `a line still being written waits for its end`() = runBlocking {
        val (_, f, src) = setup(user(1))
        src.poll()
        val half = asst(1)
        f.appendText(half.substring(0, 40))
        assertEquals(listOf("message 1"), texts(src.poll()))
        f.appendText(half.substring(40))
        assertEquals(listOf("message 1", "reply 1"), texts(src.poll()))
    }

    @Test fun `a file that shrinks is read again from the start`() = runBlocking {
        val (_, f, src) = setup(user(1) + user(2) + user(3))
        assertEquals(3, src.poll().items.size)
        f.writeText(user(9))
        assertEquals(listOf("message 9"), texts(src.poll()))
    }

    @Test fun `a big file shows its end and never a half line`() = runBlocking {
        val body = StringBuilder()
        var n = 0
        while (body.length < TranscriptLocator.INITIAL_CAP + 50_000) body.append(user(n++))
        body.append(asst(n))
        val (_, _, src) = setup(body.toString())
        val s = src.poll()
        assertEquals(ChatStatus.Ready, s.status)
        assertEquals("reply $n", texts(s).last())
        assertTrue(s.report, s.report.contains(" 0 unreadable"))
        assertTrue(s.items.size > 1000 || s.items.size == ChatLimits.ITEMS)
    }

    @Test fun `a missing transcript is unavailable, and appears when the file does`() = runBlocking {
        val home = tmp.newFolder(); val m = Machine(home)
        val src = TranscriptSource(AgentProgram.Claude, cwd, null, m::exec)
        assertEquals(ChatStatus.Unavailable, src.poll().status)
        File(home, ".claude/projects/-home-user-project").mkdirs()
        File(home, ".claude/projects/-home-user-project/ffffffff-0000.jsonl").writeText(user(1))
        assertEquals(listOf("message 1"), texts(src.poll()))
    }

    @Test fun `a dead link keeps the picture for two polls then gives way to the screen`() = runBlocking {
        val (m, _, src) = setup(user(1))
        src.poll()
        m.down = true
        assertEquals(ChatStatus.Ready, src.poll().status)
        assertEquals(ChatStatus.Ready, src.poll().status)
        assertEquals(ChatStatus.Unavailable, src.poll().status)
        m.down = false
        assertEquals(ChatStatus.Ready, src.poll().status)
    }

    @Test fun `a format it cannot read is degraded, with the report`() = runBlocking {
        val (_, _, src) = setup(Fixtures.text("claude/v2-renamed-type.jsonl"))
        val s = src.poll()
        assertEquals(ChatStatus.Unavailable, s.status)
        assertTrue(s.degraded)
        assertTrue(s.report, s.report.contains("degraded") && s.report.contains("unknown types"))
    }

    @Test fun `a program with no parser is unavailable without touching the machine`() = runBlocking {
        val m = Machine(tmp.newFolder())
        val s = TranscriptSource(AgentProgram.Cursor, cwd, null, m::exec).poll()
        assertEquals(ChatStatus.Unavailable, s.status); assertEquals(0, m.calls)
    }

    @Test fun `a new conversation file in the folder is picked up after a few idle polls`() = runBlocking {
        val (m, f, src) = setup(user(1))
        assertEquals(listOf("message 1"), texts(src.poll()))
        val next = File(f.parentFile, "99999999-2222.jsonl").also { it.writeText(user(7)) }
        f.setLastModified(1_000_000); next.setLastModified(9_000_000_000L)
        var s = src.poll()
        repeat(4) { s = src.poll() }
        assertEquals(listOf("message 7"), texts(s))
    }

    @Test fun `codex rollouts are followed the same way`() = runBlocking {
        val home = tmp.newFolder()
        val dir = File(home, ".codex/sessions/2026/01/01").also { it.mkdirs() }
        File(dir, "rollout-2026-01-01T10-00-00-11111111-2222-4333-8444-555555555555.jsonl").writeText(Fixtures.text("codex/v1-basic.jsonl"))
        val s = TranscriptSource(AgentProgram.Codex, cwd, null, Machine(home)::exec).poll()
        assertEquals(ChatStatus.Ready, s.status)
        assertEquals(5, s.items.size)
        assertTrue(s.report.contains("unverified"))
    }

    // A fresh Claude in a folder that already holds an older conversation (the owner's "Claude in ~ opened the last session").
    private fun oldConversation(f: File, mtimeMs: Long) { f.setLastModified(mtimeMs) }

    @Test fun `a new terminal does not show an older conversation from the same folder, only an empty new conversation`() = runBlocking {
        val (m, f, _) = setup(user(1) + asst(1))
        val startedMs = 1_800_000_000_000L
        oldConversation(f, startedMs - 3_600_000)
        val src = TranscriptSource(AgentProgram.Claude, cwd, null, m::exec, startedAtMs = startedMs, relocateAfter = 3)
        val s = src.poll()
        assertEquals(ChatStatus.Ready, s.status); assertTrue(s.newConversation); assertTrue(s.items.isEmpty())
        // The new conversation writes its own file: now it shows, and only it.
        val dir = f.parentFile
        File(dir, "ffffffff-2222.jsonl").also { it.writeText(user(7) + asst(7)); it.setLastModified(startedMs + 5_000) }
        assertEquals(listOf("message 7", "reply 7"), texts(src.poll()))
    }

    @Test fun `Continue shows the older conversation when its file is written after the terminal started or its id is known`() = runBlocking {
        val (m, f, _) = setup(user(1) + asst(1))
        val startedMs = 1_800_000_000_000L
        // Claude --continue appends to the old file, so its mtime moves past the start.
        f.setLastModified(startedMs + 2_000)
        val byFolder = TranscriptSource(AgentProgram.Claude, cwd, null, m::exec, startedAtMs = startedMs)
        assertEquals(listOf("message 1", "reply 1"), texts(byFolder.poll()))
        // With Herdr's session id the file is taken by id, whatever its age.
        f.setLastModified(startedMs - 86_400_000)
        val byId = TranscriptSource(AgentProgram.Claude, cwd, "eeeeeeee-1111", m::exec, startedAtMs = startedMs)
        assertEquals(listOf("message 1", "reply 1"), texts(byId.poll()))
    }

    @Test fun `a file written a second before the start still counts (clock skew allowance)`() = runBlocking {
        val (m, f, _) = setup(user(1))
        val startedMs = 1_800_000_000_000L
        f.setLastModified(startedMs - 1_000)
        assertEquals(listOf("message 1"), texts(TranscriptSource(AgentProgram.Claude, cwd, null, m::exec, startedAtMs = startedMs).poll()))
    }

    @Test fun `no transcript at all stays unavailable so the screen shows`() = runBlocking {
        val home = tmp.newFolder(); val m = Machine(home)
        val s = TranscriptSource(AgentProgram.Claude, cwd, null, m::exec, startedAtMs = 1_800_000_000_000L).poll()
        assertEquals(ChatStatus.Unavailable, s.status)
    }
}
