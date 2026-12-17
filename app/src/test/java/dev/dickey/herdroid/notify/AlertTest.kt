package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.CallTimeout
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun row(
    id: String = "t1", state: AgentState, kind: BlockedKind? = null, turn: Long = 1, message: String = "", name: String = "docs", machine: String = "m1",
) = AgentRow(Agent(machine, id, name, state = state, kind = kind, turn = turn, message = message), "Box")

private val blocked = row(state = AgentState.Blocked, kind = BlockedKind.Permission, message = "Overwrite config?")

class AlertTrackerTest {
    @Test fun `becoming blocked alerts once and a repeat snapshot does not`() {
        val t = AlertTracker()
        assertTrue(t.observe(listOf(row(state = AgentState.Working))).isEmpty())
        val e = t.observe(listOf(blocked)).single() as AlertEvent.Blocked
        assertEquals(BlockToken(1, 1), e.token); assertEquals(e.token, t.token(AgentRef("m1", "t1")))
        assertTrue(t.observe(listOf(blocked)).isEmpty())
    }

    @Test fun `a reconnect that brings the same blocked agent back as new objects does not alert again`() {
        val t = AlertTracker()
        t.observe(listOf(blocked))
        // new backend, new list instance, same prompt (promptKey is what identifies the prompt; sinceMs is only a display stamp)
        val again = listOf(blocked.copy(agent = blocked.agent.copy(sinceMs = 99_999)))
        assertTrue(t.observe(again).isEmpty())
        assertTrue(t.observe(again).isEmpty())
    }

    @Test fun `blocked again in the same turn is a new episode with a new token`() {
        val t = AlertTracker()
        val first = (t.observe(listOf(blocked)).single() as AlertEvent.Blocked).token
        assertEquals(AlertEvent.Cleared(AgentRef("m1", "t1")), t.observe(listOf(row(state = AgentState.Working))).single())
        assertNull(t.token(AgentRef("m1", "t1")))
        val second = (t.observe(listOf(blocked)).single() as AlertEvent.Blocked).token
        assertEquals(first.turn, second.turn); assertTrue(second.episode > first.episode)
    }

    @Test fun `blocked on prompt A then prompt B with no gap in between is a new alert and invalidates A's token`() {
        val t = AlertTracker()
        val a = blocked.copy(agent = blocked.agent.copy(message = "A", promptKey = "100|A"))
        val b = blocked.copy(agent = blocked.agent.copy(message = "B", promptKey = "200|B"))
        val first = (t.observe(listOf(a)).single() as AlertEvent.Blocked).token
        val second = (t.observe(listOf(b)).single() as AlertEvent.Blocked)
        assertEquals("B", second.row.agent.message)
        assertTrue(first != second.token)
        assertEquals(second.token, t.token(AgentRef("m1", "t1")))
        assertTrue("B seen again is not news", t.observe(listOf(b)).isEmpty())
    }

    @Test fun `an agent that was blocked and disappears is cleared`() {
        val t = AlertTracker()
        t.observe(listOf(blocked))
        assertEquals(AlertEvent.Cleared(AgentRef("m1", "t1")), t.observe(emptyList()).single())
    }

    @Test fun `done alerts only when asked and only after another state`() {
        val done = row(state = AgentState.Done, turn = 2)
        val off = AlertTracker(); off.observe(listOf(row(state = AgentState.Working)))
        assertTrue(off.observe(listOf(done), alertOnDone = false).isEmpty())
        val on = AlertTracker()
        assertTrue("first sight is not news", on.observe(listOf(done), alertOnDone = true).isEmpty())
        on.observe(listOf(row(state = AgentState.Working, turn = 2)), true)
        assertTrue(on.observe(listOf(done), alertOnDone = true).single() is AlertEvent.Finished)
        assertTrue(on.observe(listOf(done), alertOnDone = true).isEmpty())
    }

    @Test fun `a done alert is taken down once the agent is read elsewhere`() {
        val t = AlertTracker()
        t.observe(listOf(row(state = AgentState.Working)), true)
        assertTrue(t.observe(listOf(row(state = AgentState.Done, turn = 2)), true).single() is AlertEvent.Finished)
        assertEquals(AlertEvent.Cleared(AgentRef("m1", "t1")), t.observe(listOf(row(state = AgentState.Idle, turn = 2)), true).single())
        assertTrue(t.observe(listOf(row(state = AgentState.Idle, turn = 2)), true).isEmpty())
    }

    @Test fun `two agents are tracked apart`() {
        val t = AlertTracker()
        val a = row(id = "t1", state = AgentState.Blocked, kind = BlockedKind.Question)
        val b = row(id = "t2", state = AgentState.Blocked, kind = BlockedKind.Permission)
        assertEquals(2, t.observe(listOf(a, b)).size)
        assertEquals(1, t.observe(listOf(a, row(id = "t2", state = AgentState.Working))).size)
    }
}

