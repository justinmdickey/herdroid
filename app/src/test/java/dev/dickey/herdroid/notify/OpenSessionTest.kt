package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OpenSessionTest {
    private val a = AgentRef("m1", "t1")
    private val b = AgentRef("m1", "t2")
    private val twin = AgentRef("m2", "t1")

    private fun row(ref: AgentRef, state: AgentState, prompt: String = "", parent: String? = null) = AgentRow(
        Agent(ref.machineId, ref.agentId, ref.agentId, state = state, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null, message = prompt, promptKey = prompt, parentId = parent), "Box",
    )

    private inner class Rig(val test: TestScope) {
        val log = ArrayList<String>()
        var summary: RollUp? = null
        val open = OpenSession().also { it.inFront(true) }
        private val rows = MutableStateFlow<List<AgentRow>>(listOf(a, b, twin).map { row(it, AgentState.Working) })
        init {
            AlertEngine(test.backgroundScope, rows, MutableStateFlow(true), MutableStateFlow(true), object : AlertSink {
                override fun blocked(row: AgentRow, token: BlockToken) { log += "blocked ${row.ref.encode()} ${row.agent.promptKey}" }
                override fun finished(row: AgentRow) { log += "finished ${row.ref.encode()}" }
                override fun cleared(ref: AgentRef) { log += "cleared ${ref.encode()}" }
                override fun clearAll() {}
                override fun rollUp(summary: RollUp?) { this@Rig.summary = summary }
            }, open = open.ref).start()
            settle()
        }
        fun settle() { test.advanceTimeBy(1_000); test.runCurrent() }
        fun set(r: AgentRow) { rows.value = rows.value.filter { it.ref != r.ref } + r; settle() }
        fun show(r: AgentRef) { open.show(r); settle() }
        fun hide(r: AgentRef) { open.hide(r); settle() }
        fun front(yes: Boolean) { open.inFront(yes); settle() }
        fun take(): List<String> = log.filter { !it.startsWith("cleared") }.also { log.clear() }
    }

    @Test fun `a session is open only while its screen is up and the app is in front`() {
        val o = OpenSession()
        o.show(a); assertNull(o.ref.value)
        o.inFront(true); assertEquals(a, o.ref.value)
        o.inFront(false); assertNull(o.ref.value)
        o.inFront(true); o.show(b); o.hide(a); assertEquals(b, o.ref.value)
        o.hide(b); assertNull(o.ref.value)
    }

    @Test fun `the open session raises no alert and is not in the summary`() = runTest {
        val r = Rig(this); r.show(a)
        r.set(row(a, AgentState.Blocked, "one")); r.set(row(a, AgentState.Blocked, "two"))
        assertNull(r.summary)
        r.set(row(a, AgentState.Working)); r.set(row(a, AgentState.Done))
        assertTrue(r.take().isEmpty())
    }

    @Test fun `opening a session takes down the alert it has, waiting or done`() = runTest {
        val r = Rig(this)
        r.set(row(a, AgentState.Blocked, "one")); r.set(row(b, AgentState.Done)); r.log.clear()
        assertEquals(listOf(a), r.summary!!.blocked.map { it.ref })
        r.show(a); assertEquals(listOf("cleared m1|t1"), r.log); assertNull(r.summary)
        r.log.clear(); r.show(b); assertEquals(listOf("cleared m1|t2"), r.log)
    }

    @Test fun `leaving the app while a prompt waits stays quiet, the next prompt alerts`() = runTest {
        val r = Rig(this); r.show(a); r.set(row(a, AgentState.Blocked, "one"))
        r.front(false); r.settle()
        r.set(row(a, AgentState.Blocked, "one").let { it.copy(agent = it.agent.copy(sinceMs = 5)) })   // a reconnect sends it again
        assertTrue(r.take().isEmpty()); assertNull(r.summary)
        r.set(row(a, AgentState.Blocked, "two"))
        assertEquals(listOf("blocked m1|t1 two"), r.take()); assertEquals(1, r.summary!!.blocked.size)
    }

    @Test fun `a prompt that had alerted and was then looked at stays quiet too`() = runTest {
        val r = Rig(this); r.set(row(a, AgentState.Blocked, "one")); r.take()
        r.show(a); r.hide(a)
        assertTrue(r.take().isEmpty()); assertNull(r.summary)
        // Answered, then the same words again: news.
        r.set(row(a, AgentState.Working)); r.set(row(a, AgentState.Blocked, "one"))
        assertEquals(listOf("blocked m1|t1 one"), r.take())
    }

    @Test fun `a finish on screen is not news after leaving, the next one is`() = runTest {
        val r = Rig(this); r.show(a); r.set(row(a, AgentState.Done)); r.hide(a)
        assertTrue(r.take().isEmpty())
        r.set(row(a, AgentState.Working)); r.set(row(a, AgentState.Done))
        assertEquals(listOf("finished m1|t1"), r.take())
    }

    @Test fun `other sessions, the same id elsewhere and helpers alert as before`() = runTest {
        val r = Rig(this); r.show(a)
        val helper = AgentRef("m1", "t9")
        r.set(row(b, AgentState.Blocked, "b")); r.set(row(twin, AgentState.Blocked, "twin")); r.set(row(helper, AgentState.Blocked, "help", parent = "t1"))
        assertEquals(listOf("blocked m1|t2 b", "blocked m2|t1 twin", "blocked m1|t9 help"), r.take())
        assertEquals(setOf(b, twin, helper), r.summary!!.blocked.map { it.ref }.toSet())
    }

    @Test fun `moving to another session switches which one is quiet at once`() = runTest {
        val r = Rig(this); r.show(a); r.show(b)
        r.set(row(b, AgentState.Blocked, "b")); assertTrue(r.take().isEmpty())
        r.set(row(a, AgentState.Blocked, "a")); assertEquals(listOf("blocked m1|t1 a"), r.take())
    }
}
