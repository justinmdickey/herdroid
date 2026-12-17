package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InferredPromptTest {
    private fun screen(name: String) = javaClass.classLoader!!.getResource("screens/$name.txt")!!.readText()
    private fun print(s: String, q: String = "Do you want to proceed?") = InferredPrompt.fingerprint(s, q)

    @Test fun `only a prompt whose yes and no can be found gets Approve and Deny`() {
        val sure = listOf("claude-blocked", "claude-permission-menu", "claude-trust", "claude-mcp-elicitation", "codex-blocked", "copilot-blocked", "droid-blocked", "letta-blocked")
        val unsure = listOf("claude-form-blocked", "kiro-blocked", "goose-blocked", "crush-blocked", "cursor-blocked", "opencode-blocked", "amp-blocked", "maki-blocked", "claude-idle", "shell-plain")
        assertEquals(sure, (sure + unsure).filter { InferredPrompt.answerable(screen(it)) })
        assertTrue(InferredPrompt.answerable("Overwrite config.yml? (y/n)"))
        // A y/n in the text of a menu: which of the two would a yes answer?
        assertFalse(InferredPrompt.answerable(" Run: ask.sh (y/n)\n ❯ 1. Yes\n   2. No"))
    }

    @Test fun `the command is part of the prompt, above or below the question`() {
        val a = screen("claude-permission-menu")
        assertNotEquals(print(a), print(a.replace("   npm install\n", "   npm publish\n")))
        val c = screen("codex-blocked"); val q = "Would you like to run the following command?"
        assertNotEquals(print(c, q), print(c.replace("origin main", "origin docs"), q))
        assertNotEquals(print("cp a b\nDo you want to proceed?"), print("cp ab\nDo you want to proceed?"))
        assertNotEquals(print("sleep 5s\nDo you want to proceed?"), print("sleep 50s\nDo you want to proceed?"))
    }

    @Test fun `the cursor, the frame, a wider terminal and lines above the dialog are not`() {
        val rule = "─".repeat(40)
        val a = "old output\n$rule\n Bash\n   make all\n Do you want to proceed?\n ❯ 1. Yes\n   2. No\n Esc to cancel\n 12% context"
        assertEquals(print(a), print("more\nnew output\n${rule.repeat(2)}\n  Bash\n    make all\n\n Do you want to proceed?\n   1. Yes\n ❯ 2. No\n\n Esc to cancel\n 13% context\n tip"))
        assertEquals(print("│ make all │\nDo you want to proceed?"), print("│ make all      │\nDo you want to proceed?"))
    }

    @Test fun `an agent recognised by its footer alone is still known when its prompt is answered`() {
        val text = "? for shortcuts · auto-accept\n" + screen("claude-permission-menu")
        val a = Agent("m", "t1", "x", program = "node")
        val read = InferredStatus.read(a, text)!!
        val i = read.second.copy(promptKey = InferredPrompt.key(read.second.fingerprint, 0))
        val row = InferredStatus.overlay(listOf(AgentRow(a, "m")), mapOf(a.ref to (read.first to i))).single().agent
        assertEquals(AgentProgram.Claude, row.programKind); assertEquals(BlockedKind.Permission, row.kind)
        assertTrue(InferredPrompt.same(row, text))
        assertFalse(InferredPrompt.same(row, text.replace("   npm install\n", "   npm publish\n")))
        assertFalse(InferredPrompt.same(row, screen("claude-idle")))
    }

    @Test fun `only a title that outranks every rule about the screen proves an agent works`() {
        assertTrue(ScreenInference.titleProvesWorking(AgentProgram.Claude, "⠂ Fix"))
        assertTrue(ScreenInference.titleProvesWorking(AgentProgram.Codex, "⠙ my-repo"))
        assertFalse(ScreenInference.titleProvesWorking(AgentProgram.Claude, "✳ Fix"))
        assertFalse(ScreenInference.titleProvesWorking(AgentProgram.Codex, "[ ! ] Action Required"))
        assertFalse(ScreenInference.titleProvesWorking(AgentProgram.Aider, "⠂ Fix"))
        // Grok's screen rules for a prompt outrank its title.
        for (t in listOf("⠂ grok", "⠋ Working - grok")) assertFalse(ScreenInference.titleProvesWorking(AgentProgram.Grok, t))
    }
}
