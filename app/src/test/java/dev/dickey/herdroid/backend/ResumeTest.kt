package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ResumeTest {
    private val probe = HostProbe(home = "/home/me", commands = listOf("claude", "codex", "pi", "gemini", "hermes", "opencode"))

    @Test fun `each harness resumes with its own flag`() {
        fun argv(t: String, m: ResumeMode) = (NewSessionForm(text = t, resume = m).spec(probe).what as StartWhat.Program).argv
        assertEquals(listOf("claude", "--continue"), argv("claude", ResumeMode.Last))
        assertEquals(listOf("claude", "--resume"), argv("claude", ResumeMode.Picker))
        assertEquals(listOf("claude", "--resume", "0123abcd-4567"), argv("claude", ResumeMode.Session("0123abcd-4567")))
        assertEquals(listOf("codex", "resume", "--last"), argv("codex", ResumeMode.Last))
        assertEquals(listOf("codex", "resume"), argv("codex", ResumeMode.Picker))
        assertEquals(listOf("pi", "--continue"), argv("pi", ResumeMode.Last))
        assertEquals(listOf("pi", "--resume"), argv("pi", ResumeMode.Picker))
        assertEquals(listOf("opencode", "--continue"), argv("opencode", ResumeMode.Last))
        assertEquals(listOf("hermes", "--continue"), argv("hermes", ResumeMode.Last))
        assertEquals(listOf("claude"), argv("claude", ResumeMode.New))
        assertEquals(listOf("claude"), argv("claude", ResumeMode.Browse))
    }

    @Test fun `the newer harnesses resume with the flags their sources show`() {
        val all = HostProbe(home = "/home/me", commands = HostProbe.KNOWN)
        fun argv(t: String, m: ResumeMode) = (NewSessionForm(text = t, resume = m).spec(all).what as StartWhat.Program).argv
        assertEquals(listOf("crush", "--continue"), argv("crush", ResumeMode.Last))
        assertEquals(listOf("kilo", "--continue"), argv("kilo", ResumeMode.Last))
        assertEquals(listOf("openhands", "--resume", "--last"), argv("openhands", ResumeMode.Last))
        assertEquals(listOf("openhands", "--resume"), argv("openhands", ResumeMode.Picker))
        assertEquals(listOf("vibe", "--continue"), argv("vibe", ResumeMode.Last))
        assertEquals(listOf("vibe", "--resume"), argv("vibe", ResumeMode.Picker))
        assertEquals(listOf("grok", "--continue"), argv("grok", ResumeMode.Last))
        assertEquals(listOf("agy", "--continue"), argv("agy", ResumeMode.Last))
        assertEquals(listOf("cn", "--resume"), argv("cn", ResumeMode.Last))
        assertEquals(listOf("auggie"), argv("auggie", ResumeMode.Last))      // no verified flag: starts fresh
    }

    @Test fun `a harness without a flag adds nothing, a shell is never resumed`() {
        assertEquals(emptyList<String>(), ResumeCommands.args(AgentProgram.Gemini, ResumeMode.Picker))
        assertFalse(ResumeCommands.supportsPicker(AgentProgram.OpenCode))
        assertFalse(ResumeCommands.any(AgentProgram.Shell))
        assertFalse(ResumeCommands.any(null))
        assertEquals(StartWhat.Shell, NewSessionForm(resume = ResumeMode.Last).spec(probe).what)
        assertEquals(StartWhat.Line("htop"), NewSessionForm(text = "htop", resume = ResumeMode.Last).spec(probe).what)
    }

    @Test fun `only Claude is listed by the app`() {
        assertTrue(ResumeCommands.canList(AgentProgram.Claude))
        assertFalse(ResumeCommands.canList(AgentProgram.Codex))
    }

    @Test fun `parse keeps well-formed rows only and never a hostile id`() {
        val l = ResumeCommands.parseList(listOf("P\t0123abcd-4567-89ab\t1700000000\tFix the \\\"login\\\" bug", "P\t\$(rm -rf x)\t1\tx", "P\tshort\t1\tx", "junk", "P\t0123abcd-4567-89ab\tnotanumber\tx"))
        assertEquals(1, l.size)
        assertEquals("Fix the \"login\" bug", l[0].title)
        assertEquals(1_700_000_000_000, l[0].atMs)
    }

    /** The real script against made-up Claude project folders: newest first, titles from the first message, other folders ignored. */
    @Test fun `the script lists this folder's conversations newest first`() {
        val tmp = Files.createTempDirectory("resume").toFile()
        val proj = File(tmp, "work/my.app").also { it.mkdirs() }
        val dir = File(tmp, "home/.claude/projects/" + proj.path.replace(Regex("[^A-Za-z0-9]"), "-")).also { it.mkdirs() }
        val old = File(dir, "aaaaaaaa-1111-2222-3333-444444444444.jsonl").also { it.writeText("{\"type\":\"summary\",\"summary\":\"x\"}\n{\"parentUuid\":null,\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"Older task here\"},\"uuid\":\"u\"}\n"); it.setLastModified(1_700_000_000_000) }
        val new = File(dir, "bbbbbbbb-1111-2222-3333-444444444444.jsonl").also { it.writeText("{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"Newer task\"}}\n"); it.setLastModified(1_700_100_000_000) }
        File(tmp, "home/.claude/projects/-other-folder").mkdirs()
        File(tmp, "home/.claude/projects/-other-folder/cccccccc-1111-2222-3333-444444444444.jsonl").writeText("{}\n")
        val cmd = ResumeCommands.listCommand(AgentProgram.Claude, proj.path)!!
        val proc = ProcessBuilder("sh", "-c", cmd).also { it.environment()["HOME"] = File(tmp, "home").path }.start()
        val out = ResumeCommands.parseList(proc.inputStream.bufferedReader().readLines())
        proc.waitFor()
        assertEquals(listOf(new.name.removeSuffix(".jsonl"), old.name.removeSuffix(".jsonl")), out.map { it.id })
        assertEquals(listOf("Newer task", "Older task here"), out.map { it.title })
        assertEquals(1_700_100_000_000, out[0].atMs)
        assertEquals(null, ResumeCommands.listCommand(AgentProgram.Codex, "/x"))
    }

    @Test fun `button verbs`() {
        assertEquals("Continue", ResumeCommands.verb(ResumeMode.Last))
        assertEquals("Resume", ResumeCommands.verb(ResumeMode.Session("x")))
        assertEquals("Start", ResumeCommands.verb(ResumeMode.New))
    }
}
