package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.ssh.CoreCommand
import dev.dickey.herdroid.ssh.SshSession
import dev.dickey.herdroid.ssh.TuiCommand
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class Chan(private val answer: (String) -> List<String>, private val fail: Throwable? = null) : LineChannel {
    private val q = ArrayDeque<String>()
    override suspend fun readLine(): String? { fail?.let { throw it }; return q.removeFirstOrNull() }
    override suspend fun writeLine(line: String) { q += answer(line) }
    override fun close() {}
}

private class Host(val coreVersion: String?, val tuiVersion: String?) : SshSession {
    override suspend fun exec(command: String): LineChannel = when (command) {
        CoreCommand.command ->
            if (coreVersion == null) Chan({ emptyList() }, LinkLost("herdr-core not found on PATH"))
            else Chan({ listOf("""{"jsonrpc":"2.0","id":1,"result":{"generation":1,"version":"$coreVersion","features":[]}}""") })
        TuiCommand.SOCKET_PATH -> object : LineChannel {
            override suspend fun readLine(): String? = "/run/herdr.sock"
            override suspend fun writeLine(line: String) = Unit
            override fun close() = Unit
        }
        TuiCommand.BRIDGE -> if (tuiVersion == null) throw LinkLost("connect: No such file or directory")
            else Chan({ listOf("""{"id":"req_1","result":{"type":"pong","version":"$tuiVersion","protocol":19}}""") })
        else -> throw LinkLost("unexpected $command")
    }
    override suspend fun openSocket(path: String): LineChannel =
        if (tuiVersion == null) throw LinkLost("no socket") else Chan({ listOf("""{"id":"req_1","result":{"type":"pong","version":"$tuiVersion","protocol":19}}""") })
    override fun close() {}
}

class ServerScanTest {
    @Test fun `both servers answer with their own versions`() = runTest {
        val s = ServerScanner.scan(Host("0.1.23", "0.9.5"))
        assertEquals("0.1.23", s.coreVersion); assertEquals("0.9.5", s.tuiVersion)
        assertEquals(BackendKind.Both, s.auto())
        assertEquals(listOf(BackendKind.Auto, BackendKind.Both, BackendKind.Core, BackendKind.Tui), s.choices())
    }

    @Test fun `only core installed`() = runTest {
        val s = ServerScanner.scan(Host("0.1.23", null))
        assertTrue(s.hasCore); assertFalse(s.hasTui)
        assertEquals(BackendKind.Core, s.auto())
        assertEquals(listOf(BackendKind.Auto, BackendKind.Core), s.choices())
    }

    @Test fun `only the TUI answers`() = runTest {
        val s = ServerScanner.scan(Host(null, "0.9.5"))
        assertNull(s.coreVersion)
        assertEquals(BackendKind.Tui, s.auto())
    }

    @Test fun `neither is found and nothing is offered but Auto`() = runTest {
        val s = ServerScanner.scan(Host(null, null))
        assertTrue(s.none); assertNull(s.auto())
        assertEquals(listOf(BackendKind.Auto), s.choices())
    }
}
