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
    )

    /** States with no verified wording for a program: no pattern and no fixture (docs/HARNESSES.md says so). Everything else must have all three. */
    private val unverified = mapOf(
        "openhands" to setOf("idle"), "vibe" to setOf("idle"), "antigravity" to setOf("working", "idle"),
    )

    @Test fun `every harness reads working, blocked and idle off its fixture`() {
        for ((file, p) in harnesses) {
            val skip = unverified[file].orEmpty()
            if ("working" !in skip) assertEquals("$file working", AgentState.Working, ScreenInference.infer(p, screen("$file-working"))?.state)
            val b = ScreenInference.infer(p, screen("$file-blocked"))
            assertEquals("$file blocked", AgentState.Blocked, b?.state)
            assertTrue("$file blocked message", b!!.message.isNotBlank())
            if ("idle" !in skip) assertEquals("$file idle", AgentState.Idle, ScreenInference.infer(p, screen("$file-idle"))?.state)
        }
    }

    @Test fun `every supported harness has fixtures here, so none ships untested`() {
        val covered = harnesses.values.toSet()
        assertTrue("untested: ${ScreenInference.supported - covered}", covered.containsAll(ScreenInference.supported))
    }

    @Test fun `a plain shell, an unknown program or an empty screen is no status`() {
        assertNull(ScreenInference.infer(AgentProgram.Claude, screen("shell-plain")))
        assertNull(ScreenInference.infer(null, screen("claude-working")))
        assertNull(ScreenInference.infer(AgentProgram.Shell, screen("claude-working")))
        assertNull(ScreenInference.infer(AgentProgram.Claude, ""))
    }

    @Test fun `a prompt that scrolled off the bottom no longer counts`() {
        assertNull(ScreenInference.infer(AgentProgram.Claude, screen("claude-scrolled-away")))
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
