package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.PtyOpener
import dev.dickey.herdroid.backend.tui.TuiAttach
import dev.dickey.herdroid.testing.MemoryByteLink
import dev.dickey.herdroid.testing.eventually
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class TerminalPumpTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun tearDown() { scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel() }

    private val links = mutableListOf<MemoryByteLink>()
    private val opened = mutableListOf<Pair<Int, Int>>()
    private val out = Collections.synchronizedList(mutableListOf<String>())
    private fun pump() = TerminalPump(scope, { c, r ->
        opened += c to r
        TuiAttach.open(PtyOpener { _, _, _ -> MemoryByteLink().also { links += it }.client }, "w1:p1", c, r)
    }, { out += String(it) })

    @Test fun `waits for the view's size, then opens at exactly that size and shows output`() = runBlocking {
        val p = pump()
        assertTrue(opened.isEmpty()); assertEquals(TermState.Connecting, p.state.value)
        p.onSize(58, 29)
        eventually(what = "live") { p.state.value == TermState.Live }
        assertEquals(listOf(58 to 29), opened)
        links.single().serverWrite("hi".toByteArray())
        eventually(what = "output") { out == listOf("hi") }
        p.close()
    }

    @Test fun `a burst of sizes (keyboard animation) sends only the settled one, once`() = runBlocking {
        val p = pump()
        p.onSize(58, 29); eventually { p.state.value == TermState.Live }
        p.onSize(58, 29); p.onSize(50, 25); p.onSize(44, 22); p.onSize(40, 20); p.onSize(40, 20)
        eventually(what = "resize") { links.single().resizes.isNotEmpty() }
        kotlinx.coroutines.delay(400)
        assertEquals(listOf(40 to 20), links.single().resizes)
        p.close()
    }

    @Test fun `typing before the session is live is dropped, after it goes out`() = runBlocking {
        val p = pump()
        p.write("x".toByteArray())
        p.onSize(80, 24); eventually { p.state.value == TermState.Live }
        p.write("ls".toByteArray())
        eventually(what = "write") { synchronized(links.single().written) { links.single().written.size() } == 2 }
        p.close()
    }

    @Test fun `end of stream is Ended, a broken link is Failed, reconnect opens a new session`() = runBlocking {
        val p = pump()
        p.onSize(80, 24); eventually { p.state.value == TermState.Live }
        links.single().closeFromServer()
        eventually(what = "ended") { p.state.value is TermState.Ended }
        p.reconnect()
        eventually(what = "second link") { links.size == 2 && p.state.value == TermState.Live }
        assertEquals(listOf(80 to 24, 80 to 24), opened)
        p.close()
    }

    @Test fun `a failing open that is not a dropped link is reported at once`() = runBlocking {
        val p = TerminalPump(scope, { _, _ -> throw dev.dickey.herdroid.backend.Unsupported("No such terminal") }, {})
        p.onSize(80, 24)
        eventually(what = "failed") { p.state.value == TermState.Failed("No such terminal") }
    }

    @Test fun `a dropped link is re-attached by itself at the size the view has now`() = runBlocking {
        var opens = 0
        val sizes = Collections.synchronizedList(mutableListOf<Pair<Int, Int>>())
        val p = TerminalPump(scope, { c, r ->
            sizes += c to r
            if (++opens <= 2) throw LinkLost("Connection lost")
            TuiAttach.open(PtyOpener { _, _, _ -> MemoryByteLink().also { links += it }.client }, "w1:p1", c, r)
        }, {}, retryDelaysMs = listOf(10, 10, 10))
        p.onSize(80, 24)
        eventually(what = "live again") { p.state.value == TermState.Live }
        assertEquals(3, opens)
        p.close()
    }

    @Test fun `a stream that stops without a reason while the program is alive is a dropped link`() = runBlocking {
        val p = TerminalPump(scope, { c, r ->
            TuiAttach.open(PtyOpener { _, _, _ -> MemoryByteLink().also { links += it }.client }, "w1:p1", c, r)
        }, {}, retryDelaysMs = listOf(10, 10), stillAlive = { true })
        p.onSize(80, 24); eventually { p.state.value == TermState.Live }
        links.single().closeFromServer()
        eventually(what = "second link") { links.size == 2 && p.state.value == TermState.Live }
        p.close()
    }

    @Test fun `giving up after the last retry says so, and Reconnect starts over`() = runBlocking {
        var opens = 0
        val p = TerminalPump(scope, { _, _ -> opens++; throw LinkLost("Connection lost") }, {}, retryDelaysMs = listOf(5, 5))
        p.onSize(80, 24)
        eventually(what = "failed") { p.state.value == TermState.Failed("Connection lost") }
        assertEquals(3, opens) // first try plus two retries
        p.reconnect()
        eventually(what = "again") { opens >= 4 }
        p.close()
    }

    @Test fun `closing the pump closes the stream`() = runBlocking {
        val p = pump()
        p.onSize(80, 24); eventually { p.state.value == TermState.Live }
        p.close()
        eventually(what = "closed") { links.single().closed }
    }
}
