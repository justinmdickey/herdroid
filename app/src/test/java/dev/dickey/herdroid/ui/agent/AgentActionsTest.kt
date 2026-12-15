package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class Recorder(var blocked: Boolean = false, var drop: Boolean = false) : HerdrBackend {
    override val kind = BackendKind.Core
    override val agents: StateFlow<List<Agent>> = MutableStateFlow(emptyList())
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(null)
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(null)
    val keys = mutableListOf<List<String>>(); val sends = mutableListOf<Pair<String, Boolean>>()
    override suspend fun run() {}
    override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult {
        if (drop) throw LinkLost("x")
        sends += text to force
        return if (blocked && !force) SendResult.Refused("blocked") else SendResult.Sent
    }
    override suspend fun sendKeys(id: String, keys: List<String>) { this.keys += keys }
    override suspend fun interrupt(id: String) {}
    override suspend fun startAgent(spec: StartSpec) = "x"
    override suspend fun kill(id: String) {}
}

class AgentActionsTest {
    @Test fun `approve presses 1 and deny presses esc`() = runTest {
        val b = Recorder(); val a = AgentActions({ b }, "t1")
        assertTrue(a.approve().ok); assertTrue(a.deny().ok)
        assertEquals(listOf(listOf("1"), listOf("esc")), b.keys)
    }

    @Test fun `a blocked agent needs a second explicit tap`() = runTest {
        val b = Recorder(blocked = true); val a = AgentActions({ b }, "t1")
        val first = a.send("go")
        assertFalse(first.ok); assertTrue(first.needsForce)
        val second = a.send("go", force = true)
        assertTrue(second.ok)
        assertEquals(listOf("go" to false, "go" to true), b.sends)
    }

    @Test fun `not connected and lost links give a notice, not a crash`() = runTest {
        assertEquals("Not connected", AgentActions({ null }, "t1").send("x").notice)
        assertEquals("Connection lost", AgentActions({ Recorder(drop = true) }, "t1").send("x").notice)
    }

    @Test fun `the draft is cleared after a send only if the user typed nothing more`() {
        assertEquals("", draftAfterSend("hello ", "hello"))
        assertEquals("hello and more", draftAfterSend("hello and more", "hello"))
    }

    @Test fun `a call that got no answer says it may still go through`() = runTest {
        val b = object : HerdrBackend by Recorder() { override suspend fun sendText(id: String, text: String, force: Boolean): SendResult = throw dev.dickey.herdroid.backend.CallTimeout("late") }
        val r = AgentActions({ b }, "t1").send("x")
        assertFalse(r.ok); assertTrue(r.notice!!.contains("may still"))
    }

    @Test fun `the local guard stops a send into a blocked agent unless forced`() {
        assertTrue(sendGuard(agentBlocked = true, force = false)!!.needsForce)
        assertEquals(null, sendGuard(agentBlocked = true, force = true))
        assertEquals(null, sendGuard(agentBlocked = false, force = false))
    }
}
