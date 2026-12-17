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
}
