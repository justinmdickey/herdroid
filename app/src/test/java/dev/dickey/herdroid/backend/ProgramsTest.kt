package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgramsTest {
    @Test fun `shells and interpreters come from Herdr's list`() {
        for (s in listOf("bash", "zsh", "fish", "nu", "pwsh", "cmd", "ion")) assertTrue(s, Programs.isShell(s))
        for (i in listOf("node", "bun", "bunx", "deno", "python3", "npx", "uv", "uvx", "env", "sudo", "nice", "watch", "nodemon", "/usr/bin/node")) assertTrue(i, Programs.isInterpreter(i))
        assertTrue(!Programs.isInterpreter("claude")); assertTrue(!Programs.isShell("node"))
    }

    @Test fun `launch commands add only what Herdr adds`() {
        assertEquals(listOf("--no-daemon"), Programs.launchArgs("codex"))
        assertEquals(emptyList<String>(), Programs.launchArgs("claude"))
        assertEquals(emptyList<String>(), Programs.launchArgs("cursor-agent"))
        assertEquals(emptyList<String>(), Programs.launchArgs("nothing"))
    }

    @Test fun `run commands are the first word of each Herdr launch command`() {
        val run = Programs.runCommands()
        assertTrue("pig" in run); assertTrue("dsh-tui" in run); assertTrue("agent" in run)
        // The command, not the flags after it, and only entries Herdr can start (mastracode has no run command).
        assertTrue("--no-daemon" !in run); assertTrue("mastracode" !in run); assertTrue("muse" !in run)
    }

    @Test fun `Cursor also runs as agent`() {
        assertEquals(AgentProgram.Cursor, AgentProgram.fromName("agent"))
        assertEquals(AgentProgram.Cursor, AgentProgram.fromName("cursor-agent"))
        assertTrue("agent" in Programs.agentNames())
    }

    @Test fun `plain names for the tools that are not agents`() {
        assertEquals("Activity", Programs.friendlyName("htop")); assertEquals("Activity", Programs.friendlyName("btop"))
        assertEquals("Git Changes", Programs.friendlyName("lazygit"))
        assertNull(Programs.friendlyName("my-own-script"))
    }

    @Test fun `an interpreter is looked through to the program it runs`() {
        assertEquals("claude", Programs.seeThrough("node", listOf("node", "/home/me/.nvm/versions/node/v22/bin/claude")))
        assertEquals("claude-code", Programs.seeThrough("node", listOf("node", "/usr/lib/node_modules/@anthropic-ai/claude-code/cli.js")))
        assertEquals("codex", Programs.seeThrough("node", listOf("node", "--no-warnings", "/usr/lib/node_modules/@openai/codex/bin/codex.js")))
        assertEquals("opencode", Programs.seeThrough("bun", listOf("bun", "run", "opencode")))
        assertEquals("gemini", Programs.seeThrough("npx", listOf("npx", "-y", "gemini")))
        assertEquals("claude", Programs.seeThrough("sudo", listOf("sudo", "-u", "me", "claude")))
        assertEquals("hermes", Programs.seeThrough("python3", listOf("python3", "/home/me/.hermes/venv/bin/hermes")))
        assertEquals("claude", Programs.seeThrough("env", listOf("env", "FOO=1", "claude")))
    }

    @Test fun `a wrapper's option values are never mistaken for the program`() {
        // The user of sudo, the package of uv, the seconds of watch: values that happen to be known program names.
        assertEquals("hermes", Programs.seeThrough("sudo", listOf("sudo", "-u", "claude", "hermes")))
        assertEquals("sudo", Programs.seeThrough("sudo", listOf("sudo", "-u", "claude")))
        assertEquals("sudo", Programs.seeThrough("sudo", listOf("sudo", "--user", "claude")))
        assertEquals("hermes", Programs.seeThrough("uv", listOf("uv", "run", "--with", "claude", "hermes")))
        assertEquals("hermes", Programs.seeThrough("watch", listOf("watch", "-n", "2", "hermes")))
        // An assignment is a value whatever follows its slash.
        assertEquals("hermes", Programs.seeThrough("env", listOf("env", "A=claude/claude", "hermes")))
        assertEquals("claude", Programs.seeThrough("env", listOf("env", "PATH=/usr/bin", "claude")))
        // npx with an unknown versioned package finds nothing, not a wrong program.
        assertEquals("npx", Programs.seeThrough("npx", listOf("npx", "-y", "pkg@1.2")))
    }

    @Test fun `an interpreter running something unknown, or a plain program, is left as it is`() {
        assertEquals("node", Programs.seeThrough("node", listOf("node", "server.js")))
        assertEquals("node", Programs.seeThrough("node", listOf("node")))
        assertEquals("node", Programs.seeThrough("node", emptyList()))
        assertEquals("claude", Programs.seeThrough("claude", listOf("claude", "vim")))
        // A path that merely contains a short agent name is no evidence.
        assertEquals("node", Programs.seeThrough("node", listOf("node", "/home/pi/app/server.js")))
        // Only the first words count: later ones are the script's own arguments.
        assertEquals("node", Programs.seeThrough("node", listOf("node", "server.js", "a", "b", "--editor", "vim")))
    }
}
