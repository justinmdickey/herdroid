package dev.dickey.herdroid.ui

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.ssh.CoreCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    @Test fun `ago`() {
        assertEquals("", Format.ago(1000, null)); assertEquals("now", Format.ago(100_000, 95_000)); assertEquals("45s", Format.ago(100_000, 55_000))
        assertEquals("5m", Format.ago(1_000_000, 700_000)); assertEquals("2h", Format.ago(10_000_000, 2_500_000)); assertEquals("3d", Format.ago(300_000_000, 10_000_000))
    }

    @Test fun `display name never a bare tilde`() {
        fun n(name: String, app: String = "shell", cwd: String = "/home/u") = Format.displayName(Agent("m", "t", name, app = app, cwd = cwd))
        assertEquals("shell \u00b7 home", n("~")); assertEquals("shell \u00b7 home", n("u@box:~$"))
        assertEquals("shell \u00b7 api", n("", cwd = "/srv/api")); assertEquals("pi", n("pi")); assertEquals("claude-code \u00b7 app", n("~", "claude-code", "/home/u/app"))
    }

    @Test fun `folder line shortens home and cuts long paths from the left`() {
        assertEquals("~", Format.folderLine("/home/u"))
        assertEquals("~/work/app", Format.folderLine("/home/u/work/app"))
        assertEquals("~/my docs/app", Format.folderLine("/home/u/my docs/app"))
        assertEquals("/", Format.folderLine("/"))
        assertEquals("/srv/api", Format.folderLine("/srv/api/"))
        assertEquals("", Format.folderLine(""))
        assertEquals("\u2026/api/src", Format.folderLine("/srv/development/projects/api/src"))
        assertEquals("~/work/app", Format.folderLine("/home/u/work/app"))
    }

    @Test fun `header line joins machine and folder, machine alone without one`() {
        assertEquals("Laptop \u00b7 ~/work/app", Format.headerSub("Laptop", "/home/u/work/app"))
        assertEquals("Laptop", Format.headerSub("Laptop", ""))
        assertEquals("Laptop", Format.headerSub("Laptop", "   "))
        assertEquals("~/work/app", Format.headerSub(null, "/home/u/work/app"))
        assertEquals("", Format.headerSub(null, ""))
        assertEquals("Laptop \u00b7 \u2026/api/src", Format.headerSub("Laptop", "/srv/development/projects/api/src"))
    }

    @Test fun `a shell prompt is not a task line`() {
        assertTrue(Format.isPlainShell(Agent("m", "t", "~", app = "bash", task = "u@box:~/src$")))
        assertEquals("", Format.taskLine("user@box:~$ ")); assertEquals("", Format.taskLine("tester@box: /")); assertEquals("", Format.taskLine("tester@box: ~/work")); assertEquals("ssh: a b", Format.taskLine("ssh: a b")); assertEquals("Fixing tests", Format.taskLine("Fixing tests"))
        assertFalse(Format.isPlainShell(Agent("m", "t", "x", app = "claude-code", state = AgentState.Working)))
    }

    @Test fun `blocked label follows the kind`() {
        fun l(k: BlockedKind?) = Format.stateLabel(Agent("m", "t", "n", state = AgentState.Blocked, kind = k))
        assertEquals("Needs approval", l(BlockedKind.Permission)); assertEquals("Has a question", l(BlockedKind.Question))
        assertEquals("Needs sign-in", l(BlockedKind.Auth)); assertEquals("Blocked", l(null))
    }

    @Test fun `link labels`() {
        assertEquals("Connected · 14 ms", Format.linkLabel(MachineStatus(LinkState.Connected, latencyMs = 14)))
        assertEquals("Reconnecting · dropped", Format.linkLabel(MachineStatus(LinkState.Reconnecting, detail = "dropped")))
        assertEquals("Trust this host", Format.linkLabel(MachineStatus(LinkState.NeedsTrust)))
        assertEquals("", Format.linkNote(MachineStatus(LinkState.Connected, latencyMs = 149)))
        assertEquals("150 ms", Format.linkNote(MachineStatus(LinkState.Connected, latencyMs = 150)))
        assertEquals("Reconnecting", Format.linkNote(MachineStatus(LinkState.Reconnecting)))
        assertEquals("Restarting", Format.linkNote(MachineStatus(LinkState.Connected, restarting = true)))
        assertEquals("a restart outranks the latency", "Restarting", Format.linkNote(MachineStatus(LinkState.Connected, latencyMs = 500, restarting = true)))
        assertEquals("Restarting", Format.linkLabel(MachineStatus(LinkState.Reconnecting, restarting = true)))
    }

    @Test fun `the remote command runs under sh with no quote that could break the wrapper`() {
        assertTrue(CoreCommand.command.startsWith("sh -c '") && CoreCommand.command.endsWith("'"))
        assertFalse("single quote inside the script", CoreCommand.SCRIPT.contains('\''))
        assertTrue(CoreCommand.SCRIPT.contains("herdr-core connect") && CoreCommand.SCRIPT.contains("hc connect") && CoreCommand.SCRIPT.contains(".local/bin"))
    }
}
