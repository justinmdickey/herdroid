package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.ShellQuote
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

    @Test fun `resuming by id follows Herdr's table for every agent it lists`() {
        fun a(p: AgentProgram, id: String) = ResumeCommands.args(p, ResumeMode.Session(id))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Claude, "x1"))
        assertEquals(listOf("resume", "x1"), a(AgentProgram.Codex, "x1"))
        assertEquals(listOf("--resume=x1"), a(AgentProgram.Copilot, "x1"))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Devin, "x1"))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Droid, "x1"))
        assertEquals(listOf("--session", "x1"), a(AgentProgram.Kimi, "x1"))
        assertEquals(listOf("--thread", "x1"), a(AgentProgram.Mastra, "x1"))
        assertEquals(listOf("--session", "/home/me/s.jsonl"), a(AgentProgram.Pi, "/home/me/s.jsonl"))
        assertEquals(listOf("--resume=x1"), a(AgentProgram.Omp, "x1"))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Hermes, "x1"))
        assertEquals(listOf("--session", "x1"), a(AgentProgram.OpenCode, "x1"))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Qoder, "x1"))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Qwen, "x1"))
        assertEquals(listOf("--session", "x1"), a(AgentProgram.Kilo, "x1"))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Cursor, "x1"))
        assertEquals(listOf("--conversation", "x1"), a(AgentProgram.Antigravity, "x1"))
        assertEquals(listOf("--resume", "x1"), a(AgentProgram.Grok, "x1"))
        assertEquals(listOf("--conversation", "conv-1"), a(AgentProgram.Letta, "conv-1"))
        assertEquals(listOf("--conversation", "default", "--agent", "agent-9"), a(AgentProgram.Letta, "default:agent-9"))
        assertEquals(emptyList<String>(), a(AgentProgram.Letta, "default:"))
    }

    /**
     * A session id comes from a server and ends up on a shell command line, so every agent in the table gets the same hostile
     * ids: the ones Herdr's `valid_session_id` accepts (quote, `$()`, a leading dash, spaces, the 512-character cap) reach the
     * command verbatim; empty, over the cap and control characters never do. One loop over the whole table.
     */
    @Test fun `hostile ids pass or fail the same way for every agent in the table`() {
        val agents = listOf(
            AgentProgram.Claude, AgentProgram.Codex, AgentProgram.Pi, AgentProgram.OpenCode, AgentProgram.Hermes,
            AgentProgram.Crush, AgentProgram.Kilo, AgentProgram.OpenHands, AgentProgram.MistralVibe, AgentProgram.Grok,
            AgentProgram.Antigravity, AgentProgram.Copilot, AgentProgram.Devin, AgentProgram.Droid, AgentProgram.Kimi,
            AgentProgram.Mastra, AgentProgram.Omp, AgentProgram.Qoder, AgentProgram.Qwen, AgentProgram.Cursor, AgentProgram.Letta,
        )
        val hostile = listOf(
            "o'brien", "say \"hi\"", "\$(rm -rf /)", "a && b | c` `x`d", "-leading-dash", "--resume", "two words",
            "tab\there", "x".repeat(512), "x".repeat(513), "", "a\nb", "a\u0000b",
        )
        for (p in agents) for (id in hostile) {
            val args = ResumeCommands.args(p, ResumeMode.Session(id))
            if (ResumeCommands.validId(id)) {
                // The id itself is on the command, never rewritten or split: a whole argument, or the value of `--flag=`.
                assertTrue("$p / <$id>", args.any { it == id || it == "--resume=$id" })
            } else {
                assertEquals("$p / <$id>", emptyList<String>(), args)
            }
        }
    }

    /** The quoted word a hostile id becomes on a shell command line gives the id back exactly. */
    @Test fun `a hostile id survives the quoting it is typed with`() {
        val ids = listOf("o'brien", "\$(rm -rf /)", "-leading-dash", "two words", "say \"hi\"", "x".repeat(512))
        for (id in ids) {
            val proc = ProcessBuilder("sh", "-c", "printf %s " + ShellQuote.word(id)).start()
            val out = proc.inputStream.bufferedReader().readText(); proc.waitFor()
            assertEquals(id, out)
        }
    }

    @Test fun `an id that is empty, too long or holds a control character never reaches a command`() {
        for (bad in listOf("", "x".repeat(513), "a\nb", "a\u0000b")) assertEquals(bad, emptyList<String>(), ResumeCommands.args(AgentProgram.Claude, ResumeMode.Session(bad)))
        assertEquals(listOf("--resume", "x".repeat(512)), ResumeCommands.args(AgentProgram.Claude, ResumeMode.Session("x".repeat(512))))
    }

    @Test fun `id-only agents get no resume row in the launcher`() {
        for (p in listOf(AgentProgram.Copilot, AgentProgram.Devin, AgentProgram.Droid, AgentProgram.Kimi, AgentProgram.Qwen, AgentProgram.Cursor, AgentProgram.Letta)) assertFalse("$p", ResumeCommands.any(p))
    }

    @Test fun `a new Codex session starts the way Herdr starts it, a resumed one does not add the flag`() {
        fun argv(m: ResumeMode) = (NewSessionForm(text = "codex", resume = m).spec(probe).what as StartWhat.Program).argv
        assertEquals(listOf("codex", "--no-daemon"), argv(ResumeMode.New))
        assertEquals(listOf("codex", "resume", "--last"), argv(ResumeMode.Last))
    }
}
