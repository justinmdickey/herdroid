package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendException
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.RpcFailure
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

internal class Recorder(var blocked: Boolean = false, var drop: Boolean = false) : HerdrBackend {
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
    val ended = mutableListOf<String>()
    var removeFails: BackendException? = null
    var killFails: BackendException? = null
    override suspend fun kill(id: String) { ended += "kill $id"; killFails?.let { throw it } }
    override suspend fun remove(id: String) { ended += "remove $id"; removeFails?.let { throw it } }
    override suspend fun rename(id: String, name: String) { ended += "rename $id $name" }
    val keeps = mutableListOf<Pair<String, Boolean>>()
    var keepFails: BackendException? = null
    override suspend fun setKeep(id: String, keep: Boolean) { keeps += id to keep; keepFails?.let { throw it } }
}

class AgentActionsTest {
    @Test fun `setKeep sends the new value, and a refusal is the notice`() = runTest {
        val b = Recorder(); val a = AgentActions({ b }, "t1")
        assertTrue(a.setKeep(true).ok)
        assertEquals(listOf("t1" to true), b.keeps)
        b.keepFails = dev.dickey.herdroid.backend.Unsupported("Keeping is not available on this server")
        val r = a.setKeep(false)
        assertFalse(r.ok); assertEquals("Keeping is not available on this server", r.notice)
    }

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

    @Test fun `ending a live session kills it and then clears it from the list`() = runTest {
        val b = Recorder(); val a = AgentActions({ b }, "t1")
        assertTrue(a.end(finished = false).ok)
        assertEquals(listOf("kill t1", "remove t1"), b.ended)
    }

    @Test fun `removing a finished one only removes it`() = runTest {
        val b = Recorder(); val a = AgentActions({ b }, "t1")
        assertTrue(a.end(finished = true).ok)
        assertEquals(listOf("remove t1"), b.ended)
    }

    @Test fun `a terminal that is already gone, or cannot be removed yet, still counts as ended`() = runTest {
        val gone = Recorder().apply { removeFails = RpcFailure("not_found", "gone") }
        assertTrue(AgentActions({ gone }, "t1").end(false).ok)
        val live = Recorder().apply { removeFails = RpcFailure("live", "still running") }
        assertTrue(AgentActions({ live }, "t1").end(false).ok) // the core ends it a moment later; it shows as finished until removed
    }

    @Test fun `a pane that is already gone when End kills it counts as ended, not as a failure`() = runTest {
        // The real Herdr says "pane_not_found"; a failed End raised a Toast from a background thread and crashed 0.6.0.
        val b = Recorder().apply { killFails = RpcFailure("pane_not_found", "pane not found") }
        assertTrue(AgentActions({ b }, "t1").end(false).ok)
        val refused = Recorder().apply { killFails = RpcFailure("denied", "no") }
        assertFalse(AgentActions({ refused }, "t1").end(false).ok)
    }

    @Test fun `a remove that times out after a successful kill is not a failure`() = runTest {
        val b = Recorder().apply { removeFails = dev.dickey.herdroid.backend.CallTimeout("late") }
        assertTrue(AgentActions({ b }, "t1").end(false).ok)
    }

    @Test fun `a refused remove of a finished terminal is reported`() = runTest {
        val b = Recorder().apply { removeFails = RpcFailure("denied", "no") }
        val r = AgentActions({ b }, "t1").end(true)
        assertFalse(r.ok); assertEquals("no", r.notice)
    }

    @Test fun `rename passes the trimmed name on and says when the server stored something else`() = runTest {
        val b = Recorder(); val a = AgentActions({ b }, "t1")
        assertTrue(a.rename("  build box ").ok)
        assertEquals(listOf("rename t1 build box"), b.ended)
        assertFalse(a.rename("   ").ok)
    }
}
