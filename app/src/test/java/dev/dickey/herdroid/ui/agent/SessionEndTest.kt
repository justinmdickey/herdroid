package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.Agent
import org.junit.Assert.assertEquals
import org.junit.Test

/** #45: a session that ends while its screen is open sends you back to the list with a message. */
class SessionEndTest {
    private val running = Agent("m", "t1", "build", live = true)

    @Test fun `a running session whose terminal finished ended`() =
        assertEquals(true, sessionEnded(running.copy(live = false), wasLive = true, machineSynced = true, byUser = false))

    @Test fun `a session that vanished from a connected machine ended`() =
        assertEquals(true, sessionEnded(null, wasLive = true, machineSynced = true, byUser = false))

    @Test fun `a row missing before the machine's snapshot has arrived is not an end (issue 71)`() =
        assertEquals(false, sessionEnded(null, wasLive = true, machineSynced = false, byUser = false))

    @Test fun `a row missing only because the link is down is not an end`() =
        assertEquals(false, sessionEnded(null, wasLive = true, machineSynced = false, byUser = false))

    @Test fun `opening an already finished session does not close it`() =
        assertEquals(false, sessionEnded(running.copy(live = false), wasLive = false, machineSynced = true, byUser = false))

    @Test fun `ending it yourself says nothing`() =
        assertEquals(false, sessionEnded(null, wasLive = true, machineSynced = true, byUser = true))

    @Test fun `still running is not an end`() =
        assertEquals(false, sessionEnded(running, wasLive = true, machineSynced = true, byUser = false))

    @Test fun `the message names the session and a non-zero exit code only`() {
        assertEquals("build ended", endedMessage("build", null))
        assertEquals("build ended", endedMessage("build", 0))
        assertEquals("build ended (exit code 2)", endedMessage("build", 2))
    }
}
