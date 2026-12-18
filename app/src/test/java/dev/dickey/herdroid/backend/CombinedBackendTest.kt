package dev.dickey.herdroid.backend

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class StubBackend(override val kind: BackendKind, private val version: String, up: Boolean = true) : HerdrBackend {
    val list = MutableStateFlow<List<Agent>>(emptyList())
    override val agents: StateFlow<List<Agent>> = list
    override val ready = MutableStateFlow(up)
    override val serverInfo = MutableStateFlow<ServerInfo?>(if (up) ServerInfo(version) else null)
    override val layout = MutableStateFlow<SpaceLayout?>(null)
    override val latencyMs = MutableStateFlow<Long?>(5)
    val calls = mutableListOf<String>()
    var closed = false
    private val end = CompletableDeferred<Nothing>()
    var stopped = false
    /** What [probe] does: answer, refuse, or (null) never answer. */
    var answers: Boolean? = true
    /** The first snapshot arrives. */
    fun comeUp(vararg a: Agent) { list.value = a.toList(); serverInfo.value = ServerInfo(version); ready.value = true }
    fun fail(e: Throwable = LinkLost("gone")) { end.completeExceptionally(e) }
    override suspend fun run() { calls += "run"; try { end.await() } finally { stopped = true } }
    override suspend fun probe(timeoutMs: Long) = answers ?: (withTimeoutOrNull(timeoutMs) { awaitCancellation() } ?: false)
    override suspend fun readScreen(id: String, historyLines: Int): ScreenText { calls += "read $id"; return ScreenText("screen of $id") }
    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult { calls += "send $id $text"; return SendResult.Sent }
    override suspend fun sendKeys(id: String, keys: List<String>) { calls += "keys $id" }
    override suspend fun interrupt(id: String) { calls += "int $id" }
    override suspend fun startAgent(spec: StartSpec): String { calls += "start"; return "new1" }
    override suspend fun kill(id: String) { calls += "kill $id" }
    override fun close() { closed = true }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CombinedBackendTest {
    private fun agent(id: String, state: AgentState = AgentState.None) = Agent("m", id, id, state = state)

    @Test fun `terminals of both servers are listed together and idle TUI agents are not lost`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        core.list.value = listOf(agent("t1"))
        tui.list.value = listOf(agent("w1:p1", AgentState.Idle))
        val b = CombinedBackend({ core }, { tui })
        assertEquals(setOf("core:t1", "tui:w1:p1"), b.agents.value.map { it.id }.toSet())
        assertEquals(BackendKind.Both, b.kind)
        assertEquals("0.2 + 0.9.5", b.serverInfo.value!!.version)
        val view = InboxView.of(b.agents.value.map { AgentRow(it, "box") }, hasMachines = true, showFinished = false) as InboxView.Items
        assertEquals(listOf("tui:w1:p1"), view.reporting.map { it.agent.id }) // idle = reporting
        assertEquals(listOf("core:t1"), view.other.map { it.agent.id })
    }

    @Test fun `a helper's parent link carries the same server prefix, so it still finds its parent`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        core.list.value = listOf(Agent("m", "t1", "release", state = AgentState.Working), Agent("m", "t2", "publish", state = AgentState.Blocked, parentId = "t1"))
        val b = CombinedBackend({ core }, { tui })
        assertEquals("core:t1", b.agents.value.first { it.id == "core:t2" }.parentId)
        val view = InboxView.of(b.agents.value.map { AgentRow(it, "box") }, hasMachines = true, showFinished = false) as InboxView.Items
        assertEquals(listOf("core:t1"), view.reporting.map { it.agent.id })
        assertEquals(listOf("core:t2"), view.helpers.getValue(AgentRef("m", "core:t1")).map { it.agent.id })
    }

    @Test fun `an action goes to the server the id came from, with its own id`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        val b = CombinedBackend({ core }, { tui })
        assertEquals("screen of w1:p1", b.readScreen("tui:w1:p1").text)
        b.sendText("core:t1", "hi"); b.kill("core:t1"); b.interrupt("tui:w1:p1")
        assertEquals(listOf("send t1 hi", "kill t1"), core.calls)
        assertEquals(listOf("read w1:p1", "int w1:p1"), tui.calls)
    }

    @Test fun `new sessions start in the TUI, templates in core, and the id says where`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        val b = CombinedBackend({ core }, { tui })
        assertEquals("tui:new1", b.startAgent(StartSpec(StartWhat.Shell)))
        assertEquals("core:new1", b.startAgent(StartSpec(StartWhat.Template("r"))))
        assertEquals(listOf("start"), tui.calls); assertEquals(listOf("start"), core.calls)
    }

    @Test fun `both run, and an id with no server is refused`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        val b = CombinedBackend({ core }, { tui })
        val job = backgroundScope.launch { b.run() }; runCurrent()
        assertTrue("run" in core.calls && "run" in tui.calls)
        val e = runCatching { b.readScreen("t1") }.exceptionOrNull()
        assertTrue(e is RpcFailure)
        job.cancel(); b.close(); assertTrue(core.closed && tui.closed)
    }

    // ---- one server fails alone ----

    /** A running combined backend whose servers are made per attempt; [core] and [tui] list every attempt. */
    private inner class Rig(private val test: TestScope, timing: CombinedTiming = CombinedTiming()) {
        val core = mutableListOf<StubBackend>(); val tui = mutableListOf<StubBackend>()
        var loginOpen = true
        var ended: Throwable? = null
        val b = CombinedBackend(
            { StubBackend(BackendKind.Core, "0.2", up = false).also { core += it } },
            { StubBackend(BackendKind.Tui, "0.9.5", up = false).also { tui += it } },
            { loginOpen }, timing,
        )
        val job = test.backgroundScope.launch { try { b.run() } catch (e: BackendException) { ended = e } }
        val ids get() = b.agents.value.map { it.id }.toSet()
        fun now() = test.runCurrent()
        fun pass(ms: Long) { test.advanceTimeBy(ms); test.runCurrent() }
        fun bothUp() = apply { now(); core.last().comeUp(agent("t1")); tui.last().comeUp(agent("w1:p1")); now() }
    }

    @Test fun `one server failing leaves the other running and is retried alone`() = runTest {
        for (coreFails in listOf(true, false)) {
            val r = Rig(this).bothUp()
            val (bad, good) = if (coreFails) r.core to r.tui else r.tui to r.core
            bad.last().fail(); r.now()
            assertNull(r.ended); assertFalse(good.single().stopped)
            assertTrue("the dead attempt is closed", bad.single().closed)
            assertTrue(r.b.ready.value)
            r.b.sendText(if (coreFails) "tui:w1:p1" else "core:t1", "hi")
            assertEquals(1, good.single().calls.count { it.startsWith("send") })
            r.pass(1_000)
            assertEquals(2, bad.size); assertEquals(1, good.size)
            assertEquals(listOf("run"), bad.last().calls)
            r.job.cancel()
        }
    }

    @Test fun `a failed server's agents and spaces stay listed until its new snapshot replaces them`() = runTest {
        val r = Rig(this).bothUp()
        r.core.last().layout.value = SpaceLayout(emptyList(), 3); r.now()
        val seen = mutableListOf<Set<String>>()
        backgroundScope.launch { r.b.agents.collect { l -> seen += l.map { it.id }.toSet() } }; r.now()
        r.core.last().fail(); r.pass(1_000)
        assertEquals(setOf("core:t1", "tui:w1:p1"), r.ids)
        assertEquals("the new attempt has no layout yet", 3L, r.b.layout.value!!.version)
        assertEquals(emptySet<String>(), r.b.pending.value)
        r.core.last().comeUp(agent("t2")); r.now()
        assertEquals(setOf("core:t2", "tui:w1:p1"), r.ids)
        assertEquals("never blank in between", listOf(setOf("core:t1", "tui:w1:p1"), setOf("core:t2", "tui:w1:p1")), seen)
    }

    @Test fun `an action on a failed server is refused in plain words and works again after the retry`() = runTest {
        val r = Rig(this).bothUp()
        r.tui.last().fail(); r.now()
        suspend fun refused(f: suspend () -> Unit) = runCatching { f() }.exceptionOrNull() as RpcFailure
        assertEquals("The Herdr TUI on this machine is not answering. Trying again.", refused { r.b.approve("tui:w1:p1") }.message)
        refused { r.b.startAgent(StartSpec(StartWhat.Shell)) }
        assertTrue("the live terminal retries on a lost link", runCatching { r.b.attach("tui:w1:p1", 80, 24) }.exceptionOrNull() is LinkLost)
        r.pass(1_000)
        refused { r.b.kill("tui:w1:p1") }   // started again, but no snapshot yet
        r.tui.last().comeUp(agent("w1:p1")); r.now()
        r.b.kill("tui:w1:p1")
        assertEquals(listOf("run", "kill w1:p1"), r.tui.last().calls)
    }

    @Test fun `templates do not hang while herdr-core is down`() = runTest {
        val r = Rig(this).bothUp()
        r.core.last().fail(); r.now()
        assertTrue(runCatching { r.b.templates() }.exceptionOrNull() is RpcFailure)
    }

    @Test fun `retries back off, and start over only after the server stayed up`() = runTest {
        val r = Rig(this, CombinedTiming(backoffMs = listOf(1_000, 4_000), stableMs = 30_000)).bothUp()
        r.tui.last().fail(); r.pass(1_000); assertEquals(2, r.tui.size)
        // Up for a moment, then gone: the next wait is the longer one.
        r.tui.last().comeUp(); r.now(); r.tui.last().fail()
        r.pass(3_999); assertEquals(2, r.tui.size)
        r.pass(1); assertEquals(3, r.tui.size)
        r.tui.last().comeUp(); r.pass(30_000); r.tui.last().fail()
        r.pass(1_000); assertEquals(4, r.tui.size)
    }

    @Test fun `both servers down ends the run with the failure`() = runTest {
        val r = Rig(this).bothUp()
        r.core.last().fail(); r.pass(1_000); assertNull(r.ended)
        r.tui.last().fail(LinkLost("tui gone")); r.now()
        assertEquals("tui gone", r.ended!!.message)
        assertTrue(r.core.last().stopped)
        r.pass(60_000); assertEquals(2, r.core.size); assertEquals(1, r.tui.size)
    }

    @Test fun `a server that came back counts as up again`() = runTest {
        val r = Rig(this).bothUp()
        r.core.last().fail(); r.pass(1_000); r.core.last().comeUp(); r.now()
        r.tui.last().fail(); r.now()
        assertNull(r.ended)
    }

    @Test fun `a dead login ends the run at the first failure`() = runTest {
        val r = Rig(this).bothUp()
        r.loginOpen = false
        r.core.last().fail(LinkLost("session is down")); r.now()
        assertEquals("session is down", r.ended!!.message)
        assertTrue(r.tui.single().stopped)
    }

    @Test fun `errors that retrying cannot fix end the run although the other server works`() = runTest {
        val hard = listOf(Unsupported("too old"), dev.dickey.herdroid.ssh.AuthFailed("no"), dev.dickey.herdroid.ssh.HostKeyUnknown("f", "k"), dev.dickey.herdroid.ssh.HostKeyChanged("f", "k"))
        for (e in hard) {
            val r = Rig(this).bothUp()
            r.tui.last().fail(e); r.now()
            assertEquals(e::class, r.ended!!::class)
            assertTrue(r.core.single().stopped)
        }
    }

    @Test fun `probe passes while one server answers, and fails when none does`() = runTest {
        val r = Rig(this).bothUp()
        r.core.last().fail(); r.now()
        assertTrue("core is down, the TUI answers", r.b.probe(4_000))
        r.tui.last().answers = false
        assertFalse(r.b.probe(4_000))
        val q = Rig(this).bothUp()
        q.core.last().answers = null   // silent: the answer of the other one is enough, and there is no wait for it
        val t0 = testScheduler.currentTime
        assertTrue(q.b.probe(4_000)); assertEquals(t0, testScheduler.currentTime)
        q.tui.last().answers = null
        assertFalse(q.b.probe(4_000)); assertEquals(t0 + 4_000, testScheduler.currentTime)
    }

    @Test fun `at the start both are waited for, so a fast server does not hide the other one's agents`() = runTest {
        val r = Rig(this); r.now()
        r.core.last().comeUp(agent("t1")); r.now()
        assertFalse(r.b.ready.value); assertNull(r.b.serverInfo.value)
        r.tui.last().comeUp(agent("w1:p1")); r.now()
        assertTrue(r.b.ready.value); assertEquals("0.2 + 0.9.5", r.b.serverInfo.value!!.version)
        assertEquals(emptySet<String>(), r.b.pending.value)
    }

    @Test fun `a server that fails at the start does not hold the machine back, and its agents are pending`() = runTest {
        val r = Rig(this); r.now()
        r.core.last().fail(); r.now(); assertFalse("nothing is known yet", r.b.ready.value)
        r.tui.last().comeUp(agent("w1:p1")); r.now()
        assertTrue(r.b.ready.value); assertEquals("0.9.5", r.b.serverInfo.value!!.version)
        assertEquals(setOf("core:"), r.b.pending.value)
        r.pass(1_000); r.core.last().comeUp(agent("t1")); r.now()
        assertEquals(emptySet<String>(), r.b.pending.value)
        assertEquals(setOf("core:t1", "tui:w1:p1"), r.ids); assertEquals("0.2 + 0.9.5", r.b.serverInfo.value!!.version)
    }

    @Test fun `a server that hangs at the start is waited for only a moment`() = runTest {
        val r = Rig(this); r.now()
        r.core.last().comeUp(agent("t1")); r.pass(4_999); assertFalse(r.b.ready.value)
        r.pass(1)
        assertTrue(r.b.ready.value); assertEquals("0.2", r.b.serverInfo.value!!.version); assertEquals(setOf("tui:"), r.b.pending.value)
    }

    @Test fun `cancelling stops both servers at once, a waiting retry included`() = runTest {
        val r = Rig(this).bothUp()
        r.job.cancel(); r.now()
        assertTrue(r.core.single().stopped && r.tui.single().stopped && r.job.isCompleted)
        val q = Rig(this).bothUp()
        q.core.last().fail(); q.now(); q.job.cancel(); q.now()
        assertTrue(q.tui.single().stopped && q.job.isCompleted)
        q.pass(60_000); assertEquals(1, q.core.size); assertNull(q.ended)
    }

    @Test fun `only the core side has spaces to move to`() = runTest {
        val b = CombinedBackend({ dev.dickey.herdroid.demo.DemoBackend("demo-a") }, { StubBackend(BackendKind.Tui, "0.9.5") })
        val job = backgroundScope.launch { b.run() }; runCurrent()
        assertTrue(b.keepsSpaces("core:t1"))
        assertEquals(false, b.keepsSpaces("tui:w1:p1")); assertEquals(false, b.keepsSpaces("t1"))
        b.moveToSpace("core:t2", emptyList(), SpaceTarget("sp-billing"))
        runCurrent()
        assertEquals(listOf("core:t1", "core:t2"), b.layout.value!!.spaces.first { it.id == "sp-billing" }.terminals)
        job.cancel(); b.close()
    }

    @Test fun `a TUI side with its own spaces does not put them in the machine layout`() = runTest {
        val tui = StubBackend(BackendKind.Tui, "0.9.5")
        tui.list.value = listOf(agent("w1:p1", AgentState.Idle))
        tui.layout.value = SpaceLayout(listOf(SpaceInfo("w1", "web", "", listOf(TabInfo("w1:t1", "1", listOf("w1:p1"))))), 0)
        val b = CombinedBackend({ dev.dickey.herdroid.demo.DemoBackend("demo-a") }, { tui })
        val job = backgroundScope.launch { b.run() }; runCurrent()
        // The machine's layout is herdr-core's document alone: the TUI's workspaces are not in it, and its terminal is listed once.
        assertTrue(b.layout.value!!.spaces.none { it.id == "w1" })
        assertEquals(1, b.agents.value.count { it.id == "tui:w1:p1" })
        assertTrue(b.writesSpaces)   // herdr-core's document is there, so the machine's spaces are writable
        job.cancel(); b.close()
    }
}