class AlertTextTest {
    @Test fun `title is the agent, body is machine then the question`() {
        assertEquals("docs", AlertText.title(blocked)); assertEquals("Box · Overwrite config?", AlertText.body(blocked))
        assertEquals("Box · Has a question", AlertText.body(row(state = AgentState.Blocked, kind = BlockedKind.Question)))
    }

    @Test fun `approve and deny only for a permission prompt`() {
        assertTrue(AlertText.canApprove(blocked))
        assertTrue(!AlertText.canApprove(row(state = AgentState.Blocked, kind = BlockedKind.Question)))
        assertTrue(!AlertText.canApprove(row(state = AgentState.Blocked, kind = BlockedKind.Other)))
    }
}

private class Recording(var failWith: Throwable? = null) : HerdrBackend {
    val calls = mutableListOf<String>()
    override val kind = BackendKind.Core
    override val agents: StateFlow<List<Agent>> = MutableStateFlow(emptyList())
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(null)
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(null)
    override suspend fun run() {}
    override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult { failWith?.let { throw it }; calls += "text:$id:$text:force=$force"; return SendResult.Sent }
    override suspend fun sendKeys(id: String, keys: List<String>) { failWith?.let { throw it }; calls += "keys:$id:${keys.joinToString("+")}" }
    override suspend fun interrupt(id: String) {}
    override suspend fun approve(id: String) { failWith?.let { throw it }; calls += "approve:$id" }
    override suspend fun deny(id: String) { failWith?.let { throw it }; calls += "deny:$id" }
    override suspend fun startAgent(spec: StartSpec) = "x"
    override suspend fun kill(id: String) {}
}

class AlertActionsTest {
    private val ref = AgentRef("m1", "t1")
    private val token = BlockToken(1, 1)
    private fun actions(row: AgentRow?, current: BlockToken? = token, backend: HerdrBackend? = null) =
        AlertActions({ row }, { current }, { backend })

    @Test fun `approve and deny reach the backend while the prompt is the same`() = runTest {
        val b = Recording()
        assertEquals(AlertOutcome.Sent(AlertAction.Approve), actions(blocked, backend = b).perform(AlertAction.Approve, ref, token))
        assertEquals(AlertOutcome.Sent(AlertAction.Deny), actions(blocked, backend = b).perform(AlertAction.Deny, ref, token))
        assertEquals(listOf("approve:t1", "deny:t1"), b.calls)
    }

    @Test fun `nothing is sent when the screen shows another prompt than the alert says`() = runTest {
        val b = Recording()   // its screen is empty
        val actions = AlertActions({ blocked }, { token }, { b }, shown = { dev.dickey.herdroid.backend.approval.ApprovalSamples.script() })
        assertEquals(AlertOutcome.Changed, actions.perform(AlertAction.Approve, ref, token))
        assertEquals(AlertOutcome.Changed, actions.perform(AlertAction.Deny, ref, token))
        assertEquals(emptyList<String>(), b.calls)
    }

    @Test fun `a command to look at first is not approved from an alert, but can be denied`() = runTest {
        val sample = dev.dickey.herdroid.backend.approval.ApprovalSamples.script()
        assertTrue(sample.lookFirst)
        val b = object : HerdrBackend by Recording() {
            val sent = mutableListOf<String>()
            override suspend fun readScreen(id: String, historyLines: Int) = ScreenText(sample.screen)
            override suspend fun sendKeys(id: String, keys: List<String>) { sent += keys }
            override suspend fun deny(id: String) { sent += "deny" }
        }
        val actions = AlertActions({ blocked }, { token }, { b }, shown = { sample })
        assertEquals(AlertOutcome.Changed, actions.perform(AlertAction.Approve, ref, token))
        assertEquals(emptyList<String>(), b.sent)
        assertEquals(AlertOutcome.Sent(AlertAction.Deny), actions.perform(AlertAction.Deny, ref, token))
        assertTrue(b.sent.isNotEmpty())
    }

    @Test fun `nothing is sent when the agent moved on`() = runTest {
        val b = Recording()
        // no longer blocked
        assertEquals(AlertOutcome.Changed, actions(row(state = AgentState.Working), backend = b).perform(AlertAction.Approve, ref, token))
        // blocked again, but on a newer prompt than the notification was about
        assertEquals(AlertOutcome.Changed, actions(blocked, current = BlockToken(1, 2), backend = b).perform(AlertAction.Approve, ref, token))
        // gone
        assertEquals(AlertOutcome.Changed, actions(null, backend = b).perform(AlertAction.Deny, ref, token))
        // the prompt turned into a question: a yes would answer the wrong thing
        assertEquals(AlertOutcome.Changed, actions(row(state = AgentState.Blocked, kind = BlockedKind.Question), backend = b).perform(AlertAction.Approve, ref, token))
        assertTrue(b.calls.isEmpty())
    }

