package dev.dickey.herdroid.ssh

import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.conn.BackendDetector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private class Lines(val replies: List<String>) : LineChannel {
    private val q = ArrayDeque(replies)
    val written = mutableListOf<String>()
    override suspend fun readLine(): String? = q.removeFirstOrNull()
    override suspend fun writeLine(line: String) { written += line; if (line.contains("\"ping\"")) q += """{"id":"req_1","result":{"type":"pong","version":"0.9.5","protocol":19}}""" }
    override fun close() {}
}

private class FakeSession(val core: Boolean, val allowSocket: Boolean, val hasSocket: Boolean = true) : SshSession {
    val execs = mutableListOf<String>()
    var socketOpens = 0
    override suspend fun exec(command: String): LineChannel {
        execs += command
        return when (command) {
            TuiCommand.SOCKET_PATH -> Lines(listOf("/home/u/.config/herdr/herdr.sock"))
            TuiCommand.PROBE_CORE -> Lines(listOf(if (core) "core" else "none"))
            TuiCommand.BRIDGE -> if (hasSocket) Lines(emptyList()) else throw LinkLost("connect: No such file or directory")
            else -> throw LinkLost("unexpected $command")
        }
    }
    override suspend fun openSocket(path: String): LineChannel {
        socketOpens++
        if (!allowSocket || !hasSocket) throw LinkLost("Stream-local forwarding refused")
        assertEquals("/home/u/.config/herdr/herdr.sock", path)
        return Lines(emptyList())
    }
    override fun close() {}
}

class SshTuiLinkTest {
    @Test fun `uses the direct stream-local channel with the resolved absolute path`() = runTest {
        val s = FakeSession(core = false, allowSocket = true)
        val link = SshTuiLink(s)
        link.open(); link.open()
        assertEquals("socket", link.route); assertEquals(2, s.socketOpens)
        assertEquals(1, s.execs.count { it == TuiCommand.SOCKET_PATH }) // path looked up once
    }

    @Test fun `falls back to the exec bridge when forwarding is refused and stays there`() = runTest {
        val s = FakeSession(core = false, allowSocket = false)
        val link = SshTuiLink(s)
        link.open(); link.open()
        assertEquals("bridge", link.route); assertEquals(1, s.socketOpens)
        assertEquals(2, s.execs.count { it == TuiCommand.BRIDGE })
    }

    @Test fun `auto uses both when herdr-core is installed and the TUI answers`() = runTest {
        assertEquals(BackendKind.Both, BackendDetector.detect(FakeSession(core = true, allowSocket = true)))
    }

    @Test fun `auto picks core when installed and the TUI is not there`() = runTest {
        assertEquals(BackendKind.Core, BackendDetector.detect(FakeSession(core = true, allowSocket = false, hasSocket = false)))
    }

    @Test fun `auto picks the TUI when core is missing and the socket answers ping`() = runTest {
        assertEquals(BackendKind.Tui, BackendDetector.detect(FakeSession(core = false, allowSocket = true)))
        assertEquals(BackendKind.Tui, BackendDetector.detect(FakeSession(core = false, allowSocket = false)))
    }

    @Test fun `auto with neither says what it tried`() = runTest {
        try { BackendDetector.detect(FakeSession(core = false, allowSocket = false, hasSocket = false)); fail() }
        catch (e: Unsupported) { assertTrue(e.message!!.contains("No Herdr found")) }
    }
}
