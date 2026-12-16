package dev.dickey.herdroid.backend

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class StubBackend(override val kind: BackendKind, version: String) : HerdrBackend {
    val list = MutableStateFlow<List<Agent>>(emptyList())
    override val agents: StateFlow<List<Agent>> = list
    override val ready = MutableStateFlow(true)
    override val serverInfo = MutableStateFlow<ServerInfo?>(ServerInfo(version))
    override val latencyMs = MutableStateFlow<Long?>(5)
    val calls = mutableListOf<String>()
    var closed = false
    override suspend fun run() { calls += "run"; kotlinx.coroutines.awaitCancellation() }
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
        val b = CombinedBackend(core, tui)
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
        val b = CombinedBackend(core, tui)
        assertEquals("core:t1", b.agents.value.first { it.id == "core:t2" }.parentId)
        val view = InboxView.of(b.agents.value.map { AgentRow(it, "box") }, hasMachines = true, showFinished = false) as InboxView.Items
        assertEquals(listOf("core:t1"), view.reporting.map { it.agent.id })
        assertEquals(listOf("core:t2"), view.helpers.getValue(AgentRef("m", "core:t1")).map { it.agent.id })
    }

    @Test fun `an action goes to the server the id came from, with its own id`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        val b = CombinedBackend(core, tui)
        assertEquals("screen of w1:p1", b.readScreen("tui:w1:p1").text)
        b.sendText("core:t1", "hi"); b.kill("core:t1"); b.interrupt("tui:w1:p1")
        assertEquals(listOf("send t1 hi", "kill t1"), core.calls)
        assertEquals(listOf("read w1:p1", "int w1:p1"), tui.calls)
    }

    @Test fun `new sessions start in the TUI, templates in core, and the id says where`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        val b = CombinedBackend(core, tui)
        assertEquals("tui:new1", b.startAgent(StartSpec(StartWhat.Shell)))
        assertEquals("core:new1", b.startAgent(StartSpec(StartWhat.Template("r"))))
        assertEquals(listOf("start"), tui.calls); assertEquals(listOf("start"), core.calls)
    }

    @Test fun `both run, and an id with no server is refused`() = runTest {
        val core = StubBackend(BackendKind.Core, "0.2"); val tui = StubBackend(BackendKind.Tui, "0.9.5")
        val b = CombinedBackend(core, tui)
        val job = backgroundScope.launch { b.run() }; runCurrent()
        assertTrue("run" in core.calls && "run" in tui.calls)
        val e = runCatching { b.readScreen("t1") }.exceptionOrNull()
        assertTrue(e is RpcFailure)
        job.cancel(); b.close(); assertTrue(core.closed && tui.closed)
    }
}
