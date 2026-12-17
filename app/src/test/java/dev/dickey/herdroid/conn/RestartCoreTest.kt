package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.CoreIdentity
import dev.dickey.herdroid.backend.CoreRestart
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.data.MemoryKv
import dev.dickey.herdroid.ssh.CoreCommand
import dev.dickey.herdroid.ssh.Identity
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.SshTarget
import dev.dickey.herdroid.ssh.SshTransport
import dev.dickey.herdroid.testing.FakeCoreServer
import dev.dickey.herdroid.testing.MemoryPipe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Restarting a stuck core from the phone: the machine shows "Restarting", the drop the restart causes counts as no failure and
 * reconnects at once, and success is the fact of a new core (a different pid, or an uptime younger than the wait when the old
 * pid could not be read), not the kept-or-lost answer.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestartCoreTest {
    private val machine = Machine("m1", "Box", "h", username = "u", auth = AuthMode.Password, server = BackendKind.Core, sealedPassword = "enc:pw")
    private val agent = Agent("m1", "t1", "docs", state = AgentState.Working)

    private suspend fun store() = MachineStore(MemoryKv(), PlainCipher).also { it.save(machine) }

    /** The core being restarted: it knows its identity and how the restart answers, and its link goes away once it takes the call. */
    private inner class OldCore(
        val myPid: Long?,
        val uptimeMs: Long = 0,
        val slowIdentityMs: Long = 0,
        val dropAtMs: Long? = null,
        val answer: suspend () -> CoreRestart = { CoreRestart.Accepted },
    ) : HerdrBackend {
        override val kind = BackendKind.Core
        override val agents: StateFlow<List<Agent>> = MutableStateFlow(listOf(agent))
        override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(ServerInfo("1"))
        override val latencyMs: StateFlow<Long?> = MutableStateFlow(5L)
        val restarted = CompletableDeferred<Unit>()
        var restarts = 0
        override suspend fun run() {
            val drop = dropAtMs
            if (drop != null) kotlinx.coroutines.delay(drop)
            else restarted.await()
            throw LinkLost("core went away")
        }
        override suspend fun coreIdentity(timeoutMs: Long): CoreIdentity? {
            if (slowIdentityMs > 0) kotlinx.coroutines.delay(slowIdentityMs)
            return myPid?.let { CoreIdentity(it, uptimeMs) }
        }
        override suspend fun restartCore(timeoutMs: Long): CoreRestart {
            restarts++
            val r = answer()
            if (r !is CoreRestart.Refused) restarted.complete(Unit)   // a refusal leaves the core standing
            return r
        }
        override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
        override suspend fun sendText(id: String, text: String, force: Boolean) = SendResult.Sent
        override suspend fun sendKeys(id: String, keys: List<String>) {}
        override suspend fun interrupt(id: String) {}
        override suspend fun startAgent(spec: StartSpec) = "x"
        override suspend fun kill(id: String) {}
    }

    /** The core that came back: answers with [myPid] and [myUptime] and stays up until [gone] completes, then drops. */
    private inner class NewCore(val myPid: Long, val myUptime: Long = 0, val gone: CompletableDeferred<Unit> = CompletableDeferred()) : HerdrBackend {
        override val kind = BackendKind.Core
        override val agents: StateFlow<List<Agent>> = MutableStateFlow(listOf(agent))
        override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(ServerInfo("1"))
        override val latencyMs: StateFlow<Long?> = MutableStateFlow(5L)
        override suspend fun run() { gone.await(); throw LinkLost("dropped") }
        override suspend fun coreIdentity(timeoutMs: Long) = CoreIdentity(myPid, myUptime)
        override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
        override suspend fun sendText(id: String, text: String, force: Boolean) = SendResult.Sent
        override suspend fun sendKeys(id: String, keys: List<String>) {}
        override suspend fun interrupt(id: String) {}
        override suspend fun startAgent(spec: StartSpec) = "x"
        override suspend fun kill(id: String) {}
    }

    @Test fun `a restart that answers is finished by the new core, counts no failure and shows no error`() = runTest {
        val old = OldCore(11)
        val fresh = NewCore(12)
        val stats = ConnectionStats()
        val cm = ConnectionManager(backgroundScope, store(), { if (old.restarted.isCompleted) fresh else old }, stats = stats, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        runCurrent()
        assertEquals(true, cm.status.value["m1"]!!.restarting)
        advanceTimeBy(300); runCurrent()
        assertEquals("reconnects at once, without the usual backoff", LinkState.Connected, cm.status.value["m1"]!!.state)
        advanceTimeBy(400); runCurrent()
        assertEquals("the new core ends it", listOf<String?>(null), said)
        assertEquals(false, cm.status.value["m1"]!!.restarting)
        assertEquals("the drop is no failure", 0, stats.all.value["m1"]!!.drops)
        assertEquals("", stats.all.value["m1"]!!.lastError)
    }

    @Test fun `a restart whose answer is lost is decided by the new core's pid`() = runTest {
        val old = OldCore(11, answer = { CoreRestart.NoAnswer })
        val fresh = NewCore(12)
        val cm = ConnectionManager(backgroundScope, store(), { if (old.restarted.isCompleted) fresh else old }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        advanceTimeBy(700); runCurrent()
        assertEquals(listOf<String?>(null), said)
    }

    @Test fun `a refused restart shows the core's message and touches nothing else`() = runTest {
        val old = OldCore(11) { CoreRestart.Refused("The core is busy with an update.") }
        val cm = ConnectionManager(backgroundScope, store(), { old }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        runCurrent()
        assertEquals(listOf("The core is busy with an update."), said)
        assertEquals(false, cm.status.value["m1"]!!.restarting)
        assertEquals("no drop, no reconnect", LinkState.Connected, cm.status.value["m1"]!!.state)
    }

    @Test fun `a core that never comes back is said after 30 s and the reconnect goes on`() = runTest {
        val old = OldCore(11)
        val stubborn = NewCore(11)   // answers, but it is the same core: not a restart that worked
        val cm = ConnectionManager(backgroundScope, store(), { if (old.restarted.isCompleted) stubborn else old }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        advanceTimeBy(1_000); runCurrent()
        assertEquals(emptyList<String?>(), said)
        advanceTimeBy(29_500); runCurrent()
        assertEquals(listOf("The core did not come back"), said)
        assertEquals(false, cm.status.value["m1"]!!.restarting)
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
    }

    @Test fun `a second tap during a restart does nothing`() = runTest {
        val old = OldCore(11)
        val fresh = NewCore(12)
        val cm = ConnectionManager(backgroundScope, store(), { if (old.restarted.isCompleted) fresh else old }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        cm.restartCore("m1") { said += it }
        advanceTimeBy(700); runCurrent()
        assertEquals("asked once, restarted once", 1, old.restarts)
        assertEquals(listOf<String?>(null), said)
    }

    @Test fun `the restart drop is no failure, so the next real drop waits the first backoff again`() = runTest {
        val old = OldCore(11)
        val gone = CompletableDeferred<Unit>()
        val fresh = NewCore(12, gone = gone)
        var attempts = 0
        val cm = ConnectionManager(backgroundScope, store(), { attempts++; if (old.restarted.isCompleted) fresh else old }, backoffMs = listOf(1_000, 2_000), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(1, attempts)
        cm.restartCore("m1") {}; advanceTimeBy(700); runCurrent()
        assertEquals(2, attempts)
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        // Now the new core drops for real: the wait must start at the first step, not the second.
        gone.complete(Unit); runCurrent()
        assertEquals(LinkState.Reconnecting, cm.status.value["m1"]!!.state)
        advanceTimeBy(999); runCurrent()
        assertEquals("the first backoff is 1 s, so a third attempt has not happened yet", 2, attempts)
        advanceTimeBy(2); runCurrent()
        assertEquals(3, attempts)
    }

    @Test fun `a drop before the restart call was sent is an ordinary one`() = runTest {
        val old = OldCore(11, slowIdentityMs = 300, dropAtMs = 100)   // the link dies while the pid is being read
        val fresh = NewCore(12)
        val stats = ConnectionStats()
        val cm = ConnectionManager(backgroundScope, store(), { if (old.restarted.isCompleted) fresh else old }, stats = stats, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        advanceTimeBy(200); runCurrent()
        assertEquals("the drop happened before the call: it counts", 1, stats.all.value["m1"]!!.drops)
        assertEquals("core went away", stats.all.value["m1"]!!.lastError)
        advanceTimeBy(1_500); runCurrent()   // the ordinary 1 s backoff reconnects
        assertEquals(listOf<String?>(null), said)
    }

    @Test fun `when the old pid could not be read a young uptime proves the new core`() = runTest {
        val old = OldCore(null)                          // its identity cannot be read at all
        val fresh = NewCore(12, myUptime = 0)           // the new core has been up no time
        val cm = ConnectionManager(backgroundScope, store(), { if (old.restarted.isCompleted) fresh else old }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        advanceTimeBy(700); runCurrent()
        assertEquals(listOf<String?>(null), said)
    }

    @Test fun `when the old pid could not be read an old uptime is not proof`() = runTest {
        val old = OldCore(null)
        val stubborn = NewCore(12, myUptime = 600_000)  // up ten minutes: it was running before the tap
        val cm = ConnectionManager(backgroundScope, store(), { if (old.restarted.isCompleted) stubborn else old }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        advanceTimeBy(1_000); runCurrent()
        assertEquals(emptyList<String?>(), said)
        advanceTimeBy(29_500); runCurrent()
        assertEquals(listOf("The core did not come back"), said)
    }

    @Test fun `with no live backend the fallback runs over a login of its own`() = runTest {
        val shell = ArrayList<List<String>>()
        val fresh = NewCore(12, myUptime = 0)
        val factory = object : BackendFactory {
            // The machine is down while the tap waits; the fallback's success is what brings it back.
            override suspend fun create(machine: Machine): HerdrBackend { if (shell.isEmpty()) throw LinkLost("down"); return fresh }
            override suspend fun restartShell(machine: Machine): List<String>? { shell += listOf("killed"); return listOf("killed") }
        }
        val cm = ConnectionManager(backgroundScope, store(), factory, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(LinkState.Reconnecting, cm.status.value["m1"]!!.state)
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        advanceTimeBy(9_000); runCurrent()   // the 5 s wait for a backend, then the fallback, the kick and the reconnect
        assertEquals(listOf(listOf("killed")), shell)
        assertEquals(listOf<String?>(null), said)
        assertEquals(false, cm.status.value["m1"]!!.restarting)
    }

    @Test fun `the fallback's refusal words show their message`() = runTest {
        for ((word, message) in listOf(
            "none" to "The core is not running",
            "several" to "More than one core is running. Restart it on the machine.",
            "noholder" to "Programs would stop, so the core was left alone.",
        )) {
            val cm = ConnectionManager(backgroundScope, store(), object : BackendFactory {
                override suspend fun create(machine: Machine): HerdrBackend = throw LinkLost("down")
                override suspend fun restartShell(machine: Machine) = listOf(word)
            }, clock = { testScheduler.currentTime })
            cm.start(); runCurrent()
            val said = ArrayList<String?>()
            cm.restartCore("m1") { said += it }
            advanceTimeBy(5_100); runCurrent()   // the wait for a backend that never comes, then the fallback
            assertEquals(word, listOf(message), said)
            assertEquals(false, cm.status.value["m1"]!!.restarting)
        }
    }

    @Test fun `a machine that cannot be reached at all says so, and a throwing fallback still ends the restart`() = runTest {
        for (fails in listOf(false, true)) {
            val cm = ConnectionManager(backgroundScope, store(), object : BackendFactory {
                override suspend fun create(machine: Machine): HerdrBackend = throw LinkLost("down")
                override suspend fun restartShell(machine: Machine): List<String>? { if (fails) throw LinkLost("down"); return null }
            }, clock = { testScheduler.currentTime })
            cm.start(); runCurrent()
            val said = ArrayList<String?>()
            cm.restartCore("m1") { said += it }
            advanceTimeBy(5_100); runCurrent()
            assertEquals(listOf("The machine does not answer"), said)
            assertNull(cm.status.value["m1"]!!.let { if (it.restarting) false else null })
        }
    }

    @Test fun `a machine removed during a restart leaves no stale status`() = runTest {
        val st = store()
        val old = OldCore(11)
        val cm = ConnectionManager(backgroundScope, st, { old }, clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        st.remove("m1"); runCurrent()
        advanceTimeBy(31_000); runCurrent()
        assertEquals(listOf("The core did not come back"), said)
        assertNull("no status left behind", cm.status.value["m1"])
    }

    @Test fun `a hung core is restarted by the command line over SSH`() = runTest {
        val core = FakeCoreServer(backgroundScope)
        val net = HungNet(core)
        val cm = ConnectionManager(backgroundScope, store(), SshBackendFactory(net, Identity(MemoryKv(), PlainCipher), store()), clock = { testScheduler.currentTime })
        cm.start(); runCurrent()
        assertEquals(LinkState.Connected, cm.status.value["m1"]!!.state)
        core.holdAll = CompletableDeferred()   // the core stops answering anything
        val said = ArrayList<String?>()
        cm.restartCore("m1") { said += it }
        advanceTimeBy(5_000); runCurrent()   // the identity read gives up
        advanceTimeBy(5_000); runCurrent()   // the restart call gives up: the fallback runs on the login
        advanceTimeBy(1_000); runCurrent()   // the old link drops, the loop reconnects at once, the poll sees the new pid
        assertEquals(listOf<String?>(null), said)
        assertEquals(false, cm.status.value["m1"]!!.restarting)
        assertEquals("the command line ran over SSH", 1, net.shellRestarts)
    }

    /** A fake host that runs the fallback over an exec channel: it gives the fake core a new pid and ends the old link. */
    private class HungNet(val server: FakeCoreServer) : SshTransport {
        var shellRestarts = 0
        inner class Sess : SshSession {
            @Volatile var dead = false
            override val isOpen get() = !dead
            override suspend fun exec(command: String): LineChannel {
                if (dead) throw LinkLost("closed")
                if (command == CoreCommand.SERVER_RESTART) {
                    shellRestarts++
                    server.holdAll = null
                    server.pid++
                    server.dropAll()
                    return MemoryPipe().also { it.closeFromServer() }.client
                }
                if (command != CoreCommand.command) throw LinkLost("not found")
                return server.opener.open()
            }
            override suspend fun openSocket(path: String): LineChannel = throw LinkLost("no socket")
            override fun close() { dead = true }
        }
        override suspend fun connect(target: SshTarget): SshSession = Sess()
        override suspend fun probeHostKey(host: String, port: Int, via: SshTarget?): Nothing = throw LinkLost("unused")
    }
}