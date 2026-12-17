package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.data.MemoryKv
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.ssh.CoreCommand
import dev.dickey.herdroid.ssh.Identity
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.SshTarget
import dev.dickey.herdroid.ssh.SshTransport
import dev.dickey.herdroid.ssh.TuiCommand
import dev.dickey.herdroid.testing.FakeCoreServer
import dev.dickey.herdroid.testing.FakePane
import dev.dickey.herdroid.testing.FakeTuiServer
import dev.dickey.herdroid.testing.Fixtures
import dev.dickey.herdroid.testing.MemoryPipe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real factory and connection manager over a fake SSH transport that counts logins, through a phone's network going away and
 * coming back. The goal (issue 59): one steady login per machine, and a flap costs exactly one new login, not a burst.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NetworkFlapTest {
    private class Net(val server: FakeCoreServer, val tui: FakeTuiServer? = null) : SshTransport {
        var tuiDown = false
        var down = false
        var attempts = 0     // every connect() call, failed or not
        var logins = 0       // the ones that got in
        val times = ArrayList<Long>()
        var now: () -> Long = { 0 }
        val sessions = ArrayList<Sess>()

        inner class Sess : SshSession {
            var dead = false
            override val isOpen get() = !dead
            override suspend fun exec(command: String): LineChannel {
            if (dead) throw LinkLost("closed")
            if (tui != null && command == TuiCommand.SOCKET_PATH) return MemoryPipe().also { it.serverWrite("/run/herdr.sock") }.client
            // No bridge on this fake host, and without [tui] no TUI socket path either.
            if (command != CoreCommand.command) throw LinkLost("not found")
            return server.opener.open()
        }
            override suspend fun openSocket(path: String): LineChannel = if (dead || tui == null || tuiDown) throw LinkLost("no socket") else tui.opener.open()
            override fun close() { dead = true }
        }

        override suspend fun connect(target: SshTarget): SshSession {
            attempts++
            if (down) throw LinkLost("Host not reachable")
            logins++; times += now()
            return Sess().also { sessions += it }
        }

        override suspend fun probeHostKey(host: String, port: Int, via: SshTarget?): Nothing = throw LinkLost("unused")

        fun goDown() { down = true; sessions.forEach { it.dead = true }; server.dropAll() }
        fun goUp() { down = false }
    }

    private val machine = Machine("m1", "Box", "h", username = "u", auth = AuthMode.Password, server = BackendKind.Core, sealedPassword = "enc:pw")

    @Test fun `a network flap costs one login each and failed attempts back off`() = runTest {
        val net = Net(FakeCoreServer(backgroundScope)).also { it.now = { testScheduler.currentTime } }
        val store = MachineStore(MemoryKv(), PlainCipher).also { it.save(machine) }
        val stats = ConnectionStats { testScheduler.currentTime }
        val factory = SshBackendFactory(net, Identity(MemoryKv(), PlainCipher), store, stats)
        val cm = ConnectionManager(backgroundScope, store, factory, jitter = 0.0, stats = stats, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        assertEquals(1, net.logins)

        repeat(3) {
            net.goDown(); runCurrent()
            advanceTimeBy(20_000); runCurrent()      // 20 s with no network: the retries must stay sparse
            net.goUp(); cm.nudge(); advanceTimeBy(30_000); runCurrent()
            assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        }
        assertEquals("one login at the start and one per flap, at ${net.times}", 4, net.logins)
        // 3 outages of 20 s: with 1, 2, 5, 10 s backoff that is at most 5 refused attempts each, never one a second.
        assertTrue("refused attempts: ${net.attempts - net.logins}", net.attempts - net.logins <= 3 * 5)
        assertEquals(net.attempts, stats.all.value["m1"]!!.openedBy["link"])   // every attempt was the link's own, none came from elsewhere
        assertEquals(null, stats.all.value["m1"]!!.openedBy["scan"])
    }

    @Test fun `a scan while connected reuses the link's login`() = runTest {
        val net = Net(FakeCoreServer(backgroundScope))
        val store = MachineStore(MemoryKv(), PlainCipher).also { it.save(machine) }
        val factory = SshBackendFactory(net, Identity(MemoryKv(), PlainCipher), store, ConnectionStats())
        val cm = ConnectionManager(backgroundScope, store, factory, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(1, net.logins)
        cm.scanServers("m1"); runCurrent()
        assertEquals("the scan shares the link's login", 1, net.logins)
    }

    @Test fun `one of two servers failing opens no new login and comes back on the same one`() = runTest {
        val core = FakeCoreServer(backgroundScope).also { it.add(Fixtures.working()) }
        val tui = FakeTuiServer(backgroundScope).also { it.panes["w1:p1"] = FakePane("w1:p1") }
        val net = Net(core, tui)
        val store = MachineStore(MemoryKv(), PlainCipher).also { it.save(machine.copy(server = BackendKind.Both)) }
        val stats = ConnectionStats { testScheduler.currentTime }
        val factory = SshBackendFactory(net, Identity(MemoryKv(), PlainCipher), store, stats)
        val cm = ConnectionManager(backgroundScope, store, factory, jitter = 0.0, stats = stats, clock = { testScheduler.currentTime })
        fun ids() = cm.status.value["m1"]!!.agents.map { it.id }.toSet()
        fun state() = cm.status.value["m1"]!!.state
        suspend fun pass(ms: Long) { repeat((ms / 1_000).toInt()) { advanceTimeBy(1_000); core.heartbeat() }; runCurrent() }
        cm.start(); pass(2_000)
        val all = ids()
        assertEquals(LinkState.Connected, state()); assertEquals(2, all.size)

        // The TUI is stopped for a while.
        net.tuiDown = true; tui.dropSubscribers(); pass(20_000)
        assertEquals(LinkState.Connected, state()); assertEquals(all, ids())
        cm.probeConnected(); runCurrent()
        assertEquals(LinkState.Connected, state())
        net.tuiDown = false; tui.panes["w1:p2"] = FakePane("w1:p2"); pass(31_000)
        assertEquals(all + "tui:w1:p2", ids())

        // herdr-core restarts.
        core.dropAll(); pass(5_000)
        assertEquals(LinkState.Connected, state()); assertEquals(all + "tui:w1:p2", ids())
        cm.backend("m1")!!.readScreen(all.first { it.startsWith("core:") })
        assertEquals(1, net.logins); assertEquals(1, net.attempts)
    }
}
