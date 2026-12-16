package dev.dickey.herdroid.data

import dev.dickey.herdroid.backend.AgentProgram
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewRouteTest {
    @Test fun `a program with a chat view first opens on the agent screen, the others in the terminal`() {
        assertEquals(SessionView.Agent, ViewRoute.firstView(AgentProgram.Claude))
        assertEquals(SessionView.Agent, ViewRoute.firstView(AgentProgram.Codex))
        assertEquals(SessionView.Agent, ViewRoute.firstView(AgentProgram.Hermes))
        assertEquals(SessionView.Terminal, ViewRoute.firstView(AgentProgram.Vim))
        assertEquals(SessionView.Terminal, ViewRoute.firstView(null))
        // A notification's own fallback (the agent screen) is kept for programs without chat.
        assertEquals(SessionView.Agent, ViewRoute.firstView(null, default = SessionView.Agent))
    }

    @Test fun `the remembered view still wins, and a server that cannot attach has no terminal`() {
        val first = ViewRoute.firstView(AgentProgram.Claude)
        assertEquals(SessionView.Terminal, ViewRoute.pick(SessionView.Terminal, true, first))
        assertEquals(SessionView.Agent, ViewRoute.pick(null, true, first))
        assertEquals(SessionView.Terminal, ViewRoute.pick(null, true, ViewRoute.firstView(null)))
        assertEquals(SessionView.Agent, ViewRoute.pick(SessionView.Terminal, false, SessionView.Terminal))
    }
}
