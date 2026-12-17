package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.core.LineChannel
import dev.dickey.herdroid.ssh.SshSession
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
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
        val a = pool.acquire(open = open); val b = pool.acquire(open = open); val c = pool.acquire(open = open)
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
        pool.acquire(open = open).close()
        pool.acquire(open = open).also { Thread.sleep(250); assertFalse(made[0].closed); it.close() }   // reused in time
        assertEquals(1, made.size)
        made[0].open = false
        pool.acquire(open = open)
        assertEquals(2, made.size)
    }

    @Test fun `ending an old link closes its own login only, however late`() = runTest {
        val made = ArrayList<FakeSession>()
        val pool = SessionPool(idleMs = 50)
        val open: suspend () -> SshSession = { FakeSession().also { made += it } }
        val old = pool.acquire(link = true, open)
        val scan = pool.acquire(open = open)
        assertEquals("a scan shares the link's login", 1, made.size)
        val new = pool.acquire(link = true, open)
        assertEquals("a new link never takes the old link's login, even if it looks open", 2, made.size)
        old.discard(); scan.close(); old.close()
        Thread.sleep(200)
        assertTrue(made[0].closed)
        assertFalse(made[1].closed)
        assertTrue(new.isOpen)
        new.discard()
        assertTrue(made[1].closed)
    }

    @Test fun `a login a scan opened is taken over by the link`() = runTest {
        var logins = 0
        val pool = SessionPool()
        val open: suspend () -> SshSession = { logins++; FakeSession() }
        pool.acquire(open = open).close()
        pool.acquire(link = true, open)
        assertEquals(1, logins)
    }

    @Test fun `callers that share a sign-in share its failure, and the next one tries again`() = runTest {
        var tries = 0
        val pool = SessionPool()
        val open: suspend () -> SshSession = { tries++; delay(1_000); if (tries == 1) throw LinkLost("down") else FakeSession() }
        val results = List(3) { async { runCatching { pool.acquire(open = open) }.exceptionOrNull()?.message } }.awaitAll()
        assertEquals(listOf("down", "down", "down"), results)
        assertEquals(1, tries)
        assertTrue(pool.acquire(open = open).isOpen)
    }
}
