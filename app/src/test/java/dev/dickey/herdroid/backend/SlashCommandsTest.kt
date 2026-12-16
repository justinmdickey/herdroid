package dev.dickey.herdroid.backend

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SlashCommandsTest {
    @Test fun `query only while a single word starting with a slash is typed`() {
        assertEquals("", SlashCommands.query("/"))
        assertEquals("com", SlashCommands.query("/Com"))
        assertNull(SlashCommands.query("/compact now"))
        assertNull(SlashCommands.query("hello /compact"))
        assertNull(SlashCommands.query(""))
        assertNull(SlashCommands.query("/compact "))
    }

    @Test fun `only harnesses get a picker`() {
        assertTrue(SlashCommands.supports(AgentProgram.Claude))
        assertTrue(SlashCommands.supports(AgentProgram.Codex))
        assertTrue(SlashCommands.supports(AgentProgram.Pi))
        assertTrue(!SlashCommands.supports(AgentProgram.Shell))
        assertTrue(!SlashCommands.supports(AgentProgram.Vim))
        assertTrue(!SlashCommands.supports(null))
    }

    @Test fun `the newer harnesses read only the folders their sources name`() {
        for (p in listOf(AgentProgram.Crush, AgentProgram.MistralVibe, AgentProgram.Antigravity, AgentProgram.Auggie)) assertTrue("${p.name} picker", SlashCommands.supports(p))
        for (p in listOf(AgentProgram.Grok, AgentProgram.Continue, AgentProgram.OpenHands)) assertFalse("${p.name} has nothing verified", SlashCommands.supports(p))
        val crush = SlashCommands.command(AgentProgram.Crush, "/home/me/app")
        assertTrue(crush.contains("/home/me/app/.crush/commands") && crush.contains(".config/crush/commands") && crush.contains(".crush/skills"))
        assertTrue(SlashCommands.command(AgentProgram.Auggie, "/p").contains("/p/.augment/commands"))
        assertTrue(SlashCommands.builtinsFor(AgentProgram.MistralVibe).any { it.name == "resume" })
    }

    @Test fun `filter ranks prefix before contains before description`() {
        val all = listOf(
            SlashCommand("review", "Review a pull request"),
            SlashCommand("preview", "Show a preview"),
            SlashCommand("init", "Make a review file"),
            SlashCommand("compact", "Summarise"),
        )
        assertEquals(listOf("review", "preview", "init"), SlashCommands.filter(all, "rev").map { it.name })
        assertEquals(4, SlashCommands.filter(all, "").size)
        assertTrue(SlashCommands.filter(all, "zzz").isEmpty())
    }

    @Test fun `each name once, built-in first`() {
        val merged = SlashCommands.merge(AgentProgram.Claude, listOf(SlashCommand("compact", "mine", SlashSource.User), SlashCommand("deploy", "ship it", SlashSource.Project)))
        val f = SlashCommands.filter(merged, "")
        assertEquals(1, f.count { it.name == "compact" })
        assertEquals(SlashSource.Builtin, f.first { it.name == "compact" }.source)
        assertTrue(f.any { it.name == "deploy" })
    }

    @Test fun `insert puts the name and a space`() = assertEquals("/skill:review ", SlashCommands.insert(SlashCommand("skill:review")))

    @Test fun `parse drops junk and keeps source and description`() {
        val l = SlashCommands.parse(listOf("S\tp\tdeploy\tShip it", "S\tu\ta:b\t\"Quoted\"", "S\tu\tbad name\tx", "garbage", "S\tu\tfolded\t>"))
        assertEquals(listOf("deploy", "a:b", "folded"), l.map { it.name })
        assertEquals(SlashSource.Project, l[0].source)
        assertEquals("Quoted", l[1].description)
        assertEquals("", l[2].description)
    }

    /** Runs the real remote script with sh against a made-up home and project: the capability, not the string. */
    @Test fun `the script reads commands and skills from home and project`() {
        val tmp = Files.createTempDirectory("slash").toFile()
        fun w(path: String, text: String) { File(tmp, path).also { it.parentFile.mkdirs() }.writeText(text) }
        w("home/.claude/commands/hello.md", "---\ndescription: Say hello\n---\nbody")
        w("home/.claude/commands/team/deploy.md", "# Deploy the thing\nmore")
        w("home/.claude/skills/review/SKILL.md", "---\nname: review\ndescription: \"Review code\"\n---\n")
        w("proj/.claude/commands/local.md", "Local only\n")
        val out = runScript(AgentProgram.Claude, File(tmp, "proj").path, File(tmp, "home").path)
        val got = SlashCommands.parse(out).associateBy { it.name }
        assertEquals("Say hello", got["hello"]?.description)
        assertEquals(SlashSource.User, got["hello"]?.source)
        assertEquals("Deploy the thing", got["team:deploy"]?.description)
        assertEquals("Review code", got["review"]?.description)
        assertEquals(SlashSource.Project, got["local"]?.source)
        assertEquals("Local only", got["local"]?.description)
    }

    @Test fun `gemini toml description and a missing folder`() {
        val tmp = Files.createTempDirectory("slash").toFile()
        File(tmp, "home/.gemini/commands").mkdirs()
        File(tmp, "home/.gemini/commands/plan.toml").writeText("description = \"Plan the work\"\nprompt = \"x\"\n")
        val out = runScript(AgentProgram.Gemini, File(tmp, "nowhere").path, File(tmp, "home").path)
        assertEquals(listOf("plan"), SlashCommands.parse(out).map { it.name })
        assertEquals("Plan the work", SlashCommands.parse(out).single().description)
    }

    @Test fun `catalog shows built-ins at once and the machine list after a read`() = runBlocking {
        var calls = 0
        val backend = object : SlashStub() { override suspend fun slashCommands(program: AgentProgram, cwd: String): List<SlashCommand> { calls++; return listOf(SlashCommand("mine", "", SlashSource.User)) } }
        val cat = SlashCatalog({ backend })
        assertTrue(cat.now("m", AgentProgram.Claude, "/w").none { it.name == "mine" })
        assertTrue(cat.load("m", AgentProgram.Claude, "/w"))
        assertTrue(cat.now("m", AgentProgram.Claude, "/w").any { it.name == "mine" })
        cat.load("m", AgentProgram.Claude, "/w")
        assertEquals(1, calls)
    }

    private fun runScript(p: AgentProgram, cwd: String, home: String): List<String> {
        val proc = ProcessBuilder("sh", "-c", SlashCommands.command(p, cwd)).also { it.environment()["HOME"] = home }.start()
        val lines = proc.inputStream.bufferedReader().readLines()
        proc.waitFor()
        return lines
    }
}

private open class SlashStub : HerdrBackend {
    override val kind = BackendKind.Core
    override val agents: StateFlow<List<Agent>> = MutableStateFlow(emptyList())
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(null)
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(null)
    override suspend fun run() {}
    override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
    override suspend fun sendText(id: String, text: String, force: Boolean) = SendResult.Sent
    override suspend fun sendKeys(id: String, keys: List<String>) {}
    override suspend fun interrupt(id: String) {}
    override suspend fun startAgent(spec: StartSpec) = "x"
    override suspend fun kill(id: String) {}
}
