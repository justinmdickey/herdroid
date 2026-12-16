package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeenTest {
    private fun a(state: AgentState = AgentState.Done, turn: Long = 3, seen: Long? = 2, sync: Boolean = true, live: Boolean = true) =
        Agent("m", "t1", "a", state = state, turn = turn, seen = seen, seenSync = sync, live = live)

    @Test fun `looking at an unread agent writes its turn`() = assertEquals(3L, Seen.toWrite(a()))

    @Test fun `it only raises, never lowers or repeats`() {
        assertNull(Seen.toWrite(a(turn = 3, seen = 3)))
        assertNull(Seen.toWrite(a(turn = 3, seen = 9)))
    }

    @Test fun `a missing label is written too, even at turn zero`() {
        assertEquals(5L, Seen.toWrite(a(turn = 5, seen = null)))
        assertEquals(0L, Seen.toWrite(a(turn = 0, seen = null, state = AgentState.Working)))
    }

    @Test fun `blocked and working agents are marked too when looked at`() = assertEquals(3L, Seen.toWrite(a(state = AgentState.Blocked)))

    @Test fun `nothing is written without shared seen state or for a finished terminal`() {
        assertNull(Seen.toWrite(a(sync = false)))
        assertNull(Seen.toWrite(a(live = false)))
    }

    @Test fun `mark unread writes turn minus one, only for a read idle agent past turn zero`() {
        assertEquals(2L, Seen.unreadTarget(a(state = AgentState.Idle, turn = 3, seen = 3)))
        assertEquals(2L, Seen.unreadTarget(a(state = AgentState.Idle, turn = 3, seen = null)))
        assertNull(Seen.unreadTarget(a(state = AgentState.Idle, turn = 0, seen = 0)))
        assertNull(Seen.unreadTarget(a(state = AgentState.Done)))
        assertNull(Seen.unreadTarget(a(state = AgentState.Working)))
        assertNull(Seen.unreadTarget(a(state = AgentState.Idle, sync = false)))
    }
}
