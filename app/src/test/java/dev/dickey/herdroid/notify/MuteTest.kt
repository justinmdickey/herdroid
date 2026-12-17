package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.ApprovalSamples
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MemoryKv
import dev.dickey.herdroid.data.Settings
import dev.dickey.herdroid.widget.widgetState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private val a = AgentRef("m1", "t1")
private val b = AgentRef("m1", "t2")
private val other = AgentRef("m2", "t1")

private fun row(ref: AgentRef, state: AgentState, prompt: String = "") = AgentRow(
    Agent(ref.machineId, ref.agentId, ref.agentId, state = state, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null, message = prompt, promptKey = prompt, seenSync = true), "Box",
)

@OptIn(ExperimentalCoroutinesApi::class)
class MuteStoreTest {
    @Test fun `a mute ends by itself on time, the open-ended one does not`() = runTest {
        val s = MuteStore(MemoryKv()) { currentTime }
        val seen = ArrayList<Set<AgentRef>>()
        backgroundScope.launch { s.active.collect { seen += it.until.keys } }
        s.mute(a, MuteFor.Hour); s.mute(b, MuteFor.EightHours); s.mute(other, MuteFor.Always); runCurrent()
        assertEquals(setOf(a, b, other), seen.last())
        advanceTimeBy(HOUR - 1); runCurrent(); assertEquals(setOf(a, b, other), seen.last())
        advanceTimeBy(1); runCurrent(); assertEquals(setOf(b, other), seen.last())
        advanceTimeBy(7 * HOUR); runCurrent(); assertEquals(setOf(other), seen.last())
        advanceTimeBy(1000 * HOUR); s.unmute(other); runCurrent(); assertEquals(emptySet<AgentRef>(), seen.last())
    }

    @Test fun `a mute goes on through a restart and ends when it would have`() = runTest {
        val kv = MemoryKv()
        MuteStore(kv) { currentTime }.mute(a, MuteFor.Hour)
        advanceTimeBy(HOUR / 2)
        val again = MuteStore(kv) { currentTime }
        assertTrue(again.active.first().has(a, currentTime))
        advanceTimeBy(HOUR / 2); assertTrue(again.active.first().until.isEmpty())
    }

    @Test fun `a phone that slept ends the mute by the clock, at most a minute after it wakes`() = runTest {
        var slept = 0L
        val s = MuteStore(MemoryKv()) { currentTime + slept }
        s.mute(a, MuteFor.Hour)
        var now: Mutes? = null
        backgroundScope.launch { s.active.collect { now = it } }; runCurrent()
        slept = 2 * HOUR
        advanceTimeBy(60_000); runCurrent()
        assertTrue(now!!.until.isEmpty())
    }

    @Test fun `unreadable lines are left out and the rest is kept`() {
        val m = Mutes(mapOf(a to 5L, AgentRef("m2", "box/t 7") to Mutes.FOREVER))
        assertEquals(m, Mutes.decode(m.encode())); assertEquals(m, Mutes.decode("junk\n" + m.encode() + "\n9 \nx m1|t1"))
        assertNull(Mutes.NONE.encode()); assertEquals(Mutes.NONE, Mutes.decode(null))
    }

    @Test fun `a mute is dropped when the agent is gone, not when it is out of reach`() {
        val ids = setOf("m1")
        fun gone(s: MachineStatus?) = Mutes.gone(a, ids, if (s == null) emptyMap() else mapOf("m1" to s))
        val there = listOf(row(a, AgentState.Working).agent)
        assertFalse("no status yet", gone(null))
        assertFalse("reconnecting", gone(MachineStatus(synced = false)))
        assertFalse(gone(MachineStatus(synced = true, agents = there)))
        assertFalse("its server is silent", gone(MachineStatus(synced = true, pending = setOf("t"))))
        assertTrue(gone(MachineStatus(synced = true, pending = setOf("x"))))
        assertTrue("finished", gone(MachineStatus(synced = true, agents = there.map { it.copy(live = false) })))
        assertTrue("machine removed", Mutes.gone(a, emptySet(), emptyMap()))
    }

