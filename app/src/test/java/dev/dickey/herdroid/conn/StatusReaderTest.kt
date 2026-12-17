package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.CallTimeout
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.NextWaiting
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.data.MemoryKv
import dev.dickey.herdroid.notify.AlertAction
import dev.dickey.herdroid.notify.AlertActions
import dev.dickey.herdroid.notify.AlertEngine
import dev.dickey.herdroid.notify.AlertOutcome
import dev.dickey.herdroid.notify.AlertSink
import dev.dickey.herdroid.notify.BlockToken
import dev.dickey.herdroid.widget.widgetState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RULE = "────────────────────────────────"
private const val IDLE = "Done.\n$RULE\n❯ \n$RULE\n  ? for shortcuts"

private fun ask(command: String, cursor: Int = 1, above: String = "Some earlier output", below: String = "") =
    "$above\n$RULE\n Bash command\n\n   $command\n\n Do you want to proceed?\n" +
        listOf("1. Yes", "2. Yes, and don't ask again", "3. No, and tell Claude what to do differently").mapIndexed { i, o -> (if (i + 1 == cursor) " ❯ " else "   ") + o }.joinToString("\n") +
        "\n\n Esc to cancel · Tab to amend\n$below"

/** A server whose agents report nothing: each has a screen the test sets. */
private class Screens(first: List<Agent>, val clock: () -> Long) : HerdrBackend {
    override val kind = BackendKind.Core
    override val agents = MutableStateFlow(first)
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(ServerInfo("1"))
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(null)
    val screens = HashMap<String, () -> String>()
    val reads = ArrayList<Pair<Long, String>>()
    val keys = ArrayList<String>()
    var onKeys: () -> Unit = {}
    var readMs = 50L
    var fail = false
    var now = 0
    var most = 0
    override suspend fun run() { awaitCancellation() }
    override suspend fun readScreen(id: String, historyLines: Int): ScreenText {
        reads += clock() to id
        now++; most = maxOf(most, now)
        try { delay(readMs) } finally { now-- }
        if (fail) throw CallTimeout("late")
        return ScreenText(screens[id]?.invoke() ?: IDLE)
    }
    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult { keys += "text:$text"; return SendResult.Sent }
    override suspend fun sendKeys(id: String, keys: List<String>) { this.keys += keys; onKeys() }
    override suspend fun interrupt(id: String) {}
    override suspend fun startAgent(spec: StartSpec) = "x"
    override suspend fun kill(id: String) {}
    fun title(id: String, t: String) { agents.value = agents.value.map { if (it.id == id) it.copy(title = t) else it } }
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatusReaderTest {
    private val ref = AgentRef("m1", "t1")
    private fun silent(id: String = "t1", title: String = "", app: String = "claude-code") = Agent("m1", id, "docs", app = app, title = title)

    private inner class Rig(val test: TestScope, val b: Screens, val cm: ConnectionManager, val front: MutableStateFlow<Boolean>, val open: MutableStateFlow<AgentRef?>) {
        val log = ArrayList<String>()
        val tokens = ArrayList<BlockToken>()
        val engine = AlertEngine(test.backgroundScope, cm.rows, MutableStateFlow(true), MutableStateFlow(false), object : AlertSink {
            override fun blocked(row: AgentRow, token: BlockToken) { log += "blocked:${row.ref.agentId}"; tokens += token }
            override fun finished(row: AgentRow) { log += "finished:${row.ref.agentId}" }
            override fun cleared(ref: AgentRef) { log += "cleared:${ref.agentId}" }
            override fun clearAll() {}
        }, open = open)
        val actions = AlertActions({ r -> cm.rows.value.firstOrNull { it.ref == r } }, { engine.tracker.token(it) }, { cm.backend(it) }, { cm.answered(it) })
        fun agent(id: String = "t1") = cm.rows.value.first { it.agent.id == id }.agent
        fun run(ms: Long) { test.advanceTimeBy(ms); test.runCurrent() }
        fun readsDuring(ms: Long): Int { val n = b.reads.size; run(ms); return b.reads.size - n }
    }

    private suspend fun TestScope.rig(vararg agents: Agent, front: Boolean = true, screens: Map<String, String> = emptyMap()): Rig {
        val store = MachineStore(MemoryKv(), PlainCipher).also { it.save(Machine("m1", "Box", "host", username = "u")) }
        val b = Screens(agents.toList()) { currentTime }
        screens.forEach { (k, v) -> b.screens[k] = { v } }
        val f = MutableStateFlow(front); val o = MutableStateFlow<AgentRef?>(null)
        val cm = ConnectionManager(backgroundScope, store, { b }, foreground = f, open = o, uptime = { currentTime })
        return Rig(this, b, cm, f, o).also { it.engine.start(); cm.start(); runCurrent() }
    }

    @Test fun `an agent that reports nothing and waits counts everywhere, in the background too`() = runTest {
        val r = rig(silent(), front = false, screens = mapOf("t1" to ask("npm test")))
        r.run(5_000)
        val a = r.agent()
        assertEquals(AgentState.Blocked, a.state); assertEquals(BlockedKind.Permission, a.kind); assertTrue(a.inferred)
        assertEquals("Do you want to proceed?", a.message); assertTrue(a.promptKey.isNotEmpty())
        assertEquals(listOf("blocked:t1"), r.log)
        assertEquals(1, widgetState(r.cm.rows.value).needs)
        assertEquals(ref, NextWaiting.pick(r.cm.rows.value, AgentRef("m1", "other"))?.ref)
    }

    @Test fun `a status the server reports is never overridden and its screen is never read`() = runTest {
        val r = rig(silent().copy(state = AgentState.Idle), screens = mapOf("t1" to ask("npm test")))
        r.run(120_000)
        assertEquals(AgentState.Idle, r.agent().state); assertTrue(!r.agent().inferred); assertEquals(0, r.b.reads.size)
        // It starts to report after it was read off the screen: the server's word at once.
        r.b.agents.value = listOf(silent()); r.run(5_000)
        assertEquals(AgentState.Blocked, r.agent().state)
        r.b.agents.value = listOf(silent().copy(state = AgentState.Working)); runCurrent()
        assertEquals(AgentState.Working, r.agent().state)
        assertEquals(0, r.readsDuring(120_000))
    }

    @Test fun `the same prompt alerts once, whatever the cursor, the spinner and the footer do`() = runTest {
        val r = rig(silent(), screens = mapOf("t1" to ask("npm test")))
        r.run(5_000)
        var n = 0
        r.b.screens["t1"] = { n++; ask("npm test", cursor = 1 + n % 3, above = "✻ Thinking… (${n}s)", below = " ${n}% context left") }
        r.run(300_000)
        assertEquals(listOf("blocked:t1"), r.log)
    }

    @Test fun `a second prompt with the same question but another command alerts again`() = runTest {
        val r = rig(silent(), screens = mapOf("t1" to ask("npm test")))
        r.run(5_000); val first = r.agent().promptKey
        r.b.screens["t1"] = { ask("npm publish") }
        r.run(15_000)
        assertNotEquals(first, r.agent().promptKey)
        assertEquals(listOf("blocked:t1", "blocked:t1"), r.log)
        assertNotEquals(r.tokens[0], r.tokens[1])
    }

    @Test fun `one look is not enough, neither to alert nor to take an alert back`() = runTest {
        val r = rig(silent()); r.run(5_000)
        var n = 0
        r.b.screens["t1"] = { if (n++ % 2 == 0) ask("npm test") else IDLE }   // on every other read
        r.run(300_000)
        assertTrue(r.log.isEmpty())
        r.b.screens["t1"] = { ask("npm test") }; r.run(15_000)
        assertEquals(listOf("blocked:t1"), r.log)
        n = 0; r.b.screens["t1"] = { if (n++ % 2 == 0) "" else ask("npm test") }
        r.run(300_000)
        assertEquals(listOf("blocked:t1"), r.log)
        r.b.screens["t1"] = { IDLE }; r.run(15_000)
        assertEquals(listOf("blocked:t1", "cleared:t1"), r.log)
    }

    @Test fun `a prompt whose words never hold still alerts once and only opens the agent`() = runTest {
        val r = rig(silent()); r.run(5_000)
        var n = 0
        r.b.screens["t1"] = { ask("job ${n++}") }
        r.run(300_000)
        assertEquals(listOf("blocked:t1"), r.log)
        assertEquals(BlockedKind.Other, r.agent().kind)
        assertEquals(AlertOutcome.Changed, r.actions.perform(AlertAction.Approve, ref, r.tokens.single()))
        assertTrue(r.b.keys.isEmpty())
    }

    @Test fun `a title that proves it works costs no read, and its end asks for one`() = runTest {
        val r = rig(silent(title = "⠂ Fix the bug"), front = false, screens = mapOf("t1" to ask("npm test")))
        assertEquals(0, r.readsDuring(600_000)); assertEquals(AgentState.Working, r.agent().state)
        for (i in 0 until 60) { r.b.title("t1", if (i % 2 == 0) "⠐ Fix the bug" else "⠂ Fix the bug"); r.run(1_000) }
        assertEquals(0, r.b.reads.size)
        // Claude shows its idle star while it asks: the title alone would have said idle.
        r.b.title("t1", "✳ Fix the bug"); r.run(4_000)
        assertEquals(AgentState.Blocked, r.agent().state); assertEquals(listOf("blocked:t1"), r.log)
        r.b.title("t1", "⠂ Fix the bug"); r.run(3_000)
        assertEquals(AgentState.Working, r.agent().state); assertEquals(listOf("blocked:t1", "cleared:t1"), r.log)
    }

    @Test fun `a title that flickers does not repeat the alert`() = runTest {
        val r = rig(silent(title = "✳ Fix"), screens = mapOf("t1" to ask("npm test"))); r.run(5_000)
        repeat(20) { r.b.title("t1", "⠂ Fix"); r.run(300); r.b.title("t1", "✳ Fix"); r.run(5_000) }
        assertEquals(listOf("blocked:t1"), r.log)
    }

    @Test fun `ten agents cost 60 reads a minute in front and 20 behind, one at a time`() = runTest {
        val r = rig(*Array(10) { silent("t$it") }); r.run(10_000)
        val front = r.readsDuring(60_000)
        assertTrue("front $front", front in 55..60)
        r.front.value = false; r.run(30_000)
        val back = r.readsDuring(600_000) / 10
        assertTrue("back $back", back in 18..20)
        assertEquals(1, r.b.most)
        // Behind, the reads come together, so the radio sleeps in between.
        val last = r.b.reads.map { it.first }.filter { it > currentTime - 300_000 }
        assertTrue(last.zipWithNext { a, b -> b - a }.count { it > 5_000 } <= 11)
        // Back in front they are read at once, not at the end of the long wait.
        r.front.value = true; assertTrue(r.readsDuring(2_000) + r.readsDuring(9_000) >= 10)
    }

    @Test fun `more agents do not mean more reads, plain shells are read rarely and editors never`() = runTest {
        val many = rig(*Array(64) { silent("t$it") }); many.run(60_000)
        assertTrue(many.readsDuring(60_000) <= 100)
        assertEquals(64, many.b.reads.map { it.second }.toSet().size)
        val shells = rig(silent("s", app = "bash"), silent("v", app = "vim"), screens = mapOf("s" to "$ ls\nfile")); shells.run(1_000)
        assertEquals(2, shells.readsDuring(60_000))
        assertTrue(shells.b.reads.none { it.second == "v" })
    }

    @Test fun `a machine that does not answer keeps what is known and is not asked for every agent`() = runTest {
        val r = rig(*Array(5) { silent("t$it") }, screens = mapOf("t1" to ask("npm test"))); r.run(10_000)
        r.b.fail = true
        assertTrue(r.readsDuring(60_000) <= 12)
        assertEquals(AgentState.Blocked, r.agent().state); assertEquals(listOf("blocked:t1"), r.log)
    }

    @Test fun `approve from the alert answers the very prompt it was about`() = runTest {
        val r = rig(silent(), screens = mapOf("t1" to ask("npm test", cursor = 2))); r.run(5_000)
        r.b.onKeys = { r.b.screens["t1"] = { IDLE } }
        assertEquals(AlertOutcome.Sent(AlertAction.Approve), r.actions.perform(AlertAction.Approve, ref, r.tokens.single()))
        assertEquals(listOf("up", "enter"), r.b.keys)
        r.run(5_000)
        assertEquals(listOf("blocked:t1", "cleared:t1"), r.log)
    }

    @Test fun `approve sends nothing when the screen has moved on since the last read`() = runTest {
        val r = rig(silent(), front = false, screens = mapOf("t1" to ask("npm test"))); r.run(5_000)
        r.b.screens["t1"] = { ask("npm publish") }   // not read yet: the row and the token are still the old ones
        for (a in listOf(AlertAction.Approve, AlertAction.Deny)) assertEquals(AlertOutcome.Changed, r.actions.perform(a, ref, r.tokens.last()))
        r.b.screens["t1"] = { IDLE }
        assertEquals(AlertOutcome.Changed, r.actions.perform(AlertAction.Approve, ref, r.tokens.last()))
        assertEquals(AlertOutcome.Changed, r.actions.perform(AlertAction.Reply, ref, r.tokens.last(), "yes"))
        assertTrue(r.b.keys.isEmpty())
    }

    @Test fun `the same words asked again after an answer are a new prompt`() = runTest {
        val r = rig(silent(), front = false, screens = mapOf("t1" to ask("npm test"))); r.run(5_000)
        // Between the answer and the next read it ran and asked the same again.
        r.b.onKeys = { r.b.screens["t1"] = { ask("npm test", cursor = 2) } }
        assertEquals(AlertOutcome.Sent(AlertAction.Approve), r.actions.perform(AlertAction.Approve, ref, r.tokens.single()))
        r.run(5_000)
        assertEquals(listOf("blocked:t1", "blocked:t1"), r.log)
    }

    @Test fun `a prompt read off the open session is known within seconds and stays quiet after leaving`() = runTest {
        val r = rig(silent()); r.run(5_000); r.open.value = ref; r.run(100)
        r.b.screens["t1"] = { ask("npm test") }
        r.run(2_600); assertEquals(AgentState.Blocked, r.agent().state)
        r.open.value = null; r.front.value = false; r.run(120_000)
        assertTrue(r.log.none { it.startsWith("blocked") })
        r.b.screens["t1"] = { ask("npm publish") }; r.run(40_000)
        assertEquals(1, r.log.count { it == "blocked:t1" })
    }

    @Test fun `a menu with no yes and no waits without Approve`() = runTest {
        val r = rig(silent(), screens = mapOf("t1" to "$RULE\n Which approach?\n\n ❯ 1. Refactor\n   2. Patch\n\n Enter to select · ↑/↓ to navigate · Esc to cancel")); r.run(5_000)
        assertEquals(AgentState.Blocked, r.agent().state); assertEquals(BlockedKind.Other, r.agent().kind)
        assertEquals(listOf("blocked:t1"), r.log)
    }
}
