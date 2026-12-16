package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenInferenceTest {
    private fun screen(name: String) = javaClass.classLoader!!.getResource("screens/$name.txt")!!.readText()

    private val harnesses = mapOf(
        "claude" to AgentProgram.Claude, "codex" to AgentProgram.Codex, "gemini" to AgentProgram.Gemini, "opencode" to AgentProgram.OpenCode,
        "pi" to AgentProgram.Pi, "cursor" to AgentProgram.Cursor, "aider" to AgentProgram.Aider, "goose" to AgentProgram.Goose,
        "amp" to AgentProgram.Amp, "qwen" to AgentProgram.Qwen, "kimi" to AgentProgram.Kimi, "hermes" to AgentProgram.Hermes,
        "copilot" to AgentProgram.Copilot, "droid" to AgentProgram.Droid, "cline" to AgentProgram.Cline, "kiro" to AgentProgram.Kiro,
        "crush" to AgentProgram.Crush, "kilo" to AgentProgram.Kilo, "openhands" to AgentProgram.OpenHands, "vibe" to AgentProgram.MistralVibe,
        "grok" to AgentProgram.Grok, "antigravity" to AgentProgram.Antigravity, "continue" to AgentProgram.Continue,
        "devin" to AgentProgram.Devin, "letta" to AgentProgram.Letta, "maki" to AgentProgram.Maki, "muse" to AgentProgram.Muse, "qoder" to AgentProgram.Qoder,
    )

    /** States with no verified wording for a program: no pattern and no fixture (docs/HARNESSES.md says so). Everything else must have all three. */
    private val unverified = mapOf(
        "openhands" to setOf("idle"), "vibe" to setOf("idle"), "antigravity" to setOf("working", "idle"),
        // Herdr's manifests have no blocked rule for Pi (it asks nothing on the screen).
        "pi" to setOf("blocked"),
    )

    @Test fun `every harness reads working, blocked and idle off its fixture`() {
        for ((file, p) in harnesses) {
            val skip = unverified[file].orEmpty()
            if ("working" !in skip) assertEquals("$file working", AgentState.Working, ScreenInference.infer(p, screen("$file-working"))?.state)
            if ("blocked" !in skip) {
                val b = ScreenInference.infer(p, screen("$file-blocked"))
                assertEquals("$file blocked", AgentState.Blocked, b?.state)
                assertTrue("$file blocked message", b!!.message.isNotBlank())
            }
            if ("idle" !in skip) assertEquals("$file idle", AgentState.Idle, ScreenInference.infer(p, screen("$file-idle"))?.state)
        }
    }

    @Test fun `every supported harness has fixtures here, so none ships untested`() {
        val covered = harnesses.values.toSet()
        assertTrue("untested: ${ScreenInference.supported - covered}", covered.containsAll(ScreenInference.supported))
    }

    @Test fun `a plain shell, an unknown program or an empty screen is no status`() {
        assertNull(ScreenInference.infer(null, screen("claude-working")))
        assertNull(ScreenInference.infer(AgentProgram.Shell, screen("claude-working")))
        assertNull(ScreenInference.infer(AgentProgram.Claude, ""))
        assertNull(ScreenInference.infer(AgentProgram.Claude, "  \n \n"))
    }

    @Test fun `Herdr reads a known agent that shows no working or blocked sign as idle`() {
        // Herdr's own rule ("a known agent with no match is idle"); Herdroid's own patterns keep "no match = no status".
        assertEquals(AgentState.Idle, ScreenInference.infer(AgentProgram.Claude, screen("shell-plain"))?.state)
        assertNull(ScreenInference.infer(AgentProgram.Aider, screen("shell-plain")))
    }

    @Test fun `a prompt that scrolled off the bottom no longer counts`() {
        assertEquals(AgentState.Idle, ScreenInference.infer(AgentProgram.Claude, screen("claude-scrolled-away"))?.state)
    }

    @Test fun `Claude's spinner line, background agents, forms and MCP dialogs are read as Herdr reads them`() {
        assertEquals(AgentState.Working, ScreenInference.infer(AgentProgram.Claude, screen("claude-spinner-working"))?.state)
        assertEquals(AgentState.Working, ScreenInference.infer(AgentProgram.Claude, screen("claude-background-agents"))?.state)
        assertEquals(AgentState.Blocked, ScreenInference.infer(AgentProgram.Claude, screen("claude-form-blocked"))?.state)
        val mcp = ScreenInference.infer(AgentProgram.Claude, screen("claude-mcp-elicitation"))
        assertEquals(AgentState.Blocked, mcp?.state)
        assertTrue(mcp!!.message.contains("MCP") || mcp.message.contains("Esc to cancel"))
    }

    @Test fun `a screen padded with empty rows under the text reads the same`() {
        val padded = screen("claude-spinner-working").trimEnd() + "\n".repeat(80)
        assertEquals(AgentState.Working, ScreenInference.infer(AgentProgram.Claude, padded)?.state)
        assertEquals(AgentState.Blocked, ScreenInference.infer(AgentProgram.Codex, screen("codex-blocked").trimEnd() + "\n".repeat(100))?.state)
    }

    @Test fun `the transcript viewer says nothing about state`() {
        assertNull(ScreenInference.infer(AgentProgram.Claude, screen("claude-transcript-viewer")))
    }

    @Test fun `the title alone is a status for the agents that put it there`() {
        fun t(p: AgentProgram, title: String) = ScreenInference.infer(p, "", title)?.state
        assertEquals(AgentState.Working, t(AgentProgram.Claude, "⠂ Fix the login bug"))
        assertEquals(AgentState.Working, t(AgentProgram.Claude, "◐ Fix the login bug"))
        assertEquals(AgentState.Idle, t(AgentProgram.Claude, "✳ Claude Code"))
        assertEquals(AgentState.Working, t(AgentProgram.Codex, "⠙ my-repo"))
        assertEquals(AgentState.Blocked, t(AgentProgram.Codex, "[ ! ] Action Required | my-repo"))
        assertEquals(AgentState.Idle, t(AgentProgram.Codex, "my-repo"))
        assertEquals(AgentState.Working, t(AgentProgram.Hermes, "⏳ thinking"))
        assertEquals(AgentState.Blocked, t(AgentProgram.Hermes, "⚠ approval"))
        assertEquals(AgentState.Idle, t(AgentProgram.Hermes, "✓ done"))
        assertEquals(AgentState.Working, t(AgentProgram.Qwen, "◐ qwen"))
        assertEquals(AgentState.Blocked, t(AgentProgram.Qwen, "✳ qwen"))
        assertEquals(AgentState.Blocked, t(AgentProgram.Grok, "Action Required - grok"))
        assertEquals(AgentState.Idle, t(AgentProgram.Amp, "repo - amp - main"))
        assertNull(t(AgentProgram.Claude, ""))
        assertNull(t(AgentProgram.Gemini, "gemini"))
    }

    @Test fun `a blocked title beats a quiet screen and a working title beats an idle footer`() {
        assertEquals(AgentState.Blocked, ScreenInference.infer(AgentProgram.Codex, screen("codex-idle"), "[ ! ] Action Required")?.state)
        assertEquals(AgentState.Working, ScreenInference.infer(AgentProgram.Claude, screen("claude-idle"), "⠋ Fix")?.state)
    }

    @Test fun `a terminal with no status is read from its title without opening its screen`() {
        val a = Agent("m", "t1", "x", app = "claude-code", title = "⠂ Fix the login bug", task = "Fix the login bug")
        val read = InferredStatus.fromTitle(a)!!
        assertEquals(AgentState.Working, read.second.state)
        val out = InferredStatus.overlay(listOf(AgentRow(a, "m")), emptyMap()).single().agent
        assertEquals(AgentState.Working, out.state)
        // No title, no reading; and a server status is never replaced.
        assertNull(InferredStatus.fromTitle(a.copy(title = "")))
        val reported = InferredStatus.overlay(listOf(AgentRow(a.copy(state = AgentState.Idle), "m")), emptyMap()).single().agent
        assertEquals(AgentState.Idle, reported.state)
    }

    @Test fun `Herdr's manifests cover the agents they list and Herdroid's own patterns the rest`() {
        for (p in listOf(AgentProgram.Claude, AgentProgram.Codex, AgentProgram.Devin, AgentProgram.Letta, AgentProgram.Maki, AgentProgram.Muse, AgentProgram.Qoder, AgentProgram.Copilot, AgentProgram.Antigravity)) {
            assertTrue("$p", ScreenInference.usesManifest(p))
        }
        for (p in listOf(AgentProgram.Aider, AgentProgram.Goose, AgentProgram.Crush, AgentProgram.OpenHands, AgentProgram.MistralVibe, AgentProgram.Continue)) {
            assertTrue("$p", !ScreenInference.usesManifest(p) && p in ScreenInference.supported)
        }
    }

    @Test fun `wording of one harness does not turn another one's screen into a status`() {
        // OpenCode's footer on an Aider terminal: nothing.
        assertNull(ScreenInference.infer(AgentProgram.Aider, screen("opencode-working")))
    }

    @Test fun `OpenCode is recognised by its footer when the process name says nothing`() {
        assertEquals(AgentProgram.OpenCode, ScreenInference.detect(screen("opencode-working")))
        assertNotNull(ScreenInference.infer(ScreenInference.detect(screen("opencode-working")), screen("opencode-working")))
        assertNull(ScreenInference.detect(screen("shell-plain")))
    }

    @Test fun `a shell or node terminal showing an OpenCode footer is read as OpenCode`() {
        val a = Agent("m", "t1", "oc", program = "bash")
        val row = AgentRow(a, "m")
        val read = InferredStatus.read(a, screen("opencode-working"))!!
        assertEquals(AgentProgram.OpenCode, read.first)
        val out = InferredStatus.overlay(listOf(row), mapOf(a.ref to read)).single().agent
        assertEquals(AgentState.Working, out.state); assertEquals(AgentProgram.OpenCode, out.programKind)
        assertNull(InferredStatus.read(a, screen("shell-plain")))
    }

    @Test fun `a status the server reported is never overwritten`() {
        val a = Agent("m", "t1", "x", app = "claude-code", state = AgentState.Idle)
        val out = InferredStatus.overlay(listOf(AgentRow(a, "m")), mapOf(a.ref to (AgentProgram.Claude to ScreenInference.Inferred(AgentState.Working)))).single().agent
        assertEquals(AgentState.Idle, out.state)
    }
}
