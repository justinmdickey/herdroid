package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerSwitchTest {
    private val both = ServerScan("1.2", "0.9")
    private val onlyTui = ServerScan(null, "0.9")
    private val onlyCore = ServerScan("1.2", null)

    @Test fun `a silent chosen server with the other answering offers the other`() {
        assertEquals(BackendKind.Tui, ServerSwitch.suggestion(BackendKind.Core, onlyTui))
        assertEquals(BackendKind.Core, ServerSwitch.suggestion(BackendKind.Tui, onlyCore))
    }

    @Test fun `nothing is offered when the chosen one answers, neither does, or the setting adapts itself`() {
        assertNull(ServerSwitch.suggestion(BackendKind.Core, both))
        assertNull(ServerSwitch.suggestion(BackendKind.Core, ServerScan(null, null)))
        assertNull(ServerSwitch.suggestion(BackendKind.Auto, onlyTui))
        assertNull(ServerSwitch.suggestion(BackendKind.Both, onlyTui))
    }

    @Test fun `the picker explains each choice`() {
        assertEquals("version 1.2", ServerSwitch.explain(BackendKind.Core, both))
        assertEquals("not answering", ServerSwitch.explain(BackendKind.Core, onlyTui))
        assertEquals("Uses whatever answers: herdr-core + TUI", ServerSwitch.explain(BackendKind.Auto, both))
        assertEquals(listOf(BackendKind.Auto, BackendKind.Both, BackendKind.Core, BackendKind.Tui), both.choices())
    }
}
