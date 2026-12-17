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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
        val targets = ArrayList<SshTarget>()
        /** The next connect() calls each take this long, cannot be cancelled (like a blocking socket connect), and fail when the flag is true. */
        val slow = ArrayDeque<Pair<Long, Boolean>>()

        inner class Sess : SshSession {
            @Volatile var dead = false
            /** The link died and nobody noticed: it still looks open, nothing is answered, and a new channel times out after 15 s. */
            var silent = false
            /** While set, what reads on this login does not end when it is closed, so its backend closes late. */
            var stuck: CompletableDeferred<Unit>? = null
            override val isOpen get() = !dead
            override suspend fun exec(command: String): LineChannel {
            if (dead) throw LinkLost("closed")
            if (silent) { delay(15_000); throw LinkLost("Timed out") }
            if (tui != null && command == TuiCommand.SOCKET_PATH) return MemoryPipe().also { it.serverWrite("/run/herdr.sock") }.client
            // No bridge on this fake host, and without [tui] no TUI socket path either.
            if (command != CoreCommand.command) throw LinkLost("not found")
            val ch = server.opener.open()
            return object : LineChannel by ch {
                override suspend fun readLine(): String? = ch.readLine().also { stuck?.let { withContext(NonCancellable) { it.await() } } }
                override suspend fun writeLine(line: String) { if (!silent) ch.writeLine(line) }
            }
        }
            override suspend fun openSocket(path: String): LineChannel = if (dead || tui == null || tuiDown) throw LinkLost("no socket") else tui.opener.open()
            override fun close() { dead = true }
        }

        override suspend fun connect(target: SshTarget): SshSession {
            attempts++; targets += target
            slow.removeFirstOrNull()?.let { (ms, fails) -> withContext(NonCancellable) { delay(ms) }; if (fails) throw LinkLost("Timed out") }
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

    private class Rig(val net: Net, val store: MachineStore, val cm: ConnectionManager) {
        val state get() = cm.status.value["m1"]!!.state
    }

    private suspend fun TestScope.connected(before: Net.() -> Unit = {}): Rig {
        val net = Net(FakeCoreServer(backgroundScope)).also { it.now = { testScheduler.currentTime }; it.before() }
        val store = MachineStore(MemoryKv(), PlainCipher).also { it.save(machine) }
        val factory = SshBackendFactory(net, Identity(MemoryKv(), PlainCipher), store, ConnectionStats())
        val cm = ConnectionManager(backgroundScope, store, factory, jitter = 0.0, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        return Rig(net, store, cm)
    }

    @Test fun `coming back on a dead link that still looks open costs one login and no failed attempt`() = runTest {
        val r = connected()
        r.net.sessions[0].silent = true
        backgroundScope.launch { r.cm.probeConnected() }
        advanceTimeBy(4_100); runCurrent()      // the probe's 4 s and nothing more: no backoff, no channel timeout
        assertEquals(LinkState.Connected, r.state)
        assertEquals(2, r.net.logins); assertEquals(2, r.net.attempts)
    }

    @Test fun `an old link that closes late does not hold up the new one and does not close its login`() = runTest {
        for (looksOpen in listOf(true, false)) {
            val r = connected()
            val old = r.net.sessions[0]
            val release = CompletableDeferred<Unit>()
            old.stuck = release
            if (looksOpen) old.silent = true else old.dead = true
            r.cm.reconnect("m1"); runCurrent()
            assertEquals("while the old one is closing, looksOpen=$looksOpen", LinkState.Connected, r.state)
            release.complete(Unit); runCurrent(); advanceTimeBy(20_000); runCurrent()
            assertEquals("after the old one closed, looksOpen=$looksOpen", LinkState.Connected, r.state)
            assertTrue("the new login must still be open", r.net.sessions.last().isOpen)
            assertEquals("looksOpen=$looksOpen", 2, r.net.attempts)
            r.cm.stop()
        }
    }

    @Test fun `a reconnect while a sign-in is under way shares it`() = runTest {
        val r = connected { slow += 2_000L to false }
        advanceTimeBy(1_000)
        r.cm.reconnect("m1"); advanceTimeBy(1_100); runCurrent()
        assertEquals(LinkState.Connected, r.state)
        assertEquals(1, r.net.attempts)
    }

    @Test fun `a reconnect does not wait out a sign-in that hangs, and that one is closed if it lands after all`() = runTest {
        val r = connected { slow += 15_000L to false }
        advanceTimeBy(1_000)
        r.cm.reconnect("m1"); advanceTimeBy(5_000); runCurrent()
        assertEquals(LinkState.Connected, r.state)
        val inUse = r.net.sessions.single()
        advanceTimeBy(15_000); runCurrent()
        assertEquals(LinkState.Connected, r.state)
        assertTrue(inUse.isOpen)
        assertEquals("the late one is not left open", listOf(false), (r.net.sessions - inUse).map { it.isOpen })
    }

    @Test fun `an edited machine never gets the login of its old address`() = runTest {
        val r = connected()
        r.net.sessions[0].stuck = CompletableDeferred()
        r.store.save(machine.copy(host = "h2")); runCurrent()
        assertEquals(LinkState.Connected, r.state)
        assertEquals(listOf("h", "h2"), r.net.targets.map { it.host })
    }

    @Test fun `a password that was typed again but not saved gets a login of its own`() = runTest {
        val r = connected()
        r.store.save(machine.copy(rememberPassword = false, sealedPassword = null), password = "new"); runCurrent()
        assertEquals(LinkState.Connected, r.state)
        r.net.sessions.last().stuck = CompletableDeferred()
        r.store.save(machine.copy(rememberPassword = false, sealedPassword = null), password = "newer")
        r.cm.reconnect("m1"); runCurrent()
        assertEquals("newer", r.net.targets.last().password)
        assertEquals(LinkState.Connected, r.state)
    }
}