    @Test fun `the old notification's approve does nothing once the agent asks something else`() = runTest {
        val t = AlertTracker()
        val a = blocked.copy(agent = blocked.agent.copy(promptKey = "100|A"))
        val b = blocked.copy(agent = blocked.agent.copy(promptKey = "200|B"))
        val old = (t.observe(listOf(a)).single() as AlertEvent.Blocked).token
        t.observe(listOf(b))
        val rec = Recording()
        val actions = AlertActions({ b }, { t.token(it) }, { rec })
        assertEquals(AlertOutcome.Changed, actions.perform(AlertAction.Approve, ref, old))
        assertTrue(rec.calls.isEmpty())
    }

    @Test fun `reply sends the text into the blocked agent, forced, only if still current`() = runTest {
        val b = Recording()
        val q = row(state = AgentState.Blocked, kind = BlockedKind.Question)
        assertEquals(AlertOutcome.Sent(AlertAction.Reply), actions(q, backend = b).perform(AlertAction.Reply, ref, token, "  main  "))
        assertEquals(listOf("text:t1:main:force=true"), b.calls)
        assertEquals(AlertOutcome.Changed, actions(q, current = BlockToken(2, 1), backend = b).perform(AlertAction.Reply, ref, token, "x"))
        assertEquals(AlertOutcome.Changed, actions(q, backend = b).perform(AlertAction.Reply, ref, token, "  "))
        assertEquals(1, b.calls.size)
    }

    @Test fun `no connection and failures are told apart`() = runTest {
        assertEquals(AlertOutcome.NotConnected, actions(blocked, backend = null).perform(AlertAction.Approve, ref, token))
        assertEquals(AlertOutcome.NotConnected, actions(blocked, backend = Recording(LinkLost("x"))).perform(AlertAction.Approve, ref, token))
        assertTrue(actions(blocked, backend = Recording(CallTimeout("late"))).perform(AlertAction.Approve, ref, token) is AlertOutcome.Failed)
        // a dead link can surface as a raw exception from the transport: never a crash
        assertEquals(AlertOutcome.NotConnected, actions(blocked, backend = Recording(IllegalStateException("session is down"))).perform(AlertAction.Approve, ref, token))
    }
}

private class ListSink : AlertSink {
    val log = mutableListOf<String>()
    override fun blocked(row: AgentRow, token: BlockToken) { log += "blocked:${row.ref.agentId}:${token.episode}" }
    override fun finished(row: AgentRow) { log += "finished:${row.ref.agentId}" }
    override fun cleared(ref: AgentRef) { log += "cleared:${ref.agentId}" }
    override fun clearAll() { log += "clearAll" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AlertEngineTest {
    @Test fun `alerts follow the inbox, a reconnect re-publishing the same list is silent, off clears`() = runTest {
        val rows = MutableStateFlow(listOf(row(state = AgentState.Working)))
        val on = MutableStateFlow(true); val done = MutableStateFlow(false); val sink = ListSink()
        AlertEngine(backgroundScope, rows, on, done, sink).start(); runCurrent()
        rows.value = listOf(blocked); runCurrent()
        assertEquals(listOf("blocked:t1:1"), sink.log)
        // reconnect: the manager republishes equal agents (new list instance, new stamps)
        rows.value = listOf(blocked.copy(agent = blocked.agent.copy(sinceMs = 5))); runCurrent()
        rows.value = listOf(blocked.copy(agent = blocked.agent.copy(sinceMs = 9))); runCurrent()
        assertEquals(listOf("blocked:t1:1"), sink.log)
        rows.value = listOf(row(state = AgentState.Working)); runCurrent()
        assertEquals("cleared:t1", sink.log.last())
        rows.value = listOf(blocked); runCurrent()
        assertEquals("blocked:t1:2", sink.log.last())
        on.value = false; runCurrent()
        assertEquals("clearAll", sink.log.last())
        val n = sink.log.size
        rows.value = listOf(row(state = AgentState.Working)); runCurrent()
        assertEquals(n, sink.log.size)
    }
}

class AlertFollowUpTest {
    private val ref = AgentRef("m1", "t1")
    private val tok = BlockToken(1, 3)

    @Test fun `a sent action ends the alert with a result line`() {
        val f = AlertFollowUp.after(AlertOutcome.Sent(AlertAction.Approve), "Approved", ref, { blocked }, { tok })
        assertEquals(FollowUp.Result("Approved"), f)
    }

    @Test fun `a failed action on a still blocked agent puts the actionable alert back`() {
        for (o in listOf(AlertOutcome.NotConnected, AlertOutcome.Changed, AlertOutcome.Failed("x"), null)) {
            val f = AlertFollowUp.after(o, "line", ref, { blocked }, { tok })
            assertEquals(FollowUp.Repost(blocked, tok, "line"), f)
        }
    }

    @Test fun `once the agent is no longer blocked only the result line remains`() {
        assertEquals(FollowUp.Result("line"), AlertFollowUp.after(AlertOutcome.Changed, "line", ref, { row(state = AgentState.Working) }, { null }))
        assertEquals(FollowUp.Result("line"), AlertFollowUp.after(AlertOutcome.NotConnected, "line", ref, { null }, { null }))
    }
}
