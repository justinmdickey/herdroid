package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.data.MemoryKv
import dev.dickey.herdroid.data.SecretCipher
import dev.dickey.herdroid.ssh.AuthFailed
import dev.dickey.herdroid.ssh.HostKeyUnknown
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

object PlainCipher : SecretCipher {
    override fun encrypt(plain: String) = "enc:$plain"
    override fun decrypt(sealed: String) = sealed.removePrefix("enc:")
}

private class ScriptedBackend(val id: String, val agents0: List<Agent>, val failWith: Throwable?, ready0: Boolean = true) : HerdrBackend {
    override val kind = BackendKind.Core
    override val agents: StateFlow<List<Agent>> = MutableStateFlow(agents0)
    val readyFlow = MutableStateFlow(ready0)
    override val ready: StateFlow<Boolean> = readyFlow
    override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(ServerInfo("1"))
    override val latencyMs: StateFlow<Long?> = MutableStateFlow(5L)
    var closed = false
    override suspend fun run() { if (failWith != null) throw failWith else awaitCancellation() }
    override fun close() { closed = true }
    override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
    override suspend fun sendText(id: String, text: String, force: Boolean) = SendResult.Sent
    override suspend fun sendKeys(id: String, keys: List<String>) {}
    override suspend fun interrupt(id: String) {}
    override suspend fun startAgent(spec: StartSpec) = "x"
    override suspend fun kill(id: String) {}
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionManagerTest {
    private val machine = Machine("m1", "Box", "host", username = "u")
    private val agent = Agent("m1", "t1", "docs", state = AgentState.Working)

    private suspend fun store(): MachineStore = MachineStore(MemoryKv(), PlainCipher).also { it.save(machine) }

    @Test fun `connects and exposes agents tagged with the machine name`() = runTest {
        val st = store()
        val cm = ConnectionManager(backgroundScope, st, { ScriptedBackend("m1", listOf(agent), null) })
        cm.start(); runCurrent()
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        assertEquals("Box", cm.rows.value.single().machineName)
        assertNotNull(cm.backend("m1"))
    }

    @Test fun `two machines reporting the same agent id stay two rows, each with its own ref and machine name`() = runTest {
        val st = MachineStore(MemoryKv(), PlainCipher).also { it.save(machine); it.save(Machine("m2", "Other", "host2", username = "u")) }
        // both servers report pane "t1"; the backend stamps its own machine id, as the real ones do
        val cm = ConnectionManager(backgroundScope, st, { m -> ScriptedBackend(m.id, listOf(Agent(m.id, "t1", "docs", state = AgentState.Working)), null) })
        cm.start(); runCurrent()
        val rows = cm.rows.value
        assertEquals(2, rows.size)
        assertEquals(setOf("Box", "Other"), rows.map { it.machineName }.toSet())
        assertEquals(2, rows.map { it.agent.ref }.toSet().size)
        assertEquals(setOf("m1", "m2"), rows.map { it.agent.ref.machineId }.toSet())
    }

    @Test fun `awaitBackend waits for a machine that is connected but has no snapshot yet`() = runTest {
        val st = store()
        val b = ScriptedBackend("m1", listOf(agent), null, ready0 = false)
        val cm = ConnectionManager(backgroundScope, st, { b })
        cm.start(); runCurrent()
        assertNull(cm.backend("m1"))
        var got: HerdrBackend? = null
        backgroundScope.launch { got = cm.awaitBackend("m1") }
        advanceTimeBy(1_000); runCurrent()
        assertNull(got)
        b.readyFlow.value = true
        advanceTimeBy(300); runCurrent()
        assertNotNull(got)
    }

    @Test fun `awaitBackend gives up with null instead of waiting for ever`() = runTest {
        val cm = ConnectionManager(backgroundScope, store(), { ScriptedBackend("m1", listOf(agent), null, ready0 = false) })
        cm.start(); runCurrent()
        assertNull(cm.awaitBackend("m1", timeoutMs = 2_000))
    }

    @Test fun `an agent in error without a message gets the last error line off its screen, read once`() = runTest {
        val failing = Agent("m1", "t1", "docs", state = AgentState.Error, sinceMs = 5)
        var reads = 0
        val b = object : HerdrBackend by ScriptedBackend("m1", listOf(failing), null) {
            override suspend fun readScreen(id: String, historyLines: Int): ScreenText { reads++; return ScreenText("working\nError: build failed\n> ") }
        }
        val cm = ConnectionManager(backgroundScope, store(), { b })
        cm.start(); runCurrent(); advanceTimeBy(2_000); runCurrent()
        assertEquals("Error: build failed", cm.rows.value.single().agent.message)
        assertEquals(1, reads)
    }

    @Test fun `a machine is not synced from the moment a reconnect starts until its snapshot arrives`() = runTest {
        var attempts = 0
        val first = ScriptedBackend("m1", listOf(agent), LinkLost("dropped"))
        val second = ScriptedBackend("m1", listOf(agent), null, ready0 = false)
        val cm = ConnectionManager(backgroundScope, store(), { if (++attempts == 1) first else second })
        cm.start(); runCurrent()
        assertEquals(true, cm.status.value["m1"]!!.let { it.state == LinkState.Reconnecting && !it.synced })
        advanceTimeBy(1_100); runCurrent()
        assertEquals(false, cm.status.value["m1"]!!.synced)   // connected, snapshot not here yet
        second.readyFlow.value = true; runCurrent()
        assertEquals(true, cm.status.value["m1"]!!.synced)
    }

    @Test fun `a hidden row is off the list at once and comes back when restored`() = runTest {
        val st = store()
        val cm = ConnectionManager(backgroundScope, st, { ScriptedBackend("m1", listOf(agent), null) })
        cm.start(); runCurrent()
        cm.hideRow(agent.ref); runCurrent()
        assertEquals(emptyList<Agent>(), cm.rows.value.map { it.agent })
        assertEquals(true, cm.isHidden(agent.ref))
        cm.restoreRow(agent.ref); runCurrent()
        assertEquals(listOf(agent), cm.rows.value.map { it.agent })
    }

    @Test fun `a hidden row the server has dropped is forgotten, so a reused id shows again`() = runTest {
        val st = store()
        val list = MutableStateFlow(listOf(agent))
        val cm = ConnectionManager(backgroundScope, st, { object : HerdrBackend by ScriptedBackend("m1", emptyList(), null) { override val agents = list } })
        cm.start(); runCurrent()
        cm.hideRow(agent.ref); runCurrent()
        list.value = emptyList(); runCurrent()
        assertEquals(false, cm.isHidden(agent.ref))
        list.value = listOf(agent); runCurrent()
        assertEquals(listOf(agent), cm.rows.value.map { it.agent })
    }

    @Test fun `a drop reconnects with backoff and keeps the last agents meanwhile`() = runTest {
        val st = store()
        var attempts = 0
        val factory = BackendFactory {
            attempts++
            if (attempts == 1) ScriptedBackend("m1", listOf(agent), LinkLost("dropped")) else if (attempts == 2) throw LinkLost("still down") else ScriptedBackend("m1", listOf(agent), null)
        }
        val cm = ConnectionManager(backgroundScope, st, factory, backoffMs = listOf(1_000, 2_000))
        cm.start(); runCurrent()
        // first connection ran and died: reconnecting, the inbox still shows the agent
        assertEquals(LinkState.Reconnecting, cm.status.value["m1"]!!.state)
        assertEquals(1, cm.rows.value.size)
        assertNull(cm.backend("m1"))
        advanceTimeBy(1_001); runCurrent()   // attempt 2 fails
        assertEquals(2, attempts); assertEquals("still down", cm.status.value["m1"]!!.detail)
        advanceTimeBy(2_001); runCurrent()   // attempt 3 succeeds
        assertEquals(3, attempts)
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
    }

    @Test fun `an untrusted host stops the loop and asks`() = runTest {
        val st = store()
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, st, { attempts++; throw HostKeyUnknown("SHA256:abc", "ssh-ed25519 AAAA") })
        cm.start(); runCurrent()
        val s = cm.status.value["m1"]!!
        assertEquals(LinkState.NeedsTrust, s.state); assertEquals("SHA256:abc", s.fingerprint); assertEquals("ssh-ed25519 AAAA", s.offeredHostKey)
        advanceTimeBy(120_000); runCurrent()
        assertEquals(1, attempts) // no retry storm against a host nobody trusted
        // trusting it saves the key; the machine changed, so the loop starts again
        st.trust("m1", "ssh-ed25519 AAAA"); runCurrent()
        assertEquals(2, attempts)
    }

