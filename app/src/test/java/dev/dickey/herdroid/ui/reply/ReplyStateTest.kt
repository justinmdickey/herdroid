package dev.dickey.herdroid.ui.reply

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.data.DraftStore
import dev.dickey.herdroid.data.MemoryKv
import dev.dickey.herdroid.ui.agent.AgentActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class SendProbe(var blocked: Boolean = false) : HerdrBackend {
    override val kind = BackendKind.Core
    override val agents: StateFlow<List<Agent>> = MutableStateFlow(emptyList())
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(null)
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(null)
    val sent = mutableListOf<Pair<String, Boolean>>()
    override suspend fun run() {}
    override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult {
        sent += text to force
        return if (blocked && !force) SendResult.Refused("blocked") else SendResult.Sent
    }
    override suspend fun sendKeys(id: String, keys: List<String>) {}
    var interrupts = 0
    var interruptFails = false
    override suspend fun interrupt(id: String) { interrupts++; if (interruptFails) throw dev.dickey.herdroid.backend.RpcFailure("denied", "not allowed") }
    override suspend fun startAgent(spec: StartSpec) = "x"
    override suspend fun kill(id: String) {}
}

/** The reply shared by the agent screen, the compose sheet and the live terminal: one draft per agent, one guarded send. */
class ReplyStateTest {
    private val ref = AgentRef("m1", "t1")
    private val long = "first paragraph\n\nsecond paragraph after a blank line\n\n\n" + "x".repeat(2000)

    @Test fun `a long multi-line draft goes out as one send with its blank lines intact`() = runTest {
        val b = SendProbe(); val drafts = DraftStore(MemoryKv())
        val r = ReplyState(this, ref, drafts, AgentActions({ b }, "t1"), { false })
        r.restore(""); r.onDraft(long); r.send(false); runCurrent()
        assertEquals(listOf(long to false), b.sent)
        assertEquals("", r.draft); assertEquals(1, r.sentCount)
        assertEquals("the saved draft is cleared too", "", drafts.load(ref))
    }

    @Test fun `once the agent has its answer the guard's question goes and the text stays`() = runTest {
        val b = SendProbe(blocked = true); var waiting = true
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ b }, "t1"), { waiting })
        r.restore(""); r.onDraft("next"); r.send(false); runCurrent()
        assertTrue(r.needsForce)
        waiting = false; b.blocked = false; r.unblocked()
        assertFalse(r.needsForce); assertEquals(null, r.notice); assertEquals("next", r.draft)
        r.send(false); runCurrent()
        assertEquals("a plain send, not a forced one", listOf("next" to false), b.sent)
    }

    @Test fun `an error stays when the agent stops waiting`() = runTest {
        val b = SendProbe().apply { interruptFails = true }
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ b }, "t1"), { false })
        r.restore(""); r.stop(); runCurrent(); val said = r.notice
        assertTrue(said != null); r.unblocked(); assertEquals(said, r.notice)
    }

    @Test fun `a blocked agent refuses the send until it is explicit, and the draft survives`() = runTest {
        val b = SendProbe(blocked = true)
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ b }, "t1"), { true })
        r.restore(""); r.onDraft("go ahead"); r.send(false); runCurrent()
        assertTrue(r.needsForce); assertTrue(b.sent.isEmpty()); assertEquals("go ahead", r.draft); assertEquals(0, r.sentCount)
        r.send(true); runCurrent()
        assertEquals(listOf("go ahead" to true), b.sent); assertEquals("", r.draft)
    }

    @Test fun `a draft saved on one screen is the draft on the other`() = runTest {
        val drafts = DraftStore(MemoryKv())
        drafts.save(ref, "half-written thought")
        val r = ReplyState(this, ref, drafts, AgentActions({ SendProbe() }, "t1"), { false })
        r.restore(drafts.load(ref))
        assertEquals("half-written thought", r.draft)
        // a second state for the same agent (the other screen) starts from the same saved text
        val other = ReplyState(this, ref, drafts, AgentActions({ SendProbe() }, "t1"), { false })
        other.restore(drafts.load(ref))
        assertEquals(r.draft, other.draft)
    }

    @Test fun `stop interrupts the agent and leaves the draft alone`() = runTest {
        val b = SendProbe()
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ b }, "t1"), { false })
        r.restore(""); r.onDraft("half a thought"); r.stop(); runCurrent()
        assertEquals(1, b.interrupts); assertEquals("half a thought", r.draft); assertEquals(null, r.notice)
    }

    @Test fun `a refused stop says why`() = runTest {
        val b = SendProbe().also { it.interruptFails = true }
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ b }, "t1"), { false })
        r.restore(""); r.stop(); runCurrent()
        assertEquals("not allowed", r.notice)
    }

    @Test fun `a blank draft sends nothing and typing clears the notice`() = runTest {
        val b = SendProbe(blocked = true)
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ b }, "t1"), { true })
        r.restore(""); r.onDraft("   "); r.send(false); runCurrent()
        assertTrue(b.sent.isEmpty()); assertFalse(r.needsForce)
        r.onDraft("hi"); r.send(false); runCurrent()
        assertTrue(r.needsForce)
        r.onDraft("hi there"); assertFalse(r.needsForce); assertEquals(null, r.notice)
    }

    @Test fun `the chat shows a message from the tap until the transcript has it`() = runTest {
        val echo = SendEcho { 0 }
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ SendProbe() }, "t1"), { false }, echo = echo)
        r.restore(""); r.onDraft("go on"); r.send(false)
        assertEquals("shown before the server answered", listOf("go on" to null), echo.pending.list.map { it.text to it.sentAtMs })
        runCurrent()
        assertEquals(0L, echo.pending.list.single().sentAtMs)
        echo.onChat(listOf(dev.dickey.herdroid.backend.chat.UserMsg("u1", "go on")), busy = true)
        assertTrue(echo.pending.list.isEmpty())
    }

    @Test fun `a chat that cannot be read for a moment does not bring old messages into play`() = runTest {
        val echo = SendEcho { 0 }
        val old = listOf(dev.dickey.herdroid.backend.chat.UserMsg("u1", "yes"))
        echo.onChat(old, busy = false); echo.onChat(null, busy = false)
        echo.start("yes", answer = false); echo.onChat(old, busy = false)
        assertEquals(1, echo.pending.list.size)
    }

    @Test fun `a failed send takes the bubble away, says why and keeps the text`() = runTest {
        val echo = SendEcho { 0 }
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ null }, "t1"), { false }, echo = echo)
        r.restore(""); r.onDraft("go on"); r.send(false); runCurrent()
        assertTrue(echo.pending.list.isEmpty()); assertEquals("Not connected", r.notice); assertEquals("go on", r.draft)
    }

    @Test fun `a message the guard holds back is not shown`() = runTest {
        val echo = SendEcho { 0 }
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ SendProbe(blocked = true) }, "t1"), { true }, echo = echo)
        r.restore(""); r.onDraft("go on"); r.send(false); runCurrent()
        assertTrue(echo.pending.list.isEmpty())
        r.send(true)
        assertTrue("an answer to the question", echo.pending.list.single().answer)
        runCurrent()
    }

    @Test fun `text typed while a send is in flight is kept`() = runTest {
        val b = SendProbe()
        val r = ReplyState(this, ref, DraftStore(MemoryKv()), AgentActions({ b }, "t1"), { false })
        r.restore(""); r.onDraft("one"); r.send(false)
        r.onDraft("one and more"); runCurrent()
        assertEquals("one and more", r.draft)
    }
}
