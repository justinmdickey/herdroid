package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.ByteLink
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.ssh.SshSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OwnedPtyTest {
    private val machine = Machine(id = "m", name = "m", host = "h", username = "u", server = BackendKind.Tui)

    private class Link : ByteLink {
        var closed = false
        override suspend fun read(buf: ByteArray) = -1
        override suspend fun write(data: ByteArray) {}
        override fun close() { closed = true }
    }

    private class Session(val link: Link?, val failure: Throwable? = null) : SshSession {
        var closed = false
        var ptyCalls = 0
        override suspend fun exec(command: String): LineChannel = error("not used")
        override suspend fun openSocket(path: String): LineChannel = error("not used")
        override suspend fun execPty(command: String, cols: Int, rows: Int): ByteLink {
            ptyCalls++
            failure?.let { throw it }
            return link!!
        }
        override fun close() { closed = true }
    }

    @Test fun `the terminal gets a connection of its own and closes it with the link`() = runBlocking {
        val own = Session(Link())
        var connects = 0
        val link = openOwnedPty({ connects++; own }, machine, "cmd", 80, 24)
        assertEquals(1, connects)
        assertEquals(1, own.ptyCalls)
        assertTrue(!own.closed)
        link.close()
        assertTrue(own.link!!.closed)
        assertTrue(own.closed)
    }

    @Test fun `a refused terminal does not leak its connection`() = runBlocking {
        val own = Session(null, LinkLost("refused"))
        try { openOwnedPty({ own }, machine, "cmd", 80, 24); fail() } catch (e: LinkLost) { }
        assertTrue(own.closed)
    }
}