    @Test fun `a refused sign-in waits, then retries once when asked, and connects when the key is in`() = runTest {
        val st = store()
        var attempts = 0
        var keyInstalled = false
        val cm = ConnectionManager(backgroundScope, st, { attempts++; if (keyInstalled) ScriptedBackend("m1", listOf(agent), null) else throw AuthFailed("Sign-in refused") }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(LinkState.AuthFailed, cm.status.value["m1"]!!.state)
        advanceTimeBy(120_000); runCurrent()
        assertEquals("no retry storm against a host that refuses the key", 1, attempts)
        cm.retryAuthFailed(); runCurrent()
        assertEquals("still refused: one more try, then it waits again", 2, attempts)
        assertEquals(LinkState.AuthFailed, cm.status.value["m1"]!!.state)
        keyInstalled = true
        advanceTimeBy(121_000)   // a refused sign-in is only retried every 2 minutes (fail2ban)
        cm.retryAuthFailed(); runCurrent()
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        assertEquals(3, attempts)
        cm.retryAuthFailed(); runCurrent()
        assertEquals("a connected machine is left alone", 3, attempts)
    }

    @Test fun `a sign-in dropped by a network flap on a machine that worked is retried, not shown as refused`() = runTest {
        val st = store()
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, st, {
            attempts++
            when (attempts) {
                1 -> ScriptedBackend("m1", listOf(agent), dev.dickey.herdroid.backend.LinkLost("gone"))
                2 -> throw AuthFailed("Sign-in refused")
                else -> ScriptedBackend("m1", listOf(agent), null)
            }
        }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(LinkState.Reconnecting, cm.status.value["m1"]!!.state)
        advanceTimeBy(120_000); runCurrent()
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        assertEquals(3, attempts)
    }

    /** Connects first; every later attempt is refused while [refuse] is true. */
    private class Flaky(val agents: List<Agent>) { var attempts = 0; var refuse = false
        fun next(): HerdrBackend { attempts++; return if (refuse) throw AuthFailed("Sign-in refused") else ScriptedBackend("m1", agents, null) } }

    @Test fun `a sign-in dropped right after a reconnect is retried on a machine that worked`() = runTest {
        val f = Flaky(listOf(agent))
        val cm = ConnectionManager(backgroundScope, store(), { f.next() }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        f.refuse = true
        cm.reconnect("m1"); runCurrent()
        assertEquals(LinkState.Reconnecting, cm.status.value["m1"]!!.state)
        f.refuse = false
        advanceTimeBy(1_001); runCurrent()
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        assertEquals(3, f.attempts)
    }

    @Test fun `a key that stopped working is refused after two retries, also across reconnects, and then at once`() = runTest {
        val f = Flaky(listOf(agent))
        val cm = ConnectionManager(backgroundScope, store(), { f.next() }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        f.refuse = true
        repeat(3) { cm.reconnect("m1"); runCurrent() }
        assertEquals(LinkState.AuthFailed, cm.status.value["m1"]!!.state)
        assertEquals(4, f.attempts)
        advanceTimeBy(121_000); cm.retryAuthFailed(); runCurrent(); advanceTimeBy(60_000); runCurrent()
        assertEquals(LinkState.AuthFailed, cm.status.value["m1"]!!.state)
        assertEquals("one try per return to the app, not three (fail2ban)", 5, f.attempts)
    }

    @Test fun `a machine whose address, user or key was edited is refused at once, a renamed one is not`() = runTest {
        val edits = mapOf<String, (Machine) -> Machine>(
            "host" to { it.copy(host = "other") }, "port" to { it.copy(port = 2222) }, "user" to { it.copy(username = "root") },
            "key" to { it.copy(auth = dev.dickey.herdroid.data.AuthMode.ImportedKey, sealedKey = "enc:k") }, "name" to { it.copy(name = "New name") },
        )
        for ((what, edit) in edits) {
            val st = store(); val f = Flaky(listOf(agent))
            val cm = ConnectionManager(backgroundScope, st, { f.next() }, clock = { testScheduler.currentTime })
            cm.start(); runCurrent()
            f.refuse = true
            st.save(edit(machine)); runCurrent()
            assertEquals(what, if (what == "name") LinkState.Reconnecting else LinkState.AuthFailed, cm.status.value["m1"]!!.state)
            cm.stop()
        }
    }

    @Test fun `removing a machine stops its loop and clears its status`() = runTest {
        val st = store()
        val cm = ConnectionManager(backgroundScope, st, { ScriptedBackend("m1", listOf(agent), null) })
        cm.start(); runCurrent()
        st.remove("m1"); runCurrent()
        assertNull(cm.status.value["m1"]); assertEquals(0, cm.rows.value.size)
    }

    @Test fun `a reconnect does not blank the inbox before the new snapshot`() = runTest {
        val st = store()
        var n = 0
        val second = ScriptedBackend("m1", listOf(agent.copy(name = "fresh")), null, ready0 = false)
        val cm = ConnectionManager(backgroundScope, st, { if (++n == 1) ScriptedBackend("m1", listOf(agent), LinkLost("dropped")) else second }, backoffMs = listOf(1_000))
        cm.start(); runCurrent()
        advanceTimeBy(1_001); runCurrent()
        assertEquals("old list kept while the new link has no snapshot", "docs", cm.rows.value.single().agent.name)
        second.readyFlow.value = true; runCurrent()
        assertEquals("fresh", cm.rows.value.single().agent.name)
    }

    @Test fun `a backend is handed to actions only once it holds a snapshot`() = runTest {
        val b = ScriptedBackend("m1", listOf(agent), null, ready0 = false)
        val cm = ConnectionManager(backgroundScope, store(), { b })
        cm.start(); runCurrent()
        assertNull("serverInfo is known but the snapshot is not", cm.backend("m1"))
        b.readyFlow.value = true; runCurrent()
        assertEquals(true, cm.backend("m1") === b)
    }

    @Test fun `reconnect now leaves the new backend registered once the old one is gone`() = runTest {
        val st = store()
        val made = mutableListOf<ScriptedBackend>()
        val cm = ConnectionManager(backgroundScope, st, { ScriptedBackend("m1", listOf(agent), null).also { made += it } })
        cm.start(); runCurrent()
        cm.reconnect("m1"); runCurrent()
        assertEquals(2, made.size)
        assertEquals(true, made[0].closed)
        assertEquals(true, cm.backend("m1") === made[1])
    }

    @Test fun `a link that drops at once keeps backing off instead of starting over`() = runTest {
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { attempts++; ScriptedBackend("m1", listOf(agent), LinkLost("dropped")) }, backoffMs = listOf(1_000, 2_000, 5_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(1, attempts)
        advanceTimeBy(1_001); runCurrent(); assertEquals(2, attempts)
        advanceTimeBy(1_500); runCurrent(); assertEquals(2, attempts)   // the second wait is 2 s, not 1 s again
        advanceTimeBy(600); runCurrent(); assertEquals(3, attempts)
        assertEquals(3, cm.stats.all.value["m1"]!!.drops)
        assertEquals("dropped", cm.stats.all.value["m1"]!!.lastError)
    }

    @Test fun `a network change ends the wait early, but never within ten seconds of a failure`() = runTest {
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { attempts++; throw LinkLost("down") }, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(1, attempts)
        cm.nudge(); runCurrent()
        assertEquals(1, attempts)           // it had only just failed
        advanceTimeBy(10_500); cm.nudge(); runCurrent()
        assertEquals(2, attempts)           // well before the 30 s wait was over
        cm.nudge(); runCurrent()
        assertEquals(2, attempts)           // flapping network: not again straight away
    }

    @Test fun `a nudge during the gap asks again when the gap ends, not at the end of the backoff`() = runTest {
        val at = ArrayList<Long>()
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { at += testScheduler.currentTime; throw LinkLost("down") }, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(listOf(0L), at)
        advanceTimeBy(3_000); cm.nudge(); runCurrent()
        assertEquals(listOf(0L), at)        // still inside the 10 s gap: the nudge waits, it is not dropped
        advanceTimeBy(7_500); runCurrent()
        assertEquals("the extra attempt is when the gap ends, not at 30 s", listOf(0L, 10_000L), at)
    }

    @Test fun `many nudges during the gap give one extra attempt, not many`() = runTest {
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { attempts++; throw LinkLost("down") }, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(1, attempts)
        repeat(5) { advanceTimeBy(1_000); cm.nudge(); runCurrent() }   // five nudges, all inside the gap
        assertEquals(1, attempts)
        advanceTimeBy(5_500); runCurrent() // t = 10 s: the gap ends
        assertEquals("one extra attempt, not five", 2, attempts)
    }

    @Test fun `a machine that connected while a nudge waited gets no extra attempt`() = runTest {
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { attempts++; if (attempts == 1) throw LinkLost("down") else ScriptedBackend("m1", listOf(agent), null) }, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(1, attempts)
        advanceTimeBy(3_000); cm.nudge(); runCurrent()   // too fresh: the nudge waits for the gap to end
        cm.reconnect("m1"); runCurrent()                 // the machine is up again before the gap ends
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        advanceTimeBy(7_500); runCurrent()               // t = 10.5 s: the pending nudge fires into a connected machine
        assertEquals("a connected machine gets no extra login", 2, attempts)
    }

    @Test fun `a nudge that lands while an attempt runs adds one try, no more`() = runTest {
        val at = ArrayList<Long>()
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { at += testScheduler.currentTime; kotlinx.coroutines.delay(3_000); throw LinkLost("down") }, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        advanceTimeBy(3_000); runCurrent()   // the first try ended at 3 s
        assertEquals(listOf(0L), at)
        cm.nudge(); runCurrent()             // inside the gap: it waits
        advanceTimeBy(10_000); runCurrent()  // the gap ends: the machine tries again at 13 s
        assertEquals(listOf(0L, 13_000L), at)
        advanceTimeBy(1_000); cm.nudge(); runCurrent()   // that try is still running: the ask waits in the channel
        advanceTimeBy(7_000); runCurrent()   // it failed at 16 s, so the ask is spent 5 s later, not at once
        assertEquals(listOf(0L, 13_000L, 21_000L), at)
        advanceTimeBy(19_000); runCurrent()  // no fourth try from a kick left in the channel
        assertEquals(3, at.size)
    }

    /**
     * Each nudge inside the gap replaces the one before it, and the one that took its place must be the one left to ask.
     * (The identity check that keeps a job ending late from taking out its newer one only matters when [nudge] runs on
     * another thread than the ask; here every job runs on the test dispatcher, one after another.)
     */
    @Test fun `the ask left by a nudge that replaced another is the one that asks`() = runTest {
        val at = ArrayList<Long>()
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { at += testScheduler.currentTime; throw LinkLost("down") }, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        repeat(4) { advanceTimeBy(2_000); cm.nudge(); runCurrent() }   // four asks inside the gap: one is left, the newest
        assertEquals(listOf(0L), at)
        advanceTimeBy(2_000); runCurrent(); advanceTimeBy(1); runCurrent()   // 10 s: the ask left fires, so does the try
        assertEquals(listOf(0L, 10_000L), at)
    }

    @Test fun `a waiting nudge is gone after a stop, a removed machine or a reconnect`() = runTest {
        for (what in listOf("stop", "removed", "reconnect")) {
            val at = ArrayList<Long>()
            val st = store()
            val cm = ConnectionManager(backgroundScope, st, BackendFactory { at += testScheduler.currentTime; throw LinkLost("down") }, backoffMs = listOf(20_000), clock = { testScheduler.currentTime })
            cm.start(); runCurrent()
            advanceTimeBy(3_000); cm.nudge(); runCurrent()   // inside the gap: it waits for 13 s
            when (what) {
                "stop" -> cm.stop()
                "removed" -> st.remove("m1")
                "reconnect" -> cm.reconnect("m1")            // the try the user asked for answers the nudge
            }
            runCurrent()
            advanceTimeBy(12_000); runCurrent(); advanceTimeBy(1); runCurrent()   // past 13 s: the waiting ask would ask by then
            val start = at.firstOrNull() ?: 0L
            assertEquals(what, (if (what == "reconnect") listOf(0L, 3_000L) else listOf(0L)).map { it + start }, at)
            cm.stop(); runCurrent()
        }
    }

    @Test fun `jitter only ever lengthens the wait`() = runTest {
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, store(), BackendFactory { attempts++; throw LinkLost("down") }, backoffMs = listOf(1_000), jitter = 0.5, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        advanceTimeBy(999); runCurrent()
        assertEquals(1, attempts)
        advanceTimeBy(600); runCurrent()
        assertEquals(2, attempts)
    }

    @Test fun `agents of a server that has not answered yet are kept after a reconnect until it does`() = runTest {
        val a = Agent("m1", "core:t1", "docs"); val t = Agent("m1", "tui:p1", "web"); val gone = Agent("m1", "core:t2", "old")
        val first = object : HerdrBackend by ScriptedBackend("m1", listOf(a, t, gone), null) {
            override suspend fun run() { kotlinx.coroutines.delay(1_000); throw LinkLost("x") }
        }
        val list = MutableStateFlow(listOf(a)); val waiting = MutableStateFlow(setOf("tui:"))
        val second = object : HerdrBackend by ScriptedBackend("m1", emptyList(), null) {
            override val agents: StateFlow<List<Agent>> = list
            override val pending: StateFlow<Set<String>> = waiting
        }
        val made = ArrayDeque(listOf<HerdrBackend>(first, second))
        val cm = ConnectionManager(backgroundScope, store(), { made.removeFirst() })
        fun ids() = cm.status.value["m1"]!!.agents.map { it.id }
        cm.start(); runCurrent(); assertEquals(3, ids().size)
        advanceTimeBy(2_001); runCurrent()
        assertEquals(listOf("core:t1", "tui:p1"), ids())
        waiting.value = emptySet(); runCurrent()
        assertEquals("it answered without that agent: now it is gone", listOf("core:t1"), ids())
    }

    /** Counts the tries and notes when each was made. [next] decides what a try gives. */
    private class Tries(val now: () -> Long, val next: (Int) -> HerdrBackend) {
        val at = ArrayList<Long>()
        val factory = BackendFactory { at += now(); next(at.size) }
    }

    private fun up(): HerdrBackend = ScriptedBackend("m1", listOf(agent), null)

    /** A link that runs for [ms] and then drops. */
    private fun upFor(ms: Long): HerdrBackend = object : HerdrBackend by ScriptedBackend("m1", listOf(agent), null) {
        override suspend fun run() { kotlinx.coroutines.delay(ms); throw LinkLost("dropped") }
    }

    @Test fun `pull-to-refresh tries once at once and the wait goes on from where it was`() = runTest {
        val t = Tries({ testScheduler.currentTime }) { throw LinkLost("down") }
        val cm = ConnectionManager(backgroundScope, store(), t.factory, clock = { testScheduler.currentTime })
        cm.start(); advanceTimeBy(9_000); runCurrent()
        assertEquals(listOf(0L, 1_000L, 3_000L, 8_000L), t.at)
        cm.retryNow(); runCurrent()
        assertEquals("at once", 9_000L, t.at.last())
        advanceTimeBy(29_999); runCurrent()
        assertEquals("the fifth failure waits 30 s, not 1 s again", 5, t.at.size)
        advanceTimeBy(1); runCurrent()
        assertEquals(39_000L, t.at.last())
    }

    @Test fun `opening the app tries a waiting machine once at once and keeps its wait`() = runTest {
        val t = Tries({ testScheduler.currentTime }) { throw LinkLost("down") }
        val cm = ConnectionManager(backgroundScope, store(), t.factory, clock = { testScheduler.currentTime })
        cm.start(); advanceTimeBy(25_000); runCurrent()
        assertEquals(listOf(0L, 1_000L, 3_000L, 8_000L, 18_000L), t.at)
        cm.opened(); runCurrent()
        assertEquals(25_000L, t.at.last())
        advanceTimeBy(29_999); runCurrent()
        assertEquals(6, t.at.size)
        advanceTimeBy(1); runCurrent()
        assertEquals(55_000L, t.at.last())
    }

    @Test fun `going in and out of the app never tries more than every five seconds`() = runTest {
        val t = Tries({ testScheduler.currentTime }) { throw LinkLost("down") }
        val cm = ConnectionManager(backgroundScope, store(), t.factory, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        repeat(20) { advanceTimeBy(1_000); cm.opened(); runCurrent() }
        assertEquals(listOf(0L, 5_000L, 10_000L, 15_000L, 20_000L), t.at)
    }

    @Test fun `opening the app during a try that then fails asks for one more, not a burst`() = runTest {
        val times = ArrayList<Long>()
        val cm = ConnectionManager(backgroundScope, store(), { times += testScheduler.currentTime; kotlinx.coroutines.delay(3_000); throw LinkLost("Timed out") }, backoffMs = listOf(30_000), clock = { testScheduler.currentTime })
        cm.start(); advanceTimeBy(1_000); runCurrent()
        // The first try still runs. A machine with agents shows Reconnecting then, one without shows Connecting: neither may burst.
        repeat(3) { cm.opened() }
        advanceTimeBy(25_000); runCurrent()
        assertEquals(1, times.size)
        advanceTimeBy(7_500); runCurrent()   // the second try, from 33 s to 36 s
        repeat(3) { cm.opened() }
        advanceTimeBy(30_000); runCurrent()
        assertEquals(listOf(0L, 33_000L, 41_000L), times)
    }

    @Test fun `a reconnect after a link that stayed up starts the waits over, after a short one it does not`() = runTest {
        for ((ms, wait) in listOf(40_000L to 1_000L, 10_000L to 5_000L)) {
            val start = testScheduler.currentTime
            // Two failures, a link, then down again.
            val t = Tries({ testScheduler.currentTime - start }) { n -> if (n == 3) up() else throw LinkLost("down") }
            val cm = ConnectionManager(backgroundScope, store(), t.factory, clock = { testScheduler.currentTime })
            cm.start(); advanceTimeBy(3_000); runCurrent()
            assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
            advanceTimeBy(ms); cm.reconnect("m1"); runCurrent()
            advanceTimeBy(wait); runCurrent()
            assertEquals("up for $ms ms", listOf(0L, 1_000L, 3_000L, 3_000L + ms, 3_000L + ms + wait), t.at)
            cm.stop(); runCurrent()
        }
    }

    @Test fun `a link that stayed up and dropped is tried again after the first wait`() = runTest {
        val t = Tries({ testScheduler.currentTime }) { n -> if (n == 3) upFor(40_000) else throw LinkLost("down") }
        val cm = ConnectionManager(backgroundScope, store(), t.factory, clock = { testScheduler.currentTime })
        cm.start(); advanceTimeBy(44_000); runCurrent()
        assertEquals(listOf(0L, 1_000L, 3_000L, 44_000L), t.at)
    }

    @Test fun `an edited address starts the waits over, a new name does not`() = runTest {
        for ((edited, wait) in listOf(machine.copy(host = "other") to 1_000L, machine.copy(name = "New name") to 10_000L)) {
            val start = testScheduler.currentTime
            val st = store()
            val t = Tries({ testScheduler.currentTime - start }) { throw LinkLost("down") }
            val cm = ConnectionManager(backgroundScope, st, t.factory, clock = { testScheduler.currentTime })
            cm.start(); advanceTimeBy(4_000); runCurrent()
            st.save(edited); runCurrent()
            assertEquals(4_000L, t.at.last())
            advanceTimeBy(wait - 1); runCurrent(); assertEquals(4, t.at.size)
            advanceTimeBy(1); runCurrent(); assertEquals(5, t.at.size)
            cm.stop(); runCurrent()
        }
    }

    @Test fun `a refused sign-in is tried again after 2, 5 and then every 10 minutes, and stays shown as refused`() = runTest {
        val t = Tries({ testScheduler.currentTime / 1_000 }) { n -> if (n == 6) up() else throw AuthFailed("Sign-in refused") }
        val cm = ConnectionManager(backgroundScope, store(), t.factory, clock = { testScheduler.currentTime })
        val seen = ArrayList<LinkState>()
        cm.start(); runCurrent()
        backgroundScope.launch { cm.status.collect { s -> s["m1"]?.let { seen += it.state } } }
        advanceTimeBy(2_000_000); runCurrent()
        assertEquals(listOf(0L, 121L, 422L, 1_023L, 1_624L), t.at)
        assertEquals("no flicker while it tries by itself", setOf(LinkState.AuthFailed), seen.toSet())
        advanceTimeBy(300_000); runCurrent()
        assertEquals("the key is in: it connects without being asked", LinkState.Connected, cm.status.value["m1"]!!.state)
        assertEquals(2_225L, t.at.last())
    }

    @Test fun `asking for a refused machine tries once at once and the slow waits go on`() = runTest {
        val t = Tries({ testScheduler.currentTime / 1_000 }) { throw AuthFailed("Sign-in refused") }
        val cm = ConnectionManager(backgroundScope, store(), t.factory, clock = { testScheduler.currentTime })
        cm.start(); advanceTimeBy(30_000); runCurrent()
        cm.opened(); runCurrent()
        assertEquals(listOf(0L, 30L), t.at)
        repeat(10) { advanceTimeBy(5_000); cm.opened(); runCurrent() }
        assertEquals("in and out of the app adds no try for 2 minutes", 2, t.at.size)
        cm.retryNow(); runCurrent()
        assertEquals(listOf(0L, 30L, 80L), t.at)
        cm.nudge(); advanceTimeBy(600_000); runCurrent()
        assertEquals("a network change adds none, and the third wait is 10 minutes", 3, t.at.size)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(681L, t.at.last())
    }

    @Test fun `a refusal after a good sign-in starts at two minutes again`() = runTest {
        val t = Tries({ testScheduler.currentTime / 1_000 }) { n -> if (n == 3) upFor(60_000) else throw AuthFailed("Sign-in refused") }
        val cm = ConnectionManager(backgroundScope, store(), t.factory, clock = { testScheduler.currentTime })
        cm.start(); advanceTimeBy(700_000); runCurrent()
        // Refused, refused, up from 422 s to 482 s, then dropped: the dropped sign-in rule gives two quick retries, then it is refused.
        assertEquals(listOf(0L, 121L, 422L, 483L, 485L, 490L, 611L), t.at)
    }
}