    @Test fun `tidy keeps the mutes while connecting and drops the one that is gone`() = runTest {
        val s = MuteStore(MemoryKv()) { currentTime }
        s.mute(a, MuteFor.Always); s.mute(b, MuteFor.Always); s.mute(other, MuteFor.Always)
        val machines = MutableStateFlow(setOf("m1", "m2")); val status = MutableStateFlow(emptyMap<String, MachineStatus>())
        backgroundScope.launch { s.tidy(machines, status) }; runCurrent()
        assertEquals(3, s.active.first().until.size)
        status.value = mapOf("m1" to MachineStatus(synced = true, agents = listOf(row(b, AgentState.Idle).agent))); runCurrent()
        assertEquals(setOf(b, other), s.active.first().until.keys)
        machines.value = setOf("m1"); runCurrent()
        assertEquals(setOf(b), s.active.first().until.keys)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class QuietAlertsTest {
    private inner class Rig(val test: TestScope) {
        val log = ArrayList<String>()
        var summary: RollUp? = null
        val mutes = MuteStore(MemoryKv()) { test.currentTime }
        val settings = Settings(MemoryKv())
        val open = OpenSession().also { it.inFront(true) }
        val rows = MutableStateFlow(listOf(a, b, other).map { row(it, AgentState.Working) })
        init {
            AlertEngine(test.backgroundScope, rows, MutableStateFlow(true), MutableStateFlow(true), object : AlertSink {
                override fun blocked(row: AgentRow, token: BlockToken) { log += "blocked ${row.ref.encode()} ${row.agent.promptKey} ${token.episode}" }
                override fun finished(row: AgentRow) { log += "finished ${row.ref.encode()}" }
                override fun cleared(ref: AgentRef) { log += "cleared ${ref.encode()}" }
                override fun clearAll() {}
                override fun rollUp(summary: RollUp?) { this@Rig.summary = summary }
            }, open = open.ref, quiet = combine(settings.alertsOffMachines, mutes.active) { off, m -> Quiet(off, m) }, clock = { test.currentTime }).start()
            settle()
        }
        fun settle() { test.advanceTimeBy(1_000); test.runCurrent() }
        fun set(r: AgentRow) { rows.value = rows.value.filter { it.ref != r.ref } + r; settle() }
        fun take(): List<String> = log.toList().also { log.clear() }
        suspend fun mute(how: MuteFor?, ref: AgentRef = a) { if (how == null) mutes.unmute(ref) else mutes.mute(ref, how); settle() }
    }

    @Test fun `a muted agent makes no alert and is not in the summary, but counts in the widget`() = runTest {
        val r = Rig(this); r.mute(MuteFor.Always)
        r.set(row(a, AgentState.Blocked, "one")); r.set(row(a, AgentState.Blocked, "two"))
        assertEquals(emptyList<String>(), r.take()); assertNull(r.summary)
        r.set(row(b, AgentState.Blocked, "b"))
        assertEquals(listOf("blocked m1|t2 b 1"), r.take()); assertEquals(listOf(b), r.summary!!.blocked.map { it.ref })
        assertEquals(2, widgetState(r.rows.value).needs)
        r.set(row(a, AgentState.Working)); r.log.clear(); r.set(row(a, AgentState.Done))
        assertEquals(emptyList<String>(), r.take())
    }

    @Test fun `muting takes down the alert it has, waiting or done`() = runTest {
        val r = Rig(this)
        r.set(row(a, AgentState.Blocked, "one")); r.set(row(b, AgentState.Done)); r.take()
        r.mute(MuteFor.Hour); assertEquals(listOf("cleared m1|t1"), r.take()); assertNull(r.summary)
        r.mute(MuteFor.Hour, b); assertEquals(listOf("cleared m1|t2"), r.take())
    }

    @Test fun `when the hour is over a prompt that still waits alerts once, with the same token`() = runTest {
        val r = Rig(this); r.set(row(a, AgentState.Blocked, "one")); r.mute(MuteFor.Hour); r.take()
        advanceTimeBy(HOUR - 10_000); runCurrent(); assertEquals(emptyList<String>(), r.take())
        advanceTimeBy(70_000); runCurrent()
        assertEquals(listOf("blocked m1|t1 one 1"), r.take()); assertEquals(1, r.summary!!.blocked.size)
        r.settle(); assertEquals(emptyList<String>(), r.take())
    }

    @Test fun `what was answered, finished or looked at while muted is not brought up after`() = runTest {
        val r = Rig(this); r.mute(MuteFor.Always)
        r.set(row(a, AgentState.Blocked, "one")); r.set(row(a, AgentState.Done)); r.take()
        r.mute(null); assertEquals(emptyList<String>(), r.take())
        r.mute(MuteFor.Always); r.set(row(a, AgentState.Blocked, "two")); r.open.show(a); r.settle(); r.open.hide(a); r.settle(); r.take()
        r.mute(null); assertEquals(emptyList<String>(), r.take()); assertNull(r.summary)
    }

    @Test fun `the open session stays quiet when its mute ends`() = runTest {
        val r = Rig(this); r.mute(MuteFor.Always); r.set(row(a, AgentState.Blocked, "one")); r.open.show(a); r.settle(); r.take()
        r.mute(null); assertEquals(emptyList<String>(), r.take())
    }

    @Test fun `a machine switched off is quiet, the same id on another is not`() = runTest {
        val r = Rig(this); r.settings.setMachineAlerts("m1", false); r.settle()
        r.set(row(a, AgentState.Blocked, "one")); r.set(row(other, AgentState.Blocked, "two"))
        assertEquals(listOf("blocked m2|t1 two 1"), r.take()); assertEquals(1, r.summary!!.blocked.size)
        r.settings.setMachineAlerts("m1", true); r.settle()
        assertEquals(listOf("blocked m1|t1 one 1"), r.take())
    }

    @Test fun `there is nothing to watch for once every real machine is off`() {
        fun m(id: String, demo: Boolean = false) = Machine(id, id, "host", username = "u", demo = demo)
        assertTrue(WatchService.wanted(listOf(m("1"), m("2")), true, setOf("1")))
        assertFalse(WatchService.wanted(listOf(m("1"), m("d", demo = true)), true, setOf("1")))
        assertFalse(WatchService.wanted(listOf(m("1")), false, emptySet()))
    }
}

private class Calls(val screen: String = "") : HerdrBackend {
    val calls = mutableListOf<String>()
    override val kind = BackendKind.Core
    override val agents: StateFlow<List<Agent>> = MutableStateFlow(emptyList())
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(null)
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(null)
    override suspend fun run() {}
    override suspend fun readScreen(id: String, historyLines: Int) = ScreenText(screen)
    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult { calls += "text"; return SendResult.Sent }
    override suspend fun sendKeys(id: String, keys: List<String>) { calls += "keys" }
    override suspend fun interrupt(id: String) { calls += "interrupt:$id" }
    override suspend fun setSeen(id: String, turn: Long) { calls += "seen:$id:$turn" }
    override suspend fun startAgent(spec: StartSpec) = "x"
    override suspend fun kill(id: String) {}
}

class InterruptAndReadTest {
    private val token = BlockToken(0, 1)
    private val waiting = row(a, AgentState.Blocked, "one")
    private suspend fun tap(action: AlertAction, r: AgentRow?, on: Calls, current: BlockToken? = token, shown: Approval? = null, carried: BlockToken = token) =
        AlertActions({ r }, { current }, { on }, shown = { shown }).perform(action, a, carried)

    @Test fun `interrupt goes out only while the same prompt waits`() = runTest {
        val sample = ApprovalSamples.script()
        val on = Calls(sample.screen)
        assertEquals(AlertOutcome.Sent(AlertAction.Interrupt), tap(AlertAction.Interrupt, waiting, on))
        assertEquals(AlertOutcome.Sent(AlertAction.Interrupt), tap(AlertAction.Interrupt, waiting.copy(agent = waiting.agent.copy(kind = BlockedKind.Question)), on, shown = sample))
        assertEquals(listOf("interrupt:t1", "interrupt:t1"), on.calls)
        val no = Calls("another screen")
        assertEquals("a newer prompt", AlertOutcome.Changed, tap(AlertAction.Interrupt, waiting, no, current = BlockToken(0, 2)))
        assertEquals("the screen moved on", AlertOutcome.Changed, tap(AlertAction.Interrupt, waiting, no, shown = sample))
        assertEquals("working again", AlertOutcome.Changed, tap(AlertAction.Interrupt, row(a, AgentState.Working), no))
        assertEquals("read off the screen", AlertOutcome.Changed, tap(AlertAction.Interrupt, waiting.copy(agent = waiting.agent.copy(inferred = true)), no))
        assertEquals("gone", AlertOutcome.Changed, tap(AlertAction.Interrupt, null, no))
        assertTrue(no.calls.isEmpty())
    }

    @Test fun `mark read writes the turn of the alert, and nothing once the agent moved on`() = runTest {
        val done = row(a, AgentState.Done).let { it.copy(agent = it.agent.copy(turn = 4)) }
        val t = BlockToken(4, 0)
        val on = Calls()
        assertEquals(AlertOutcome.Sent(AlertAction.MarkRead), tap(AlertAction.MarkRead, done, on, current = null, carried = t))
        assertEquals(AlertOutcome.Changed, tap(AlertAction.MarkRead, done.copy(agent = done.agent.copy(turn = 5)), on, current = null, carried = t))
        assertEquals(AlertOutcome.Changed, tap(AlertAction.MarkRead, row(a, AgentState.Working), on, current = null, carried = t))
        assertEquals(AlertOutcome.Changed, tap(AlertAction.MarkRead, done.copy(agent = done.agent.copy(seenSync = false)), on, current = null, carried = t))
        assertEquals(listOf("seen:t1:4"), on.calls)
    }

    @Test fun `after Mark read the alert goes, after a failed one it comes back with its buttons`() {
        val done = row(a, AgentState.Done)
        fun after(o: AlertOutcome?, action: AlertAction) = AlertFollowUp.after(o, "line", a, { done }, { null }, action)
        assertEquals(FollowUp.Clear, after(AlertOutcome.Sent(AlertAction.MarkRead), AlertAction.MarkRead))
        assertEquals(FollowUp.RepostFinished(done, "line"), after(AlertOutcome.NotConnected, AlertAction.MarkRead))
        assertEquals(FollowUp.Result("line"), after(AlertOutcome.Changed, AlertAction.Approve))
    }

    @Test fun `no alert has more than the three buttons Android shows`() {
        for (kind in BlockedKind.entries) for (inferred in listOf(true, false)) for (asks in listOf(null, ApprovalSamples.script(), ApprovalSamples.plan())) {
            val r = waiting.copy(agent = waiting.agent.copy(kind = kind, inferred = inferred))
            val got = AlertText.buttons(r, asks)
            assertTrue(got.size <= 3); assertTrue(AlertButton.Mute in got)
            assertEquals(AlertText.canApprove(r, asks), got.take(2) == listOf(if (asks?.lookFirst == true) AlertButton.Review else AlertButton.Approve, AlertButton.Deny))
        }
    }
}
