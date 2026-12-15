package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.PtyOpener
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.testing.MemoryByteLink
import dev.dickey.herdroid.testing.eventually
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TuiAttachTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private class Rig {
        val link = MemoryByteLink()
        var command = ""; var cols = 0; var rows = 0
        val opener = PtyOpener { c, w, h -> command = c; cols = w; rows = h; link.client }
    }
    private fun backend(r: Rig) = TuiBackend("m1", { throw IllegalStateException("no link") }, ptyOpener = r.opener)

    @Test fun `runs herdr agent attach on a pty of the viewer's size`() = runBlocking {
        val r = Rig()
        backend(r).attach("w1:p2", 62, 31).close()
        assertTrue(r.command, r.command.contains("exec herdr agent attach --takeover w1:p2"))
        assertTrue(r.command.startsWith("sh -c '"))
        assertEquals(62 to 31, r.cols to r.rows)
    }

    @Test fun `only safe ids reach the shell`() {
        for (bad in listOf("w1:p1; rm x", "a b", "\$(id)", "", "-x", "a'b", "`id`", "a\nb")) {
            try { TuiAttach.command(bad); fail("accepted: $bad") } catch (e: Unsupported) { }
        }
        TuiAttach.command("reviewer"); TuiAttach.command("w4:p1")
    }

    @Test fun `output is the pty bytes, input and resize go through`() = runBlocking {
        val r = Rig()
        val s = backend(r).attach("w1:p1", 80, 24)
        val got = Channel<ByteArray>(Channel.UNLIMITED)
        val job = scope.launch { s.output.collect { got.send(it) } }
        r.link.serverWrite("\u001b[2Jhello".toByteArray())
        assertEquals("\u001b[2Jhello", String(withTimeout(3000) { got.receive() }))
        s.write("\t".toByteArray()); s.resize(40, 20)
        assertEquals("\t", String(synchronized(r.link.written) { r.link.written.toByteArray() }))
        assertEquals(listOf(40 to 20), r.link.resizes)
        r.link.closeFromServer()
        withTimeout(3000) { job.join() }
        assertTrue(r.link.closed)
    }

    @Test fun `cancelling the collector closes the channel although the read ignores cancellation`() = runBlocking {
        val r = Rig()
        val s = backend(r).attach("w1:p1", 80, 24)
        val job = scope.launch { s.output.collect { } }
        kotlinx.coroutines.delay(100)
        assertFalse(r.link.closed)
        withTimeout(3000) { job.cancelAndJoin() }
        assertTrue(r.link.closed)
    }

    @Test fun `close closes the channel`() = runBlocking {
        val r = Rig()
        val s = backend(r).attach("w1:p1", 80, 24)
        val job = scope.launch { s.output.collect { } }
        s.close()
        withTimeout(3000) { job.join() }
        eventually { r.link.closed }
    }

    @Test fun `no pty opener means no live terminal`() = runBlocking {
        val b = TuiBackend("m1", { throw IllegalStateException() })
        assertFalse(b.canAttach)
        try { b.attach("w1:p1", 80, 24); fail() } catch (e: Unsupported) { }
    }
}
