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

    @Test fun `blocked label follows the kind`() {
        fun l(k: BlockedKind?) = Format.stateLabel(Agent("m", "t", "n", state = AgentState.Blocked, kind = k))
        assertEquals("Needs approval", l(BlockedKind.Permission)); assertEquals("Has a question", l(BlockedKind.Question))
        assertEquals("Needs sign-in", l(BlockedKind.Auth)); assertEquals("Blocked", l(null))
    }

    @Test fun `link labels`() {
        assertEquals("Connected · 14 ms", Format.linkLabel(MachineStatus(LinkState.Connected, latencyMs = 14)))
        assertEquals("Reconnecting · dropped", Format.linkLabel(MachineStatus(LinkState.Reconnecting, detail = "dropped")))
        assertEquals("Trust this host", Format.linkLabel(MachineStatus(LinkState.NeedsTrust)))
    }

    @Test fun `the remote command runs under sh with no quote that could break the wrapper`() {
        assertTrue(CoreCommand.command.startsWith("sh -c '") && CoreCommand.command.endsWith("'"))
        assertFalse("single quote inside the script", CoreCommand.SCRIPT.contains('\''))
        assertTrue(CoreCommand.SCRIPT.contains("herdr-core connect") && CoreCommand.SCRIPT.contains("hc connect") && CoreCommand.SCRIPT.contains(".local/bin"))
    }
}
