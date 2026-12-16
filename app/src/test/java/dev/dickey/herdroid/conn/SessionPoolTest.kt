package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.ssh.SshSession
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPoolTest {
    private class FakeSession : SshSession {
        var open = true
        var closed = false
        override val isOpen get() = open && !closed
        override suspend fun exec(command: String): LineChannel = throw UnsupportedOperationException()
        override suspend fun openSocket(path: String): LineChannel = throw UnsupportedOperationException()
        override fun close() { closed = true }
    }

    @Test fun `terminals and scans share one login and it closes after the last lets go`() = runTest {
        val made = ArrayList<FakeSession>()
        val pool = SessionPool(idleMs = 50)
        val open: suspend () -> SshSession = { FakeSession().also { made += it } }
        val a = pool.acquire(open); val b = pool.acquire(open); val c = pool.acquire(open)
        assertEquals(1, made.size)
        a.close(); a.close(); b.close()
        assertFalse(made[0].closed)          // one lease is still out (and a double close counts once)
        c.close()
        Thread.sleep(200)
        assertTrue(made[0].closed)
    }

    @Test fun `a dead login is replaced, and a new lease cancels the pending close`() = runTest {
        val made = ArrayList<FakeSession>()
        val pool = SessionPool(idleMs = 100)
        val open: suspend () -> SshSession = { FakeSession().also { made += it } }
        pool.acquire(open).close()
        pool.acquire(open).also { Thread.sleep(250); assertFalse(made[0].closed); it.close() }   // reused in time
        assertEquals(1, made.size)
        made[0].open = false
        pool.acquire(open)
        assertEquals(2, made.size)
    }
}
