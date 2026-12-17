package dev.dickey.herdroid.backend

import dev.dickey.herdroid.backend.core.TerminalDto
import dev.dickey.herdroid.backend.core.TerminalTable
import dev.dickey.herdroid.backend.core.ForegroundDto
import dev.dickey.herdroid.backend.core.StatusDto
import dev.dickey.herdroid.ui.logo.LogoBadge
import dev.dickey.herdroid.ui.theme.BrandColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentProgramTest {
    @Test fun `names both servers report are recognised`() {
        // herdr-core status.app is the program's own word; the Herdr TUI reports its detected agent id.
        assertEquals(AgentProgram.Claude, AgentProgram.of("claude-code"))
        assertEquals(AgentProgram.Claude, AgentProgram.of("Claude"))
        assertEquals(AgentProgram.Copilot, AgentProgram.of("github-copilot"))
        assertEquals(AgentProgram.Pi, AgentProgram.of("pi"))
        assertEquals(AgentProgram.Qwen, AgentProgram.of("gemini", "qwen"))
        assertEquals(AgentProgram.Qwen, AgentProgram.of("gemini-cli", "node", "qwen"))
        assertEquals(AgentProgram.Gemini, AgentProgram.of("gemini", "node", "my-gemini"))
        assertEquals(AgentProgram.Omp, AgentProgram.of("oh-my-pi"))
        assertEquals(AgentProgram.Codex, AgentProgram.of("codex"))
        assertEquals(AgentProgram.Gemini, AgentProgram.of("gemini"))
        assertEquals(AgentProgram.OpenCode, AgentProgram.of("opencode"))
        assertEquals(AgentProgram.Hermes, AgentProgram.of("hermes"))
    }

    @Test fun `only whole words match, so pip is not pi and a path is trimmed`() {
        assertNull(AgentProgram.of("pip"))
        assertNull(AgentProgram.of("pixelflut"))
        assertEquals(AgentProgram.Vim, AgentProgram.of("", "/usr/bin/vim"))
        assertEquals(AgentProgram.Python, AgentProgram.of("", "python3"))
    }

    @Test fun `the program's own name wins over the foreground process`() {
        assertEquals(AgentProgram.Claude, AgentProgram.of("claude-code", "node"))
        assertEquals(AgentProgram.Node, AgentProgram.of("", "node"))
        assertEquals(AgentProgram.Shell, AgentProgram.of("", "bash"))
    }

    @Test fun `unknown and empty names give no program`() {
        assertNull(AgentProgram.of(""))
        assertNull(AgentProgram.of("my-own-script", "make"))
    }

    @Test fun `herdr-core carries the foreground process and progress onto the agent`() {
        val t = TerminalDto(
            "t1", status = StatusDto(state = "working", progress = 140, app = "claude-code"), reported = true,
            foreground = ForegroundDto("node", "/w"),
        )
        val a = TerminalTable.toAgent("m", t)
        assertEquals("node", a.program)
        assertEquals(100, a.progress)
        assertEquals(AgentProgram.Claude, a.programKind)
        // Progress only means something while the agent is busy.
        assertNull(TerminalTable.toAgent("m", t.copy(status = StatusDto(state = "idle", progress = 50, app = "claude-code"))).progress)
    }

    @Test fun `every known program has a tile colour or draws neutral, and marks are the ones with outlines`() {
        AgentProgram.entries.forEach { p ->
            if (p != AgentProgram.Shell) assertNotNull("${p.name} has no colour entry", BrandColors.tile(p) ?: if (BrandColors.hasMark(p)) 0 else null)
        }
        assertTrue(BrandColors.hasMark(AgentProgram.Claude))
        for (p in listOf(AgentProgram.Pi, AgentProgram.Copilot, AgentProgram.Kilo, AgentProgram.Goose, AgentProgram.Amp, AgentProgram.Droid, AgentProgram.Kiro, AgentProgram.Antigravity, AgentProgram.Codex, AgentProgram.Aider, AgentProgram.Crush, AgentProgram.Grok, AgentProgram.Hermes, AgentProgram.Omp, AgentProgram.Qoder, AgentProgram.Mastra, AgentProgram.Muse, AgentProgram.Devin, AgentProgram.Neovim, AgentProgram.CommandCode))
            assertTrue("${p.name} has a real mark", BrandColors.hasMark(p))
        for (p in listOf(AgentProgram.Letta, AgentProgram.Maki, AgentProgram.PiG, AgentProgram.DeepSeekHarness))
            assertFalse("${p.name} keeps its monogram", BrandColors.hasMark(p))
        // A near-black brand (Cursor, Ollama) would vanish on the black theme: neutral tile instead.
        assertNull(BrandColors.tile(AgentProgram.Cursor))
        assertNotNull(BrandColors.tile(AgentProgram.Claude))
    }

    private fun agent(state: AgentState, progress: Int? = null, seenSync: Boolean = false, turn: Long = 0, seen: Long? = null, live: Boolean = true) =
        Agent("m", "t1", "x", state = state, progress = progress, seenSync = seenSync, turn = turn, seen = seen, live = live)

    @Test fun `ring shows while working, dot shows when it needs you`() {
        assertEquals(LogoBadge(null, spinning = true, dot = null), LogoBadge.of(agent(AgentState.Working)))
        assertEquals(LogoBadge(0.4f, spinning = false, dot = null), LogoBadge.of(agent(AgentState.Working, progress = 40)))
        assertEquals(LogoBadge.Dot.Blocked, LogoBadge.of(agent(AgentState.Blocked)).dot)
        assertEquals(LogoBadge.Dot.Error, LogoBadge.of(agent(AgentState.Error)).dot)
        assertEquals(LogoBadge.Dot.Unread, LogoBadge.of(agent(AgentState.Done, seenSync = true)).dot)
        assertEquals(LogoBadge(null, false, null), LogoBadge.of(agent(AgentState.Idle)))
        assertEquals(LogoBadge(null, false, null), LogoBadge.of(agent(AgentState.Blocked, live = false)))
    }

    @Test fun `every program the launcher probes for is recognised, with its aliases`() {
        for (c in HostProbe.KNOWN) assertNotNull("$c is not a known program", AgentProgram.fromName(c))
        assertEquals(AgentProgram.MistralVibe, AgentProgram.fromName("vibe-rs"))
        assertEquals(AgentProgram.Kilo, AgentProgram.fromName("kilocode"))
        assertEquals(AgentProgram.Antigravity, AgentProgram.fromName("agy"))
        assertEquals(AgentProgram.Continue, AgentProgram.fromName("cn"))
        assertEquals(AgentProgram.OpenHands, AgentProgram.fromName("openhands"))
        assertEquals(AgentProgram.Auggie, AgentProgram.fromName("auggie"))
        assertEquals(AgentProgram.Omp, AgentProgram.fromName("omp"))
        assertEquals(AgentProgram.Gemini, AgentProgram.fromName("gemini"))   // retired in favour of agy, still installed widely
        assertNull(AgentProgram.fromName("cnn"))
    }
}
